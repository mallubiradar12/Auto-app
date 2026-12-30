package com.example.ui.screens

import android.Manifest
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.firebase.ChatMessage
import com.example.data.firebase.UserProfile
import com.example.services.PermissionUtils
import com.example.services.VoiceUiState
import com.example.ui.components.MomoExpression
import com.example.ui.components.MomoMascot
import com.example.ui.components.resolveMomoExpression
import com.example.ui.localization.SaarthiStrings
import com.example.ui.localization.timeOfDayGreeting
import com.example.ui.theme.LocalSaarthiExtras
import com.example.viewmodel.AgentRunStatus

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    profile: UserProfile?,
    strings: SaarthiStrings,
    messages: List<ChatMessage>,
    agentStatus: AgentRunStatus,
    voiceState: VoiceUiState,
    pendingSendText: String?,
    pendingSendCountdown: Int,
    onOpenDrawer: () -> Unit,
    onOpenPlanDialog: () -> Unit,
    onSendMessage: (String, String?, Bitmap?, String?) -> Unit,
    onCancelPendingSend: () -> Unit,
    onSendPendingNow: () -> Unit,
    onStopTask: () -> Unit,
    onStartVoice: () -> Unit,
    onStopVoice: () -> Unit,
    onSpeakText: (String) -> Unit,
    onPhotoAdded: (String, String) -> Unit,
    onOpenMiniApps: () -> Unit,
    onOpenPermissions: () -> Unit,
    autoSpeakEnabled: Boolean = true,
    onToggleAutoSpeak: (Boolean) -> Unit = {},
    onStopSpeaking: () -> Unit = {},
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val extras = LocalSaarthiExtras.current
    val listState = rememberLazyListState()

    var input by remember { mutableStateOf("") }
    var replyToText by remember { mutableStateOf<String?>(null) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var dismissedIdeas by remember { mutableStateOf(false) }
    var attachedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var attachedLabel by remember { mutableStateOf<String?>(null) }

    val assistantName = profile?.assistantName?.ifBlank { "Momo" } ?: "Momo"
    val poolUsed = profile?.monthlyPoolUsed ?: 0L
    val poolLimit = (profile?.monthlyPoolLimit ?: 100000L).coerceAtLeast(1L)
    val poolFraction = (poolUsed.toFloat() / poolLimit.toFloat()).coerceIn(0f, 1f)
    val streak = profile?.streakDays ?: 1L
    val statusText = if (agentStatus.running) strings.statusWorking else strings.statusOnline

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { dec, _, _ ->
                        dec.setTargetSize(1024, 1024)
                    }
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                }
                attachedBitmap = bmp
                attachedLabel = "Photo attached"
                onPhotoAdded("shared_${System.currentTimeMillis()}.jpg", uri.toString())
            }
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onStartVoice()
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val visibleMessages = remember(messages, findQuery, showFindBar) {
        if (!showFindBar || findQuery.isBlank()) messages
        else messages.filter { it.content.contains(findQuery, ignoreCase = true) }
    }

    var justCompleted by remember { mutableStateOf(false) }
    var wasRunning by remember { mutableStateOf(false) }
    val latestAssistantStatus = messages.lastOrNull { it.role == "assistant" }?.status.orEmpty()
    LaunchedEffect(agentStatus.running, latestAssistantStatus) {
        if (wasRunning && !agentStatus.running && latestAssistantStatus == "done") {
            justCompleted = true
            kotlinx.coroutines.delay(2_200L)
            justCompleted = false
        }
        wasRunning = agentStatus.running
    }

    val currentExpression = resolveMomoExpression(
        isWorking = agentStatus.running && agentStatus.stepsCompleted > 0,
        isThinking = agentStatus.running && agentStatus.stepsCompleted == 0,
        isListening = voiceState.listening,
        isSpeaking = voiceState.speaking,
        hasError = latestAssistantStatus == "error" && !agentStatus.running,
        justCompleted = justCompleted,
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onOpenDrawer,
                modifier = Modifier.testTag("chat_menu_button"),
            ) {
                Icon(Icons.Rounded.Menu, contentDescription = "Open menu")
            }

            MomoMascot(
                gender = profile?.momoGender ?: "boy",
                style = profile?.momoStyle ?: "3d",
                activityLevel = profile?.activityLevel ?: "normal",
                size = 34.dp,
                showBubbles = false,
                interactive = false,
                expression = currentExpression,
                modifier = Modifier.padding(end = 6.dp),
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = assistantName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (agentStatus.running) Color(0xFFD9822B) else extras.success)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (agentStatus.running) agentStatus.label.ifBlank { statusText } else statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = extras.textSecondary,
                    )
                }
            }

            // Quick toggle for spoken replies
            IconButton(
                onClick = {
                    if (voiceState.speaking) onStopSpeaking()
                    else onToggleAutoSpeak(!autoSpeakEnabled)
                },
                modifier = Modifier.testTag("chat_auto_speak_toggle"),
            ) {
                Icon(
                    imageVector = if (autoSpeakEnabled || voiceState.speaking) Icons.Rounded.VolumeUp else Icons.Rounded.VolumeOff,
                    contentDescription = if (voiceState.speaking) "Stop speaking" else if (autoSpeakEnabled) "Mute voice replies" else "Speak replies aloud",
                    tint = if (voiceState.speaking) extras.accent else if (autoSpeakEnabled) MaterialTheme.colorScheme.primary else extras.textTertiary,
                )
            }

            // Momo Streak chip
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer,
                onClick = onOpenPlanDialog,
                modifier = Modifier.padding(end = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.LocalFireDepartment,
                        contentDescription = "Streak",
                        tint = extras.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "$streak",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            // Allowance ring avatar button
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onOpenPlanDialog)
                    .testTag("allowance_ring_button"),
                contentAlignment = Alignment.Center,
            ) {
                val trackColor = MaterialTheme.colorScheme.outlineVariant
                val ringColor = extras.accent
                Canvas(modifier = Modifier.size(38.dp)) {
                    drawCircle(color = trackColor, style = Stroke(width = 3.dp.toPx()))
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = (1f - poolFraction) * 360f,
                        useCenter = false,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
                Text(
                    text = assistantName.take(1).uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }

        // Find in chat bar
        AnimatedVisibility(visible = showFindBar) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = findQuery,
                    onValueChange = { findQuery = it },
                    placeholder = { Text("Find in chat…") },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { showFindBar = false; findQuery = "" }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close search")
                }
            }
        }

        // Messages or empty welcome state
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (visibleMessages.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = timeOfDayGreeting(strings),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    MomoMascot(
                        gender = profile?.momoGender ?: "boy",
                        style = profile?.momoStyle ?: "3d",
                        activityLevel = profile?.activityLevel ?: "normal",
                        size = 136.dp,
                        showBubbles = profile?.speechBubbles ?: true,
                        funLinesEnabled = profile?.funLines ?: true,
                        expression = currentExpression,
                        moodText = if (agentStatus.running) "Hands off, I'm driving" else null,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = strings.emptySubtitle,
                        style = MaterialTheme.typography.bodyLarge,
                        color = extras.textSecondary,
                        textAlign = TextAlign.Center,
                    )

                    if ((profile?.showIdeas ?: true) && !dismissedIdeas) {
                        Spacer(modifier = Modifier.height(22.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.widthIn(max = 460.dp),
                        ) {
                            listOf(
                                "Set an alarm for 7 am tomorrow",
                                "What's on my clipboard?",
                                "Summarize my important notifications",
                                "Build a tip calculator mini app",
                                "Give me today's top news in 5 points",
                            ).forEach { idea ->
                                AssistChip(
                                    onClick = { onSendMessage(idea, null, null, null) },
                                    label = { Text(idea, style = MaterialTheme.typography.bodySmall) },
                                    shape = RoundedCornerShape(14.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(onClick = { dismissedIdeas = true }) {
                            Text(strings.later)
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(visibleMessages, key = { it.id }) { msg ->
                        ChatBubbleItem(
                            msg = msg,
                            strings = strings,
                            onReply = { replyToText = msg.content.take(120) },
                            onReadAloud = { onSpeakText(msg.content) },
                            onCopy = { clipboard.setText(AnnotatedString(msg.content)) },
                            onSelectOption = { opt -> onSendMessage(opt, null, null, null) },
                            onActionHint = { hint ->
                                when (hint) {
                                    "open_mini_apps" -> onOpenMiniApps()
                                    "open_permissions" -> onOpenPermissions()
                                }
                            },
                        )
                    }
                }
            }

            // Voice overlay pill while listening
            androidx.compose.animation.AnimatedVisibility(
                visible = voiceState.listening,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primary,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = voiceState.partialText.ifBlank { strings.listening },
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        TextButton(onClick = onStopVoice) {
                            Text("Done", color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
            // Voice overlay pill while speaking answer aloud
            androidx.compose.animation.AnimatedVisibility(
                visible = !voiceState.listening && voiceState.speaking,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.VolumeUp,
                            contentDescription = "Speaking",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "$assistantName is speaking…",
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        TextButton(
                            onClick = onStopSpeaking,
                            modifier = Modifier.testTag("stop_speaking_button"),
                        ) {
                            Text("Stop")
                        }
                    }
                }
            }
        }

        // 5-second undo send countdown bar
        AnimatedVisibility(visible = pendingSendCountdown > 0 && pendingSendText != null) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Sending in ${pendingSendCountdown}s…",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onCancelPendingSend) { Text("Undo") }
                    TextButton(onClick = onSendPendingNow) { Text("Send now") }
                }
            }
        }

        // Reply / attachment preview strips
        AnimatedVisibility(visible = replyToText != null || attachedLabel != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = attachedLabel ?: "Replying: ${replyToText.orEmpty().take(60)}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            replyToText = null
                            attachedBitmap = null
                            attachedLabel = null
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove attachment", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Quick one-tap action chips above composer
        if (!agentStatus.running) {
            val quickChips = remember {
                listOf(
                    "Read notifications" to "Read all my recent notifications and summarize them",
                    "Unread emails" to "Check my unread email notifications",
                    "Open YouTube" to "Open YouTube",
                    "Battery info" to "Check my phone battery and device info",
                    "Flashlight" to "Toggle flashlight",
                    "My tasks" to "List my scheduled tasks",
                )
            }
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(quickChips, key = { it.first }) { (label, prompt) ->
                    AssistChip(
                        onClick = { onSendMessage(prompt, null, null, null) },
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("quick_chip_${label.lowercase().replace(' ', '_')}"),
                    )
                }
            }
        }

        // Composer bar
        Surface(
            color = extras.inputBar,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { showAttachSheet = true },
                    modifier = Modifier.testTag("composer_plus_button"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "More options")
                }

                TextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text(String.format(strings.askPlaceholder, assistantName)) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    maxLines = 4,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("composer_text_input"),
                )

                if (agentStatus.running) {
                    Button(
                        onClick = onStopTask,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("stop_task_button"),
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.stopTask, style = MaterialTheme.typography.labelMedium)
                    }
                } else if (input.isBlank() && attachedBitmap == null) {
                    IconButton(
                        onClick = {
                            if (PermissionUtils.isMicGranted(context)) onStartVoice()
                            else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        modifier = Modifier.testTag("composer_mic_button"),
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = "Voice input", tint = extras.accent)
                    }
                } else {
                    IconButton(
                        onClick = {
                            val textToSend = input
                            val r = replyToText
                            val b = attachedBitmap
                            val l = attachedLabel
                            input = ""
                            replyToText = null
                            attachedBitmap = null
                            attachedLabel = null
                            onSendMessage(textToSend, r, b, l)
                        },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .testTag("composer_send_button"),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send",
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
        }
    }

    if (showAttachSheet) {
        ModalBottomSheet(onDismissRequest = { showAttachSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Have $assistantName do it", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(4.dp))
                SheetActionRow(Icons.Rounded.PhotoLibrary, "Photo or image (analyze with AI)") {
                    showAttachSheet = false
                    photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                SheetActionRow(Icons.Rounded.Search, "Find in chat") {
                    showAttachSheet = false
                    showFindBar = true
                }
                SheetActionRow(Icons.Rounded.Alarm, "Set an alarm for 7 am tomorrow") {
                    showAttachSheet = false
                    onSendMessage("Set an alarm for 7 am tomorrow", null, null, null)
                }
                SheetActionRow(Icons.Rounded.Apps, "Build an offline mini app") {
                    showAttachSheet = false
                    onSendMessage("Build a clean offline expense split calculator mini app", null, null, null)
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(12.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ChatBubbleItem(
    msg: ChatMessage,
    strings: SaarthiStrings,
    onReply: () -> Unit,
    onReadAloud: () -> Unit,
    onCopy: () -> Unit,
    onSelectOption: (String) -> Unit,
    onActionHint: (String) -> Unit,
) {
    val extras = LocalSaarthiExtras.current
    val isUser = msg.role == "user"
    var stepsExpanded by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Surface(
            color = if (isUser) extras.userBubble else extras.aiBubble,
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (isUser) 20.dp else 6.dp,
                bottomEnd = if (isUser) 6.dp else 20.dp,
            ),
            shadowElevation = if (isUser) 0.dp else 1.dp,
            modifier = Modifier
                .widthIn(max = 320.dp)
                .border(
                    width = if (isUser) 0.dp else 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(
                        topStart = 20.dp,
                        topEnd = 20.dp,
                        bottomStart = if (isUser) 20.dp else 6.dp,
                        bottomEnd = if (isUser) 6.dp else 20.dp,
                    ),
                )
                .combinedClickable(
                    onClick = {},
                    onLongClick = { menuExpanded = true },
                ),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                if (!msg.replyToText.isNullOrBlank()) {
                    Text(
                        text = "↩ ${msg.replyToText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = extras.textSecondary,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                if (!msg.attachmentLabel.isNullOrBlank()) {
                    Text(
                        text = "📎 ${msg.attachmentLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = extras.accent,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                if (msg.status == "thinking") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(msg.content.ifBlank { strings.thinking }, style = MaterialTheme.typography.bodyLarge)
                    }
                } else {
                    Text(
                        text = msg.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (isUser) extras.onUserBubble else MaterialTheme.colorScheme.onSurface,
                    )
                }

                // Expandable Steps card
                if (msg.stepsSummary.isNotBlank() && msg.stepItems.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(12.dp),
                        onClick = { stepsExpanded = !stepsExpanded },
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = msg.stepsSummary,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = if (stepsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (stepsExpanded) strings.hideSteps else strings.showSteps,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            if (stepsExpanded) {
                                Spacer(modifier = Modifier.height(4.dp))
                                msg.stepItems.forEach { st ->
                                    Text("• $st", style = MaterialTheme.typography.bodySmall, color = extras.textSecondary)
                                }
                            }
                        }
                    }
                }

                // Action chip for created mini apps / permissions
                if (msg.actionHint in setOf("open_mini_apps", "open_permissions")) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { onActionHint(msg.actionHint) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(if (msg.actionHint == "open_mini_apps") "Open Mini Apps" else "Open Permissions")
                    }
                }

                // Quick-reply option chips
                if (msg.questionOptions.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        msg.questionOptions.forEach { opt ->
                            AssistChip(onClick = { onSelectOption(opt) }, label = { Text(opt) })
                        }
                    }
                }

                if (!isUser && msg.status == "done") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        IconButton(onClick = onReadAloud) {
                            Icon(
                                Icons.Rounded.VolumeUp,
                                contentDescription = "Read aloud",
                                tint = extras.textTertiary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                DropdownMenuItem(text = { Text("Reply") }, onClick = { menuExpanded = false; onReply() })
                DropdownMenuItem(text = { Text("Copy text") }, onClick = { menuExpanded = false; onCopy() })
                DropdownMenuItem(text = { Text("Read aloud") }, onClick = { menuExpanded = false; onReadAloud() })
            }
        }
    }
}
