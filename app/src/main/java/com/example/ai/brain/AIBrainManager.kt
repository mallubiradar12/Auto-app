package com.example.ai.brain

import android.content.Context
import android.graphics.Bitmap
import com.example.ai.models.AIBrainSnapshot
import com.example.ai.models.AIModel
import com.example.ai.models.AIRequest
import com.example.ai.models.AIResponse
import com.example.ai.models.AutoConfigureReport
import com.example.ai.models.CircuitState
import com.example.ai.models.ConversationTurn
import com.example.ai.models.ProviderDiagnostic
import com.example.ai.models.ProviderId
import com.example.ai.models.ProviderStatus
import com.example.ai.models.RoutingPolicy
import com.example.ai.providers.AIProviderAdapter
import com.example.ai.providers.CerebrasProvider
import com.example.ai.providers.GeminiProvider
import com.example.ai.providers.GroqProvider
import com.example.ai.providers.HuggingFaceProvider
import com.example.ai.providers.OllamaProvider
import com.example.ai.providers.OpenRouterProvider
import com.example.ai.repository.AIRepository
import com.example.ai.security.SecureAPIKeyManager
import com.example.data.security.SecureKeyStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.io.ByteArrayOutputStream

/**
 * Single central intelligence layer for the entire Saarthi / Personal AI Agent app.
 * All AI features (chat, voice assistant, WhatsApp reply drafting, summarization, Q&A,
 * agent tool planning, automation rule parsing, photo analysis, mini-app generation)
 * route exclusively through this manager and its AIProviderRouter.
 */
class AIBrainManager(
    val repository: AIRepository,
    val adapters: Map<ProviderId, AIProviderAdapter> = defaultAdapters(),
) {
    private val healthMonitor = ProviderHealthMonitor()
    private val modelSelector = SmartModelSelector()
    private val usageTracker = UsageTracker(repository)
    val modelDiscovery = ModelDiscoveryManager(repository, adapters, usageTracker)
    private val failoverManager = FailoverManager(adapters, healthMonitor)
    val router = AIProviderRouter(repository, healthMonitor, modelSelector, modelDiscovery, failoverManager, usageTracker)
    val autoConfig = AutoConfigurationManager(repository, adapters, modelDiscovery, healthMonitor, modelSelector, router, usageTracker)

    private val _isConfiguring = MutableStateFlow(false)
    private val _lastActionMessage = MutableStateFlow("")
    private val _lastAutoConfigSummary = MutableStateFlow("")

    val snapshotFlow: Flow<AIBrainSnapshot> = combine(
        repository.policyFlow,
        repository.observeProviders(),
        repository.observeModels(),
        repository.observeUsageSummary(),
        repository.observeDebugLogs(),
    ) { policy, providers, models, usage, logs ->
        val enrichedProviders = providers.map { p ->
            val pModels = models.filter { it.providerId == p.id }
            p.copy(
                discoveredModelCount = pModels.size,
                freeModelCount = pModels.count { it.isStrictlyFree },
            )
        }
        AIBrainSnapshot(
            policy = policy,
            providers = enrichedProviders,
            models = models,
            usage = usage,
            recentLogs = logs,
            isConfiguring = _isConfiguring.value,
            lastActionMessage = _lastActionMessage.value,
            lastAutoConfigSummary = _lastAutoConfigSummary.value,
        )
    }

    suspend fun initialize() {
        repository.ensureDefaultProviders()
        val existingModels = repository.getAllModels()
        if (existingModels.isEmpty()) {
            val gemini = repository.getProvidersSnapshot().firstOrNull { it.id == ProviderId.GEMINI }
            if (gemini != null && gemini.isConfigured) {
                val policy = repository.policyFlow.first()
                modelDiscovery.discoverForProvider(gemini, policy.connectionTimeoutSec)
            }
        }
    }

    suspend fun generate(
        request: AIRequest,
        onStreamDelta: ((String) -> Unit)? = null,
    ): AIResponse {
        return router.routeAndGenerate(request, onStreamDelta)
    }

    suspend fun generateFromChat(
        systemPrompt: String,
        userMessage: String,
        historyTurns: List<ConversationTurn>,
        requireJson: Boolean = false,
        bitmap: Bitmap? = null,
        featureTag: String = "chat",
        onStreamDelta: ((String) -> Unit)? = null,
    ): AIResponse {
        val jpegBytes = bitmap?.let { compressBitmapToJpeg(it) }
        return generate(
            AIRequest(
                systemPrompt = systemPrompt,
                userPrompt = userMessage,
                conversationHistory = historyTurns,
                requireJson = requireJson,
                requireVision = jpegBytes != null,
                imageBytesJpeg = jpegBytes,
                temperature = if (requireJson) 0.1 else 0.35,
                maxOutputTokens = if (requireJson) 4096 else 2048,
                preferStreaming = !requireJson && onStreamDelta != null,
                featureTag = featureTag,
            ),
            onStreamDelta = onStreamDelta,
        )
    }

    suspend fun runAutoConfigure(): AutoConfigureReport {
        _isConfiguring.value = true
        return try {
            val report = autoConfig.runAutoConfigure { msg ->
                _lastActionMessage.value = msg
            }
            _lastAutoConfigSummary.value = report.summary
            _lastActionMessage.value = report.summary
            report
        } finally {
            _isConfiguring.value = false
        }
    }

    suspend fun scanAndDiscoverAll(): String {
        _isConfiguring.value = true
        return try {
            val policy = repository.policyFlow.first()
            val results = modelDiscovery.discoverAllConfigured(policy.connectionTimeoutSec)
            val ok = results.values.count { it.isSuccess }
            val totalModels = results.values.sumOf { it.getOrNull()?.size ?: 0 }
            val msg = "Scanned ${results.size} configured provider(s): $ok succeeded, $totalModels model(s) discovered."
            _lastActionMessage.value = msg
            msg
        } finally {
            _isConfiguring.value = false
        }
    }

    suspend fun discoverModelsFor(providerId: ProviderId): Pair<Boolean, String> {
        val policy = repository.policyFlow.first()
        val provider = repository.getProvidersSnapshot().firstOrNull { it.id == providerId }
            ?: return false to "Provider not found."
        val res = modelDiscovery.discoverForProvider(provider, policy.connectionTimeoutSec)
        return res.fold(
            onSuccess = { list ->
                val freeCount = list.count { it.isStrictlyFree }
                val msg = "${providerId.displayName}: ${list.size} model(s) ($freeCount verified free)"
                _lastActionMessage.value = msg
                true to msg
            },
            onFailure = { e ->
                val msg = e.message ?: "Model discovery failed."
                _lastActionMessage.value = msg
                false to msg
            }
        )
    }

    suspend fun testProvider(providerId: ProviderId): Pair<Boolean, String> {
        _lastActionMessage.value = "Testing ${providerId.displayName}…"
        val res = autoConfig.testSingleProvider(providerId)
        _lastActionMessage.value = res.second
        return res
    }

    suspend fun testAllProviders(): String {
        _isConfiguring.value = true
        return try {
            val providers = repository.getProvidersSnapshot().filter { it.isConfigured }
            var ok = 0
            for (p in providers) {
                val (success, _) = autoConfig.testSingleProvider(p.id)
                if (success) ok++
            }
            val msg = "Tested ${providers.size} configured provider(s): $ok connected."
            _lastActionMessage.value = msg
            msg
        } finally {
            _isConfiguring.value = false
        }
    }

    suspend fun saveProviderCredentials(
        providerId: ProviderId,
        apiKey: String?,
        baseUrl: String?,
        selectedModel: String?,
        enabled: Boolean? = null,
    ): Result<Unit> = runCatching {
        if (baseUrl != null) {
            repository.keyManager.saveBaseUrl(providerId, baseUrl)
        }
        if (apiKey != null) {
            repository.keyManager.saveApiKey(providerId, apiKey)
        }
        if (selectedModel != null) {
            repository.keyManager.savePreferredModel(providerId, selectedModel)
        }
        val current = repository.getProvidersSnapshot().first { it.id == providerId }
        val hasKey = repository.keyManager.hasApiKey(providerId)
        val next = current.copy(
            baseUrl = repository.keyManager.getBaseUrl(providerId),
            hasApiKey = hasKey,
            maskedApiKey = repository.keyManager.getMaskedApiKey(providerId),
            usesBuiltInAuth = providerId == ProviderId.GEMINI && !hasKey,
            selectedModelId = selectedModel?.trim() ?: current.selectedModelId,
            enabled = enabled ?: (if (hasKey || providerId == ProviderId.GEMINI) true else current.enabled),
            status = if (apiKey != null) ProviderStatus.UNKNOWN else current.status,
            circuitState = CircuitState.CLOSED,
            lastError = if (apiKey != null) "" else current.lastError,
        )
        repository.saveProvider(next)
        usageTracker.log("INFO", "Config", "Updated ${providerId.displayName} settings (credentials masked)")
    }

    suspend fun removeProviderKey(providerId: ProviderId) {
        repository.keyManager.removeApiKey(providerId)
        val current = repository.getProvidersSnapshot().first { it.id == providerId }
        repository.saveProvider(
            current.copy(
                hasApiKey = false,
                maskedApiKey = "",
                usesBuiltInAuth = providerId == ProviderId.GEMINI,
                enabled = providerId == ProviderId.GEMINI,
                status = if (providerId == ProviderId.GEMINI) ProviderStatus.UNKNOWN else ProviderStatus.NOT_CONFIGURED,
                circuitState = CircuitState.CLOSED,
                lastError = "",
            )
        )
        usageTracker.log("INFO", "Config", "Removed stored key for ${providerId.displayName}")
    }

    suspend fun setProviderEnabled(providerId: ProviderId, enabled: Boolean) {
        val current = repository.getProvidersSnapshot().first { it.id == providerId }
        repository.saveProvider(
            current.copy(
                enabled = enabled,
                status = if (!enabled) ProviderStatus.DISABLED else if (current.isConfigured) ProviderStatus.UNKNOWN else ProviderStatus.NOT_CONFIGURED,
                circuitState = if (enabled) CircuitState.CLOSED else current.circuitState,
            )
        )
    }

    suspend fun selectModel(providerId: ProviderId, modelId: String) {
        repository.keyManager.savePreferredModel(providerId, modelId)
        val current = repository.getProvidersSnapshot().first { it.id == providerId }
        repository.saveProvider(current.copy(selectedModelId = modelId, enabled = true))
        repository.updatePolicy {
            it.copy(
                activeProviderId = providerId,
                activeModelId = modelId,
                primaryProviderId = providerId,
            )
        }
        usageTracker.log("INFO", "Model", "Selected ${providerId.displayName} / $modelId")
    }

    suspend fun updatePolicy(transform: (RoutingPolicy) -> RoutingPolicy) {
        repository.updatePolicy(transform)
    }

    suspend fun getDiagnostics(): List<ProviderDiagnostic> = router.buildDiagnostics()

    suspend fun clearUsage() = repository.clearUsage()
    suspend fun clearLogs() = repository.clearLogs()

    fun isModelAllowed(model: AIModel, policy: RoutingPolicy): Boolean =
        modelSelector.isModelAllowedByPricing(model, policy)

    private fun compressBitmapToJpeg(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
        return out.toByteArray()
    }

    companion object {
        fun defaultAdapters(): Map<ProviderId, AIProviderAdapter> = mapOf(
            ProviderId.GEMINI to GeminiProvider(useFirebaseBuiltInWhenNoKey = true),
            ProviderId.GROQ to GroqProvider(),
            ProviderId.OPENROUTER to OpenRouterProvider(),
            ProviderId.HUGGINGFACE to HuggingFaceProvider(),
            ProviderId.CEREBRAS to CerebrasProvider(),
            ProviderId.OLLAMA to OllamaProvider(),
        )

        @Volatile
        private var INSTANCE: AIBrainManager? = null

        fun getInstance(context: Context): AIBrainManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val app = context.applicationContext
                    val keyManager = SecureAPIKeyManager(SecureKeyStore(app))
                    val repo = AIRepository(app, keyManager)
                    AIBrainManager(repo).also { INSTANCE = it }
                }
            }
        }
    }
}
