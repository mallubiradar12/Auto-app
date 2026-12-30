package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quickreply
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Work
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.firebase.LearnedTaskDoc
import com.example.data.firebase.ScheduledTaskDoc
import com.example.data.local.RoutineRecord
import com.example.data.local.RoutineStep
import com.example.services.SmartReminderParser

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(
    assistantName: String,
    tasks: List<ScheduledTaskDoc>,
    learnedTasks: List<LearnedTaskDoc> = emptyList(),
    routines: List<RoutineRecord> = emptyList(),
    activeRuleCount: Int,
    autoReplyActive: Boolean,
    autoReplyTarget: String,
    isRecordingTask: Boolean = false,
    onOpenDrawer: () -> Unit,
    onOpenAutoReply: () -> Unit,
    onOpenAutomations: () -> Unit,
    onRunTaskNow: (String) -> Unit,
    onRunRoutine: (RoutineRecord) -> Unit = {},
    onAddRoutine: (name: String, iconTag: String, steps: List<RoutineStep>) -> Unit = { _, _, _ -> },
    onDeleteRoutine: (String) -> Unit = {},
    onStartRecordTask: () -> Unit = {},
    onAddTask: (instruction: String, scheduleLabel: String, repeatRule: String, triggerAtMillis: Long) -> Unit,
    onAddSmartReminder: (naturalSentence: String) -> Unit = {},
    onDeleteTask: (String) -> Unit,
    onDeleteLearnedTask: (String) -> Unit = {},
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showAddRoutineDialog by remember { mutableStateOf(false) }
    var draftNatural by remember { mutableStateOf("") }
    val liveParsed = remember(draftNatural) {
        if (draftNatural.trim().length >= 5) SmartReminderParser.parse(draftNatural) else null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Tasks & Routines", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "your days with $assistantName",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(Icons.Rounded.Menu, contentDescription = "Open menu")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("add_smart_reminder_fab"),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add smart reminder")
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
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Card(
                        onClick = onOpenAutoReply,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Icon(Icons.Rounded.Quickreply, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Auto-reply", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (autoReplyActive) "On • $autoReplyTarget" else "Off",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Card(
                        onClick = onOpenAutomations,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Icon(Icons.Rounded.Rule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("Triggers & rules", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "$activeRuleCount active",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // One-Tap Routines section
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("One-Tap Routines", style = MaterialTheme.typography.titleMedium)
                    TextButton(
                        onClick = { showAddRoutineDialog = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("add_routine_button"),
                    ) {
                        Text("+ Custom")
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    routines.forEach { routine ->
                        val icon = when (routine.iconTag) {
                            "morning" -> Icons.Rounded.WbSunny
                            "work" -> Icons.Rounded.Work
                            "sleep" -> Icons.Rounded.Bedtime
                            else -> Icons.Rounded.AutoAwesome
                        }
                        Card(
                            onClick = { onRunRoutine(routine) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .width(156.dp)
                                .testTag("routine_card_${routine.id}"),
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    if (!routine.isPreset) {
                                        IconButton(onClick = { onDeleteRoutine(routine.id) }) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                contentDescription = "Delete routine",
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(routine.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                                Text(
                                    "${routine.steps.size} steps • Tap to run",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            // Visual Task Recorder ("Show Momo Once")
            item {
                Card(
                    onClick = onStartRecordTask,
                    colors = CardDefaults.cardColors(
                        containerColor = if (isRecordingTask) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer,
                    ),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth().testTag("record_task_card"),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.FiberManualRecord,
                            contentDescription = "Record task",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (isRecordingTask) "Recording in progress…" else "Show Momo Once (Record Task)",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                "Demonstrate taps in any non-payment app to save a 1-tap replay task.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                Text("Coming up", style = MaterialTheme.typography.titleMedium)
            }

            if (tasks.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("No reminders yet", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "Tap + and try \"every Friday at 6 PM back up photos\" or \"every 2 hours drink water\".",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(tasks, key = { it.id }) { task ->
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(task.instruction, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${task.scheduleLabel} • ${task.repeatRule}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onRunTaskNow(task.instruction) }) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Do it again")
                            }
                            IconButton(onClick = { onDeleteTask(task.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete task", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            if (learnedTasks.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Learned tasks (1-tap replay)", style = MaterialTheme.typography.titleMedium)
                }
                items(learnedTasks, key = { "learned_${it.id}" }) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                                Text(
                                    text = "${item.appName.ifBlank { "Phone Task" }} • ${item.steps.size} step${if (item.steps.size == 1) "" else "s"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { onRunTaskNow(item.name) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("replay_learned_task_button"),
                            ) {
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    contentDescription = "Replay ${item.name}",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                            IconButton(onClick = { onDeleteLearnedTask(item.id) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Remove learned task",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Smart reminder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = draftNatural,
                        onValueChange = { draftNatural = it },
                        label = { Text("Type naturally") },
                        placeholder = { Text("e.g. every Friday at 6 PM back up photos") },
                        modifier = Modifier.fillMaxWidth().testTag("smart_reminder_input"),
                    )
                    if (liveParsed != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("Will remind: ${liveParsed.instruction}", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "${liveParsed.scheduleLabel} • ${liveParsed.repeatRule}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Every 2 hours drink water", "Daily at 8 AM stretch").forEach { ex ->
                            OutlinedButton(
                                onClick = { draftNatural = ex },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            ) {
                                Text(ex.take(14) + "…", maxLines = 1, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = draftNatural.isNotBlank(),
                    onClick = {
                        onAddSmartReminder(draftNatural.trim())
                        draftNatural = ""
                        showAddDialog = false
                    },
                    modifier = Modifier.testTag("save_smart_reminder_button"),
                ) {
                    Text("Schedule")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showAddRoutineDialog) {
        var rName by remember { mutableStateOf("") }
        var rStep1 by remember { mutableStateOf("Read my notifications") }
        var rStep2 by remember { mutableStateOf("Check unread emails") }
        var rIcon by remember { mutableStateOf("sparkle") }
        AlertDialog(
            onDismissRequest = { showAddRoutineDialog = false },
            title = { Text("New routine") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = rName,
                        onValueChange = { rName = it },
                        label = { Text("Routine name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = rStep1,
                        onValueChange = { rStep1 = it },
                        label = { Text("Step 1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = rStep2,
                        onValueChange = { rStep2 = it },
                        label = { Text("Step 2 (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("morning" to "Sun", "work" to "Work", "sleep" to "Sleep", "sparkle" to "Custom").forEach { (id, lbl) ->
                            FilterChip(
                                selected = rIcon == id,
                                onClick = { rIcon = id },
                                label = { Text(lbl) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = rName.isNotBlank() && rStep1.isNotBlank(),
                    onClick = {
                        val steps = buildList {
                            add(RoutineStep(type = "instruction", label = rStep1.trim(), payload = rStep1.trim()))
                            if (rStep2.isNotBlank()) {
                                add(RoutineStep(type = "instruction", label = rStep2.trim(), payload = rStep2.trim()))
                            }
                        }
                        onAddRoutine(rName.trim(), rIcon, steps)
                        showAddRoutineDialog = false
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showAddRoutineDialog = false }) { Text("Cancel") }
            },
        )
    }
}
