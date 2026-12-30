package com.example.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.database.AIUsageEntity
import com.example.ai.models.PricingTier
import com.example.ai.models.UsageSummary
import com.example.ui.theme.SuccessGreenDark
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AIUsageScreen(
    summary: UsageSummary,
    records: List<AIUsageEntity>,
    onBack: () -> Unit,
    onClearUsage: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("AI Usage & Cost") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onClearUsage) {
                        Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear usage")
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                BrainSectionCard("Summary Metrics", Icons.Rounded.Analytics) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MiniStatPill("Total", "${summary.totalRequests}", Modifier.weight(1f))
                        MiniStatPill("Succeeded", "${summary.successfulRequests}", Modifier.weight(1f))
                        MiniStatPill("Failed", "${summary.failedRequests}", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MiniStatPill("Switches", "${summary.switchCount}", Modifier.weight(1f))
                        MiniStatPill("Avg Latency", if (summary.avgLatencyMs > 0) "${summary.avgLatencyMs}ms" else "—", Modifier.weight(1f))
                        MiniStatPill("Total Tokens", "${summary.totalTokens}", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        MiniStatPill("Free Req", "${summary.freeRequests} ($0.00)", Modifier.weight(1f))
                        MiniStatPill("Paid Req", "${summary.paidRequests} ($${String.format(Locale.US, "%.4f", summary.paidCostUsd)})", Modifier.weight(1f))
                    }
                }
            }

            item {
                Text("Recent Requests (${records.size})", style = MaterialTheme.typography.titleMedium)
            }

            if (records.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "No AI requests recorded yet. Chat with Saarthi or run a connection test to populate live telemetry.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            } else {
                items(records, key = { it.id }) { row ->
                    val tier = enumValues<PricingTier>().firstOrNull { it.name == row.pricingTier } ?: PricingTier.UNKNOWN
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${row.providerId.uppercase()} • ${row.featureTag}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (row.success) SuccessGreenDark else MaterialTheme.colorScheme.error,
                                )
                                Text(
                                    text = "${row.latencyMs}ms • ${formatShortTime(row.timestampMillis)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = row.modelId + (if (row.switched) " (auto-switched)" else ""),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${tier.label} • ${row.totalTokens} tok • $${String.format(Locale.US, "%.5f", row.estimatedCostUsd)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (!row.success && row.errorSummary.isNotBlank()) {
                                Text(row.errorSummary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, maxLines = 2)
                            }
                        }
                    }
                }
            }
        }
    }
}
