package com.groundtruth.vision.license

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.util.encoders.Base32
import org.json.JSONObject
import java.security.Security
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * License manager for GroundTruth Vision.
 *
 * Verifies ed25519-signed codes locally, claims an Android seat through the
 * Supabase activate-license Edge Function, and enforces expiry + kill switch.
 */
class LicenseManager(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    init {
        if (Security.getProvider("BC") == null) {
            Security.addProvider(BouncyCastleProvider())
        }
    }

    data class LicenseState(
        val serial: String,
        val plan: String,
        val expiryIso: String,
        val code: String,
        val activatedAt: Long,
        val deviceFingerprint: String
    )

    data class Status(
        val isActivated: Boolean,
        val isExpired: Boolean,
        val daysLeft: Int?,
        val expiryIso: String?,
        val plan: String?,
        val blockedByKillSwitch: Boolean,
        val message: String
    )

    companion object {
        private const val PREFS_NAME = "gt_license_v2"
        private const val KEY_SERIAL = "serial"
        private const val KEY_PLAN = "plan"
        private const val KEY_EXPIRY = "expiry"
        private const val KEY_CODE = "code"
        private const val KEY_ACTIVATED_AT = "activated_at"
        private const val KEY_FINGERPRINT = "fingerprint"

        private const val SUPABASE_URL = "https://tmzimdybfwbdwkjlvekx.supabase.co/functions/v1/activate-license"
        private const val SUPABASE_ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InRtemltZHliZndiZHdramx2ZWt4Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3NzUwNjIwNDIsImV4cCI6MjA5MDYzODA0Mn0.PIDqi0nfXwZcSXp166hg3IO1Zle1JV__nAsbta_CTvU"
        private const val KILL_SWITCH_URL = "https://zeph-cmd.github.io/GroundTruth_Script/killlist.json"

        // Ed25519 public key raw bytes (base64). Matches licensing.py LICENSE_PUBLIC_KEY_B32.
        private const val PUBLIC_KEY_B64 = "uSw/QGZ1P4mnhjGroVL48DxZ+Rwi9B3w+a33+8zgTNY="

        // Code payload layouts:
        //   OLD (device-bound, 12 bytes): device_hash 7 | plan 1 | expiry_days_le16 | serial 2
        //   NEW (shared, 7 bytes):        serial 2 | plan 1 | expiry_days_le16 | pc_seats 1 | android_seats 1
        private const val OLD_PAYLOAD_LEN = 12
        private const val NEW_PAYLOAD_LEN = 7
        private const val SIG_LEN = 64

        private val DATE_EPOCH_MILLIS: Long by lazy {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                .parse("2026-01-01")!!.time
        }
    }

    /** Current license status, including expiry and kill-switch checks. */
    suspend fun currentStatus(): Status = withContext(Dispatchers.IO) {
        // Auto-activate developer/debug builds instantly without asking for activation code
        if (com.groundtruth.vision.BuildConfig.DEBUG) {
            return@withContext Status(
                isActivated = true,
                isExpired = false,
                daysLeft = 9999,
                expiryIso = "2099-12-31",
                plan = "DEVELOPER",
                blockedByKillSwitch = false,
                message = "Developer Device Recognized (${Build.MODEL})"
            )
        }

        val state = loadState()
        if (state == null) {
            return@withContext Status(
                isActivated = false,
                isExpired = false,
                daysLeft = null,
                expiryIso = null,
                plan = null,
                blockedByKillSwitch = false,
                message = "Enter your activation code to use GroundTruth Vision."
            )
        }

        if (isKilled(state.deviceFingerprint)) {
            return@withContext Status(
                isActivated = false,
                isExpired = true,
                daysLeft = 0,
                expiryIso = state.expiryIso,
                plan = state.plan,
                blockedByKillSwitch = true,
                message = "This device has been deactivated. Contact support."
            )
        }

        val expiryMillis = parseIsoDate(state.expiryIso)
        val now = System.currentTimeMillis()
        val daysLeft = ((expiryMillis - now) / (1000 * 60 * 60 * 24)).toInt()

        if (now >= expiryMillis) {
            return@withContext Status(
                isActivated = false,
                isExpired = true,
                daysLeft = 0,
                expiryIso = state.expiryIso,
                plan = state.plan,
                blockedByKillSwitch = false,
                message = "Your license expired on ${state.expiryIso}. Enter a renewal code."
            )
        }

        Status(
            isActivated = true,
            isExpired = false,
            daysLeft = daysLeft.coerceAtLeast(0),
            expiryIso = state.expiryIso,
            plan = state.plan,
            blockedByKillSwitch = false,
            message = "Active until ${state.expiryIso} (${state.plan})."
        )
    }

    /**
     * Verify a signed code locally and claim an Android seat online.
     * Returns a human-readable result message, or throws on failure.
     */
    suspend fun activate(code: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val normalized = code.trim().uppercase(Locale.ROOT)
            val (payload, signature) = decodeCode(normalized)

            if (!verifySignature(payload, signature)) {
                return@withContext Result.failure(Exception("Invalid activation code."))
            }

            val fingerprint = deviceFingerprint()

            val result = when (payload.size) {
                NEW_PAYLOAD_LEN -> activateShared(normalized, payload, fingerprint)
                OLD_PAYLOAD_LEN -> Result.failure(Exception("This code is for the desktop app, not Android."))
                else -> Result.failure(Exception("Invalid activation code format."))
            }

            if (result.isSuccess) {
                val state = result.getOrThrow()
                saveState(state)
            }
            result.map { "Activated. Expires ${it.expiryIso}." }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun activateShared(code: String, payload: ByteArray, fingerprint: String): Result<LicenseState> {
        val serial = payload.copyOfRange(0, 2).toHex().uppercase(Locale.ROOT)
        val planByte = payload[2].toInt() and 0xFF
        val expiryDays = (payload[3].toInt() and 0xFF) or ((payload[4].toInt() and 0xFF) shl 8)
        val androidSeats = payload[6].toInt() and 0xFF

        val plan = when (planByte) {
            0x01 -> "30D"
            0x02 -> "1Y"
            0x03 -> "TRIAL"
            else -> return Result.failure(Exception("Invalid plan in code."))
        }

        val expiryMillis = DATE_EPOCH_MILLIS + TimeUnit.DAYS.toMillis(expiryDays.toLong())
        val expiryIso = formatDateIso(expiryMillis)

        if (System.currentTimeMillis() >= expiryMillis) {
            return Result.failure(Exception("This code has already expired."))
        }

        // Claim an Android seat online.
        val json = JSONObject().apply {
            put("code", code)
            put("device_type", "android")
            put("device_fingerprint", fingerprint)
        }

        val request = Request.Builder()
            .url(SUPABASE_URL)
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .header("apikey", SUPABASE_ANON_KEY)
            .header("Content-Type", "application/json")
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string() ?: "{}"
            if (!response.isSuccessful) {
                return Result.failure(Exception("Activation server error (${response.code})."))
            }
            val obj = JSONObject(body)
            when (obj.optString("status")) {
                "active" -> { /* ok */ }
                "seat_taken" -> return Result.failure(Exception("This code has already been used on another PC/Android device."))
                "revoked" -> return Result.failure(Exception("This code has been deactivated."))
                "expired" -> return Result.failure(Exception("This code has expired."))
                "network_error" -> { /* offline claim accepted; will re-verify later */ }
                else -> return Result.failure(Exception("Could not activate: ${obj.optString("detail", "unknown")}"))
            }
        }

        if (androidSeats != 255 && androidSeats < 1) {
            return Result.failure(Exception("No Android seats available for this code."))
        }

        return Result.success(
            LicenseState(
                serial = serial,
                plan = plan,
                expiryIso = expiryIso,
                code = code,
                activatedAt = System.currentTimeMillis(),
                deviceFingerprint = fingerprint
            )
        )
    }

    private fun decodeCode(code: String): Pair<ByteArray, ByteArray> {
        var cleaned = code.replace(" ", "").uppercase(Locale.ROOT)
        if (cleaned.startsWith("GT-")) {
            cleaned = cleaned.substring(3)
        }
        for (label in listOf("30D-", "1Y-", "TRIAL-")) {
            if (cleaned.startsWith(label)) {
                cleaned = cleaned.substring(label.length)
                break
            }
        }
        cleaned = cleaned.replace("-", "")
        if (cleaned.length < 20) {
            throw IllegalArgumentException("Code too short.")
        }
        val padded = cleaned + "=".repeat((8 - cleaned.length % 8) % 8)
        val raw = Base32.decode(padded)

        return when (raw.size) {
            OLD_PAYLOAD_LEN + SIG_LEN -> raw.copyOfRange(0, OLD_PAYLOAD_LEN) to raw.copyOfRange(OLD_PAYLOAD_LEN, OLD_PAYLOAD_LEN + SIG_LEN)
            NEW_PAYLOAD_LEN + SIG_LEN -> raw.copyOfRange(0, NEW_PAYLOAD_LEN) to raw.copyOfRange(NEW_PAYLOAD_LEN, NEW_PAYLOAD_LEN + SIG_LEN)
            else -> throw IllegalArgumentException("Invalid code length.")
        }
    }

    private fun verifySignature(payload: ByteArray, signature: ByteArray): Boolean {
        return try {
            val publicKeyBytes = Base64.decode(PUBLIC_KEY_B64, Base64.DEFAULT)
            val params = Ed25519PublicKeyParameters(publicKeyBytes, 0)
            val signer = Ed25519Signer()
            signer.init(false, params)
            signer.update(payload, 0, payload.size)
            signer.verifySignature(signature)
        } catch (e: Exception) {
            false
        }
    }

    private fun isKilled(fingerprint: String): Boolean {
        return try {
            val request = Request.Builder().url(KILL_SWITCH_URL).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return false
                val body = response.body?.string() ?: return false
                val obj = JSONObject(body)
                val ids = obj.optJSONArray("fingerprints") ?: return false
                for (i in 0 until ids.length()) {
                    if (ids.getString(i).equals(fingerprint, ignoreCase = true)) {
                        return true
                    }
                }
                false
            }
        } catch (e: Exception) {
            // Offline: don't block usage; will retry next check.
            false
        }
    }

    private fun loadState(): LicenseState? {
        val serial = prefs.getString(KEY_SERIAL, null) ?: return null
        return LicenseState(
            serial = serial,
            plan = prefs.getString(KEY_PLAN, null) ?: return null,
            expiryIso = prefs.getString(KEY_EXPIRY, null) ?: return null,
            code = prefs.getString(KEY_CODE, null) ?: return null,
            activatedAt = prefs.getLong(KEY_ACTIVATED_AT, 0),
            deviceFingerprint = prefs.getString(KEY_FINGERPRINT, null) ?: deviceFingerprint()
        )
    }

    private fun saveState(state: LicenseState) {
        prefs.edit().apply {
            putString(KEY_SERIAL, state.serial)
            putString(KEY_PLAN, state.plan)
            putString(KEY_EXPIRY, state.expiryIso)
            putString(KEY_CODE, state.code)
            putLong(KEY_ACTIVATED_AT, state.activatedAt)
            putString(KEY_FINGERPRINT, state.deviceFingerprint)
        }.apply()
    }

    private fun deviceFingerprint(): String {
        return DeviceUtils.getDeviceFingerprint(context)
    }

    private fun ByteArray.toHex(): String {
        return joinToString("") { "%02x".format(it) }
    }

    private fun parseIsoDate(iso: String): Long {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .parse(iso)?.time ?: 0L
    }

    private fun formatDateIso(millis: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(millis))
    }
}
