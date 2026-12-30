package com.example.ai.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.ai.models.AIProvider
import com.example.ai.models.DebugLogItem
import com.example.ai.models.ProviderDiagnostic
import com.example.ai.models.ProviderId
import com.example.ai.models.RoutingPolicy
import com.example.ui.theme.SuccessGreenDark
import com.example.ui.theme.WarningAmber

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AIConfigurationScreen(
    policy: RoutingPolicy,
    providers: List<AIProvider>,
    diagnostics: List<ProviderDiagnostic>,
    logs: List<DebugLogItem>,
    onBack: () -> Unit,
    onUpdatePolicy: ((RoutingPolicy) -> RoutingPolicy) -> Unit,
    onRefreshDiagnostics: () -> Unit,
    onClearLogs: () -> Unit,
) {
    var confirmPaidMode by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Routing & Diagnostics") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onRefreshDiagnostics) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh diagnostics")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                BrainSectionCard("Routing Policy & Cost Guard", Icons.Rounded.Hub) {
                    QuickToggle("FREE ONLY MODE (reject all paid models)", policy.freeOnlyMode) { on ->
                        onUpdatePolicy { it.copy(freeOnlyMode = on, paidModeEnabled = if (on) false else it.paidModeEnabled) }
                    }
                    QuickToggle("Paid Mode (allow paid API credits)", policy.paidModeEnabled) { on ->
                        if (on) {
                            confirmPaidMode = true
                        } else {
                            onUpdatePolicy { it.copy(paidModeEnabled = false, freeOnlyMode = true) }
                        }
                    }
                    QuickToggle("Automatic Mode (off = Manual Mode)", policy.autoMode) { on ->
                        onUpdatePolicy { it.copy(autoMode = on) }
                    }
                    QuickToggle("Automatic Provider Switching", policy.autoSwitchEnabled) { on ->
                        onUpdatePolicy { it.copy(autoSwitchEnabled = on) }
                    }
                    QuickToggle("Smart Model Selection", policy.smartModelSelection) { on ->
                        onUpdatePolicy { it.copy(smartModelSelection = on) }
                    }
                    QuickToggle("Automatic Model Discovery", policy.autoModelDiscovery) { on ->
                        onUpdatePolicy { it.copy(autoModelDiscovery = on) }
                    }

                    Spacer(Modifier.height(10.dp))
                    Text("Primary provider", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ProviderId.entries.forEach { pid ->
                            FilterChip(
                                selected = policy.primaryProviderId == pid,
                                onClick = { onUpdatePolicy { it.copy(primaryProviderId = pid) } },
                                label = { Text(pid.displayName.substringBefore(" ")) },
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text("Backup provider", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ProviderId.entries.forEach { pid ->
                            FilterChip(
                                selected = policy.backupProviderId == pid,
                                onClick = { onUpdatePolicy { it.copy(backupProviderId = pid) } },
                                label = { Text(pid.displayName.substringBefore(" ")) },
                            )
                        }
                    }
                }
            }

            item {
                BrainSectionCard("Resilience & Advanced Settings", Icons.Rounded.Tune) {
                    Text("Connection timeout: ${policy.connectionTimeoutSec}s", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = policy.connectionTimeoutSec.toFloat(),
                        onValueChange = { v -> onUpdatePolicy { it.copy(connectionTimeoutSec = v.toInt()) } },
                        valueRange = 5f..60f,
                    )
                    Text("Same-provider retries (5xx/network): ${policy.retryAttempts}", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = policy.retryAttempts.toFloat(),
                        onValueChange = { v -> onUpdatePolicy { it.copy(retryAttempts = v.toInt()) } },
                        valueRange = 0f..3f,
                        steps = 2,
                    )
                    Text("Max fallback providers: ${policy.maxFallbackAttempts}", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = policy.maxFallbackAttempts.toFloat(),
                        onValueChange = { v -> onUpdatePolicy { it.copy(maxFallbackAttempts = v.toInt()) } },
                        valueRange = 1f..6f,
                        steps = 4,
                    )
                    Text("Circuit breaker threshold: ${policy.circuitBreakerFailureThreshold} failure(s)", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = policy.circuitBreakerFailureThreshold.toFloat(),
                        onValueChange = { v -> onUpdatePolicy { it.copy(circuitBreakerFailureThreshold = v.toInt()) } },
                        valueRange = 1f..8f,
                        steps = 6,
                    )
                    Text("Circuit breaker cooldown: ${policy.circuitBreakerCooldownSec}s", style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = policy.circuitBreakerCooldownSec.toFloat(),
                        onValueChange = { v -> onUpdatePolicy { it.copy(circuitBreakerCooldownSec = v.toInt()) } },
                        valueRange = 15f..300f,
                    )
                    QuickToggle("Preserve conversation context on switch", policy.preserveContextOnSwitch) { on ->
                        onUpdatePolicy { it.copy(preserveContextOnSwitch = on) }
                    }
                    QuickToggle("Streaming responses", policy.streamingEnabled) { on ->
                        onUpdatePolicy { it.copy(streamingEnabled = on) }
                    }
                    QuickToggle("Debug logs (secrets redacted)", policy.debugLogsEnabled) { on ->
                        onUpdatePolicy { it.copy(debugLogsEnabled = on) }
                    }
                }
            }

            item {
                BrainSectionCard("Provider Diagnostics", Icons.Rounded.HealthAndSafety) {
                    if (diagnostics.isEmpty()) {
                        Text("Tap refresh to evaluate provider eligibility.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            diagnostics.forEach { d ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(d.providerId.displayName, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                text = if (d.eligible) "ELIGIBLE" else "UNAVAILABLE",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (d.eligible) SuccessGreenDark else WarningAmber,
                                            )
                                        }
                                        Text(
                                            text = "Reason: ${d.reason}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = "Status: ${d.status.label} • Circuit: ${d.circuitState.name} • ${d.freeModelsCount}/${d.totalModelsCount} free models",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.BugReport, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Debug Logs (${logs.size})", style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(onClick = onClearLogs) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Clear")
                    }
                }
            }

            items(logs.take(40), key = { it.id }) { log ->
                Card(
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "[${log.level}] ${log.tag} • ${formatShortTime(log.timestampMillis)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = when (log.level) {
                                "ERROR" -> MaterialTheme.colorScheme.error
                                "WARN" -> WarningAmber
                                else -> MaterialTheme.colorScheme.primary
                            },
                        )
                        Text(log.message, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    if (confirmPaidMode) {
        AlertDialog(
            onDismissRequest = { confirmPaidMode = false },
            title = { Text("Enable Paid Mode?") },
            text = {
                Text("Turning off Free Only Mode allows the AI Brain to select paid models on API keys that have billing enabled. You remain responsible for provider charges.")
            },
            confirmButton = {
                Button(onClick = {
                    onUpdatePolicy { it.copy(freeOnlyMode = false, paidModeEnabled = true) }
                    confirmPaidMode = false
                }) { Text("Allow Paid") }
            },
            dismissButton = {
                TextButton(onClick = { confirmPaidMode = false }) { Text("Keep Free Only") }
            },
        )
    }
}
