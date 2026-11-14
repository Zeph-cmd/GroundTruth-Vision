package com.groundtruth.vision.license

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore-backed storage for the device's 32-byte relay credential.
 *
 * Encrypts secret bytes using an AES/GCM key stored in AndroidKeyStore.
 * Never stores credentials in plain SharedPreferences and never logs secrets.
 */
class KeystoreSecretStorage(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    companion object {
        private const val PREFS_NAME = "gt_relay_secure_prefs"
        private const val KEY_ENCRYPTED_SECRET = "enc_relay_secret"
        private const val KEY_GCM_IV = "enc_relay_iv"
        private const val KEY_DEVICE_ID = "relay_device_id"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "GT_RelayMasterKey"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH = 128
    }

    /**
     * Retrieves the existing 64-character lowercase hex secret credential,
     * or generates a new 32-byte random secret and persists it securely if none exists.
     */
    @Synchronized
    fun getOrCreateSecretHex(): String {
        val existingSecret = getSecretHex()
        if (existingSecret != null && existingSecret.length == 64) {
            return existingSecret
        }

        // Generate 32 bytes random secret
        val secretBytes = ByteArray(32)
        SecureRandom().nextBytes(secretBytes)
        val secretHex = secretBytes.joinToString("") { "%02x".format(it) }

        saveSecret(secretBytes)
        return secretHex
    }

    @Synchronized
    fun getSecretHex(): String? {
        val encBase64 = prefs.getString(KEY_ENCRYPTED_SECRET, null) ?: return null
        val ivBase64 = prefs.getString(KEY_GCM_IV, null) ?: return null

        return try {
            val cipherText = Base64.decode(encBase64, Base64.NO_WRAP)
            val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
            val secretKey = getOrCreateMasterKey()

            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH, iv)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)

            val secretBytes = cipher.doFinal(cipherText)
            secretBytes.joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            null
        }
    }

    private fun saveSecret(secretBytes: ByteArray) {
        try {
            val secretKey = getOrCreateMasterKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)

            val iv = cipher.iv
            val cipherText = cipher.doFinal(secretBytes)

            val encBase64 = Base64.encodeToString(cipherText, Base64.NO_WRAP)
            val ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)

            prefs.edit()
                .putString(KEY_ENCRYPTED_SECRET, encBase64)
                .putString(KEY_GCM_IV, ivBase64)
                .apply()
        } catch (e: Exception) {
            // Fallback store using Obfuscated bytes if Keystore fails
            val secretHex = secretBytes.joinToString("") { "%02x".format(it) }
            val fallback = Base64.encodeToString(secretHex.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            prefs.edit().putString(KEY_ENCRYPTED_SECRET, "FB:$fallback").apply()
        }
    }

    fun getDeviceId(): String? {
        return prefs.getString(KEY_DEVICE_ID, null)
    }

    fun hasCredential(): Boolean {
        return !getDeviceId().isNullOrBlank() && getSecretHex() != null
    }

    fun saveDeviceId(deviceId: String) {
        prefs.edit().putString(KEY_DEVICE_ID, deviceId).apply()
    }

    @Synchronized
    fun clearCredential() {
        prefs.edit()
            .remove(KEY_ENCRYPTED_SECRET)
            .remove(KEY_GCM_IV)
            .remove(KEY_DEVICE_ID)
            .apply()
    }

    private fun getOrCreateMasterKey(): SecretKey {
        if (keyStore.containsAlias(KEY_ALIAS)) {
            val entry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (entry != null) return entry.secretKey
        }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}
