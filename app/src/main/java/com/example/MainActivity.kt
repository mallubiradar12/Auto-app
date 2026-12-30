package com.example

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.agent.AgentTools
import com.example.agent.AiAgentEngine
import com.example.ai.brain.AIBrainManager
import com.example.ai.ui.AIBrainHostScreen
import com.example.data.firebase.SaarthiRepository
import com.example.data.firebase.configureAppCheck
import com.example.data.prefs.AppPreferences
import com.example.data.security.SecureKeyStore
import com.example.services.DailyRecapReceiver
import com.example.services.DailyRecapScheduler
import com.example.services.FloatingMomoService
import com.example.services.PermissionUtils
import com.example.services.SaarthiAccessibilityService
import com.example.services.SaarthiWidgetProvider
import com.example.services.ScheduledTaskReceiver
import com.example.services.ScreenReaderAnalyzer
import com.example.services.ScreenReaderPayload
import com.example.services.ShakeDetector
import com.example.services.SmartTriggerMonitor
import com.example.services.TaskNotificationHelper
import com.example.services.VoiceEngine
import com.example.services.WakeWordService
import com.example.ui.localization.AppLanguage
import com.example.ui.localization.stringsFor
import com.example.ui.screens.AutoReplySheet
import com.example.ui.screens.AutomationsScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.OnboardingFlow
import com.example.ui.screens.PermissionsScreen
import com.example.ui.screens.SaarthiDrawerContent
import com.example.ui.screens.ScreenReaderSheet
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TasksScreen
import com.example.ui.theme.MomoAccentTheme
import com.example.ui.theme.SaarthiTheme
import com.example.ui.theme.SaarthiThemeId
import com.example.viewmodel.AppDestination
import com.example.viewmodel.SaarthiViewModel
import com.example.viewmodel.UiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private data class ReplyPreviewRequest(
    val seq: Int,
    val ref: String,
    val tone: String,
    val autoDictate: Boolean,
)

class MainActivity : ComponentActivity() {
    private val _voiceLaunchTrigger = MutableStateFlow(0)
    private val voiceLaunchTrigger = _voiceLaunchTrigger.asStateFlow()

    private val _wakeCommandTrigger = MutableStateFlow<Pair<Int, String>?>(null)
    private val wakeCommandTrigger = _wakeCommandTrigger.asStateFlow()
    private var wakeCommandSeq = 0

    private val _replyPreviewTrigger = MutableStateFlow<ReplyPreviewRequest?>(null)
    private val replyPreviewTrigger = _replyPreviewTrigger.asStateFlow()
    private var replyPreviewSeq = 0

    private val _explainScreenTrigger = MutableStateFlow<Pair<Int, Boolean>?>(null)
    private val explainScreenTrigger = _explainScreenTrigger.asStateFlow()
    private var explainSeq = 0

    private val _recordedSaveTrigger = MutableStateFlow(0)
    private val recordedSaveTrigger = _recordedSaveTrigger.asStateFlow()

    private val _openRoutinesTrigger = MutableStateFlow(0)
    private val openRoutinesTrigger = _openRoutinesTrigger.asStateFlow()

    private val _openRecapTrigger = MutableStateFlow(0)
    private val openRecapTrigger = _openRecapTrigger.asStateFlow()

    private val _runRoutineTrigger = MutableStateFlow<Pair<Int, String>?>(null)
    private val runRoutineTrigger = _runRoutineTrigger.asStateFlow()
    private var routineSeq = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or ViewModels.
        configureAppCheck(this, intent)
        handleIncomingIntent(intent)

        enableEdgeToEdge()
        setContent {
            val voiceTrigger by voiceLaunchTrigger.collectAsStateWithLifecycle()
            val wakeCmd by wakeCommandTrigger.collectAsStateWithLifecycle()
            val replyPreview by replyPreviewTrigger.collectAsStateWithLifecycle()
            val explainTrigger by explainScreenTrigger.collectAsStateWithLifecycle()
            val recordedSave by recordedSaveTrigger.collectAsStateWithLifecycle()
            val openRoutines by openRoutinesTrigger.collectAsStateWithLifecycle()
            val openRecap by openRecapTrigger.collectAsStateWithLifecycle()
            val runRoutine by runRoutineTrigger.collectAsStateWithLifecycle()

            SaarthiAppRoot(
                voiceTriggerCount = voiceTrigger,
                wakeCommand = wakeCmd,
                onWakeCommandHandled = { _wakeCommandTrigger.value = null },
                replyPreview = replyPreview,
                onReplyPreviewHandled = { _replyPreviewTrigger.value = null },
                explainTrigger = explainTrigger,
                onExplainHandled = { _explainScreenTrigger.value = null },
                recordedSaveCount = recordedSave,
                openRoutinesCount = openRoutines,
                openRecapCount = openRecap,
                runRoutine = runRoutine,
                onRunRoutineHandled = { _runRoutineTrigger.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(FloatingMomoService.EXTRA_START_VOICE, false)) {
            intent.removeExtra(FloatingMomoService.EXTRA_START_VOICE)
            _voiceLaunchTrigger.value += 1
        }
        val wakeCmd = intent.getStringExtra(WakeWordService.EXTRA_WAKE_COMMAND)
            ?: intent.getStringExtra(ScheduledTaskReceiver.EXTRA_RUN_INSTRUCTION)
        if (!wakeCmd.isNullOrBlank()) {
            intent.removeExtra(WakeWordService.EXTRA_WAKE_COMMAND)
            intent.removeExtra(ScheduledTaskReceiver.EXTRA_RUN_INSTRUCTION)
            wakeCommandSeq += 1
            _wakeCommandTrigger.value = wakeCommandSeq to wakeCmd
        }
        val ref = intent.getStringExtra(TaskNotificationHelper.EXTRA_REVIEW_REPLY_REF)
        if (!ref.isNullOrBlank()) {
            val tone = intent.getStringExtra(TaskNotificationHelper.EXTRA_REVIEW_REPLY_TONE).orEmpty()
            val dictate = intent.getBooleanExtra(TaskNotificationHelper.EXTRA_DICTATE_REPLY, false)
            intent.removeExtra(TaskNotificationHelper.EXTRA_REVIEW_REPLY_REF)
            intent.removeExtra(TaskNotificationHelper.EXTRA_REVIEW_REPLY_TONE)
            intent.removeExtra(TaskNotificationHelper.EXTRA_DICTATE_REPLY)
            replyPreviewSeq += 1
            _replyPreviewTrigger.value = ReplyPreviewRequest(replyPreviewSeq, ref, tone, dictate)
        }
        if (intent.getBooleanExtra(FloatingMomoService.EXTRA_EXPLAIN_SCREEN, false)) {
            val needsA11y = intent.getBooleanExtra(FloatingMomoService.EXTRA_EXPLAIN_NEEDS_A11Y, false)
            intent.removeExtra(FloatingMomoService.EXTRA_EXPLAIN_SCREEN)
            intent.removeExtra(FloatingMomoService.EXTRA_EXPLAIN_NEEDS_A11Y)
            explainSeq += 1
            _explainScreenTrigger.value = explainSeq to needsA11y
        }
        if (intent.getBooleanExtra(FloatingMomoService.EXTRA_RECORDED_SAVE, false)) {
            intent.removeExtra(FloatingMomoService.EXTRA_RECORDED_SAVE)
            _recordedSaveTrigger.value += 1
        }
        if (intent.getBooleanExtra(SaarthiWidgetProvider.EXTRA_OPEN_ROUTINES, false)) {
            intent.removeExtra(SaarthiWidgetProvider.EXTRA_OPEN_ROUTINES)
            _openRoutinesTrigger.value += 1
        }
        if (intent.getBooleanExtra(DailyRecapScheduler.EXTRA_OPEN_RECAP, false)) {
            intent.removeExtra(DailyRecapScheduler.EXTRA_OPEN_RECAP)
            _openRecapTrigger.value += 1
        }
        val routineId = intent.getStringExtra(SmartTriggerMonitor.EXTRA_RUN_ROUTINE_ID)
        if (!routineId.isNullOrBlank()) {
            intent.removeExtra(SmartTriggerMonitor.EXTRA_RUN_ROUTINE_ID)
            routineSeq += 1
            _runRoutineTrigger.value = routineSeq to routineId
        }
    }
}

@Composable
private fun SaarthiAppRoot(
    voiceTriggerCount: Int,
    wakeCommand: Pair<Int, String>?,
    onWakeCommandHandled: () -> Unit,
    replyPreview: ReplyPreviewRequest?,
    onReplyPreviewHandled: () -> Unit,
    explainTrigger: Pair<Int, Boolean>?,
    onExplainHandled: () -> Unit,
    recordedSaveCount: Int,
    openRoutinesCount: Int,
    openRecapCount: Int,
    runRoutine: Pair<Int, String>?,
    onRunRoutineHandled: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { AppPreferences(context.applicationContext) }
    val localPrefs by prefs.stateFlow.collectAsStateWithLifecycle(initialValue = com.example.data.prefs.LocalPrefsState())
    val activeTheme = SaarthiThemeId.fromId(localPrefs.themeId)
    val activeAccent = MomoAccentTheme.fromId(localPrefs.momoAccentTheme)

    SaarthiTheme(themeId = activeTheme, momoAccent = activeAccent) {
        AuthenticatedSaarthiShell(
            currentUserId = SaarthiRepository.LOCAL_USER_ID,
            displayName = "Friend",
            voiceTriggerCount = voiceTriggerCount,
            wakeCommand = wakeCommand,
            onWakeCommandHandled = onWakeCommandHandled,
            replyPreview = replyPreview,
            onReplyPreviewHandled = onReplyPreviewHandled,
            explainTrigger = explainTrigger,
            onExplainHandled = onExplainHandled,
            recordedSaveCount = recordedSaveCount,
            openRoutinesCount = openRoutinesCount,
            openRecapCount = openRecapCount,
            runRoutine = runRoutine,
            onRunRoutineHandled = onRunRoutineHandled,
        )
    }
}

@Composable
private fun AuthenticatedSaarthiShell(
    currentUserId: String,
    displayName: String,
    voiceTriggerCount: Int,
    wakeCommand: Pair<Int, String>?,
    onWakeCommandHandled: () -> Unit,
    replyPreview: ReplyPreviewRequest?,
    onReplyPreviewHandled: () -> Unit,
    explainTrigger: Pair<Int, Boolean>?,
    onExplainHandled: () -> Unit,
    recordedSaveCount: Int,
    openRoutinesCount: Int,
    openRecapCount: Int,
    runRoutine: Pair<Int, String>?,
    onRunRoutineHandled: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val viewModel: SaarthiViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val repo = SaarthiRepository(app)
                val prefs = AppPreferences(app)
                val keyStore = SecureKeyStore(app)
                val tools = AgentTools(app)
                val brain = AIBrainManager.getInstance(app)
                val engine = AiAgentEngine(brainManager = brain)
                val voice = VoiceEngine(app)
                SaarthiViewModel(
                    repository = repo,
                    preferences = prefs,
                    keyStore = keyStore,
                    agentTools = tools,
                    aiEngine = engine,
                    voiceEngine = voice,
                    currentUserId = currentUserId,
                    displayName = displayName,
                    brainManager = brain,
                    appContext = app,
                    onOverlayStatus = { status ->
                        if (status == null) FloatingMomoService.clearTaskStatus(app)
                        else FloatingMomoService.setTaskStatus(app, status)
                    },
                    onOverlayProgress = { status, step, max ->
                        FloatingMomoService.setTaskStatus(app, status, step = step, maxSteps = max)
                    },
                    onScheduleAlarm = { id, instr, ms -> ScheduledTaskReceiver.schedule(app, id, instr, ms) },
                    onScheduleSmartAlarm = { id, instr, ms, rule, intervalHrs ->
                        ScheduledTaskReceiver.schedule(app, id, instr, ms, repeatRule = rule, intervalHours = intervalHrs)
                    },
                    onCancelAlarm = { id -> ScheduledTaskReceiver.cancel(app, id) },
                    onTaskStarted = { goal -> TaskNotificationHelper.notifyTaskStarted(app, goal) },
                    onTaskProgress = { step, max, label -> TaskNotificationHelper.notifyTaskStep(app, step, max, label) },
                    onTaskFinished = { title, summary -> TaskNotificationHelper.notifyTaskFinished(app, title, summary) },
                    onClearTaskProgress = { TaskNotificationHelper.clearProgress(app) },
                )
            }
        },
    )

    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val chatsState by viewModel.chatsState.collectAsStateWithLifecycle()
    val tasksState by viewModel.tasksState.collectAsStateWithLifecycle()
    val automationsState by viewModel.automationsState.collectAsStateWithLifecycle()
    val learnedState by viewModel.learnedTasksState.collectAsStateWithLifecycle()
    val memoriesState by viewModel.memoriesState.collectAsStateWithLifecycle()
    val miniAppsState by viewModel.miniAppsState.collectAsStateWithLifecycle()
    val filesState by viewModel.filesState.collectAsStateWithLifecycle()
    val localPrefs by viewModel.localPrefs.collectAsStateWithLifecycle()
    val activeChatId by viewModel.activeChatId.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val agentStatus by viewModel.agentStatus.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val snackbarMsg by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val openMiniApp by viewModel.pendingMiniAppToOpen.collectAsStateWithLifecycle()
    val pendingSendText by viewModel.pendingSendText.collectAsStateWithLifecycle()
    val pendingSendCountdown by viewModel.pendingSendCountdown.collectAsStateWithLifecycle()
    val aiBrainSnapshot by viewModel.aiBrainSnapshot.collectAsStateWithLifecycle()
    val aiUsageRecords by viewModel.aiUsageRecords.collectAsStateWithLifecycle()
    val aiDiagnostics by viewModel.aiDiagnostics.collectAsStateWithLifecycle()
    val pendingReplyConfirm by viewModel.pendingReplyConfirm.collectAsStateWithLifecycle()
    val pendingDeleteConfirm by viewModel.pendingDeleteConfirm.collectAsStateWithLifecycle()
    val availableVoices by viewModel.availableVoices.collectAsStateWithLifecycle()
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val smartTriggers by viewModel.smartTriggers.collectAsStateWithLifecycle()
    val dailyActivity by viewModel.dailyActivity.collectAsStateWithLifecycle()
    val screenReaderPayload by viewModel.screenReaderPayload.collectAsStateWithLifecycle()
    val screenReaderLoading by viewModel.screenReaderLoading.collectAsStateWithLifecycle()
    val screenReaderNeedsA11y by viewModel.screenReaderNeedsA11y.collectAsStateWithLifecycle()
    val wakeWordRunning by WakeWordService.running.collectAsStateWithLifecycle()
    val wakeWordPaused by WakeWordService.paused.collectAsStateWithLifecycle()
    val isRecordingTask by SaarthiAccessibilityService.isRecording.collectAsStateWithLifecycle()

    val profile = (profileState as? UiState.Success)?.data
    val chats = (chatsState as? UiState.Success)?.data.orEmpty()
    val tasks = (tasksState as? UiState.Success)?.data.orEmpty()
    val automations = (automationsState as? UiState.Success)?.data.orEmpty()
    val learned = (learnedState as? UiState.Success)?.data.orEmpty()
    val memories = (memoriesState as? UiState.Success)?.data.orEmpty()
    val miniApps = (miniAppsState as? UiState.Success)?.data.orEmpty()
    val files = (filesState as? UiState.Success)?.data.orEmpty()

    val lang = AppLanguage.fromCode(profile?.language ?: localPrefs.language)
    val strings = remember(lang) { stringsFor(lang) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }

    var destination by remember { mutableStateOf(AppDestination.CHAT) }
    var showAutoReplySheet by remember { mutableStateOf(false) }
    var showPlanDialog by remember { mutableStateOf(false) }
    var showWhatsNewDialog by remember { mutableStateOf(false) }
    var showSaveRecordedDialog by remember { mutableStateOf(false) }
    var recordedTaskName by remember { mutableStateOf("") }

    LaunchedEffect(snackbarMsg) {
        snackbarMsg?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearSnackbar()
        }
    }

    LaunchedEffect(voiceState.error) {
        voiceState.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearVoiceError()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeTick by remember { mutableStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Register Wi-Fi trigger callback (zero location permission required)
    DisposableEffect(Unit) {
        SmartTriggerMonitor.registerWifiMonitor(context)
        onDispose { SmartTriggerMonitor.unregisterWifiMonitor(context) }
    }

    // Keep persistent floating bubble running whenever enabled and permitted.
    LaunchedEffect(localPrefs.floatingMomoEnabled, resumeTick) {
        if (localPrefs.floatingMomoEnabled && PermissionUtils.isOverlayEnabled(context)) {
            FloatingMomoService.showPersistent(context)
        } else if (!localPrefs.floatingMomoEnabled) {
            FloatingMomoService.stop(context)
        }
    }

    // Keep daily 9 PM recap scheduled when enabled
    LaunchedEffect(localPrefs.dailyRecapEnabled, localPrefs.dailyRecapHour, localPrefs.dailyRecapMinute) {
        if (localPrefs.dailyRecapEnabled) {
            DailyRecapScheduler.schedule(context, localPrefs.dailyRecapHour, localPrefs.dailyRecapMinute)
        } else {
            DailyRecapScheduler.cancel(context)
        }
    }

    val wakeMicPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            WakeWordService.start(context)
            viewModel.showMessage("Hey Momo listener started.")
        } else {
            viewModel.setWakeWord(false, null)
            viewModel.showMessage("Microphone permission is needed for Hey Momo.")
        }
    }

    // Keep Hey Momo foreground service aligned with toggle
    LaunchedEffect(localPrefs.wakeWordEnabled, resumeTick) {
        if (localPrefs.wakeWordEnabled) {
            if (PermissionUtils.isMicGranted(context)) {
                if (!WakeWordService.running.value) WakeWordService.start(context)
            }
        } else {
            WakeWordService.stop(context)
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            destination = AppDestination.CHAT
            viewModel.startVoiceInput { spoken ->
                viewModel.queueOrSendMessage(spoken, fromVoice = true)
            }
        }
    }

    var lastHandledVoiceTrigger by remember { mutableStateOf(0) }
    LaunchedEffect(voiceTriggerCount) {
        if (voiceTriggerCount > lastHandledVoiceTrigger) {
            lastHandledVoiceTrigger = voiceTriggerCount
            destination = AppDestination.CHAT
            if (PermissionUtils.isMicGranted(context)) {
                viewModel.startVoiceInput { spoken ->
                    viewModel.queueOrSendMessage(spoken, fromVoice = true)
                }
            } else {
                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    LaunchedEffect(wakeCommand) {
        wakeCommand?.let { (_, cmd) ->
            destination = AppDestination.CHAT
            viewModel.queueOrSendMessage(cmd, fromVoice = true)
            onWakeCommandHandled()
        }
    }

    LaunchedEffect(replyPreview) {
        replyPreview?.let { req ->
            destination = AppDestination.CHAT
            viewModel.openAutoReplyPreviewFromNotification(req.ref, req.tone, autoDictate = req.autoDictate)
            onReplyPreviewHandled()
        }
    }

    LaunchedEffect(explainTrigger) {
        explainTrigger?.let { (_, needsA11y) ->
            val pending = ScreenReaderAnalyzer.consumePending()
                ?: ScreenReaderPayload(appPackage = "", rawText = "", pausedForSafety = false)
            viewModel.openScreenReader(pending, needsA11y)
            onExplainHandled()
        }
    }

    var lastHandledRecordedSave by remember { mutableStateOf(0) }
    LaunchedEffect(recordedSaveCount) {
        if (recordedSaveCount > lastHandledRecordedSave) {
            lastHandledRecordedSave = recordedSaveCount
            recordedTaskName = ""
            showSaveRecordedDialog = true
        }
    }

    var lastHandledOpenRoutines by remember { mutableStateOf(0) }
    LaunchedEffect(openRoutinesCount) {
        if (openRoutinesCount > lastHandledOpenRoutines) {
            lastHandledOpenRoutines = openRoutinesCount
            destination = AppDestination.TASKS
        }
    }

    var lastHandledOpenRecap by remember { mutableStateOf(0) }
    LaunchedEffect(openRecapCount) {
        if (openRecapCount > lastHandledOpenRecap) {
            lastHandledOpenRecap = openRecapCount
            viewModel.refreshLocalStores()
            showPlanDialog = true
        }
    }

    LaunchedEffect(runRoutine) {
        runRoutine?.let { (_, routineId) ->
            destination = AppDestination.TASKS
            viewModel.runRoutineById(routineId)
            onRunRoutineHandled()
        }
    }

    // Real accelerometer Shake-to-talk integration
    DisposableEffect(localPrefs.shakeEnabled, localPrefs.shakeStrength, localPrefs.shakeVibrate) {
        var detector: ShakeDetector? = null
        if (localPrefs.shakeEnabled) {
            detector = ShakeDetector(
                context = context,
                strength = localPrefs.shakeStrength,
                vibrate = localPrefs.shakeVibrate,
                onShake = {
                    destination = AppDestination.CHAT
                    viewModel.startVoiceInput { spoken ->
                        viewModel.queueOrSendMessage(spoken, fromVoice = true)
                    }
                },
            ).apply { start() }
        }
        onDispose { detector?.stop() }
    }

    // Show first-run onboarding once if profile loaded and not yet completed
    if (profile != null && !profile.onboardingCompleted) {
        Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            OnboardingFlow(
                initialAssistantName = profile.assistantName,
                initialLanguage = profile.language,
                onLanguageSelected = { viewModel.updateLanguage(it) },
                onComplete = { chosenName, _ ->
                    val fields = mutableMapOf<String, Any?>(
                        "assistantName" to chosenName,
                        "onboardingCompleted" to true,
                    )
                    viewModel.updateProfileField(fields)
                },
            )
        }
        return
    }

    if (destination != AppDestination.CHAT) {
        BackHandler { destination = AppDestination.CHAT }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            SaarthiDrawerContent(
                assistantName = profile?.assistantName?.ifBlank { "Momo" } ?: "Momo",
                statusLabel = if (agentStatus.running) strings.statusWorking else strings.statusOnline,
                strings = strings,
                currentDestination = destination,
                chats = chats,
                activeChatId = activeChatId,
                onNavigate = {
                    destination = it
                    scope.launch { drawerState.close() }
                },
                onNewChat = {
                    viewModel.startNewChat()
                    destination = AppDestination.CHAT
                    scope.launch { drawerState.close() }
                },
                onSelectChat = { id ->
                    viewModel.selectChat(id)
                    destination = AppDestination.CHAT
                    scope.launch { drawerState.close() }
                },
                onRenameChat = viewModel::renameChat,
                onTogglePinChat = viewModel::togglePinChat,
                onDeleteChat = viewModel::deleteChat,
                onOpenAutoReply = {
                    scope.launch { drawerState.close() }
                    showAutoReplySheet = true
                },
                onOpenWhatsNew = {
                    scope.launch { drawerState.close() }
                    showWhatsNewDialog = true
                },
            )
        },
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
        ) { _ ->
            when (destination) {
                AppDestination.CHAT -> ChatScreen(
                    profile = profile,
                    strings = strings,
                    messages = messages,
                    agentStatus = agentStatus,
                    voiceState = voiceState,
                    pendingSendText = pendingSendText,
                    pendingSendCountdown = pendingSendCountdown,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onOpenPlanDialog = { showPlanDialog = true },
                    onSendMessage = { txt, reply, bmp, label -> viewModel.queueOrSendMessage(txt, reply, bmp, label) },
                    onCancelPendingSend = viewModel::cancelPendingSend,
                    onSendPendingNow = viewModel::sendPendingImmediately,
                    onStopTask = viewModel::stopRunningTask,
                    onStartVoice = {
                        viewModel.startVoiceInput { spoken -> viewModel.queueOrSendMessage(spoken, fromVoice = true) }
                    },
                    onStopVoice = viewModel::stopVoiceInput,
                    onSpeakText = viewModel::speakText,
                    onPhotoAdded = viewModel::addPhotoFileRecord,
                    onOpenMiniApps = { destination = AppDestination.FILES },
                    onOpenPermissions = { destination = AppDestination.PERMISSIONS },
                    autoSpeakEnabled = localPrefs.autoSpeakReplies,
                    onToggleAutoSpeak = viewModel::setAutoSpeakReplies,
                    onStopSpeaking = viewModel::stopSpeaking,
                )

                AppDestination.AI_BRAIN -> AIBrainHostScreen(
                    snapshot = aiBrainSnapshot,
                    usageRecords = aiUsageRecords,
                    diagnostics = aiDiagnostics,
                    onBack = { destination = AppDestination.CHAT },
                    onAutoConfigure = viewModel::runAutoConfigure,
                    onScanProviders = viewModel::scanAndDiscoverAllModels,
                    onDiscoverModelsFor = viewModel::discoverModelsFor,
                    onTestProvider = viewModel::testProvider,
                    onTestAll = viewModel::testAllProviders,
                    onSaveProviderConfig = viewModel::saveProviderConfig,
                    onRemoveProviderKey = viewModel::removeProviderKey,
                    onSetProviderEnabled = viewModel::setProviderEnabled,
                    onSelectModel = viewModel::selectBrainModel,
                    onUpdatePolicy = viewModel::updateRoutingPolicy,
                    onRefreshDiagnostics = viewModel::refreshDiagnostics,
                    onClearUsage = viewModel::clearAiUsage,
                    onClearLogs = viewModel::clearAiLogs,
                )

                AppDestination.TASKS -> TasksScreen(
                    assistantName = profile?.assistantName?.ifBlank { "Momo" } ?: "Momo",
                    tasks = tasks,
                    learnedTasks = learned,
                    routines = routines,
                    activeRuleCount = automations.count { it.active },
                    autoReplyActive = localPrefs.autoReplyActive,
                    autoReplyTarget = localPrefs.autoReplyTarget,
                    isRecordingTask = isRecordingTask,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onOpenAutoReply = { showAutoReplySheet = true },
                    onOpenAutomations = { destination = AppDestination.AUTOMATIONS },
                    onRunTaskNow = { instr ->
                        destination = AppDestination.CHAT
                        viewModel.queueOrSendMessage(instr)
                    },
                    onRunRoutine = { r -> viewModel.runRoutine(r) },
                    onAddRoutine = viewModel::addRoutine,
                    onDeleteRoutine = viewModel::deleteRoutine,
                    onStartRecordTask = {
                        if (isRecordingTask) {
                            SaarthiAccessibilityService.stopRecording()
                            FloatingMomoService.stopRecordingOverlay(context)
                            recordedTaskName = ""
                            showSaveRecordedDialog = true
                        } else if (SaarthiAccessibilityService.instance == null) {
                            destination = AppDestination.PERMISSIONS
                            viewModel.showMessage("Enable Screen access first to record taps.")
                        } else {
                            SaarthiAccessibilityService.startRecording()
                            FloatingMomoService.startRecordingOverlay(context)
                            viewModel.showMessage("Recording started — switch to an app, perform steps, then tap Save.")
                        }
                    },
                    onAddTask = viewModel::createScheduledTask,
                    onAddSmartReminder = viewModel::createSmartReminder,
                    onDeleteTask = viewModel::deleteTask,
                    onDeleteLearnedTask = viewModel::deleteLearnedTask,
                )

                AppDestination.AUTOMATIONS -> AutomationsScreen(
                    rules = automations,
                    smartTriggers = smartTriggers,
                    routines = routines,
                    taskerBridgeEnabled = localPrefs.taskerBridgeEnabled,
                    onBack = { destination = AppDestination.TASKS },
                    onToggleRule = viewModel::toggleAutomation,
                    onDeleteRule = viewModel::deleteAutomation,
                    onCreateFromSentence = viewModel::createRuleFromSentence,
                    onAddManualRule = { name, app, kw, action ->
                        viewModel.addAutomationRule(name, app, null, kw, "every_day", action, "every_time")
                    },
                    onAddSmartTrigger = viewModel::addSmartTrigger,
                    onToggleSmartTrigger = viewModel::toggleSmartTrigger,
                    onDeleteSmartTrigger = viewModel::deleteSmartTrigger,
                    onSetTaskerBridge = viewModel::setTaskerBridge,
                )

                AppDestination.FILES -> FilesScreen(
                    files = files,
                    miniApps = miniApps,
                    openMiniApp = openMiniApp,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onAddPhoto = viewModel::addPhotoFileRecord,
                    onOpenMiniApp = viewModel::openMiniApp,
                    onCloseMiniApp = viewModel::closeMiniApp,
                    onDeleteMiniApp = viewModel::deleteMiniApp,
                    onDeleteFile = viewModel::deleteFile,
                )

                AppDestination.SETTINGS -> SettingsScreen(
                    profile = profile,
                    localPrefs = localPrefs,
                    memories = memories,
                    learnedTasks = learned,
                    getSecret = viewModel::getSecret,
                    onSaveSecret = viewModel::saveSecret,
                    onBack = { destination = AppDestination.CHAT },
                    onUpdateTheme = viewModel::updateTheme,
                    onUpdateLanguage = viewModel::updateLanguage,
                    onUpdateProfile = viewModel::updateProfileField,
                    onSetShake = viewModel::setShake,
                    onSetWakeWord = { enabled, profileName ->
                        viewModel.setWakeWord(enabled, profileName)
                        if (enabled) {
                            if (PermissionUtils.isMicGranted(context)) {
                                WakeWordService.start(context)
                            } else {
                                wakeMicPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        } else {
                            WakeWordService.stop(context)
                        }
                    },
                    onSetQuietNights = viewModel::setQuietNights,
                    onSetFloatingMomo = { enabled ->
                        viewModel.setFloatingMomo(enabled)
                        if (enabled) {
                            if (PermissionUtils.isOverlayEnabled(context)) {
                                FloatingMomoService.showPersistent(context)
                                viewModel.showMessage("Floating Momo is active over other apps.")
                            } else {
                                PermissionUtils.openSystemSetting(context, "open_overlay")
                                viewModel.showMessage("Allow 'Display over other apps' to turn on the floating icon.")
                            }
                        } else {
                            FloatingMomoService.stop(context)
                        }
                    },
                    onSetUseCustomEndpoint = viewModel::setUseCustomEndpoint,
                    onTestVoice = { viewModel.speakText("Hello! I am ${profile?.assistantName ?: "Momo"}, ready to help on your phone.") },
                    onOpenPermissions = { destination = AppDestination.PERMISSIONS },
                    onOpenPlan = {
                        viewModel.refreshLocalStores()
                        showPlanDialog = true
                    },
                    onSaveMemory = viewModel::saveMemory,
                    onDeleteMemory = viewModel::deleteMemory,
                    onDeleteLearnedTask = viewModel::deleteLearnedTask,
                    onOpenAiBrain = { destination = AppDestination.AI_BRAIN },
                    availableVoices = availableVoices,
                    onRefreshVoices = viewModel::refreshVoices,
                    onSelectVoice = { id -> viewModel.setSelectedVoice(id, preview = true) },
                    onSetSpeechRate = viewModel::setTtsSpeechRate,
                    onSetPitch = viewModel::setTtsPitch,
                    onSetAutoSpeakReplies = viewModel::setAutoSpeakReplies,
                    onSetHandsFreeVoiceLoop = viewModel::setHandsFreeVoiceLoop,
                    onSetMomoAccentTheme = viewModel::setMomoAccentTheme,
                    wakeWordRunning = wakeWordRunning,
                    wakeWordPaused = wakeWordPaused,
                    onToggleWakeWordPause = {
                        if (wakeWordPaused) {
                            WakeWordService.resume(context)
                            viewModel.setWakeWordPaused(false)
                        } else {
                            WakeWordService.pause(context)
                            viewModel.setWakeWordPaused(true)
                        }
                    },
                    onSetVoiceReadMessages = viewModel::setVoiceReadMessages,
                    onSetDailyRecap = viewModel::setDailyRecap,
                    onPreviewDailyRecap = {
                        context.sendBroadcast(
                            Intent(context, DailyRecapReceiver::class.java).apply {
                                putExtra(DailyRecapReceiver.EXTRA_IS_PREVIEW, true)
                            }
                        )
                        viewModel.showMessage("Daily Recap notification sent.")
                    },
                )

                AppDestination.PERMISSIONS -> PermissionsScreen(
                    onBack = { destination = AppDestination.SETTINGS },
                )
            }
        }
    }

    if (showAutoReplySheet) {
        AutoReplySheet(
            active = localPrefs.autoReplyActive,
            initialApp = localPrefs.autoReplyApp,
            initialTarget = localPrefs.autoReplyTarget,
            initialTone = localPrefs.autoReplyTone,
            initialDuration = localPrefs.autoReplyDuration,
            onDismiss = { showAutoReplySheet = false },
            onSave = viewModel::setAutoReply,
        )
    }

    if (showPlanDialog) {
        val used = profile?.monthlyPoolUsed ?: 0L
        AlertDialog(
            onDismissRequest = { showPlanDialog = false },
            title = { Text("Daily Recap & Streak") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(dailyActivity.summarySentence(), style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Tasks: ${dailyActivity.tasksCompleted} • Routines: ${dailyActivity.routinesRun} • Reminders: ${dailyActivity.remindersDone} • Screens: ${dailyActivity.screenExplains}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (dailyActivity.highlights.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text("Recent highlights", style = MaterialTheme.typography.labelMedium)
                        dailyActivity.highlights.take(5).forEach { hl ->
                            Text("• $hl", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Daily streak: ${profile?.streakDays ?: 1L} day(s)", style = MaterialTheme.typography.bodyMedium)
                    Text("All features unlocked — no subscription required.", style = MaterialTheme.typography.bodySmall)
                    if (used > 0L) {
                        Text("AI activity: $used tokens processed", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showPlanDialog = false }) { Text("Done") }
            },
        )
    }

    if (showSaveRecordedDialog) {
        AlertDialog(
            onDismissRequest = {
                showSaveRecordedDialog = false
                viewModel.discardRecordedTask()
            },
            title = { Text("Save Recorded Task") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Give this recorded workflow a name to replay it with one tap from Tasks.")
                    OutlinedTextField(
                        value = recordedTaskName,
                        onValueChange = { recordedTaskName = it },
                        label = { Text("Task name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("recorded_task_name_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveRecordedTask(recordedTaskName)
                        showSaveRecordedDialog = false
                    },
                    modifier = Modifier.testTag("save_recorded_task_confirm"),
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showSaveRecordedDialog = false
                        viewModel.discardRecordedTask()
                    }
                ) { Text("Discard") }
            },
        )
    }

    screenReaderPayload?.let { payload ->
        ScreenReaderSheet(
            payload = payload,
            isLoading = screenReaderLoading,
            needsAccessibility = screenReaderNeedsA11y,
            onDismiss = viewModel::dismissScreenReader,
            onRequestTranslate = viewModel::translateScreenReader,
            onOpenAccessibility = {
                viewModel.dismissScreenReader()
                destination = AppDestination.PERMISSIONS
            },
            onCopied = { msg -> viewModel.showMessage(msg) },
        )
    }

    if (showWhatsNewDialog) {
        AlertDialog(
            onDismissRequest = { showWhatsNewDialog = false },
            title = { Text("What's new in Saarthi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("• Hands-free \"Hey Momo\" foreground wake word with Pause/Resume.")
                    Text("• One-tap Routines (Morning, Work, Sleep + custom builder).")
                    Text("• Smart Screen Reader: summarize & translate any screen with Copy chips.")
                    Text("• Live Step-by-Step Overlay Mini-Bar with Pause & Stop.")
                    Text("• Show Momo Once visual task recorder & natural-language recurring reminders.")
                    Text("• Charging, Wi-Fi & Bluetooth Smart Triggers (no GPS required).")
                    Text("• Voice Reply Summaries, Momo Studio (4 accents + 7 moods), 9 PM Recap & 4x2 Widget!")
                }
            },
            confirmButton = {
                Button(onClick = { showWhatsNewDialog = false }) { Text("Got it") }
            },
        )
    }

    pendingReplyConfirm?.let { pending ->
        AlertDialog(
            modifier = Modifier.testTag("confirm_reply_dialog"),
            onDismissRequest = viewModel::cancelPendingReply,
            title = { Text("Confirm quick reply") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "${pending.appName} • ${pending.senderTitle}",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (pending.originalPreview.isNotBlank()) {
                        Text(
                            "Message: ${pending.originalPreview}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Your reply:",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Text(
                        pending.replyText,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                Button(
                    modifier = Modifier.testTag("confirm_reply_send_button"),
                    onClick = viewModel::confirmPendingReply,
                ) { Text("Send Reply") }
            },
            dismissButton = {
                TextButton(
                    modifier = Modifier.testTag("confirm_reply_cancel_button"),
                    onClick = viewModel::cancelPendingReply,
                ) { Text("Cancel") }
            },
        )
    }

    pendingDeleteConfirm?.let { pending ->
        AlertDialog(
            modifier = Modifier.testTag("confirm_delete_dialog"),
            onDismissRequest = viewModel::cancelPendingDelete,
            title = { Text("Confirm delete") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Delete this ${pending.kind}?",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        pending.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    modifier = Modifier.testTag("confirm_delete_confirm_button"),
                    onClick = viewModel::confirmPendingDelete,
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(
                    modifier = Modifier.testTag("confirm_delete_cancel_button"),
                    onClick = viewModel::cancelPendingDelete,
                ) { Text("Keep it") }
            },
        )
    }
}
