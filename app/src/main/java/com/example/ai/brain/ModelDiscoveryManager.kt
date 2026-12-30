package com.example.ai.brain

import com.example.ai.models.AIModel
import com.example.ai.models.AIProvider
import com.example.ai.models.ProviderId
import com.example.ai.providers.AIProviderAdapter
import com.example.ai.repository.AIRepository
import kotlinx.coroutines.CancellationException

class ModelDiscoveryManager(
    private val repository: AIRepository,
    private val adapters: Map<ProviderId, AIProviderAdapter>,
    private val usageTracker: UsageTracker,
) {
    suspend fun discoverForProvider(
        provider: AIProvider,
        timeoutSec: Int,
    ): Result<List<AIModel>> {
        val adapter = adapters[provider.id]
            ?: return Result.failure(IllegalStateException("Adapter not found for ${provider.id.displayName}"))
        val apiKey = repository.keyManager.getApiKey(provider.id)
        val baseUrl = repository.keyManager.getBaseUrl(provider.id)
        return try {
            val models = adapter.discoverModels(baseUrl, apiKey, timeoutSec)
            repository.replaceModelsForProvider(provider.id, models)
            val freeCount = models.count { it.isStrictlyFree }
            usageTracker.log("INFO", "Discovery", "${provider.id.displayName}: found ${models.size} model(s) ($freeCount verified free)")
            Result.success(models)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            usageTracker.log("WARN", "Discovery", "${provider.id.displayName} discovery failed: ${e.message.orEmpty()}")
            Result.failure(e)
        }
    }

    suspend fun discoverAllConfigured(timeoutSec: Int): Map<ProviderId, Result<List<AIModel>>> {
        val providers = repository.getProvidersSnapshot()
        val results = mutableMapOf<ProviderId, Result<List<AIModel>>>()
        for (p in providers) {
            if (p.isConfigured) {
                results[p.id] = discoverForProvider(p, timeoutSec)
            }
        }
        return results
    }
}
