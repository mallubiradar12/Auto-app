package com.example.ai.security

import com.example.ai.models.ProviderId
import com.example.data.security.SecureKeyStore
import java.net.URI

/**
 * Manages per-provider API keys and endpoint URLs using Android Keystore AES-256-GCM encryption
 * (backed by SecureKeyStore). Never logs key material, masks keys for UI display, and enforces
 * HTTPS for all cloud providers.
 */
interface KeyStorageBackend {
    fun putSecret(key: String, value: String)
    fun getSecret(key: String): String
    fun clearSecret(key: String)
}

class AndroidKeyStoreBackend(private val store: SecureKeyStore) : KeyStorageBackend {
    override fun putSecret(key: String, value: String) = store.putSecret(key, value)
    override fun getSecret(key: String): String = store.getSecret(key)
    override fun clearSecret(key: String) = store.clearSecret(key)
}

class SecureAPIKeyManager(private val backend: KeyStorageBackend) {

    constructor(secureKeyStore: SecureKeyStore) : this(AndroidKeyStoreBackend(secureKeyStore))

    private fun apiKeySlot(providerId: ProviderId): String = "ai_brain_key_${providerId.id}"
    private fun baseUrlSlot(providerId: ProviderId): String = "ai_brain_url_${providerId.id}"
    private fun modelSlot(providerId: ProviderId): String = "ai_brain_model_${providerId.id}"

    fun saveApiKey(providerId: ProviderId, rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            removeApiKey(providerId)
        } else {
            backend.putSecret(apiKeySlot(providerId), trimmed)
        }
    }

    fun getApiKey(providerId: ProviderId): String {
        val direct = backend.getSecret(apiKeySlot(providerId)).trim()
        if (direct.isNotEmpty()) return direct
        return ""
    }

    fun hasApiKey(providerId: ProviderId): Boolean = getApiKey(providerId).isNotBlank()

    fun removeApiKey(providerId: ProviderId) {
        backend.clearSecret(apiKeySlot(providerId))
    }

    fun getMaskedApiKey(providerId: ProviderId): String = maskKey(getApiKey(providerId))

    fun saveBaseUrl(providerId: ProviderId, url: String) {
        val trimmed = url.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            backend.clearSecret(baseUrlSlot(providerId))
            return
        }
        require(isValidEndpointUrl(providerId, trimmed)) {
            if (providerId == ProviderId.OLLAMA) {
                "Enter a valid https:// URL or local http:// address (localhost, 10.0.2.2, or LAN IP)."
            } else {
                "Cloud provider endpoints must use HTTPS."
            }
        }
        backend.putSecret(baseUrlSlot(providerId), trimmed)
    }

    fun getBaseUrl(providerId: ProviderId): String {
        val stored = backend.getSecret(baseUrlSlot(providerId)).trim().trimEnd('/')
        return if (stored.isNotEmpty() && isValidEndpointUrl(providerId, stored)) {
            stored
        } else {
            providerId.defaultBaseUrl
        }
    }

    fun savePreferredModel(providerId: ProviderId, modelId: String) {
        val clean = modelId.trim()
        if (clean.isEmpty()) backend.clearSecret(modelSlot(providerId))
        else backend.putSecret(modelSlot(providerId), clean)
    }

    fun getPreferredModel(providerId: ProviderId): String =
        backend.getSecret(modelSlot(providerId)).trim()

    companion object {
        fun maskKey(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return ""
            if (clean.length <= 6) return "••••••"
            val prefix = clean.take(4)
            val suffix = clean.takeLast(4)
            return "$prefix••••$suffix"
        }

        fun isValidEndpointUrl(providerId: ProviderId, rawUrl: String): Boolean {
            return runCatching {
                val uri = URI(rawUrl.trim())
                val scheme = uri.scheme?.lowercase() ?: return@runCatching false
                val host = uri.host?.lowercase() ?: return@runCatching false
                if (host.isBlank()) return@runCatching false
                if (scheme == "https") return@runCatching true
                if (scheme == "http" && providerId == ProviderId.OLLAMA) {
                    return@runCatching isLocalHost(host)
                }
                false
            }.getOrDefault(false)
        }

        fun isLocalHost(host: String): Boolean {
            val h = host.lowercase()
            return h == "localhost" ||
                h == "127.0.0.1" ||
                h == "10.0.2.2" ||
                h.startsWith("192.168.") ||
                h.startsWith("10.") ||
                h.endsWith(".local")
        }

        fun redactSecrets(text: String): String {
            return text
                .replace(Regex("(AIza[0-9A-Za-z\\-_]{16,})"), "[REDACTED_KEY]")
                .replace(Regex("(gsk_[0-9A-Za-z]{16,})"), "[REDACTED_KEY]")
                .replace(Regex("(sk-or-v1-[0-9A-Za-z]{16,})"), "[REDACTED_KEY]")
                .replace(Regex("(sk-[0-9A-Za-z\\-_]{16,})"), "[REDACTED_KEY]")
                .replace(Regex("(hf_[0-9A-Za-z]{16,})"), "[REDACTED_KEY]")
                .replace(Regex("(csk-[0-9A-Za-z]{16,})"), "[REDACTED_KEY]")
                .replace(Regex("(?i)(bearer\\s+)[A-Za-z0-9\\-_.]{12,}"), "$1[REDACTED]")
        }
    }
}
