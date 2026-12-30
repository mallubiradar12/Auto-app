package com.example.ai

import com.example.ai.brain.FailoverManager
import com.example.ai.brain.ProviderHealthMonitor
import com.example.ai.brain.SmartModelSelector
import com.example.ai.models.AIModel
import com.example.ai.models.AIProvider
import com.example.ai.models.AIProviderException
import com.example.ai.models.AIRequest
import com.example.ai.models.AIResponse
import com.example.ai.models.CircuitState
import com.example.ai.models.ConversationTurn
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId
import com.example.ai.models.ProviderStatus
import com.example.ai.models.RoutingPolicy
import com.example.ai.providers.AIProviderAdapter
import com.example.ai.providers.OpenAiCompatClient
import com.example.ai.providers.ProviderTestResult
import com.example.ai.security.KeyStorageBackend
import com.example.ai.security.SecureAPIKeyManager
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryKeyStorage : KeyStorageBackend {
    private val map = mutableMapOf<String, String>()
    override fun putSecret(key: String, value: String) { map[key] = value }
    override fun getSecret(key: String): String = map[key].orEmpty()
    override fun clearSecret(key: String) { map.remove(key) }
}

private class FakeAdapter(
    override val providerId: ProviderId,
    private val handler: suspend (AIRequest) -> AIResponse,
) : AIProviderAdapter {
    var callCount = 0
    val capturedHistories = mutableListOf<List<ConversationTurn>>()

    override suspend fun discoverModels(baseUrl: String, apiKey: String, timeoutSec: Int): List<AIModel> = emptyList()
    override suspend fun testConnection(baseUrl: String, apiKey: String, modelId: String?, timeoutSec: Int): ProviderTestResult =
        ProviderTestResult(true, 120L, modelId.orEmpty())

    override suspend fun generate(
        baseUrl: String,
        apiKey: String,
        model: AIModel,
        request: AIRequest,
        timeoutSec: Int,
        onStreamDelta: ((String) -> Unit)?,
    ): AIResponse {
        callCount++
        capturedHistories.add(request.conversationHistory)
        return handler(request)
    }
}

class AIBrainCoreTest {

    @Test
    fun `secure key manager masks keys enforces HTTPS and redacts secrets`() {
        val manager = SecureAPIKeyManager(InMemoryKeyStorage())
        manager.saveApiKey(ProviderId.GROQ, "gsk_1234567890abcdefXYZ")
        assertTrue(manager.hasApiKey(ProviderId.GROQ))
        assertEquals("gsk_••••fXYZ", manager.getMaskedApiKey(ProviderId.GROQ))

        // Cloud provider must reject plain HTTP
        assertFalse(SecureAPIKeyManager.isValidEndpointUrl(ProviderId.GROQ, "http://api.groq.com/openai/v1"))
        assertTrue(SecureAPIKeyManager.isValidEndpointUrl(ProviderId.GROQ, "https://api.groq.com/openai/v1"))

        // Ollama allows local HTTP
        assertTrue(SecureAPIKeyManager.isValidEndpointUrl(ProviderId.OLLAMA, "http://10.0.2.2:11434"))
        assertTrue(SecureAPIKeyManager.isValidEndpointUrl(ProviderId.OLLAMA, "http://192.168.1.50:11434"))
        assertFalse(SecureAPIKeyManager.isValidEndpointUrl(ProviderId.OLLAMA, "http://evil-remote.example.com:11434"))

        // Redaction hides API keys in logs
        val leaked = "Error calling API with gsk_1234567890abcdefXYZ and Bearer sk-or-v1-abcdefghij1234567890"
        val clean = SecureAPIKeyManager.redactSecrets(leaked)
        assertFalse(clean.contains("gsk_1234567890"))
        assertFalse(clean.contains("sk-or-v1-abcdefghij"))

        manager.removeApiKey(ProviderId.GROQ)
        assertFalse(manager.hasApiKey(ProviderId.GROQ))
    }

    @Test
    fun `http errors map accurately to auth rate-limit quota 404 and 5xx`() {
        val auth = OpenAiCompatClient.mapHttpError(ProviderId.GROQ, 401, "Unauthorized", null)
        assertTrue(auth is AIProviderException.Unauthorized)
        assertTrue(auth.disablesCredentials)
        assertTrue(auth.shouldSwitchProvider)

        val rl = OpenAiCompatClient.mapHttpError(ProviderId.OPENROUTER, 429, "rate limit exceeded", "30")
        assertTrue(rl is AIProviderException.RateLimited)
        assertEquals(30L, rl.retryAfterSeconds)

        val quota = OpenAiCompatClient.mapHttpError(ProviderId.OPENROUTER, 429, "insufficient_quota", null)
        assertTrue(quota is AIProviderException.QuotaExhausted)

        val notFound = OpenAiCompatClient.mapHttpError(ProviderId.CEREBRAS, 404, "model missing", null)
        assertTrue(notFound is AIProviderException.ModelUnavailable)

        val srv = OpenAiCompatClient.mapHttpError(ProviderId.HUGGINGFACE, 503, "overloaded", null)
        assertTrue(srv is AIProviderException.ServerError)
        assertTrue(srv.isRetryableSameProvider)
    }

    @Test
    fun `endpoint normalization works for all OpenAI compatible providers`() {
        assertEquals("https://api.groq.com/openai/v1/models", OpenAiCompatClient.normalizeModelsEndpoint("https://api.groq.com/openai/v1"))
        assertEquals("https://api.groq.com/openai/v1/chat/completions", OpenAiCompatClient.normalizeChatEndpoint("https://api.groq.com/openai/v1"))
        assertEquals("https://openrouter.ai/api/v1/models", OpenAiCompatClient.normalizeModelsEndpoint("https://openrouter.ai/api/v1"))
        assertEquals("https://router.huggingface.co/v1/chat/completions", OpenAiCompatClient.normalizeChatEndpoint("https://router.huggingface.co/v1"))
        assertEquals("http://10.0.2.2:11434/v1/chat/completions", OpenAiCompatClient.normalizeChatEndpoint("http://10.0.2.2:11434"))
    }

    @Test
    fun `free only mode strictly rejects paid and unverified models`() {
        val selector = SmartModelSelector()
        val provider = AIProvider(id = ProviderId.OPENROUTER, enabled = true, hasApiKey = true)
        val paid = AIModel(ProviderId.OPENROUTER, "openai/gpt-4o", "GPT-4o", pricingTier = PricingTier.PAID, promptCostPerMillionUsd = 2.5, completionCostPerMillionUsd = 10.0)
        val unknown = AIModel(ProviderId.OPENROUTER, "openrouter/auto", "Auto Router", pricingTier = PricingTier.UNKNOWN)
        val free = AIModel(ProviderId.OPENROUTER, "openrouter/free", "Free Router", pricingTier = PricingTier.VERIFIED_FREE, promptCostPerMillionUsd = 0.0, completionCostPerMillionUsd = 0.0)

        val freeOnlyPolicy = RoutingPolicy(freeOnlyMode = true, paidModeEnabled = false)
        assertNull(selector.selectBestModel(provider, listOf(paid, unknown), AIRequest("", "hi"), freeOnlyPolicy))
        assertEquals("openrouter/free", selector.selectBestModel(provider, listOf(paid, unknown, free), AIRequest("", "hi"), freeOnlyPolicy)?.modelId)

        val reason = selector.explainRejection(provider, listOf(paid, unknown), freeOnlyPolicy)
        assertTrue(reason.contains("Free Only Mode"))

        val paidPolicy = RoutingPolicy(freeOnlyMode = false, paidModeEnabled = true)
        assertNotNull(selector.selectBestModel(provider, listOf(paid), AIRequest("", "hi"), paidPolicy))
    }

    @Test
    fun `circuit breaker opens on rate limit and half-opens after cooldown`() {
        var fakeNow = 10_000L
        val monitor = ProviderHealthMonitor(clock = { fakeNow })
        val policy = RoutingPolicy(circuitBreakerCooldownSec = 30, circuitBreakerFailureThreshold = 2)
        val initial = AIProvider(id = ProviderId.GROQ, enabled = true, hasApiKey = true, status = ProviderStatus.CONNECTED)

        val rateLimited = monitor.onFailure(initial, AIProviderException.RateLimited("429", retryAfterSec = 20), policy)
        assertEquals(ProviderStatus.RATE_LIMITED, rateLimited.status)
        assertEquals(CircuitState.OPEN, rateLimited.circuitState)
        assertFalse(monitor.isProviderCallable(rateLimited, policy).first)

        // Advance time past cooldown
        fakeNow += 35_000L
        val halfOpen = monitor.halfOpenIfElapsed(rateLimited, policy)
        assertEquals(CircuitState.HALF_OPEN, halfOpen.circuitState)
        assertTrue(monitor.isProviderCallable(halfOpen, policy).first)

        val recovered = monitor.onSuccess(halfOpen, latencyMs = 240L)
        assertEquals(CircuitState.CLOSED, recovered.circuitState)
        assertEquals(ProviderStatus.CONNECTED, recovered.status)
    }

    @Test
    fun `failover switches on 429 and preserves full conversation history`() = runTest {
        val monitor = ProviderHealthMonitor()
        val p1 = AIProvider(id = ProviderId.GEMINI, enabled = true, usesBuiltInAuth = true, status = ProviderStatus.CONNECTED)
        val p2 = AIProvider(id = ProviderId.GROQ, enabled = true, hasApiKey = true, status = ProviderStatus.CONNECTED)
        val m1 = AIModel(ProviderId.GEMINI, "gemini-4-hydrogen", "Gemini", pricingTier = PricingTier.VERIFIED_FREE)
        val m2 = AIModel(ProviderId.GROQ, "llama-free", "Groq Free", pricingTier = PricingTier.VERIFIED_FREE)

        val a1 = FakeAdapter(ProviderId.GEMINI) { throw AIProviderException.RateLimited("Too many requests", retryAfterSec = 30) }
        val a2 = FakeAdapter(ProviderId.GROQ) { AIResponse("Hello from Groq", ProviderId.GROQ, m2.modelId, 180L, pricingTier = PricingTier.VERIFIED_FREE) }

        val failover = FailoverManager(mapOf(ProviderId.GEMINI to a1, ProviderId.GROQ to a2), monitor)
        val history = listOf(
            ConversationTurn("user", "My name is Kiran"),
            ConversationTurn("assistant", "Nice to meet you, Kiran!"),
        )
        val req = AIRequest(systemPrompt = "Be concise", userPrompt = "What is my name?", conversationHistory = history)
        val policy = RoutingPolicy(autoMode = true, autoSwitchEnabled = true, preserveContextOnSwitch = true, retryAttempts = 1)

        val outcome = failover.executeWithFailover(
            candidates = listOf(p1 to m1, p2 to m2),
            request = req,
            policy = policy,
            apiKeyProvider = { "test" },
            baseUrlProvider = { it.defaultBaseUrl },
        )

        assertNotNull(outcome.response)
        assertEquals(ProviderId.GROQ, outcome.response?.providerId)
        assertEquals(1, outcome.response?.switchCount)
        assertEquals(1, a1.callCount) // 429 is NOT retried blindly on same provider
        assertEquals(1, a2.callCount)
        assertEquals(history, a2.capturedHistories.first())
    }

    @Test
    fun `invalid key 401 disables credentials and triggers failover`() = runTest {
        val monitor = ProviderHealthMonitor()
        val p1 = AIProvider(id = ProviderId.OPENROUTER, enabled = true, hasApiKey = true)
        val p2 = AIProvider(id = ProviderId.OLLAMA, enabled = true)
        val m1 = AIModel(ProviderId.OPENROUTER, "openrouter/free", "OR Free", pricingTier = PricingTier.VERIFIED_FREE)
        val m2 = AIModel(ProviderId.OLLAMA, "llama3", "Local", pricingTier = PricingTier.VERIFIED_FREE)

        val a1 = FakeAdapter(ProviderId.OPENROUTER) { throw AIProviderException.Unauthorized("Bad key", 401) }
        val a2 = FakeAdapter(ProviderId.OLLAMA) { AIResponse("Local reply", ProviderId.OLLAMA, m2.modelId, 90L, pricingTier = PricingTier.VERIFIED_FREE) }

        val failover = FailoverManager(mapOf(ProviderId.OPENROUTER to a1, ProviderId.OLLAMA to a2), monitor)
        val outcome = failover.executeWithFailover(
            candidates = listOf(p1 to m1, p2 to m2),
            request = AIRequest("", "Ping"),
            policy = RoutingPolicy(autoMode = true, autoSwitchEnabled = true),
            apiKeyProvider = { "" },
            baseUrlProvider = { it.defaultBaseUrl },
        )

        assertEquals(ProviderId.OLLAMA, outcome.response?.providerId)
        assertEquals(ProviderStatus.INVALID_KEY, outcome.updatedProviders[ProviderId.OPENROUTER]?.status)
        assertFalse(outcome.updatedProviders[ProviderId.OPENROUTER]?.enabled ?: true)
    }

    @Test
    fun `5xx retries bounded times then switches to backup provider`() = runTest {
        val monitor = ProviderHealthMonitor()
        val p1 = AIProvider(id = ProviderId.GEMINI, enabled = true, usesBuiltInAuth = true)
        val p2 = AIProvider(id = ProviderId.GROQ, enabled = true, hasApiKey = true)
        val m1 = AIModel(ProviderId.GEMINI, "m1", "M1", pricingTier = PricingTier.VERIFIED_FREE)
        val m2 = AIModel(ProviderId.GROQ, "m2", "M2", pricingTier = PricingTier.VERIFIED_FREE)

        val a1 = FakeAdapter(ProviderId.GEMINI) { throw AIProviderException.ServerError("HTTP 503", 503) }
        val a2 = FakeAdapter(ProviderId.GROQ) { AIResponse("Backup OK", ProviderId.GROQ, m2.modelId, 210L, pricingTier = PricingTier.VERIFIED_FREE) }

        val failover = FailoverManager(mapOf(ProviderId.GEMINI to a1, ProviderId.GROQ to a2), monitor)
        val outcome = failover.executeWithFailover(
            candidates = listOf(p1 to m1, p2 to m2),
            request = AIRequest("", "Hello"),
            policy = RoutingPolicy(autoMode = true, autoSwitchEnabled = true, retryAttempts = 1),
            apiKeyProvider = { "" },
            baseUrlProvider = { it.defaultBaseUrl },
        )

        assertEquals(2, a1.callCount) // 1 initial + 1 bounded retry
        assertEquals(1, a2.callCount)
        assertEquals("Backup OK", outcome.response?.text)
    }

    @Test
    fun `network failure does not lose context and stops cleanly when all fail`() = runTest {
        val monitor = ProviderHealthMonitor()
        val p1 = AIProvider(id = ProviderId.GROQ, enabled = true, hasApiKey = true)
        val m1 = AIModel(ProviderId.GROQ, "m1", "M1", pricingTier = PricingTier.VERIFIED_FREE)
        val a1 = FakeAdapter(ProviderId.GROQ) { throw AIProviderException.NetworkFailure("Offline") }
        val failover = FailoverManager(mapOf(ProviderId.GROQ to a1), monitor)
        val outcome = failover.executeWithFailover(
            candidates = listOf(p1 to m1),
            request = AIRequest("", "Ping"),
            policy = RoutingPolicy(autoMode = true, autoSwitchEnabled = true, retryAttempts = 1),
            apiKeyProvider = { "key" },
            baseUrlProvider = { it.defaultBaseUrl },
        )
        assertNull(outcome.response)
        assertTrue(outcome.lastError is AIProviderException.NetworkFailure)
        assertEquals(2, a1.callCount)
    }
}
