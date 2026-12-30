package com.example.ai.models

enum class ProviderId(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultPriority: Int,
    val requiresApiKey: Boolean,
    val supportsStreaming: Boolean,
    val keyHelpUrl: String,
    val keyHelpNote: String,
) {
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultPriority = 1,
        requiresApiKey = false, // Supports built-in Firebase AI Logic zero-key OR optional user Gemini API key
        supportsStreaming = true,
        keyHelpUrl = "https://aistudio.google.com/apikey",
        keyHelpNote = "Works out of the box via built-in Firebase AI Logic (no key needed). Or add a free Google AI Studio API key to use Gemini REST directly.",
    ),
    GROQ(
        id = "groq",
        displayName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultPriority = 2,
        requiresApiKey = true,
        supportsStreaming = true,
        keyHelpUrl = "https://console.groq.com/keys",
        keyHelpNote = "Create a free account at console.groq.com and generate an API key (starts with gsk_).",
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultPriority = 3,
        requiresApiKey = true,
        supportsStreaming = true,
        keyHelpUrl = "https://openrouter.ai/keys",
        keyHelpNote = "Create an account at openrouter.ai/keys. Free models have $0 prompt & completion pricing (e.g. :free or openrouter/free).",
    ),
    HUGGINGFACE(
        id = "huggingface",
        displayName = "Hugging Face",
        defaultBaseUrl = "https://router.huggingface.co/v1",
        defaultPriority = 4,
        requiresApiKey = true,
        supportsStreaming = true,
        keyHelpUrl = "https://huggingface.co/settings/tokens",
        keyHelpNote = "Create a fine-grained access token with 'Make calls to Inference Providers' permission (starts with hf_).",
    ),
    CEREBRAS(
        id = "cerebras",
        displayName = "Cerebras",
        defaultBaseUrl = "https://api.cerebras.ai/v1",
        defaultPriority = 5,
        requiresApiKey = true,
        supportsStreaming = true,
        keyHelpUrl = "https://cloud.cerebras.ai",
        keyHelpNote = "Create a key in Cerebras Cloud if your account is eligible for inference access.",
    ),
    OLLAMA(
        id = "ollama",
        displayName = "Ollama (Local)",
        defaultBaseUrl = "http://10.0.2.2:11434",
        defaultPriority = 6,
        requiresApiKey = false,
        supportsStreaming = true,
        keyHelpUrl = "https://ollama.com/download",
        keyHelpNote = "Optional local AI server running on your PC or LAN. No API key needed; use http://10.0.2.2:11434 on emulator or your LAN IP / HTTPS tunnel.",
    );

    companion object {
        fun fromId(raw: String?): ProviderId? = entries.firstOrNull { it.id == raw }
    }
}

enum class ProviderStatus(val label: String) {
    UNKNOWN("Not tested"),
    CONNECTED("Connected"),
    RATE_LIMITED("Rate limited"),
    INVALID_KEY("Invalid key"),
    QUOTA_EXHAUSTED("Quota exhausted"),
    UNAVAILABLE("Unavailable"),
    DISABLED("Disabled"),
    NOT_CONFIGURED("Key needed"),
}

enum class CircuitState {
    CLOSED,
    OPEN,
    HALF_OPEN,
}

enum class PricingTier(val label: String) {
    VERIFIED_FREE("Free"),
    PAID("Paid"),
    UNKNOWN("Unverified"),
}

data class AIModel(
    val providerId: ProviderId,
    val modelId: String,
    val displayName: String,
    val contextWindow: Int = 8192,
    val maxOutputTokens: Int = 2048,
    val pricingTier: PricingTier = PricingTier.UNKNOWN,
    val promptCostPerMillionUsd: Double? = null,
    val completionCostPerMillionUsd: Double? = null,
    val supportsStreaming: Boolean = true,
    val supportsVision: Boolean = false,
    val supportsJsonMode: Boolean = false,
    val supportsTools: Boolean = false,
    val isAvailable: Boolean = true,
    val lastLatencyMs: Long = -1L,
    val discoveredAtMillis: Long = 0L,
    val note: String = "",
) {
    val isStrictlyFree: Boolean
        get() = pricingTier == PricingTier.VERIFIED_FREE
}

data class AIProvider(
    val id: ProviderId,
    val enabled: Boolean = (id == ProviderId.GEMINI),
    val baseUrl: String = id.defaultBaseUrl,
    val hasApiKey: Boolean = false,
    val maskedApiKey: String = "",
    val usesBuiltInAuth: Boolean = (id == ProviderId.GEMINI),
    val selectedModelId: String = "",
    val status: ProviderStatus = if (id == ProviderId.GEMINI) ProviderStatus.UNKNOWN else ProviderStatus.NOT_CONFIGURED,
    val circuitState: CircuitState = CircuitState.CLOSED,
    val priority: Int = id.defaultPriority,
    val lastTestedAtMillis: Long = 0L,
    val lastLatencyMs: Long = -1L,
    val lastError: String = "",
    val quotaInfo: String = "",
    val rateLimitResetAtMillis: Long = 0L,
    val consecutiveFailures: Int = 0,
    val discoveredModelCount: Int = 0,
    val freeModelCount: Int = 0,
) {
    val isConfigured: Boolean
        get() = usesBuiltInAuth || hasApiKey || !id.requiresApiKey
}

data class ConversationTurn(
    val role: String, // "user", "assistant", "system"
    val content: String,
)

data class AIRequest(
    val systemPrompt: String,
    val userPrompt: String,
    val conversationHistory: List<ConversationTurn> = emptyList(),
    val requireJson: Boolean = false,
    val requireVision: Boolean = false,
    val imageBytesJpeg: ByteArray? = null,
    val temperature: Double = 0.2,
    val maxOutputTokens: Int = 2048,
    val preferStreaming: Boolean = true,
    val featureTag: String = "chat",
    val preferredProviderId: ProviderId? = null,
    val preferredModelId: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AIRequest) return false
        return systemPrompt == other.systemPrompt &&
            userPrompt == other.userPrompt &&
            conversationHistory == other.conversationHistory &&
            requireJson == other.requireJson &&
            requireVision == other.requireVision &&
            (imageBytesJpeg contentEquals other.imageBytesJpeg) &&
            temperature == other.temperature &&
            maxOutputTokens == other.maxOutputTokens &&
            preferStreaming == other.preferStreaming &&
            featureTag == other.featureTag &&
            preferredProviderId == other.preferredProviderId &&
            preferredModelId == other.preferredModelId
    }

    override fun hashCode(): Int {
        var result = systemPrompt.hashCode()
        result = 31 * result + userPrompt.hashCode()
        result = 31 * result + conversationHistory.hashCode()
        result = 31 * result + requireJson.hashCode()
        result = 31 * result + requireVision.hashCode()
        result = 31 * result + (imageBytesJpeg?.contentHashCode() ?: 0)
        result = 31 * result + temperature.hashCode()
        result = 31 * result + maxOutputTokens
        result = 31 * result + preferStreaming.hashCode()
        result = 31 * result + featureTag.hashCode()
        return result
    }
}

data class AIResponse(
    val text: String,
    val providerId: ProviderId,
    val modelId: String,
    val latencyMs: Long,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val pricingTier: PricingTier = PricingTier.UNKNOWN,
    val estimatedCostUsd: Double = 0.0,
    val switchCount: Int = 0,
    val switchedFrom: List<String> = emptyList(),
    val quotaHeaderSummary: String = "",
)

sealed class AIProviderException(
    message: String,
    val statusCode: Int? = null,
    val retryAfterSeconds: Long? = null,
    val isRetryableSameProvider: Boolean = false,
    val shouldSwitchProvider: Boolean = true,
    val disablesCredentials: Boolean = false,
    val resultingStatus: ProviderStatus = ProviderStatus.UNAVAILABLE,
    cause: Throwable? = null,
) : Exception(message, cause) {
    class RateLimited(msg: String, retryAfterSec: Long? = null, code: Int = 429) :
        AIProviderException(msg, code, retryAfterSec, false, true, false, ProviderStatus.RATE_LIMITED)

    class QuotaExhausted(msg: String, code: Int = 429) :
        AIProviderException(msg, code, null, false, true, false, ProviderStatus.QUOTA_EXHAUSTED)

    class Unauthorized(msg: String, code: Int = 401) :
        AIProviderException(msg, code, null, false, true, true, ProviderStatus.INVALID_KEY)

    class ServerError(msg: String, code: Int = 500) :
        AIProviderException(msg, code, null, true, true, false, ProviderStatus.UNAVAILABLE)

    class Timeout(msg: String, cause: Throwable? = null) :
        AIProviderException(msg, null, null, false, true, false, ProviderStatus.UNAVAILABLE, cause)

    class ModelUnavailable(msg: String, code: Int = 404) :
        AIProviderException(msg, code, null, false, true, false, ProviderStatus.UNAVAILABLE)

    class NetworkFailure(msg: String, cause: Throwable? = null) :
        AIProviderException(msg, null, null, true, true, false, ProviderStatus.UNAVAILABLE, cause)

    class FreeOnlyViolation(msg: String) :
        AIProviderException(msg, null, null, false, false, false, ProviderStatus.QUOTA_EXHAUSTED)

    class InvalidConfiguration(msg: String) :
        AIProviderException(msg, null, null, false, true, false, ProviderStatus.NOT_CONFIGURED)
}

data class RoutingPolicy(
    val brainEnabled: Boolean = true,
    val autoMode: Boolean = true,
    val autoSwitchEnabled: Boolean = true,
    val autoModelDiscovery: Boolean = true,
    val smartModelSelection: Boolean = true,
    val freeOnlyMode: Boolean = true,
    val paidModeEnabled: Boolean = false,
    val primaryProviderId: ProviderId = ProviderId.GEMINI,
    val backupProviderId: ProviderId = ProviderId.GROQ,
    val connectionTimeoutSec: Int = 25,
    val retryAttempts: Int = 1,
    val maxFallbackAttempts: Int = 4,
    val circuitBreakerFailureThreshold: Int = 3,
    val circuitBreakerCooldownSec: Int = 60,
    val preserveContextOnSwitch: Boolean = true,
    val streamingEnabled: Boolean = true,
    val debugLogsEnabled: Boolean = true,
    val activeProviderId: ProviderId = ProviderId.GEMINI,
    val activeModelId: String = "",
)

data class UsageSummary(
    val totalRequests: Int = 0,
    val successfulRequests: Int = 0,
    val failedRequests: Int = 0,
    val switchCount: Int = 0,
    val avgLatencyMs: Long = 0L,
    val freeRequests: Int = 0,
    val paidRequests: Int = 0,
    val unverifiedRequests: Int = 0,
    val totalTokens: Long = 0L,
    val estimatedCostUsd: Double = 0.0,
    val freeCostUsd: Double = 0.0,
    val paidCostUsd: Double = 0.0,
)

data class ProviderDiagnostic(
    val providerId: ProviderId,
    val eligible: Boolean,
    val status: ProviderStatus,
    val circuitState: CircuitState,
    val reason: String,
    val freeModelsCount: Int,
    val totalModelsCount: Int,
    val lastLatencyMs: Long,
)

data class AutoConfigureReport(
    val testedCount: Int,
    val connectedCount: Int,
    val freeModelsFound: Int,
    val activeProvider: ProviderId?,
    val activeModel: String?,
    val summary: String,
    val diagnostics: List<ProviderDiagnostic>,
)

data class DebugLogItem(
    val id: Long = 0L,
    val timestampMillis: Long = System.currentTimeMillis(),
    val level: String = "INFO",
    val tag: String = "AIBrain",
    val message: String = "",
)

data class AIBrainSnapshot(
    val policy: RoutingPolicy = RoutingPolicy(),
    val providers: List<AIProvider> = ProviderId.entries.map { AIProvider(id = it) },
    val models: List<AIModel> = emptyList(),
    val usage: UsageSummary = UsageSummary(),
    val recentLogs: List<DebugLogItem> = emptyList(),
    val isConfiguring: Boolean = false,
    val lastActionMessage: String = "",
    val lastAutoConfigSummary: String = "",
)
