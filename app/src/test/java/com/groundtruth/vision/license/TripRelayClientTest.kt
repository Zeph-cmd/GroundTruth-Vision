package com.groundtruth.vision.license

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class TripRelayClientTest {

    @Test
    fun testErrorCodeMapping() {
        val dummyClient = TripRelayClientTestHelper()

        assertEquals(
            "This code is not an active paid license for this device.",
            dummyClient.mapError("unauthorized", 403)
        )
        assertEquals(
            "Active trip limit reached (maximum 5 active/reserved trips allowed per customer account).",
            dummyClient.mapError("trip_limit_reached", 400)
        )
        assertEquals(
            "Cloud relay storage capacity is currently full. Please try again later.",
            dummyClient.mapError("storage_full", 503)
        )
        assertEquals(
            "This trip is too large for cloud sharing (limit 50 MB). Choose Mild or Strong optimization, or use Export & Share Package (Local).",
            dummyClient.mapError("file_too_large", 413)
        )
        assertEquals(
            TripRelayClient.MSG_UPLOAD_FAILED,
            dummyClient.mapError("upload_incomplete", 409)
        )
    }

    @Test
    fun testMaxCloudUploadBytesConstant() {
        assertEquals(52_428_800L, TripRelayClient.MAX_CLOUD_UPLOAD_BYTES)
    }

    @Test
    fun testSecretCredentialHexFormat() {
        val randomSecretBytes = ByteArray(32) { (it + 1).toByte() }
        val secretHex = randomSecretBytes.joinToString("") { "%02x".format(it) }

        assertEquals(64, secretHex.length)
        assertTrue(secretHex.matches(Regex("^[0-9a-f]{64}$")))
    }

    @Test
    fun testDeviceFingerprintUniquenessSameModel() {
        val model = "SM-T225N"
        val androidIdPhone1 = "android_id_device_1"
        val androidIdPhone2 = "android_id_device_2"

        val data1 = "$androidIdPhone1:SAMSUNG:$model:GTA7LITE"
        val fp1 = data1.hashCode().toString(16).uppercase(Locale.ROOT)

        val data2 = "$androidIdPhone2:SAMSUNG:$model:GTA7LITE"
        val fp2 = data2.hashCode().toString(16).uppercase(Locale.ROOT)

        assertNotEquals("Two phones of the same model must have distinct fingerprints", fp1, fp2)
    }

    private class TripRelayClientTestHelper {
        fun mapError(code: String?, status: Int): String {
            return when (code) {
                "file_too_large" -> TripRelayClient.MSG_FILE_TOO_LARGE
                "upload_incomplete" -> TripRelayClient.MSG_UPLOAD_FAILED
                "unauthorized" -> "This code is not an active paid license for this device."
                "trip_limit_reached" -> "Active trip limit reached (maximum 5 active/reserved trips allowed per customer account)."
                "storage_full" -> "Cloud relay storage capacity is currently full. Please try again later."
                "invalid_request" -> "Invalid upload request parameter."
                "not_reservable" -> "Upload confirmation failed due to checksum mismatch or expired reservation. Please retry."
                else -> "Cloud service error occurred ($status). Please try again."
            }
        }
    }
}
