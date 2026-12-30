package com.example.ai.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.ModelTraining
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.database.AIUsageEntity
import com.example.ai.models.AIBrainSnapshot
import com.example.ai.models.AIProvider
import com.example.ai.models.CircuitState
import com.example.ai.models.ProviderDiagnostic
import com.example.ai.models.ProviderId
import com.example.ai.models.ProviderStatus
import com.example.ai.models.RoutingPolicy
import com.example.ui.theme.InfoBlue
import com.example.ui.theme.SaarthiTheme
import com.example.ui.theme.SaarthiThemeId
import com.example.ui.theme.SuccessGreenDark
import com.example.ui.theme.WarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class BrainSubScreen {
    DASHBOARD,
    PROVIDER_SETTINGS,
    MODEL_SELECTION,
    USAGE,
    CONFIGURATION,
}

@Composable
fun AIBrainHostScreen(
    snapshot: AIBrainSnapshot,
    usageRecords: List<AIUsageEntity>,
    diagnostics: List<ProviderDiagnostic>,
    onBack: () -> Unit,
    onAutoConfigure: () -> Unit,
    onScanProviders: () -> Unit,
    onDiscoverModelsFor: (ProviderId) -> Unit,
    onTestProvider: (ProviderId) -> Unit,
    onTestAll: () -> Unit,
    onSaveProviderConfig: (ProviderId, String?, String?, String?, Boolean?) -> Unit,
    onRemoveProviderKey: (ProviderId) -> Unit,
    onSetProviderEnabled: (ProviderId, Boolean) -> Unit,
    onSelectModel: (ProviderId, String) -> Unit,
    onUpdatePolicy: ((RoutingPolicy) -> RoutingPolicy) -> Unit,
    onRefreshDiagnostics: () -> Unit,
    onClearUsage: () -> Unit,
    onClearLogs: () -> Unit,
) {
    var subScreen by remember { mutableStateOf(BrainSubScreen.DASHBOARD) }
    var editingProviderId by remember { mutableStateOf(ProviderId.GEMINI) }

    if (subScreen != BrainSubScreen.DASHBOARD) {
        BackHandler { subScreen = BrainSubScreen.DASHBOARD }
    }

    // AI Brain uses the signature premium dark Noir palette
    SaarthiTheme(themeId = SaarthiThemeId.EMBER_DARK) {
        when (subScreen) {
            BrainSubScreen.DASHBOARD -> AIBrainDashboard(
                snapshot = snapshot,
                diagnostics = diagnostics,
                onBack = onBack,
                onAutoConfigure = onAutoConfigure,
                onScanProviders = onScanProviders,
                onTestProvider = onTestProvider,
                onTestAll = onTestAll,
                onRefresh = {
                    onScanProviders()
                    onRefreshDiagnostics()
                },
                onConfigureProvider = { pid ->
                    editingProviderId = pid
                    subScreen = BrainSubScreen.PROVIDER_SETTINGS
                },
                onSetProviderEnabled = onSetProviderEnabled,
                onUpdatePolicy = onUpdatePolicy,
                onOpenModels = { subScreen = BrainSubScreen.MODEL_SELECTION },
                onOpenUsage = { subScreen = BrainSubScreen.USAGE },
                onOpenConfig = {
                    onRefreshDiagnostics()
                    subScreen = BrainSubScreen.CONFIGURATION
                },
            )

            BrainSubScreen.PROVIDER_SETTINGS -> {
                val provider = snapshot.providers.firstOrNull { it.id == editingProviderId }
                    ?: AIProvider(id = editingProviderId)
                val models = snapshot.models.filter { it.providerId == editingProviderId }
                ProviderSettingsScreen(
                    provider = provider,
                    models = models,
                    freeOnlyMode = snapshot.policy.freeOnlyMode,
                    onBack = { subScreen = BrainSubScreen.DASHBOARD },
                    onSave = { key, url, model, enabled ->
                        onSaveProviderConfig(editingProviderId, key, url, model, enabled)
                    },
                    onRemoveKey = { onRemoveProviderKey(editingProviderId) },
                    onTest = { onTestProvider(editingProviderId) },
                    onDiscoverModels = { onDiscoverModelsFor(editingProviderId) },
                    onSelectModel = { modelId -> onSelectModel(editingProviderId, modelId) },
                    onToggleEnabled = { onSetProviderEnabled(editingProviderId, it) },
                )
            }

            BrainSubScreen.MODEL_SELECTION -> ModelSelectionScreen(
                snapshot = snapshot,
                onBack = { subScreen = BrainSubScreen.DASHBOARD },
                onDiscoverAll = onScanProviders,
                onSelectModel = onSelectModel,
                onToggleFreeOnly = { enabled ->
                    onUpdatePolicy { it.copy(freeOnlyMode = enabled, paidModeEnabled = if (enabled) false else it.paidModeEnabled) }
                },
            )

            BrainSubScreen.USAGE -> AIUsageScreen(
                summary = snapshot.usage,
                records = usageRecords,
                onBack = { subScreen = BrainSubScreen.DASHBOARD },
                onClearUsage = onClearUsage,
            )

            BrainSubScreen.CONFIGURATION -> AIConfigurationScreen(
                policy = snapshot.policy,
                providers = snapshot.providers,
                diagnostics = diagnostics,
                logs = snapshot.recentLogs,
                onBack = { subScreen = BrainSubScreen.DASHBOARD },
                onUpdatePolicy = onUpdatePolicy,
                onRefreshDiagnostics = onRefreshDiagnostics,
                onClearLogs = onClearLogs,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AIBrainDashboard(
    snapshot: AIBrainSnapshot,
    diagnostics: List<ProviderDiagnostic>,
    onBack: () -> Unit,
    onAutoConfigure: () -> Unit,
    onScanProviders: () -> Unit,
    onTestProvider: (ProviderId) -> Unit,
    onTestAll: () -> Unit,
    onRefresh: () -> Unit,
    onConfigureProvider: (ProviderId) -> Unit,
    onSetProviderEnabled: (ProviderId, Boolean) -> Unit,
    onUpdatePolicy: ((RoutingPolicy) -> RoutingPolicy) -> Unit,
    onOpenModels: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenConfig: () -> Unit,
) {
    val policy = snapshot.policy
    val activeProvider = snapshot.providers.firstOrNull { it.id == policy.activeProviderId }
    val activeStatus = activeProvider?.status ?: ProviderStatus.UNKNOWN
    val connectedCount = snapshot.providers.count { it.status == ProviderStatus.CONNECTED }
    val totalFreeModels = snapshot.models.count { it.isStrictlyFree }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Psychology,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("AI Brain", style = MaterialTheme.typography.headlineSmall)
                            Text(
                                text = "Multi-provider router & auto-failover",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onOpenConfig, modifier = Modifier.testTag("brain_config_button")) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Routing & Diagnostics")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .testTag("ai_brain_dashboard_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // A. AI Brain Status Hero Card
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                        Color.Transparent,
                                    )
                                )
                            )
                            .padding(18.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    StatusDot(color = if (policy.brainEnabled) statusColor(activeStatus) else MaterialTheme.colorScheme.error)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (!policy.brainEnabled) "Brain OFF" else activeStatus.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (policy.freeOnlyMode) SuccessGreenDark.copy(alpha = 0.18f) else WarningAmber.copy(alpha = 0.2f),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            if (policy.freeOnlyMode) Icons.Rounded.Security else Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = if (policy.freeOnlyMode) SuccessGreenDark else WarningAmber,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (policy.freeOnlyMode) "FREE ONLY" else "PAID ALLOWED",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (policy.freeOnlyMode) SuccessGreenDark else WarningAmber,
                                        )
                                    }
                                }
                            }

                            Column {
                                Text(
                                    text = policy.activeProviderId.displayName,
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = policy.activeModelId.ifBlank { "Model will auto-select on next request" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                MiniStatPill("Connected", "$connectedCount / ${snapshot.providers.size}", Modifier.weight(1f))
                                MiniStatPill("Free Models", "$totalFreeModels", Modifier.weight(1f))
                                MiniStatPill(
                                    "Latency",
                                    if ((activeProvider?.lastLatencyMs ?: -1L) > 0L) "${activeProvider?.lastLatencyMs}ms" else "—",
                                    Modifier.weight(1f),
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Brain ON", style = MaterialTheme.typography.bodyMedium)
                                    Switch(
                                        checked = policy.brainEnabled,
                                        onCheckedChange = { on -> onUpdatePolicy { it.copy(brainEnabled = on) } },
                                        modifier = Modifier.testTag("brain_enabled_switch"),
                                    )
                                }
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Auto Mode", style = MaterialTheme.typography.bodyMedium)
                                    Switch(
                                        checked = policy.autoMode,
                                        onCheckedChange = { on -> onUpdatePolicy { it.copy(autoMode = on) } },
                                        modifier = Modifier.testTag("brain_auto_mode_switch"),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // B. Automatic Configuration
            item {
                BrainSectionCard("Automatic Configuration", Icons.Rounded.AutoFixHigh) {
                    AnimatedVisibility(visible = snapshot.isConfiguring) {
                        Column(modifier = Modifier.padding(bottom = 10.dp)) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = snapshot.lastActionMessage.ifBlank { "Configuring providers…" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    if (!snapshot.isConfiguring && snapshot.lastAutoConfigSummary.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        ) {
                            Text(
                                text = snapshot.lastAutoConfigSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                    Button(
                        onClick = onAutoConfigure,
                        enabled = !snapshot.isConfiguring,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("auto_configure_button"),
                    ) {
                        if (snapshot.isConfiguring) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Configuring…")
                        } else {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Auto Configure", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        ActionChipButton("Scan Providers", Icons.Rounded.Search, !snapshot.isConfiguring, onScanProviders)
                        ActionChipButton("Discover Models", Icons.Rounded.ModelTraining, !snapshot.isConfiguring, onOpenModels)
                        ActionChipButton("Test All", Icons.Rounded.NetworkCheck, !snapshot.isConfiguring, onTestAll)
                        ActionChipButton("Refresh", Icons.Rounded.Refresh, !snapshot.isConfiguring, onRefresh)
                    }
                }
            }

            // C. Provider Management Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "AI Providers",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Dynamic priority order",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            items(snapshot.providers, key = { it.id.id }) { provider ->
                ProviderCard(
                    provider = provider,
                    isActive = provider.id == policy.activeProviderId,
                    onConfigure = { onConfigureProvider(provider.id) },
                    onTest = { onTestProvider(provider.id) },
                    onToggleEnabled = { onSetProviderEnabled(provider.id, it) },
                )
            }

            // D. AI Routing Settings quick summary
            item {
                BrainSectionCard("AI Routing Settings", Icons.Rounded.Hub) {
                    QuickToggle("Automatic Provider Switching", policy.autoSwitchEnabled) { on ->
                        onUpdatePolicy { it.copy(autoSwitchEnabled = on) }
                    }
                    QuickToggle("FREE ONLY MODE (no paid fallbacks)", policy.freeOnlyMode) { on ->
                        onUpdatePolicy { it.copy(freeOnlyMode = on, paidModeEnabled = if (on) false else it.paidModeEnabled) }
                    }
                    QuickToggle("Smart Model Selection", policy.smartModelSelection) { on ->
                        onUpdatePolicy { it.copy(smartModelSelection = on) }
                    }
                    QuickToggle("Automatic Model Discovery", policy.autoModelDiscovery) { on ->
                        onUpdatePolicy { it.copy(autoModelDiscovery = on) }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MiniStatPill("Primary", policy.primaryProviderId.displayName, Modifier.weight(1f))
                        MiniStatPill("Backup", policy.backupProviderId.displayName, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenConfig,
                        modifier = Modifier.fillMaxWidth().testTag("open_routing_config_button"),
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Advanced Routing & Diagnostics")
                    }
                }
            }

            // E. AI Usage Summary Card
            item {
                val u = snapshot.usage
                BrainSectionCard("AI Usage", Icons.Rounded.Analytics) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MiniStatPill("Requests", "${u.totalRequests}", Modifier.weight(1f))
                        MiniStatPill("Success", "${u.successfulRequests}", Modifier.weight(1f))
                        MiniStatPill("Switches", "${u.switchCount}", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MiniStatPill("Avg Latency", if (u.avgLatencyMs > 0) "${u.avgLatencyMs}ms" else "—", Modifier.weight(1f))
                        MiniStatPill("Free / Paid", "${u.freeRequests} / ${u.paidRequests}", Modifier.weight(1f))
                        MiniStatPill("Est. Cost", "$${String.format(Locale.US, "%.4f", u.estimatedCostUsd)}", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenUsage,
                        modifier = Modifier.fillMaxWidth().testTag("open_ai_usage_button"),
                    ) {
                        Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("View Detailed Usage")
                    }
                }
            }

            // F. Advanced Settings & Diagnostics preview
            item {
                val blockedCount = diagnostics.count { !it.eligible }
                BrainSectionCard("Advanced Settings & Diagnostics", Icons.Rounded.BugReport) {
                    Text(
                        text = "Timeout: ${policy.connectionTimeoutSec}s • Retries: ${policy.retryAttempts} • Max fallbacks: ${policy.maxFallbackAttempts} • Circuit breaker: ${policy.circuitBreakerFailureThreshold} fails / ${policy.circuitBreakerCooldownSec}s",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Context preservation: ${if (policy.preserveContextOnSwitch) "ON" else "OFF"} • Streaming: ${if (policy.streamingEnabled) "ON" else "OFF"} • Unavailable providers: $blockedCount",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = onOpenModels, modifier = Modifier.weight(1f)) {
                            Text("Models")
                        }
                        OutlinedButton(onClick = onOpenConfig, modifier = Modifier.weight(1f)) {
                            Text("Diagnostics")
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ProviderCard(
    provider: AIProvider,
    isActive: Boolean,
    onConfigure: () -> Unit,
    onTest: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
) {
    val accentColor = statusColor(provider.status)
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("provider_card_${provider.id.id}"),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accentColor.copy(alpha = 0.16f),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = providerIcon(provider.id),
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = provider.id.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (isActive) {
                            Spacer(Modifier.width(6.dp))
                            Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.primary) {
                                Text(
                                    text = "ACTIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(color = accentColor)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = buildString {
                                append(provider.status.label)
                                if (provider.circuitState == CircuitState.OPEN) append(" • Circuit OPEN")
                                if (provider.lastLatencyMs > 0L) append(" • ${provider.lastLatencyMs}ms")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = provider.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("provider_switch_${provider.id.id}"),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val keyText = when {
                    provider.hasApiKey -> "Key: ${provider.maskedApiKey} (encrypted)"
                    provider.usesBuiltInAuth -> "Auth: Built-in Firebase AI Logic (no key required)"
                    !provider.id.requiresApiKey -> "Auth: Local server (no key required)"
                    else -> "API key: Not configured"
                }
                Text(keyText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = "Model: ${provider.selectedModelId.ifBlank { "Auto-select" }} • ${provider.freeModelCount} free / ${provider.discoveredModelCount} models",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (provider.lastTestedAtMillis > 0L) {
                    Text(
                        text = "Last test: ${formatShortTime(provider.lastTestedAtMillis)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (provider.quotaInfo.isNotBlank()) {
                    Text(
                        text = "Quota: ${provider.quotaInfo}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (provider.lastError.isNotBlank() && provider.status != ProviderStatus.CONNECTED) {
                    Text(
                        text = provider.lastError,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onConfigure,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("provider_configure_${provider.id.id}"),
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Configure")
                }
                Button(
                    onClick = onTest,
                    enabled = provider.isConfigured,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("provider_test_${provider.id.id}"),
                ) {
                    Icon(Icons.Rounded.NetworkCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Test")
                }
            }
        }
    }
}

@Composable
internal fun BrainSectionCard(title: String, icon: ImageVector, content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
internal fun MiniStatPill(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ActionChipButton(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
internal fun QuickToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
internal fun StatusDot(color: Color) {
    Box(
        modifier = Modifier
            .size(9.dp)
            .clip(CircleShape)
            .background(color),
    )
}

internal fun statusColor(status: ProviderStatus): Color = when (status) {
    ProviderStatus.CONNECTED -> SuccessGreenDark
    ProviderStatus.RATE_LIMITED, ProviderStatus.QUOTA_EXHAUSTED -> WarningAmber
    ProviderStatus.INVALID_KEY, ProviderStatus.UNAVAILABLE -> Color(0xFFFF9285)
    ProviderStatus.DISABLED, ProviderStatus.NOT_CONFIGURED -> Color(0xFF95886E)
    ProviderStatus.UNKNOWN -> InfoBlue
}

internal fun providerIcon(id: ProviderId): ImageVector = when (id) {
    ProviderId.GEMINI -> Icons.Rounded.AutoAwesome
    ProviderId.GROQ -> Icons.Rounded.Bolt
    ProviderId.OPENROUTER -> Icons.Rounded.Hub
    ProviderId.HUGGINGFACE -> Icons.Rounded.Cloud
    ProviderId.CEREBRAS -> Icons.Rounded.Memory
    ProviderId.OLLAMA -> Icons.Rounded.Computer
}

internal fun formatShortTime(millis: Long): String {
    if (millis <= 0L) return "Never"
    return SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(millis))
}
