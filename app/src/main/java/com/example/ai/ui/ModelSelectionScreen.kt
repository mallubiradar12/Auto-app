package com.example.ai.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.models.AIBrainSnapshot
import com.example.ai.models.PricingTier
import com.example.ai.models.ProviderId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelSelectionScreen(
    snapshot: AIBrainSnapshot,
    onBack: () -> Unit,
    onDiscoverAll: () -> Unit,
    onSelectModel: (ProviderId, String) -> Unit,
    onToggleFreeOnly: (Boolean) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var filterProvider by remember { mutableStateOf<ProviderId?>(null) }
    var onlyFree by remember { mutableStateOf(snapshot.policy.freeOnlyMode) }

    val filtered = remember(snapshot.models, search, filterProvider, onlyFree) {
        snapshot.models.filter { m ->
            (filterProvider == null || m.providerId == filterProvider) &&
                (!onlyFree || m.pricingTier == PricingTier.VERIFIED_FREE) &&
                (search.isBlank() || m.displayName.contains(search, true) || m.modelId.contains(search, true))
        }.sortedWith(compareBy({ it.pricingTier.ordinal }, { it.providerId.defaultPriority }, { it.modelId }))
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Model Selection (${filtered.size})") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onDiscoverAll) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Discover models")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search discovered models…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            QuickToggle("FREE ONLY filter (global policy)", snapshot.policy.freeOnlyMode) {
                onlyFree = it
                onToggleFreeOnly(it)
            }
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(selected = filterProvider == null, onClick = { filterProvider = null }, label = { Text("All") })
                }
                items(ProviderId.entries) { pid ->
                    FilterChip(selected = filterProvider == pid, onClick = { filterProvider = pid }, label = { Text(pid.displayName.substringBefore(" ")) })
                }
            }
            Spacer(Modifier.height(10.dp))

            if (filtered.isEmpty()) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No matching models. Tap the refresh icon to discover models from your configured providers.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp),
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(filtered, key = { "${it.providerId.id}_${it.modelId}" }) { model ->
                        val active = model.providerId == snapshot.policy.activeProviderId && model.modelId == snapshot.policy.activeModelId
                        val blocked = snapshot.policy.freeOnlyMode && model.pricingTier != PricingTier.VERIFIED_FREE
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !blocked) { onSelectModel(model.providerId, model.modelId) },
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(model.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${model.providerId.displayName} • ${model.contextWindow / 1024}k ctx" +
                                            (if (model.supportsVision) " • Vision" else "") +
                                            (if (model.supportsJsonMode) " • JSON" else ""),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                PricingBadge(model.pricingTier)
                                if (active) {
                                    Spacer(Modifier.width(6.dp))
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = "Active", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
