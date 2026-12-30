package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.services.ScreenReaderPayload

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScreenReaderSheet(
    payload: ScreenReaderPayload,
    isLoading: Boolean,
    needsAccessibility: Boolean,
    onDismiss: () -> Unit,
    onRequestTranslate: (String) -> Unit,
    onOpenAccessibility: () -> Unit,
    onCopied: (String) -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var activeTab by remember { mutableStateOf("summary") } // "summary" | "translate" | "details"
    var selectedLang by remember(payload.targetLanguage) { mutableStateOf(payload.targetLanguage) }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        onCopied("Copied $label")
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Explain This Screen", style = MaterialTheme.typography.titleLarge)
                    if (payload.appPackage.isNotBlank()) {
                        Text(
                            payload.appPackage.substringAfterLast('.').replaceFirstChar { it.uppercase() },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (needsAccessibility) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Enable Screen access in Permissions so Momo can read and summarize text from any app.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(onClick = onOpenAccessibility, modifier = Modifier.testTag("screen_reader_enable_a11y")) {
                            Text("Open Permissions")
                        }
                    }
                }
                return@ModalBottomSheet
            }

            if (payload.pausedForSafety) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        payload.summary.ifBlank { "Paused for safety inside banking or payment apps." },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(14.dp),
                    )
                }
                return@ModalBottomSheet
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = activeTab == "summary",
                    onClick = { activeTab = "summary" },
                    label = { Text("Summary") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("screen_reader_tab_summary"),
                )
                FilterChip(
                    selected = activeTab == "translate",
                    onClick = { activeTab = "translate" },
                    label = { Text("Translate") },
                    leadingIcon = { Icon(Icons.Rounded.Translate, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("screen_reader_tab_translate"),
                )
                val count = payload.details.phoneNumbers.size +
                    payload.details.datesAndTimes.size +
                    payload.details.emails.size +
                    payload.details.addresses.size
                FilterChip(
                    selected = activeTab == "details",
                    onClick = { activeTab = "details" },
                    label = { Text("Details ($count)") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("screen_reader_tab_details"),
                )
            }

            when (activeTab) {
                "summary" -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isLoading && payload.summary.isBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text("Summarizing screen text…", style = MaterialTheme.typography.bodyMedium)
                                }
                            } else {
                                Text(
                                    payload.summary.ifBlank { payload.rawText.take(500).ifBlank { "No text found on screen." } },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                OutlinedButton(
                                    onClick = { copyToClipboard("summary", payload.summary.ifBlank { payload.rawText }) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Copy summary")
                                }
                            }
                        }
                    }
                }

                "translate" -> {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Hindi", "Hinglish", "English", "Spanish").forEach { lang ->
                            FilterChip(
                                selected = selectedLang == lang,
                                onClick = {
                                    selectedLang = lang
                                    onRequestTranslate(lang)
                                },
                                label = { Text(lang) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isLoading) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text("Translating to $selectedLang…", style = MaterialTheme.typography.bodyMedium)
                                }
                            } else if (payload.translated.isBlank()) {
                                Text("Tap a language above to translate the screen text.", style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text(payload.translated, style = MaterialTheme.typography.bodyMedium)
                                OutlinedButton(
                                    onClick = { copyToClipboard("translation", payload.translated) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Copy translation")
                                }
                            }
                        }
                    }
                }

                "details" -> {
                    val d = payload.details
                    if (d.phoneNumbers.isEmpty() && d.datesAndTimes.isEmpty() && d.emails.isEmpty() && d.addresses.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "No phone numbers, dates, emails, or addresses detected on this screen.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    } else {
                        d.phoneNumbers.forEach { phone ->
                            ExtractedItemRow(Icons.Rounded.Phone, "Phone", phone) { copyToClipboard("phone number", phone) }
                        }
                        d.emails.forEach { email ->
                            ExtractedItemRow(Icons.Rounded.Email, "Email", email) { copyToClipboard("email", email) }
                        }
                        d.datesAndTimes.forEach { dt ->
                            ExtractedItemRow(Icons.Rounded.CalendarToday, "Date / Time", dt) { copyToClipboard("date", dt) }
                        }
                        d.addresses.forEach { addr ->
                            ExtractedItemRow(Icons.Rounded.LocationOn, "Address", addr) { copyToClipboard("address", addr) }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Done")
            }
        }
    }
}

@Composable
private fun ExtractedItemRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    onCopy: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyMedium)
            }
            IconButton(onClick = onCopy) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy $label")
            }
        }
    }
}
