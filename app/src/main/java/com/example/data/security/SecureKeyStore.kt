package com.example.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts optional user-supplied third-party API keys and bot tokens
 * (e.g. ElevenLabs, Telegram, Discord, custom OpenAI-compatible endpoint)
 * using an Android Keystore AES-256-GCM key. Never stores keys in plaintext.
 */
class SecureKeyStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    fun putSecret(key: String, value: String) {
        if (value.isBlank()) {
            prefs.edit().remove(key).remove("${key}_iv").apply()
            return
        }
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(key, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString("${key}_iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to encrypt secret for $key", e)
        }
    }

    fun getSecret(key: String): String {
        val encB64 = prefs.getString(key, null) ?: return ""
        val ivB64 = prefs.getString("${key}_iv", null) ?: return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(Base64.decode(encB64, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decrypt secret for $key", e)
            ""
        }
    }

    fun hasSecret(key: String): Boolean = prefs.contains(key)

    fun clearSecret(key: String) {
        prefs.edit().remove(key).remove("${key}_iv").apply()
    }

    companion object {
        private const val TAG = "SecureKeyStore"
        private const val PREFS_NAME = "saarthi_secure_keys"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "saarthi_aes_master_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        const val KEY_CUSTOM_AI_URL = "custom_ai_base_url"
        const val KEY_CUSTOM_AI_KEY = "custom_ai_api_key"
        const val KEY_CUSTOM_AI_MODEL = "custom_ai_model"
        const val KEY_ELEVENLABS_KEY = "elevenlabs_api_key"
        const val KEY_ELEVENLABS_VOICE = "elevenlabs_voice_id"
        const val KEY_TELEGRAM_TOKEN = "telegram_bot_token"
        const val KEY_DISCORD_TOKEN = "discord_bot_token"
    }
}
