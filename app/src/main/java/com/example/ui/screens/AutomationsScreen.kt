package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.firebase.AutomationRuleDoc
import com.example.data.local.RoutineRecord
import com.example.data.local.SmartTriggerRecord
import com.example.data.local.SmartTriggerType

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AutomationsScreen(
    rules: List<AutomationRuleDoc>,
    smartTriggers: List<SmartTriggerRecord> = emptyList(),
    routines: List<RoutineRecord> = emptyList(),
    taskerBridgeEnabled: Boolean,
    onBack: () -> Unit,
    onToggleRule: (String, Boolean) -> Unit,
    onDeleteRule: (String) -> Unit,
    onCreateFromSentence: (String, () -> Unit) -> Unit,
    onAddManualRule: (name: String, appFilter: String, keywords: String?, action: String) -> Unit,
    onAddSmartTrigger: (SmartTriggerRecord) -> Unit = {},
    onToggleSmartTrigger: (String, Boolean) -> Unit = { _, _ -> },
    onDeleteSmartTrigger: (String) -> Unit = {},
    onSetTaskerBridge: (Boolean) -> Unit,
) {
    var showCreate by remember { mutableStateOf(false) }
    var showCreateTrigger by remember { mutableStateOf(false) }
    var naturalSentence by remember { mutableStateOf("") }
    var parsing by remember { mutableStateOf(false) }
    var showTaskerConfirm by remember { mutableStateOf(false) }

    val btPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Triggers & Rules", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "New rule")
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Smart Charging / Wi-Fi / Bluetooth Triggers
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Charging, Wi-Fi & Bluetooth", style = MaterialTheme.typography.titleMedium)
                    TextButton(
                        onClick = { showCreateTrigger = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("add_smart_trigger_button"),
                    ) {
                        Text("+ Trigger")
                    }
                }
            }

            if (smartTriggers.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "Automatically run routines when you plug in your charger, connect Wi-Fi, or pair Bluetooth headphones.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            } else {
                items(smartTriggers, key = { "tr_${it.id}" }) { trigger ->
                    val icon = when (trigger.type) {
                        SmartTriggerType.CHARGING_CONNECTED, SmartTriggerType.CHARGING_DISCONNECTED -> Icons.Rounded.BatteryChargingFull
                        SmartTriggerType.WIFI_CONNECTED, SmartTriggerType.WIFI_DISCONNECTED -> Icons.Rounded.Wifi
                        SmartTriggerType.BLUETOOTH_CONNECTED -> Icons.Rounded.Bluetooth
                    }
                    val targetName = routines.firstOrNull { it.id == trigger.targetRoutineId }?.name
                        ?: trigger.targetInstruction.ifBlank { "Notify me" }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(trigger.name, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${trigger.type.label} → $targetName",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = trigger.enabled,
                                onCheckedChange = { onToggleSmartTrigger(trigger.id, it) },
                            )
                            IconButton(onClick = { onDeleteSmartTrigger(trigger.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete trigger", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(4.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("  Say the rule", style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = naturalSentence,
                            onValueChange = { naturalSentence = it },
                            placeholder = { Text("e.g. When Mom messages 'dinner' on WhatsApp, remind me at once") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            enabled = naturalSentence.isNotBlank() && !parsing,
                            onClick = {
                                parsing = true
                                onCreateFromSentence(naturalSentence.trim()) {
                                    parsing = false
                                    naturalSentence = ""
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(if (parsing) "Creating…" else "Build rule with AI")
                        }
                    }
                }
            }

            items(rules, key = { it.id }) { rule ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rule.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${rule.appFilter} • ${rule.frequency.replace('_', ' ')} • ${rule.runCount} runs",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = rule.active,
                                onCheckedChange = { onToggleRule(rule.id, it) },
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(rule.actionInstruction, style = MaterialTheme.typography.bodyMedium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            IconButton(onClick = { onDeleteRule(rule.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete rule", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Tasker & MacroDroid bridge", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Only enable for apps you trust.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = taskerBridgeEnabled,
                            onCheckedChange = { next ->
                                if (next) showTaskerConfirm = true else onSetTaskerBridge(false)
                            },
                        )
                    }
                }
            }
        }
    }

    if (showCreateTrigger) {
        var name by remember { mutableStateOf("") }
        var selectedType by remember { mutableStateOf(SmartTriggerType.CHARGING_CONNECTED) }
        var filterLabel by remember { mutableStateOf("") }
        var selectedRoutineId by remember { mutableStateOf(routines.firstOrNull()?.id.orEmpty()) }
        var customInstr by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreateTrigger = false },
            title = { Text("New smart trigger") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Trigger name") }, singleLine = true)
                    Text("When this happens:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SmartTriggerType.entries.forEach { t ->
                            FilterChip(
                                selected = selectedType == t,
                                onClick = {
                                    selectedType = t
                                    if (t == SmartTriggerType.BLUETOOTH_CONNECTED && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        btPermLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                    }
                                },
                                label = { Text(t.label, maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                    if (selectedType == SmartTriggerType.BLUETOOTH_CONNECTED || selectedType == SmartTriggerType.WIFI_CONNECTED) {
                        OutlinedTextField(
                            value = filterLabel,
                            onValueChange = { filterLabel = it },
                            label = { Text("Device/network filter (optional)") },
                            singleLine = true,
                        )
                    }
                    if (routines.isNotEmpty()) {
                        Text("Run routine:", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            routines.forEach { r ->
                                FilterChip(
                                    selected = selectedRoutineId == r.id,
                                    onClick = { selectedRoutineId = r.id },
                                    label = { Text(r.name) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = customInstr,
                        onValueChange = { customInstr = it },
                        label = { Text("Or custom instruction") },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onAddSmartTrigger(
                            SmartTriggerRecord(
                                name = name.trim(),
                                type = selectedType,
                                filterLabel = filterLabel.trim(),
                                targetRoutineId = if (customInstr.isBlank()) selectedRoutineId else "",
                                targetInstruction = customInstr.trim(),
                            )
                        )
                        showCreateTrigger = false
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCreateTrigger = false }) { Text("Cancel") } },
        )
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        var app by remember { mutableStateOf("WhatsApp") }
        var keywords by remember { mutableStateOf("") }
        var action by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("New notification rule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Rule name") }, singleLine = true)
                    OutlinedTextField(value = app, onValueChange = { app = it }, label = { Text("App (or Any app)") }, singleLine = true)
                    OutlinedTextField(value = keywords, onValueChange = { keywords = it }, label = { Text("Keywords (optional)") }, singleLine = true)
                    OutlinedTextField(value = action, onValueChange = { action = it }, label = { Text("Do this") })
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank() && action.isNotBlank(), onClick = {
                    onAddManualRule(name, app.ifBlank { "Any app" }, keywords.ifBlank { null }, action)
                    showCreate = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } },
        )
    }

    if (showTaskerConfirm) {
        AlertDialog(
            onDismissRequest = { showTaskerConfirm = false },
            title = { Text("Enable external triggers?") },
            text = { Text("Allow Tasker or MacroDroid to trigger Saarthi tasks. Turn this on only if you trust the apps installed on your phone.") },
            confirmButton = {
                Button(onClick = { onSetTaskerBridge(true); showTaskerConfirm = false }) { Text("Enable") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showTaskerConfirm = false }) { Text("Cancel") }
            },
        )
    }
}
