package com.example.ai.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ai.database.AIDebugLogEntity
import com.example.ai.database.AIModelEntity
import com.example.ai.database.AIProviderDao
import com.example.ai.database.AIProviderDatabase
import com.example.ai.database.AIProviderEntity
import com.example.ai.database.AIUsageDao
import com.example.ai.database.AIUsageDatabase
import com.example.ai.database.AIUsageEntity
import com.example.ai.models.AIModel
import com.example.ai.models.AIProvider
import com.example.ai.models.CircuitState
import com.example.ai.models.DebugLogItem
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId
import com.example.ai.models.ProviderStatus
import com.example.ai.models.RoutingPolicy
import com.example.ai.models.UsageSummary
import com.example.ai.security.SecureAPIKeyManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.aiBrainDataStore by preferencesDataStore(name = "saarthi_ai_brain_policy")

class AIRepository(
    private val context: Context,
    private val providerDao: AIProviderDao,
    private val usageDao: AIUsageDao,
    val keyManager: SecureAPIKeyManager,
) {
    constructor(context: Context, keyManager: SecureAPIKeyManager) : this(
        context = context.applicationContext,
        providerDao = AIProviderDatabase.getInstance(context).providerDao(),
        usageDao = AIUsageDatabase.getInstance(context).usageDao(),
        keyManager = keyManager,
    )

    val policyFlow: Flow<RoutingPolicy> = context.aiBrainDataStore.data.map { p ->
        RoutingPolicy(
            brainEnabled = p[Keys.BRAIN_ENABLED] ?: true,
            autoMode = p[Keys.AUTO_MODE] ?: true,
            autoSwitchEnabled = p[Keys.AUTO_SWITCH] ?: true,
            autoModelDiscovery = p[Keys.AUTO_DISCOVERY] ?: true,
            smartModelSelection = p[Keys.SMART_SELECTION] ?: true,
            freeOnlyMode = p[Keys.FREE_ONLY] ?: true,
            paidModeEnabled = p[Keys.PAID_MODE] ?: false,
            primaryProviderId = ProviderId.fromId(p[Keys.PRIMARY_PROVIDER]) ?: ProviderId.GEMINI,
            backupProviderId = ProviderId.fromId(p[Keys.BACKUP_PROVIDER]) ?: ProviderId.GROQ,
            connectionTimeoutSec = (p[Keys.TIMEOUT_SEC] ?: 25).coerceIn(5, 90),
            retryAttempts = (p[Keys.RETRY_ATTEMPTS] ?: 1).coerceIn(0, 3),
            maxFallbackAttempts = (p[Keys.MAX_FALLBACKS] ?: 4).coerceIn(1, 6),
            circuitBreakerFailureThreshold = (p[Keys.CB_THRESHOLD] ?: 3).coerceIn(1, 10),
            circuitBreakerCooldownSec = (p[Keys.CB_COOLDOWN_SEC] ?: 60).coerceIn(15, 600),
            preserveContextOnSwitch = p[Keys.PRESERVE_CONTEXT] ?: true,
            streamingEnabled = p[Keys.STREAMING] ?: true,
            debugLogsEnabled = p[Keys.DEBUG_LOGS] ?: true,
            activeProviderId = ProviderId.fromId(p[Keys.ACTIVE_PROVIDER]) ?: ProviderId.GEMINI,
            activeModelId = p[Keys.ACTIVE_MODEL] ?: "",
        )
    }

    suspend fun updatePolicy(transform: (RoutingPolicy) -> RoutingPolicy) {
        context.aiBrainDataStore.edit { p ->
            val current = RoutingPolicy(
                brainEnabled = p[Keys.BRAIN_ENABLED] ?: true,
                autoMode = p[Keys.AUTO_MODE] ?: true,
                autoSwitchEnabled = p[Keys.AUTO_SWITCH] ?: true,
                autoModelDiscovery = p[Keys.AUTO_DISCOVERY] ?: true,
                smartModelSelection = p[Keys.SMART_SELECTION] ?: true,
                freeOnlyMode = p[Keys.FREE_ONLY] ?: true,
                paidModeEnabled = p[Keys.PAID_MODE] ?: false,
                primaryProviderId = ProviderId.fromId(p[Keys.PRIMARY_PROVIDER]) ?: ProviderId.GEMINI,
                backupProviderId = ProviderId.fromId(p[Keys.BACKUP_PROVIDER]) ?: ProviderId.GROQ,
                connectionTimeoutSec = p[Keys.TIMEOUT_SEC] ?: 25,
                retryAttempts = p[Keys.RETRY_ATTEMPTS] ?: 1,
                maxFallbackAttempts = p[Keys.MAX_FALLBACKS] ?: 4,
                circuitBreakerFailureThreshold = p[Keys.CB_THRESHOLD] ?: 3,
                circuitBreakerCooldownSec = p[Keys.CB_COOLDOWN_SEC] ?: 60,
                preserveContextOnSwitch = p[Keys.PRESERVE_CONTEXT] ?: true,
                streamingEnabled = p[Keys.STREAMING] ?: true,
                debugLogsEnabled = p[Keys.DEBUG_LOGS] ?: true,
                activeProviderId = ProviderId.fromId(p[Keys.ACTIVE_PROVIDER]) ?: ProviderId.GEMINI,
                activeModelId = p[Keys.ACTIVE_MODEL] ?: "",
            )
            val next = transform(current)
            p[Keys.BRAIN_ENABLED] = next.brainEnabled
            p[Keys.AUTO_MODE] = next.autoMode
            p[Keys.AUTO_SWITCH] = next.autoSwitchEnabled
            p[Keys.AUTO_DISCOVERY] = next.autoModelDiscovery
            p[Keys.SMART_SELECTION] = next.smartModelSelection
            // Enforce mutual safety: if Free Only is ON, Paid Mode is forcibly OFF
            val effectiveFree = next.freeOnlyMode
            val effectivePaid = if (effectiveFree) false else next.paidModeEnabled
            p[Keys.FREE_ONLY] = effectiveFree
            p[Keys.PAID_MODE] = effectivePaid
            p[Keys.PRIMARY_PROVIDER] = next.primaryProviderId.id
            p[Keys.BACKUP_PROVIDER] = next.backupProviderId.id
            p[Keys.TIMEOUT_SEC] = next.connectionTimeoutSec.coerceIn(5, 90)
            p[Keys.RETRY_ATTEMPTS] = next.retryAttempts.coerceIn(0, 3)
            p[Keys.MAX_FALLBACKS] = next.maxFallbackAttempts.coerceIn(1, 6)
            p[Keys.CB_THRESHOLD] = next.circuitBreakerFailureThreshold.coerceIn(1, 10)
            p[Keys.CB_COOLDOWN_SEC] = next.circuitBreakerCooldownSec.coerceIn(15, 600)
            p[Keys.PRESERVE_CONTEXT] = next.preserveContextOnSwitch
            p[Keys.STREAMING] = next.streamingEnabled
            p[Keys.DEBUG_LOGS] = next.debugLogsEnabled
            p[Keys.ACTIVE_PROVIDER] = next.activeProviderId.id
            p[Keys.ACTIVE_MODEL] = next.activeModelId
        }
    }

    suspend fun ensureDefaultProviders() {
        val existing = providerDao.getAllProviders().associateBy { it.providerId }
        val missing = ProviderId.entries.filter { it.id !in existing }.map { id ->
            val hasKey = keyManager.hasApiKey(id)
            AIProviderEntity(
                providerId = id.id,
                enabled = id == ProviderId.GEMINI,
                baseUrl = keyManager.getBaseUrl(id),
                usesBuiltInAuth = id == ProviderId.GEMINI && !hasKey,
                selectedModelId = keyManager.getPreferredModel(id),
                status = if (id == ProviderId.GEMINI) ProviderStatus.UNKNOWN.name else if (hasKey) ProviderStatus.UNKNOWN.name else ProviderStatus.NOT_CONFIGURED.name,
                circuitState = CircuitState.CLOSED.name,
                priority = id.defaultPriority,
                lastTestedAtMillis = 0L,
                lastLatencyMs = -1L,
                lastError = "",
                quotaInfo = if (id == ProviderId.GEMINI && !hasKey) "Built-in Firebase AI Logic" else "",
                rateLimitResetAtMillis = 0L,
                consecutiveFailures = 0,
            )
        }
        if (missing.isNotEmpty()) {
            providerDao.upsertProviders(missing)
        }
    }

    fun observeProviders(): Flow<List<AIProvider>> =
        providerDao.observeAllProviders().map { entities ->
            val byId = entities.associateBy { it.providerId }
            ProviderId.entries.map { pid ->
                val e = byId[pid.id]
                val hasKey = keyManager.hasApiKey(pid)
                val masked = keyManager.getMaskedApiKey(pid)
                val baseUrl = keyManager.getBaseUrl(pid)
                if (e != null) {
                    AIProvider(
                        id = pid,
                        enabled = e.enabled,
                        baseUrl = baseUrl,
                        hasApiKey = hasKey,
                        maskedApiKey = masked,
                        usesBuiltInAuth = pid == ProviderId.GEMINI && !hasKey,
                        selectedModelId = e.selectedModelId,
                        status = enumValues<ProviderStatus>().firstOrNull { it.name == e.status } ?: ProviderStatus.UNKNOWN,
                        circuitState = enumValues<CircuitState>().firstOrNull { it.name == e.circuitState } ?: CircuitState.CLOSED,
                        priority = e.priority,
                        lastTestedAtMillis = e.lastTestedAtMillis,
                        lastLatencyMs = e.lastLatencyMs,
                        lastError = e.lastError,
                        quotaInfo = e.quotaInfo,
                        rateLimitResetAtMillis = e.rateLimitResetAtMillis,
                        consecutiveFailures = e.consecutiveFailures,
                    )
                } else {
                    AIProvider(
                        id = pid,
                        enabled = pid == ProviderId.GEMINI,
                        baseUrl = baseUrl,
                        hasApiKey = hasKey,
                        maskedApiKey = masked,
                        usesBuiltInAuth = pid == ProviderId.GEMINI && !hasKey,
                    )
                }
            }.sortedBy { it.priority }
        }

    suspend fun getProvidersSnapshot(): List<AIProvider> {
        ensureDefaultProviders()
        val byId = providerDao.getAllProviders().associateBy { it.providerId }
        return ProviderId.entries.map { pid ->
            val e = byId[pid.id]
            val hasKey = keyManager.hasApiKey(pid)
            AIProvider(
                id = pid,
                enabled = e?.enabled ?: (pid == ProviderId.GEMINI),
                baseUrl = keyManager.getBaseUrl(pid),
                hasApiKey = hasKey,
                maskedApiKey = keyManager.getMaskedApiKey(pid),
                usesBuiltInAuth = pid == ProviderId.GEMINI && !hasKey,
                selectedModelId = e?.selectedModelId.orEmpty(),
                status = enumValues<ProviderStatus>().firstOrNull { it.name == e?.status } ?: ProviderStatus.UNKNOWN,
                circuitState = enumValues<CircuitState>().firstOrNull { it.name == e?.circuitState } ?: CircuitState.CLOSED,
                priority = e?.priority ?: pid.defaultPriority,
                lastTestedAtMillis = e?.lastTestedAtMillis ?: 0L,
                lastLatencyMs = e?.lastLatencyMs ?: -1L,
                lastError = e?.lastError.orEmpty(),
                quotaInfo = e?.quotaInfo.orEmpty(),
                rateLimitResetAtMillis = e?.rateLimitResetAtMillis ?: 0L,
                consecutiveFailures = e?.consecutiveFailures ?: 0,
            )
        }.sortedBy { it.priority }
    }

    suspend fun saveProvider(provider: AIProvider) {
        providerDao.upsertProvider(
            AIProviderEntity(
                providerId = provider.id.id,
                enabled = provider.enabled,
                baseUrl = provider.baseUrl,
                usesBuiltInAuth = provider.usesBuiltInAuth,
                selectedModelId = provider.selectedModelId,
                status = provider.status.name,
                circuitState = provider.circuitState.name,
                priority = provider.priority,
                lastTestedAtMillis = provider.lastTestedAtMillis,
                lastLatencyMs = provider.lastLatencyMs,
                lastError = SecureAPIKeyManager.redactSecrets(provider.lastError).take(300),
                quotaInfo = provider.quotaInfo.take(160),
                rateLimitResetAtMillis = provider.rateLimitResetAtMillis,
                consecutiveFailures = provider.consecutiveFailures,
            )
        )
    }

    fun observeModels(): Flow<List<AIModel>> =
        providerDao.observeAllModels().map { list -> list.map { it.toDomain() } }

    suspend fun getAllModels(): List<AIModel> = providerDao.getAllModels().map { it.toDomain() }

    suspend fun replaceModelsForProvider(providerId: ProviderId, models: List<AIModel>) {
        providerDao.deleteModelsForProvider(providerId.id)
        if (models.isNotEmpty()) {
            providerDao.upsertModels(models.map { it.toEntity() })
        }
    }

    fun observeUsageRecords(): Flow<List<AIUsageEntity>> = usageDao.observeRecentUsage()

    fun observeUsageSummary(): Flow<UsageSummary> = usageDao.observeRecentUsage().map { rows ->
        if (rows.isEmpty()) return@map UsageSummary()
        val okRows = rows.filter { it.success }
        val freeRows = rows.filter { it.pricingTier == PricingTier.VERIFIED_FREE.name }
        val paidRows = rows.filter { it.pricingTier == PricingTier.PAID.name }
        val unkRows = rows.filter { it.pricingTier == PricingTier.UNKNOWN.name }
        UsageSummary(
            totalRequests = rows.size,
            successfulRequests = okRows.size,
            failedRequests = rows.size - okRows.size,
            switchCount = rows.count { it.switched },
            avgLatencyMs = if (okRows.isNotEmpty()) okRows.map { it.latencyMs }.average().toLong() else 0L,
            freeRequests = freeRows.size,
            paidRequests = paidRows.size,
            unverifiedRequests = unkRows.size,
            totalTokens = rows.sumOf { it.totalTokens.toLong() },
            estimatedCostUsd = rows.sumOf { it.estimatedCostUsd },
            freeCostUsd = 0.0,
            paidCostUsd = paidRows.sumOf { it.estimatedCostUsd },
        )
    }

    suspend fun insertUsage(entity: AIUsageEntity) = usageDao.insertUsage(entity)
    suspend fun clearUsage() = usageDao.clearUsage()

    fun observeDebugLogs(): Flow<List<DebugLogItem>> = usageDao.observeRecentLogs().map { rows ->
        rows.map { DebugLogItem(it.id, it.timestampMillis, it.level, it.tag, it.message) }
    }

    suspend fun appendLog(level: String, tag: String, message: String) {
        val redacted = SecureAPIKeyManager.redactSecrets(message).take(400)
        usageDao.insertLog(
            AIDebugLogEntity(
                timestampMillis = System.currentTimeMillis(),
                level = level,
                tag = tag,
                message = redacted,
            )
        )
        usageDao.trimLogs()
    }

    suspend fun clearLogs() = usageDao.clearLogs()

    private fun AIModelEntity.toDomain(): AIModel = AIModel(
        providerId = ProviderId.fromId(providerId) ?: ProviderId.GEMINI,
        modelId = modelId,
        displayName = displayName,
        contextWindow = contextWindow,
        maxOutputTokens = maxOutputTokens,
        pricingTier = enumValues<PricingTier>().firstOrNull { it.name == pricingTier } ?: PricingTier.UNKNOWN,
        promptCostPerMillionUsd = promptCostPerMillionUsd,
        completionCostPerMillionUsd = completionCostPerMillionUsd,
        supportsStreaming = supportsStreaming,
        supportsVision = supportsVision,
        supportsJsonMode = supportsJsonMode,
        supportsTools = supportsTools,
        isAvailable = isAvailable,
        lastLatencyMs = lastLatencyMs,
        discoveredAtMillis = discoveredAtMillis,
        note = note,
    )

    private fun AIModel.toEntity(): AIModelEntity = AIModelEntity(
        providerId = providerId.id,
        modelId = modelId,
        displayName = displayName,
        contextWindow = contextWindow,
        maxOutputTokens = maxOutputTokens,
        pricingTier = pricingTier.name,
        promptCostPerMillionUsd = promptCostPerMillionUsd,
        completionCostPerMillionUsd = completionCostPerMillionUsd,
        supportsStreaming = supportsStreaming,
        supportsVision = supportsVision,
        supportsJsonMode = supportsJsonMode,
        supportsTools = supportsTools,
        isAvailable = isAvailable,
        lastLatencyMs = lastLatencyMs,
        discoveredAtMillis = discoveredAtMillis,
        note = note,
    )

    private object Keys {
        val BRAIN_ENABLED = booleanPreferencesKey("brain_enabled")
        val AUTO_MODE = booleanPreferencesKey("auto_mode")
        val AUTO_SWITCH = booleanPreferencesKey("auto_switch")
        val AUTO_DISCOVERY = booleanPreferencesKey("auto_discovery")
        val SMART_SELECTION = booleanPreferencesKey("smart_selection")
        val FREE_ONLY = booleanPreferencesKey("free_only_mode")
        val PAID_MODE = booleanPreferencesKey("paid_mode_enabled")
        val PRIMARY_PROVIDER = stringPreferencesKey("primary_provider")
        val BACKUP_PROVIDER = stringPreferencesKey("backup_provider")
        val TIMEOUT_SEC = intPreferencesKey("timeout_sec")
        val RETRY_ATTEMPTS = intPreferencesKey("retry_attempts")
        val MAX_FALLBACKS = intPreferencesKey("max_fallbacks")
        val CB_THRESHOLD = intPreferencesKey("cb_threshold")
        val CB_COOLDOWN_SEC = intPreferencesKey("cb_cooldown_sec")
        val PRESERVE_CONTEXT = booleanPreferencesKey("preserve_context")
        val STREAMING = booleanPreferencesKey("streaming_enabled")
        val DEBUG_LOGS = booleanPreferencesKey("debug_logs_enabled")
        val ACTIVE_PROVIDER = stringPreferencesKey("active_provider")
        val ACTIVE_MODEL = stringPreferencesKey("active_model")
    }
}
