package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AutoReplySheet(
    active: Boolean,
    initialApp: String,
    initialTarget: String,
    initialTone: String,
    initialDuration: String,
    onDismiss: () -> Unit,
    onSave: (active: Boolean, app: String, target: String, tone: String, duration: String) -> Unit,
) {
    var selectedApp by remember { mutableStateOf(initialApp) }
    var target by remember { mutableStateOf(initialTarget) }
    var tone by remember { mutableStateOf(initialTone) }
    var duration by remember { mutableStateOf(initialDuration) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Auto-reply", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Waits 2 seconds after the last message, then sends one thoughtful reply. Urgent messages always alert you.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Which app?", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("WhatsApp", "Messages", "Instagram", "Telegram").forEach { app ->
                    FilterChip(selected = selectedApp == app, onClick = { selectedApp = app }, label = { Text(app) })
                }
            }

            OutlinedTextField(
                value = target,
                onValueChange = { target = it },
                label = { Text("Who? (name, number, or 'Unknown numbers')") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Tone", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("formal" to "Formal", "friendly" to "Friendly", "playful" to "Playful").forEach { (id, label) ->
                    FilterChip(selected = tone == id, onClick = { tone = id }, label = { Text(label) })
                }
            }

            Text("For how long?", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("1 hour", "Until tonight", "Always").forEach { dur ->
                    FilterChip(selected = duration == dur, onClick = { duration = dur }, label = { Text(dur) })
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (active) {
                    Button(
                        onClick = {
                            onSave(false, selectedApp, target, tone, duration)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Stop")
                    }
                }
                Button(
                    onClick = {
                        onSave(true, selectedApp, target.ifBlank { "All messages" }, tone, duration)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (active) "Update" else "Start")
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
