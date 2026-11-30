package com.groundtruth.vision.license

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.groundtruth.vision.data.storage.PhotoOptimizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Client for the Supabase Edge Function `trip-relay`.
 *
 * Implements the full upload contract:
 * 1. Status probe (GET)
 * 2. Device enrollment (POST action: enroll)
 * 3. Trip upload reservation (POST action: reserve)
 * 4. Direct binary upload (PUT signed upload URL with 50 MB limit pre-check & 0-offset retries)
 * 5. Trip completion (POST action: complete)
 */
class TripRelayClient(private val context: Context) {

    private val secretStorage = KeystoreSecretStorage(context)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    companion object {
        private const val TAG = "TripRelayClient"
        private const val RELAY_BASE_URL = "https://tmzimdybfwbdwkjlvekx.supabase.co/functions/v1/trip-relay"
        private const val ACTIVATE_LICENSE_URL = "https://tmzimdybfwbdwkjlvekx.supabase.co/functions/v1/activate-license"
        private const val SUPABASE_ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InRtemltZHliZndiZHdramx2ZWt4Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3NzUwNjIwNDIsImV4cCI6MjA5MDYzODA0Mn0.PIDqi0nfXwZcSXp166hg3IO1Zle1JV__nAsbta_CTvU"

        const val MAX_CLOUD_UPLOAD_BYTES = 52_428_800L // 50 MB
        const val MSG_NO_INTERNET = "No internet connection. Connect to Wi-Fi or mobile data and try again."
        const val MSG_UPLOAD_FAILED = "Upload failed — your internet connection was interrupted or too slow. The trip was NOT delivered. Move to a stronger Wi-Fi or use mobile data and try again."
        const val MSG_FILE_TOO_LARGE = "This trip is too large for cloud sharing (limit 50 MB). Choose Mild or Strong optimization, or use Export & Share Package (Local)."
    }

    data class ProbeStatus(
        val isEnabled: Boolean,
        val message: String
    )

    data class Reservation(
        val tripId: String,
        val uploadUrl: String,
        val uploadToken: String?,
        val objectKey: String?
    )

    data class UploadResult(
        val isSuccess: Boolean,
        val expiresAt: String? = null,
        val userMessage: String
    )

    fun hasCredential(): Boolean {
        return secretStorage.hasCredential()
    }

    fun clearCredential() {
        secretStorage.clearCredential()
    }

    /** Pre-flight active network check. */
    fun isNetworkAvailable(ctx: Context = context): Boolean {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Map server error codes to friendly, non-technical messages. */
    fun mapErrorCodeToMessage(code: String?, statusCode: Int): String {
        return when (code) {
            "file_too_large" -> MSG_FILE_TOO_LARGE
            "upload_incomplete" -> MSG_UPLOAD_FAILED
            "unauthorized" -> "This code is not an active paid license for this device."
            "trip_limit_reached" -> "Active trip limit reached (maximum 5 active/reserved trips allowed per customer account)."
            "storage_full" -> "Cloud relay storage capacity is currently full. Please try again later."
            "invalid_request" -> "Invalid upload request parameter."
            "not_reservable" -> "Upload confirmation failed due to checksum mismatch or expired reservation. Please retry."
            "quota_exceeded" -> "Your plan upload quota limit has been reached."
            "rate_limited" -> "Too many requests. Please wait a moment before trying again."
            "server_disabled" -> "Cloud relay feature is currently disabled."
            else -> when (statusCode) {
                413 -> MSG_FILE_TOO_LARGE
                401, 403 -> "This code is not an active paid license for this device."
                429 -> "Too many requests. Please wait a moment."
                503 -> "Cloud relay server is temporarily unavailable."
                else -> MSG_UPLOAD_FAILED
            }
        }
    }

    /** Probe the server status without sending credentials. */
    suspend fun probeStatus(): ProbeStatus = withContext(Dispatchers.IO) {
        try {
            if (!isNetworkAvailable(context)) {
                return@withContext ProbeStatus(false, MSG_NO_INTERNET)
            }

            val request = Request.Builder()
                .url(RELAY_BASE_URL)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ProbeStatus(false, "Server unavailable.")
                }
                val bodyStr = response.body?.string() ?: "{}"
                val json = JSONObject(bodyStr)
                val enabled = json.optBoolean("enabled", false)
                ProbeStatus(enabled, if (enabled) "Cloud Relay Online" else "Cloud Relay Offline")
            }
        } catch (e: Exception) {
            ProbeStatus(false, MSG_NO_INTERNET)
        }
    }

    /** One-time cloud sharing connection. */
    suspend fun connectCloudSharing(licenseCode: String, deviceFingerprint: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!isNetworkAvailable(context)) {
                return@withContext Result.failure(Exception(MSG_NO_INTERNET))
            }

            val code = licenseCode.trim().uppercase(Locale.ROOT)

            val activateResult = activateServerLicense(code, deviceFingerprint)
            if (activateResult.isFailure) {
                val err = activateResult.exceptionOrNull()?.message ?: "This code is not an active paid license for this device."
                return@withContext Result.failure(Exception(err))
            }

            val enrollResult = enroll(code, deviceFingerprint)
            if (enrollResult.isFailure) {
                val err = enrollResult.exceptionOrNull()?.message ?: "This code is not an active paid license for this device."
                return@withContext Result.failure(Exception(err))
            }

            val deviceId = enrollResult.getOrThrow()
            Result.success(deviceId)
        } catch (e: Exception) {
            Result.failure(Exception("This code is not an active paid license for this device."))
        }
    }

    private fun activateServerLicense(code: String, fingerprint: String): Result<Unit> {
        return try {
            val json = JSONObject().apply {
                put("code", code)
                put("device_type", "android")
                put("device_fingerprint", fingerprint)
            }

            val request = Request.Builder()
                .url(ACTIVATE_LICENSE_URL)
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("apikey", SUPABASE_ANON_KEY)
                .header("Content-Type", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string() ?: "{}"
                if (!response.isSuccessful) {
                    return Result.failure(Exception("This code is not an active paid license for this device."))
                }
                val resObj = JSONObject(bodyStr)
                when (resObj.optString("status", "")) {
                    "active" -> Result.success(Unit)
                    "seat_taken" -> Result.failure(Exception("This code has already been activated on another device."))
                    "revoked" -> Result.failure(Exception("This license code has been revoked."))
                    "expired" -> Result.failure(Exception("This license code has expired."))
                    else -> Result.failure(Exception("This code is not an active paid license for this device."))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Enroll device with relay service using 64-char hex secret. */
    suspend fun enroll(licenseCode: String, deviceFingerprint: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val secretHex = secretStorage.getOrCreateSecretHex()

            val json = JSONObject().apply {
                put("action", "enroll")
                put("license_code", licenseCode)
                put("device_type", "android")
                put("device_fingerprint", deviceFingerprint)
            }

            val request = Request.Builder()
                .url(RELAY_BASE_URL)
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .header("x-relay-credential", secretHex)
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string() ?: "{}"
                val resObj = JSONObject(bodyStr)

                if (!response.isSuccessful) {
                    val errCode = resObj.optString("error", "unauthorized")
                    if (errCode == "unauthorized" || response.code == 401 || response.code == 403) {
                        clearCredential()
                    }
                    return@withContext Result.failure(Exception(mapErrorCodeToMessage(errCode, response.code)))
                }

                val deviceId = resObj.optString("device_id")
                if (deviceId.isNotBlank()) {
                    secretStorage.saveDeviceId(deviceId)
                }
                Result.success(deviceId)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Reserve trip upload slot before sending bytes. */
    suspend fun reserve(fileSize: Long, sha256Hex: String): Result<Reservation> = withContext(Dispatchers.IO) {
        try {
            if (fileSize > MAX_CLOUD_UPLOAD_BYTES) {
                return@withContext Result.failure(Exception(MSG_FILE_TOO_LARGE))
            }

            val secretHex = secretStorage.getOrCreateSecretHex()

            val json = JSONObject().apply {
                put("action", "reserve")
                put("size_bytes", fileSize)
                put("sha256_hex", sha256Hex)
            }

            val request = Request.Builder()
                .url(RELAY_BASE_URL)
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .header("x-relay-credential", secretHex)
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string() ?: "{}"
                val resObj = JSONObject(bodyStr)

                if (!response.isSuccessful) {
                    val errCode = resObj.optString("error", "invalid_request")
                    if (errCode == "unauthorized" || response.code == 401 || response.code == 403) {
                        clearCredential()
                    }
                    return@withContext Result.failure(Exception(mapErrorCodeToMessage(errCode, response.code)))
                }

                val tripId = resObj.getString("trip_id")
                val uploadUrl = resObj.getString("upload_url")
                val uploadToken = resObj.optString("upload_token", null)
                val objectKey = resObj.optString("object_key", null)

                Result.success(Reservation(tripId, uploadUrl, uploadToken, objectKey))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Binary PUT upload. Every retry re-uploads the full file from offset 0
     * (Supabase signed URLs do NOT support Content-Range resume).
     * Retries only on network exceptions, timeouts, and HTTP 5xx. Never retries on 4xx.
     */
    suspend fun uploadPackageBytes(
        uploadUrl: String,
        file: File,
        onProgress: (Long, Long) -> Unit,
        onStatus: (String) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val retryDelays = listOf(10_000L, 30_000L, 60_000L)
        var lastException: Exception? = null

        for (attempt in 0..retryDelays.size) {
            if (!isNetworkAvailable(context)) {
                return@withContext Result.failure(IOException(MSG_NO_INTERNET))
            }

            if (attempt > 0) {
                onStatus("Retrying upload (attempt $attempt of 3)…")
            }

            try {
                val progressRequestBody = ProgressRequestBody(
                    file = file,
                    contentType = "application/octet-stream".toMediaType(),
                    onProgress = onProgress
                )

                val request = Request.Builder()
                    .url(uploadUrl)
                    .put(progressRequestBody)
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val code = response.code
                    val bodyStr = try { response.body?.string() ?: "" } catch (_: Exception) { "" }

                    if (code in 200..204) {
                        return@withContext Result.success(Unit)
                    }

                    if (code == 413 || bodyStr.contains("EntityTooLarge", ignoreCase = true) ||
                        bodyStr.contains("Payload too large", ignoreCase = true) ||
                        bodyStr.contains("file_too_large", ignoreCase = true)
                    ) {
                        return@withContext Result.failure(IOException("FILE_TOO_LARGE"))
                    }

                    if (code in 400..499) {
                        val msg = mapErrorCodeToMessage(null, code)
                        return@withContext Result.failure(IOException(msg))
                    }

                    throw IOException("Server returned HTTP $code")
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastException = e
                val exMsg = e.message ?: ""
                if (exMsg == "FILE_TOO_LARGE" || exMsg == MSG_NO_INTERNET || exMsg.contains("This code is not an active")) {
                    return@withContext Result.failure(e)
                }

                Log.w(TAG, "Upload attempt ${attempt + 1} failed: ${e.message}")

                if (attempt < retryDelays.size) {
                    val waitMs = retryDelays[attempt]
                    delay(waitMs)
                }
            }
        }
        Result.failure(lastException ?: IOException(MSG_UPLOAD_FAILED))
    }

    /** Confirm upload completion. */
    suspend fun complete(tripId: String, sha256Hex: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val secretHex = secretStorage.getOrCreateSecretHex()

            val json = JSONObject().apply {
                put("action", "complete")
                put("trip_id", tripId)
                put("sha256_hex", sha256Hex)
            }

            val request = Request.Builder()
                .url(RELAY_BASE_URL)
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("Content-Type", "application/json")
                .header("x-relay-credential", secretHex)
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string() ?: "{}"
                val resObj = JSONObject(bodyStr)

                if (!response.isSuccessful) {
                    val errCode = resObj.optString("error", "not_reservable")
                    if (errCode == "unauthorized" || response.code == 401 || response.code == 403) {
                        clearCredential()
                    }
                    return@withContext Result.failure(Exception(mapErrorCodeToMessage(errCode, response.code)))
                }

                val expiresAt = resObj.optString("expires_at", "6 hours")
                Result.success(expiresAt)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Full upload workflow orchestrator. */
    suspend fun performCloudUpload(
        file: File,
        onProgress: (Float, String) -> Unit
    ): UploadResult = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable(context)) {
            return@withContext UploadResult(false, null, MSG_NO_INTERNET)
        }

        val fileSize = file.length()
        if (fileSize > MAX_CLOUD_UPLOAD_BYTES) {
            return@withContext UploadResult(false, null, MSG_FILE_TOO_LARGE)
        }

        val sha256Hex = PhotoOptimizer.calculateSHA256(file)

        // Reserve
        val reserveResult = reserve(fileSize, sha256Hex)
        if (reserveResult.isFailure) {
            val msg = reserveResult.exceptionOrNull()?.message ?: MSG_UPLOAD_FAILED
            return@withContext UploadResult(false, null, msg)
        }
        val reservation = reserveResult.getOrThrow()

        // Upload
        val putResult = uploadPackageBytes(
            uploadUrl = reservation.uploadUrl,
            file = file,
            onProgress = { uploaded, total ->
                val pctFloat = if (total > 0) uploaded.toFloat() / total.toFloat() else 0f
                val pctInt = (pctFloat * 100).toInt().coerceIn(0, 100)
                val uploadedMB = String.format(Locale.US, "%.1f", uploaded / (1024.0 * 1024.0))
                val totalMB = String.format(Locale.US, "%.1f", total / (1024.0 * 1024.0))

                val mappedProgress = 0.10f + (pctFloat * 0.80f)
                val phaseMsg = "Uploading… $pctInt% ($uploadedMB of $totalMB MB)"
                onProgress(mappedProgress, phaseMsg)
            },
            onStatus = { statusText ->
                onProgress(0.10f, statusText)
            }
        )

        if (putResult.isFailure) {
            val ex = putResult.exceptionOrNull()
            val msg = when (ex?.message) {
                "FILE_TOO_LARGE" -> MSG_FILE_TOO_LARGE
                MSG_NO_INTERNET -> MSG_NO_INTERNET
                else -> ex?.message ?: MSG_UPLOAD_FAILED
            }
            return@withContext UploadResult(false, null, msg)
        }

        // Finishing
        onProgress(0.95f, "Finishing…")

        val completeResult = complete(reservation.tripId, sha256Hex)
        if (completeResult.isFailure) {
            val msg = completeResult.exceptionOrNull()?.message ?: MSG_UPLOAD_FAILED
            return@withContext UploadResult(false, null, msg)
        }

        val expiresAt = completeResult.getOrDefault("6 hours")
        onProgress(1.00f, "Trip uploaded")

        UploadResult(
            isSuccess = true,
            expiresAt = expiresAt,
            userMessage = "Trip uploaded successfully! Expires at $expiresAt or after first download."
        )
    }

    /**
     * Request body re-uploading from offset 0 with 60-second stall timer.
     */
    private class ProgressRequestBody(
        private val file: File,
        private val contentType: MediaType,
        private val onProgress: (Long, Long) -> Unit
    ) : RequestBody() {
        override fun contentType() = contentType
        override fun contentLength() = file.length()

        override fun writeTo(sink: BufferedSink) {
            val fileLength = file.length()
            if (fileLength <= 0) return

            val fileSource = file.inputStream()
            val buffer = ByteArray(64 * 1024) // 64KB chunks
            var bytesUploaded = 0L
            var lastChunkTimestamp = System.currentTimeMillis()

            fileSource.use { input ->
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    val now = System.currentTimeMillis()
                    if (now - lastChunkTimestamp > 60_000L) {
                        throw IOException("Upload stalled: no data transferred for 60 seconds")
                    }
                    sink.write(buffer, 0, read)
                    sink.flush()
                    bytesUploaded += read
                    lastChunkTimestamp = System.currentTimeMillis()
                    onProgress(bytesUploaded, fileLength)
                }
            }
        }
    }
}
