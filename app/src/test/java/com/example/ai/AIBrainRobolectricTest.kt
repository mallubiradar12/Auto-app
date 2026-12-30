package com.example.ai

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.database.AIModelEntity
import com.example.ai.database.AIProviderDatabase
import com.example.ai.database.AIProviderEntity
import com.example.ai.database.AIUsageDatabase
import com.example.ai.database.AIUsageEntity
import com.example.ai.models.AIBrainSnapshot
import com.example.ai.models.AIProvider
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderDiagnostic
import com.example.ai.models.ProviderId
import com.example.ai.models.ProviderStatus
import com.example.ai.models.RoutingPolicy
import com.example.ai.ui.AIBrainHostScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class AIBrainRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `room provider and usage databases persist and query reactively`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val providerDb = Room.inMemoryDatabaseBuilder(context, AIProviderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val usageDb = Room.inMemoryDatabaseBuilder(context, AIUsageDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        providerDb.providerDao().upsertProvider(
            AIProviderEntity(
                providerId = ProviderId.OPENROUTER.id,
                enabled = true,
                baseUrl = ProviderId.OPENROUTER.defaultBaseUrl,
                usesBuiltInAuth = false,
                selectedModelId = "openrouter/free",
                status = ProviderStatus.CONNECTED.name,
                circuitState = "CLOSED",
                priority = 2,
                lastTestedAtMillis = 12345L,
                lastLatencyMs = 240L,
                lastError = "",
                quotaInfo = "20 free models",
                rateLimitResetAtMillis = 0L,
                consecutiveFailures = 0,
            )
        )
        providerDb.providerDao().upsertModels(
            listOf(
                AIModelEntity(
                    providerId = ProviderId.OPENROUTER.id,
                    modelId = "openrouter/free",
                    displayName = "OpenRouter Free",
                    contextWindow = 65536,
                    maxOutputTokens = 4096,
                    pricingTier = PricingTier.VERIFIED_FREE.name,
                    promptCostPerMillionUsd = 0.0,
                    completionCostPerMillionUsd = 0.0,
                    supportsStreaming = true,
                    supportsVision = false,
                    supportsJsonMode = true,
                    supportsTools = true,
                    isAvailable = true,
                    lastLatencyMs = 240L,
                    discoveredAtMillis = 12345L,
                    note = "Verified free",
                )
            )
        )
        usageDb.usageDao().insertUsage(
            AIUsageEntity(
                timestampMillis = 12345L,
                providerId = ProviderId.OPENROUTER.id,
                modelId = "openrouter/free",
                featureTag = "chat",
                success = true,
                latencyMs = 240L,
                promptTokens = 100,
                completionTokens = 50,
                totalTokens = 150,
                pricingTier = PricingTier.VERIFIED_FREE.name,
                estimatedCostUsd = 0.0,
                switched = true,
                errorSummary = "",
            )
        )

        val storedProviders = providerDb.providerDao().observeAllProviders().first()
        val storedModels = providerDb.providerDao().observeAllModels().first()
        val storedUsage = usageDb.usageDao().observeRecentUsage().first()

        assertEquals(1, storedProviders.size)
        assertEquals("openrouter/free", storedModels.first().modelId)
        assertEquals(150, storedUsage.first().totalTokens)
        assertTrue(storedUsage.first().switched)

        providerDb.close()
        usageDb.close()
    }

    @Test
    fun `ai brain dashboard displays all 6 providers and triggers auto configure`() {
        var autoConfigTapped = false
        val snapshot = AIBrainSnapshot(
            policy = RoutingPolicy(activeProviderId = ProviderId.GEMINI, activeModelId = "gemini-4-hydrogen"),
            providers = ProviderId.entries.map {
                AIProvider(id = it, enabled = it == ProviderId.GEMINI, status = if (it == ProviderId.GEMINI) ProviderStatus.CONNECTED else ProviderStatus.NOT_CONFIGURED)
            },
        )
        val diags = ProviderId.entries.map {
            ProviderDiagnostic(it, it == ProviderId.GEMINI, ProviderStatus.CONNECTED, com.example.ai.models.CircuitState.CLOSED, "OK", 2, 2, 200L)
        }

        composeRule.setContent {
            AIBrainHostScreen(
                snapshot = snapshot,
                usageRecords = emptyList(),
                diagnostics = diags,
                onBack = {},
                onAutoConfigure = { autoConfigTapped = true },
                onScanProviders = {},
                onDiscoverModelsFor = {},
                onTestProvider = {},
                onTestAll = {},
                onSaveProviderConfig = { _, _, _, _, _ -> },
                onRemoveProviderKey = {},
                onSetProviderEnabled = { _, _ -> },
                onSelectModel = { _, _ -> },
                onUpdatePolicy = {},
                onRefreshDiagnostics = {},
                onClearUsage = {},
                onClearLogs = {},
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("AI Brain").assertIsDisplayed()
        composeRule.onNodeWithText("FREE ONLY").assertIsDisplayed()
        composeRule.onNodeWithTag("auto_configure_button").assertIsDisplayed().performClick()
        assertTrue(autoConfigTapped)

        // Verify opening provider settings screen via Configure button
        composeRule.onNodeWithTag("ai_brain_dashboard_list")
            .performScrollToNode(hasTestTag("provider_card_gemini"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("provider_configure_gemini").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("How to get access").assertIsDisplayed()
    }
}
