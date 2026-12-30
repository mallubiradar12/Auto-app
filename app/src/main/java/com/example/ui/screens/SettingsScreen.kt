package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import android.content.Intent
import com.example.data.firebase.LearnedTaskDoc
import com.example.data.firebase.MemoryEntryDoc
import com.example.data.firebase.UserProfile
import com.example.data.prefs.LocalPrefsState
import com.example.data.security.SecureKeyStore
import com.example.services.TtsVoiceOption
import com.example.services.VoiceEngine
import com.example.ui.components.MomoExpression
import com.example.ui.components.MomoMascot
import com.example.ui.localization.AppLanguage
import com.example.ui.theme.MomoAccentTheme
import com.example.ui.theme.SaarthiThemeId

private val MCP_CONNECTORS = listOf(
    "Notion", "Canva", "Linear", "Asana", "Atlassian",
    "Sentry", "Netlify", "Stripe", "Swiggy Food", "Instamart", "Dineout",
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    profile: UserProfile?,
    localPrefs: LocalPrefsState,
    memories: List<MemoryEntryDoc>,
    learnedTasks: List<LearnedTaskDoc>,
    getSecret: (String) -> String,
    onSaveSecret: (String, String) -> Unit,
    onBack: () -> Unit,
    onUpdateTheme: (String) -> Unit,
    onUpdateLanguage: (String) -> Unit,
    onUpdateProfile: (Map<String, Any?>) -> Unit,
    onSetShake: (Boolean, String?, Boolean?) -> Unit,
    onSetWakeWord: (Boolean, String?) -> Unit,
    onSetQuietNights: (Boolean) -> Unit,
    onSetFloatingMomo: (Boolean) -> Unit,
    onSetUseCustomEndpoint: (Boolean) -> Unit,
    onTestVoice: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenPlan: () -> Unit,
    onSaveMemory: (category: String, keyLabel: String, valueText: String) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onDeleteLearnedTask: (String) -> Unit,
    onOpenAiBrain: () -> Unit = {},
    availableVoices: List<TtsVoiceOption> = emptyList(),
    onRefreshVoices: () -> Unit = {},
    onSelectVoice: (String) -> Unit = {},
    onSetSpeechRate: (Float) -> Unit = {},
    onSetPitch: (Float) -> Unit = {},
    onSetAutoSpeakReplies: (Boolean) -> Unit = {},
    onSetHandsFreeVoiceLoop: (Boolean) -> Unit = {},
    onSetMomoAccentTheme: (String) -> Unit = {},
    wakeWordRunning: Boolean = false,
    wakeWordPaused: Boolean = false,
    onToggleWakeWordPause: () -> Unit = {},
    onSetVoiceReadMessages: (Boolean, Boolean?) -> Unit = { _, _ -> },
    onSetDailyRecap: (Boolean) -> Unit = {},
    onPreviewDailyRecap: () -> Unit = {},
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var nameDraft by remember(profile?.assistantName) { mutableStateOf(profile?.assistantName ?: "Momo") }
    var showMemoryDialog by remember { mutableStateOf(false) }
    var showKeysDialog by remember { mutableStateOf(false) }
    var showCustomEndpointDialog by remember { mutableStateOf(false) }
    var showVoicePickerDialog by remember { mutableStateOf(false) }

    fun matches(title: String): Boolean =
        searchQuery.isBlank() || title.contains(searchQuery, ignoreCase = true)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
            )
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
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search settings") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 1. Themes (Preview Cards)
            if (matches("theme noir sunrise sage lavender colors")) {
                item {
                    SectionCard("Theme") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SaarthiThemeId.entries.forEach { t ->
                                val selected = localPrefs.themeId == t.id
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = t.previewBg,
                                    modifier = Modifier
                                        .width(152.dp)
                                        .border(
                                            width = if (selected) 2.5.dp else 1.dp,
                                            color = if (selected) t.previewAccent else MaterialTheme.colorScheme.outlineVariant,
                                            shape = RoundedCornerShape(14.dp),
                                        )
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onUpdateTheme(t.id) }
                                        .padding(10.dp),
                                ) {
                                    Column {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Box(Modifier.size(14.dp).clip(CircleShape).background(t.previewAccent))
                                            Box(Modifier.size(14.dp).clip(CircleShape).background(t.previewUserBubble))
                                            Box(Modifier.size(14.dp).clip(CircleShape).background(t.previewAiBubble))
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = t.displayName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (t.isDark) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Momo mascot settings
            if (matches("momo mascot name look boy girl 2d 3d activity calm normal playful bubbles sounds")) {
                item {
                    SectionCard("Momo") {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = nameDraft,
                                onValueChange = { if (it.length <= 24) nameDraft = it },
                                label = { Text("Assistant name") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            Button(onClick = { onUpdateProfile(mapOf("assistantName" to nameDraft.trim().ifBlank { "Momo" })) }) {
                                Text("Save")
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = (profile?.momoGender ?: "boy") == "boy", onClick = { onUpdateProfile(mapOf("momoGender" to "boy")) }, label = { Text("Boy") })
                            FilterChip(selected = profile?.momoGender == "girl", onClick = { onUpdateProfile(mapOf("momoGender" to "girl")) }, label = { Text("Girl") })
                            FilterChip(selected = (profile?.momoStyle ?: "3d") == "2d", onClick = { onUpdateProfile(mapOf("momoStyle" to "2d")) }, label = { Text("2D") })
                            FilterChip(selected = (profile?.momoStyle ?: "3d") == "3d", onClick = { onUpdateProfile(mapOf("momoStyle" to "3d")) }, label = { Text("3D") })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("calm" to "Calm", "normal" to "Normal", "playful" to "Playful").forEach { (id, lbl) ->
                                FilterChip(selected = (profile?.activityLevel ?: "normal") == id, onClick = { onUpdateProfile(mapOf("activityLevel" to id)) }, label = { Text(lbl) })
                            }
                        }
                        ToggleRow("Speech bubbles", profile?.speechBubbles ?: true) { onUpdateProfile(mapOf("speechBubbles" to it)) }
                        ToggleRow("Fun lines during long tasks", profile?.funLines ?: true) { onUpdateProfile(mapOf("funLines" to it)) }
                        ToggleRow("Show idea chips", profile?.showIdeas ?: true) { onUpdateProfile(mapOf("showIdeas" to it)) }
                        ToggleRow("Floating Momo over apps", localPrefs.floatingMomoEnabled) { onSetFloatingMomo(it) }

                        // Momo Studio: 4 Accent Themes + Live 7-Expression Preview
                        Spacer(modifier = Modifier.height(10.dp))
                        var previewExpr by remember { mutableStateOf(MomoExpression.IDLE) }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("Momo Studio • Tap or hold Momo!", style = MaterialTheme.typography.titleSmall)
                                MomoMascot(
                                    gender = profile?.momoGender ?: "boy",
                                    style = profile?.momoStyle ?: "3d",
                                    activityLevel = profile?.activityLevel ?: "normal",
                                    size = 96.dp,
                                    expression = previewExpr,
                                    moodText = null,
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    MomoExpression.entries.forEach { expr ->
                                        FilterChip(
                                            selected = previewExpr == expr,
                                            onClick = { previewExpr = expr },
                                            label = { Text(expr.badgeLabel.removeSuffix("…"), style = MaterialTheme.typography.labelSmall) },
                                            modifier = Modifier.heightIn(min = 48.dp),
                                        )
                                    }
                                }
                                Text("Accent color theme", style = MaterialTheme.typography.labelLarge)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MomoAccentTheme.entries.forEach { acc ->
                                        val isSelected = localPrefs.momoAccentTheme == acc.id
                                        Surface(
                                            shape = CircleShape,
                                            color = acc.ringColor,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .border(
                                                    width = if (isSelected) 3.dp else 1.dp,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                                    shape = CircleShape,
                                                )
                                                .clip(CircleShape)
                                                .clickable { onSetMomoAccentTheme(acc.id) }
                                                .testTag("momo_accent_${acc.id}"),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                if (isSelected) {
                                                    Icon(
                                                        Icons.Rounded.CheckCircle,
                                                        contentDescription = "${acc.displayName} selected",
                                                        tint = MaterialTheme.colorScheme.surface,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Language
            if (matches("language english hindi hinglish")) {
                item {
                    SectionCard("Language") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppLanguage.entries.forEach { lang ->
                                FilterChip(
                                    selected = localPrefs.language == lang.code,
                                    onClick = { onUpdateLanguage(lang.code) },
                                    label = { Text(lang.nativeLabel) },
                                )
                            }
                        }
                    }
                }
            }

            // 4. Voice, Picker, Hands-Free, Shake & Wake Word
            if (matches("voice tts speak hands free speed pitch elevenlabs shake wake word hey saarthi hey bhavishya")) {
                item {
                    val activeVoiceLabel = VoiceEngine.displayNameForVoiceId(
                        id = localPrefs.selectedVoiceName,
                        deviceVoices = availableVoices,
                    )
                    SectionCard("Voice & hands-free") {
                        ToggleRow("Speak answers aloud", localPrefs.autoSpeakReplies) { onSetAutoSpeakReplies(it) }
                        ToggleRow("Hands-free follow-up listening", localPrefs.handsFreeVoiceLoop) { onSetHandsFreeVoiceLoop(it) }
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onRefreshVoices()
                                    showVoicePickerDialog = true
                                }
                                .testTag("settings_choose_voice_button"),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.RecordVoiceOver,
                                    contentDescription = "Choose voice",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("App voice", style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        activeVoiceLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    "Change",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Speed: ${String.format(java.util.Locale.US, "%.2fx", localPrefs.ttsSpeechRate)}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Slider(
                            value = localPrefs.ttsSpeechRate,
                            onValueChange = onSetSpeechRate,
                            valueRange = 0.7f..1.5f,
                        )
                        Text(
                            "Pitch: ${String.format(java.util.Locale.US, "%.2fx", localPrefs.ttsPitch)}",
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Slider(
                            value = localPrefs.ttsPitch,
                            onValueChange = onSetPitch,
                            valueRange = 0.8f..1.3f,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedButton(
                                onClick = onTestVoice,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_test_voice_button"),
                            ) {
                                Icon(Icons.Rounded.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Test voice")
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent("com.android.settings.TTS_SETTINGS").apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        })
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_more_voices_button"),
                            ) {
                                Text("More voices")
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        ToggleRow("Shake to talk", localPrefs.shakeEnabled) { onSetShake(it, null, null) }
                        if (localPrefs.shakeEnabled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("light" to "Light", "normal" to "Normal", "strong" to "Strong").forEach { (id, lbl) ->
                                    FilterChip(selected = localPrefs.shakeStrength == id, onClick = { onSetShake(true, id, null) }, label = { Text(lbl) })
                                }
                            }
                            ToggleRow("Vibrate on shake", localPrefs.shakeVibrate) { onSetShake(true, null, it) }
                        }
                        ToggleRow("Hey Momo (foreground wake word)", localPrefs.wakeWordEnabled) { onSetWakeWord(it, null) }
                        if (localPrefs.wakeWordEnabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    when {
                                        !wakeWordRunning -> "Needs microphone permission"
                                        wakeWordPaused -> "Paused"
                                        else -> "Listening for \"Hey Momo\""
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(
                                    onClick = onToggleWakeWordPause,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("wake_word_pause_button"),
                                ) {
                                    Text(if (wakeWordPaused) "Resume" else "Pause")
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        ToggleRow("Voice reply summaries (read messages aloud)", localPrefs.voiceReadMessages) {
                            onSetVoiceReadMessages(it, null)
                        }
                        if (localPrefs.voiceReadMessages) {
                            ToggleRow("Only with headphones or Bluetooth", localPrefs.voiceReadHeadphonesOnly) {
                                onSetVoiceReadMessages(true, it)
                            }
                        }
                        ToggleRow("Daily 9:00 PM activity recap", localPrefs.dailyRecapEnabled) {
                            onSetDailyRecap(it)
                        }
                        if (localPrefs.dailyRecapEnabled) {
                            TextButton(
                                onClick = onPreviewDailyRecap,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("View today's recap now")
                            }
                        }
                    }
                }
            }

            // 5. Safety
            if (matches("safety payment banking pin undo ask before send")) {
                item {
                    SectionCard("Safety") {
                        Text(
                            "Saarthi always asks before paying, ordering, deleting, or signing out. Screen access pauses automatically inside banking & UPI apps.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ToggleRow("Ask before every message & call", profile?.askBeforeSend ?: true) { onUpdateProfile(mapOf("askBeforeSend" to it)) }
                        ToggleRow("5-second undo before send", profile?.undoSendEnabled ?: true) { onUpdateProfile(mapOf("undoSendEnabled" to it)) }
                        ToggleRow("Quiet nights (11 PM – 7 AM)", localPrefs.quietNightsEnabled) { onSetQuietNights(it) }
                    }
                }
            }

            // 6. Memory & Learned Tasks
            if (matches("memory about rules learned tasks skills")) {
                item {
                    SectionCard("What Momo knows") {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${memories.size} memories • ${learnedTasks.size} learned tasks", style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(onClick = { showMemoryDialog = true }) { Text("Add") }
                        }
                        memories.take(6).forEach { mem ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${mem.keyLabel} (${mem.category})", style = MaterialTheme.typography.labelLarge)
                                    Text(mem.valueText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { onDeleteMemory(mem.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Forget memory", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        learnedTasks.take(4).forEach { lt ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(lt.name, style = MaterialTheme.typography.labelLarge)
                                    Text("${lt.appName} • ${lt.mastery} • ${lt.steps.size} steps", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { onDeleteLearnedTask(lt.id) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Forget learned task")
                                }
                            }
                        }
                    }
                }
            }

            // 7. Connections & Custom AI Endpoint
            if (matches("connections telegram discord elevenlabs api key endpoint mcp notion swiggy")) {
                item {
                    SectionCard("Connections & optional keys") {
                        Text(
                            "Manage Gemini, Groq, OpenRouter, Hugging Face, Cerebras & Ollama in the AI Brain. All keys are encrypted with Android Keystore.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = onOpenAiBrain,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_open_ai_brain_button"),
                        ) {
                            Text("Open AI Brain")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { showKeysDialog = true }) { Text("Bot & Voice keys") }
                            OutlinedButton(onClick = { showCustomEndpointDialog = true }) { Text("Custom AI URL") }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("MCP connectors catalog:", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            MCP_CONNECTORS.forEach { name ->
                                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                                    Text(name, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                }
                            }
                        }
                    }
                }
            }

            // 8. App actions
            if (matches("permissions activity streak usage local storage offline")) {
                item {
                    SectionCard("The app") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = onOpenPermissions, modifier = Modifier.weight(1f)) { Text("Permissions") }
                            OutlinedButton(onClick = onOpenPlan, modifier = Modifier.weight(1f)) { Text("Activity & streak") }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "Version 1.0 • Saarthi • Saved locally on your device",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (showMemoryDialog) {
        var cat by remember { mutableStateOf("rule") }
        var key by remember { mutableStateOf("") }
        var value by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showMemoryDialog = false },
            title = { Text("Teach Momo") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("about", "detail", "word", "rule").forEach { c ->
                            FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c) })
                        }
                    }
                    OutlinedTextField(value = key, onValueChange = { key = it }, label = { Text("Label") }, singleLine = true)
                    OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text("What should I remember?") })
                }
            },
            confirmButton = {
                Button(enabled = key.isNotBlank() && value.isNotBlank(), onClick = {
                    onSaveMemory(cat, key, value)
                    showMemoryDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showMemoryDialog = false }) { Text("Cancel") } },
        )
    }

    if (showKeysDialog) {
        var tg by remember { mutableStateOf(getSecret(SecureKeyStore.KEY_TELEGRAM_TOKEN)) }
        var dc by remember { mutableStateOf(getSecret(SecureKeyStore.KEY_DISCORD_TOKEN)) }
        var el by remember { mutableStateOf(getSecret(SecureKeyStore.KEY_ELEVENLABS_KEY)) }
        AlertDialog(
            onDismissRequest = { showKeysDialog = false },
            title = { Text("Encrypted third-party keys") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = tg, onValueChange = { tg = it }, label = { Text("Telegram bot token") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    OutlinedTextField(value = dc, onValueChange = { dc = it }, label = { Text("Discord bot token") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                    OutlinedTextField(value = el, onValueChange = { el = it }, label = { Text("ElevenLabs API key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveSecret(SecureKeyStore.KEY_TELEGRAM_TOKEN, tg.trim())
                    onSaveSecret(SecureKeyStore.KEY_DISCORD_TOKEN, dc.trim())
                    onSaveSecret(SecureKeyStore.KEY_ELEVENLABS_KEY, el.trim())
                    showKeysDialog = false
                }) { Text("Encrypt & save") }
            },
            dismissButton = { TextButton(onClick = { showKeysDialog = false }) { Text("Cancel") } },
        )
    }

    if (showCustomEndpointDialog) {
        var enabled by remember { mutableStateOf(localPrefs.useCustomEndpoint) }
        var url by remember { mutableStateOf(getSecret(SecureKeyStore.KEY_CUSTOM_AI_URL)) }
        var apiKey by remember { mutableStateOf(getSecret(SecureKeyStore.KEY_CUSTOM_AI_KEY)) }
        var model by remember { mutableStateOf(getSecret(SecureKeyStore.KEY_CUSTOM_AI_MODEL)) }
        AlertDialog(
            onDismissRequest = { showCustomEndpointDialog = false },
            title = { Text("Custom OpenAI-compatible AI") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleRow("Use custom endpoint", enabled) { enabled = it }
                    OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("Base URL (https://.../v1)") }, singleLine = true)
                    OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model name") }, singleLine = true)
                    OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API Key") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveSecret(SecureKeyStore.KEY_CUSTOM_AI_URL, url.trim())
                    onSaveSecret(SecureKeyStore.KEY_CUSTOM_AI_MODEL, model.trim())
                    onSaveSecret(SecureKeyStore.KEY_CUSTOM_AI_KEY, apiKey.trim())
                    onSetUseCustomEndpoint(enabled)
                    showCustomEndpointDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showCustomEndpointDialog = false }) { Text("Cancel") } },
        )
    }

    if (showVoicePickerDialog) {
        var selectedTab by remember { mutableStateOf("builtin") } // "builtin" | "device"
        val builtInVoices = remember { VoiceEngine.BUILT_IN_VOICES }
        AlertDialog(
            modifier = Modifier.testTag("voice_picker_dialog"),
            onDismissRequest = { showVoicePickerDialog = false },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Choose app voice")
                    IconButton(onClick = onRefreshVoices) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh voices")
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedTab == "builtin",
                            onClick = { selectedTab = "builtin" },
                            label = { Text("Built-in (${builtInVoices.size})") },
                            modifier = Modifier.testTag("voice_tab_builtin"),
                        )
                        FilterChip(
                            selected = selectedTab == "device",
                            onClick = { selectedTab = "device" },
                            label = { Text("Device (${availableVoices.size})") },
                            modifier = Modifier.testTag("voice_tab_device"),
                        )
                    }
                    Text(
                        if (selectedTab == "builtin") {
                            "Built right into Saarthi. Works independently of your phone language."
                        } else {
                            "Extra raw voice packs installed on this device."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(310.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (selectedTab == "builtin") {
                            items(builtInVoices.size) { index ->
                                val preset = builtInVoices[index]
                                val selected = localPrefs.selectedVoiceName == preset.id ||
                                    (localPrefs.selectedVoiceName.isBlank() && preset.id == VoiceEngine.DEFAULT_VOICE_ID)
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onSelectVoice(preset.id) }
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .testTag("voice_preset_${preset.id}"),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(preset.name, style = MaterialTheme.typography.titleSmall)
                                            Text(
                                                preset.subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        if (selected) {
                                            Icon(
                                                Icons.Rounded.CheckCircle,
                                                contentDescription = "Selected",
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            if (availableVoices.isEmpty()) {
                                item {
                                    Text(
                                        "No extra device voice packs found. Use Built-in voices or tap 'More voices' to download packs.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(8.dp),
                                    )
                                }
                            } else {
                                items(availableVoices.size) { index ->
                                    val voice = availableVoices[index]
                                    val selected = localPrefs.selectedVoiceName == voice.id
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { onSelectVoice(voice.id) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(voice.displayName, style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    "${voice.localeTag} • ${if (voice.isOffline) "Works offline" else "Needs internet"}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            if (selected) {
                                                Icon(
                                                    Icons.Rounded.CheckCircle,
                                                    contentDescription = "Selected",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showVoicePickerDialog = false }) { Text("Done") }
            },
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
