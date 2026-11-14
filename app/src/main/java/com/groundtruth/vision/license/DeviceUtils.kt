package com.groundtruth.vision.license

import android.content.Context
import android.os.Build
import android.provider.Settings
import java.util.Locale

object DeviceUtils {
    /**
     * Unique per-device fingerprint matching LicenseManager.
     * Uses ANDROID_ID + hardware characteristics so two phones of the same model have distinct fingerprints.
     */
    fun getDeviceFingerprint(context: Context): String {
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: (Build.BOARD + Build.BRAND + Build.DEVICE + Build.HARDWARE)
        val data = "$androidId:${Build.MANUFACTURER}:${Build.MODEL}:${Build.PRODUCT}"
        return data.hashCode().toString(16).uppercase(Locale.ROOT)
    }
}
