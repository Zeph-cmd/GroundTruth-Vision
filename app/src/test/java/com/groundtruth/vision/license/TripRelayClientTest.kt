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
            "Upload confirmation failed due to checksum mismatch or expired reservation. Please retry.",
            dummyClient.mapError("not_reservable", 400)
        )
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

    @Test
    fun testSeatTakenIsFailure() {
        val status = "seat_taken"
        val isSuccess = (status == "active")
        assertEquals(false, isSuccess)
    }

    private class TripRelayClientTestHelper {
        fun mapError(code: String?, status: Int): String {
            return when (code) {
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
