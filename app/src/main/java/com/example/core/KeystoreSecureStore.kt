package com.example.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore (AES-256-GCM) credential store.
 * Stores device bearer tokens, refresh tokens, and opaque device IDs encrypted at rest.
 * Shared preferences file `nexus_secure_store` is explicitly excluded from Android backups.
 */
class KeystoreSecureStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyStore: KeyStore by lazy {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    }

    @Synchronized
    fun getOrCreateDeviceId(): String {
        val existing = getDecrypted(KEY_DEVICE_ID)
        if (!existing.isNullOrBlank()) return existing
        val generated = "nexus-dev-${UUID.randomUUID().toString().take(12)}"
        putEncrypted(KEY_DEVICE_ID, generated)
        return generated
    }

    fun getAccessToken(): String? = getDecrypted(KEY_ACCESS_TOKEN)

    fun saveAccessToken(token: String) = putEncrypted(KEY_ACCESS_TOKEN, token)

    fun getRefreshToken(): String? = getDecrypted(KEY_REFRESH_TOKEN)

    fun saveRefreshToken(token: String) = putEncrypted(KEY_REFRESH_TOKEN, token)

    fun getCredentialFingerprint(): String {
        val token = getAccessToken() ?: return "None"
        return if (token.length >= 8) {
            "••••${token.takeLast(6)}"
        } else {
            "Configured"
        }
    }

    fun hasCredentials(): Boolean = !getAccessToken().isNullOrBlank()

    fun savePairingBundle(deviceId: String, accessToken: String, refreshToken: String?) {
        putEncrypted(KEY_DEVICE_ID, deviceId)
        putEncrypted(KEY_ACCESS_TOKEN, accessToken)
        if (!refreshToken.isNullOrBlank()) {
            putEncrypted(KEY_REFRESH_TOKEN, refreshToken)
        }
    }

    /**
     * Generates a fresh local cryptographic challenge nonce (for rotation requests or replay defense).
     */
    fun generateNonce(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP or Base64.URL_SAFE)
    }

    @Synchronized
    fun wipeCredentials() {
        prefs.edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .apply()
    }

    @Synchronized
    fun resetAllIncludingDeviceId() {
        prefs.edit().clear().apply()
        if (keyStore.containsAlias(KEY_ALIAS)) {
            keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val existingEntry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existingEntry != null) return existingEntry.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun putEncrypted(key: String, plaintext: String) {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encodedIv = Base64.encodeToString(iv, Base64.NO_WRAP)
        val encodedCt = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        prefs.edit().putString(key, "$encodedIv:$encodedCt").apply()
    }

    private fun getDecrypted(key: String): String? {
        val stored = prefs.getString(key, null) ?: return null
        val parts = stored.split(":")
        if (parts.size != 2) return null
        return runCatching {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "nexus_devicelab_aes256_gcm_key"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "nexus_secure_store"
        private const val KEY_DEVICE_ID = "enc_device_id"
        private const val KEY_ACCESS_TOKEN = "enc_access_token"
        private const val KEY_REFRESH_TOKEN = "enc_refresh_token"
    }
}
