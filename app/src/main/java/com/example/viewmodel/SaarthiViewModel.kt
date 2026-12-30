package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.agent.AgentTools
import com.example.agent.AiAgentEngine
import com.example.agent.AutonomousTaskRunner
import com.example.agent.SafetyGuard
import com.example.ai.brain.AIBrainManager
import com.example.ai.database.AIUsageEntity
import com.example.ai.models.AIBrainSnapshot
import com.example.ai.models.ConversationTurn
import com.example.ai.models.ProviderDiagnostic
import com.example.ai.models.ProviderId
import com.example.ai.models.RoutingPolicy
import com.example.data.firebase.AutomationRuleDoc
import com.example.data.firebase.ChatMessage
import com.example.data.firebase.ChatThread
import com.example.data.firebase.FileEntryDoc
import com.example.data.firebase.LearnedTaskDoc
import com.example.data.firebase.MemoryEntryDoc
import com.example.data.firebase.MiniAppDoc
import com.example.data.firebase.SaarthiRepository
import com.example.data.firebase.ScheduledTaskDoc
import com.example.data.firebase.UserProfile
import com.example.data.local.DailyActivitySnapshot
import com.example.data.local.DailyActivityStore
import com.example.data.local.RecordedTaskStore
import com.example.data.local.RoutineRecord
import com.example.data.local.RoutineStep
import com.example.data.local.RoutineStore
import com.example.data.local.SmartTriggerRecord
import com.example.data.local.SmartTriggerStore
import com.example.data.prefs.AppPreferences
import com.example.data.prefs.LocalPrefsState
import com.example.data.security.SecureKeyStore
import com.example.services.DailyRecapScheduler
import com.example.services.FloatingMomoService
import com.example.services.SaarthiNotificationListener
import com.example.services.SaarthiWidgetProvider
import com.example.services.ScreenReaderPayload
import com.example.services.SmartReminderParser
import com.example.services.SmartTriggerBus
import com.example.services.TaskControlBus
import com.example.services.TtsVoiceOption
import com.example.services.VoiceEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class AppDestination {
    CHAT,
    AI_BRAIN,
    TASKS,
    AUTOMATIONS,
    FILES,
    SETTINGS,
    PERMISSIONS,
}

data class AgentRunStatus(
    val running: Boolean = false,
    val label: String = "",
    val stepsCompleted: Int = 0,
)

data class PendingNotificationReply(
    val notificationId: String,
    val appName: String,
    val senderTitle: String,
    val originalPreview: String,
    val replyText: String,
    val chatId: String,
    val assistantMsgId: String,
    val executedSteps: List<String>,
)

data class PendingDeleteConfirm(
    val kind: String, // "memory" | "task" | "automation"
    val itemId: String,
    val label: String,
    val chatId: String,
    val assistantMsgId: String,
    val executedSteps: List<String>,
)

class SaarthiViewModel(
    private val repository: SaarthiRepository,
    private val preferences: AppPreferences,
    private val keyStore: SecureKeyStore,
    private val agentTools: AgentTools,
    private val aiEngine: AiAgentEngine,
    private val voiceEngine: VoiceEngine,
    private val currentUserId: String,
    private val displayName: String,
    val brainManager: AIBrainManager? = null,
    private val appContext: Context? = null,
    private val onOverlayStatus: (String?) -> Unit = {},
    private val onOverlayProgress: (String, Int, Int) -> Unit = { status, _, _ -> onOverlayStatus(status) },
    private val onScheduleAlarm: (String, String, Long) -> Unit = { _, _, _ -> },
    private val onScheduleSmartAlarm: (String, String, Long, String, Int) -> Unit = { id, instr, ms, _, _ ->
        onScheduleAlarm(id, instr, ms)
    },
    private val onCancelAlarm: (String) -> Unit = {},
    private val onTaskStarted: (String) -> Unit = {},
    private val onTaskProgress: (Int, Int, String) -> Unit = { _, _, _ -> },
    private val onTaskFinished: (String, String) -> Unit = { _, _ -> },
    private val onClearTaskProgress: () -> Unit = {},
) : ViewModel() {

    private fun <T> unwrapFirestoreErrors(tag: String, label: String, flow: kotlinx.coroutines.flow.Flow<T>): StateFlow<UiState<T>> =
        flow
            .map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(tag, "Error observing local $label", error)
                emit(UiState.Error(error.message ?: "Failed to load $label"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000L),
                initialValue = UiState.Loading,
            )

    val profileState: StateFlow<UiState<UserProfile?>> =
        unwrapFirestoreErrors(TAG, "profile", repository.observeProfile(currentUserId))

    val chatsState: StateFlow<UiState<List<ChatThread>>> =
        unwrapFirestoreErrors(TAG, "chats", repository.observeChats(currentUserId))

    val tasksState: StateFlow<UiState<List<ScheduledTaskDoc>>> =
        unwrapFirestoreErrors(TAG, "tasks", repository.observeTasks(currentUserId))

    val automationsState: StateFlow<UiState<List<AutomationRuleDoc>>> =
        unwrapFirestoreErrors(TAG, "automations", repository.observeAutomations(currentUserId))

    val learnedTasksState: StateFlow<UiState<List<LearnedTaskDoc>>> =
        unwrapFirestoreErrors(TAG, "learned_tasks", repository.observeLearnedTasks(currentUserId))

    val memoriesState: StateFlow<UiState<List<MemoryEntryDoc>>> =
        unwrapFirestoreErrors(TAG, "memories", repository.observeMemories(currentUserId))

    val miniAppsState: StateFlow<UiState<List<MiniAppDoc>>> =
        unwrapFirestoreErrors(TAG, "mini_apps", repository.observeMiniApps(currentUserId))

    val filesState: StateFlow<UiState<List<FileEntryDoc>>> =
        unwrapFirestoreErrors(TAG, "files", repository.observeFiles(currentUserId))

    val localPrefs: StateFlow<LocalPrefsState> =
        preferences.stateFlow.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), LocalPrefsState())

    private val _activeChatId = MutableStateFlow<String?>(null)
    val activeChatId: StateFlow<String?> = _activeChatId.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _agentStatus = MutableStateFlow(AgentRunStatus())
    val agentStatus: StateFlow<AgentRunStatus> = _agentStatus.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _pendingMiniAppToOpen = MutableStateFlow<MiniAppDoc?>(null)
    val pendingMiniAppToOpen: StateFlow<MiniAppDoc?> = _pendingMiniAppToOpen.asStateFlow()

    private val _pendingSendText = MutableStateFlow<String?>(null)
    val pendingSendText: StateFlow<String?> = _pendingSendText.asStateFlow()

    private val _pendingSendCountdown = MutableStateFlow(0)
    val pendingSendCountdown: StateFlow<Int> = _pendingSendCountdown.asStateFlow()

    private val _pendingReplyConfirm = MutableStateFlow<PendingNotificationReply?>(null)
    val pendingReplyConfirm: StateFlow<PendingNotificationReply?> = _pendingReplyConfirm.asStateFlow()

    private val _pendingDeleteConfirm = MutableStateFlow<PendingDeleteConfirm?>(null)
    val pendingDeleteConfirm: StateFlow<PendingDeleteConfirm?> = _pendingDeleteConfirm.asStateFlow()

    private val _routines = MutableStateFlow<List<RoutineRecord>>(emptyList())
    val routines: StateFlow<List<RoutineRecord>> = _routines.asStateFlow()

    private val _smartTriggers = MutableStateFlow<List<SmartTriggerRecord>>(emptyList())
    val smartTriggers: StateFlow<List<SmartTriggerRecord>> = _smartTriggers.asStateFlow()

    private val _dailyActivity = MutableStateFlow(DailyActivitySnapshot(dateKey = DailyActivityStore.todayKey()))
    val dailyActivity: StateFlow<DailyActivitySnapshot> = _dailyActivity.asStateFlow()

    private val _screenReaderPayload = MutableStateFlow<ScreenReaderPayload?>(null)
    val screenReaderPayload: StateFlow<ScreenReaderPayload?> = _screenReaderPayload.asStateFlow()

    private val _screenReaderLoading = MutableStateFlow(false)
    val screenReaderLoading: StateFlow<Boolean> = _screenReaderLoading.asStateFlow()

    private val _screenReaderNeedsA11y = MutableStateFlow(false)
    val screenReaderNeedsA11y: StateFlow<Boolean> = _screenReaderNeedsA11y.asStateFlow()

    val availableVoices: StateFlow<List<TtsVoiceOption>> = voiceEngine.availableVoices

    private var messagesJob: Job? = null
    private var agentJob: Job? = null
    private var undoJob: Job? = null

    val aiBrainSnapshot: StateFlow<AIBrainSnapshot> =
        brainManager?.snapshotFlow?.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = AIBrainSnapshot(),
        ) ?: MutableStateFlow(AIBrainSnapshot())

    val aiUsageRecords: StateFlow<List<AIUsageEntity>> =
        brainManager?.repository?.observeUsageRecords()?.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList(),
        ) ?: MutableStateFlow(emptyList())

    private val _aiDiagnostics = MutableStateFlow<List<ProviderDiagnostic>>(emptyList())
    val aiDiagnostics: StateFlow<List<ProviderDiagnostic>> = _aiDiagnostics.asStateFlow()

    val voiceState = voiceEngine.state

    init {
        viewModelScope.launch {
            repository.ensureProfile(currentUserId, displayName)
        }
        viewModelScope.launch {
            brainManager?.initialize()
            brainManager?.let { _aiDiagnostics.value = it.getDiagnostics() }
        }
        viewModelScope.launch {
            chatsState.collect { st ->
                if (st is UiState.Success && _activeChatId.value == null && st.data.isNotEmpty()) {
                    selectChat(st.data.first().id)
                }
            }
        }
        viewModelScope.launch {
            localPrefs.collect { p ->
                voiceEngine.applyVoiceSettings(
                    voiceId = p.selectedVoiceName,
                    speechRate = p.ttsSpeechRate,
                    pitch = p.ttsPitch,
                )
            }
        }
        viewModelScope.launch {
            TaskControlBus.stopEvents.collect {
                if (_agentStatus.value.running || agentJob?.isActive == true) {
                    stopRunningTask()
                    _snackbarMessage.value = "Task stopped."
                }
            }
        }
        viewModelScope.launch {
            SmartTriggerBus.events.collect {
                appContext?.let { ctx -> _smartTriggers.value = SmartTriggerStore.loadAll(ctx) }
            }
        }
        refreshLocalStores()
    }

    fun selectChat(chatId: String) {
        if (_activeChatId.value == chatId && messagesJob != null) return
        _activeChatId.value = chatId
        messagesJob?.cancel()
        messagesJob = viewModelScope.launch {
            repository.observeMessages(currentUserId, chatId)
                .catch { error ->
                    if (error is CancellationException) throw error
                    _snackbarMessage.value = error.message ?: "Could not load messages."
                }
                .collect { list ->
                    _messages.value = list
                }
        }
    }

    fun startNewChat() {
        _activeChatId.value = null
        messagesJob?.cancel()
        messagesJob = null
        _messages.value = emptyList()
    }

    fun renameChat(chatId: String, title: String) = viewModelScope.launch {
        repository.updateChat(chatId, title = title)
    }

    fun togglePinChat(chatId: String, pinned: Boolean) = viewModelScope.launch {
        repository.updateChat(chatId, pinned = !pinned)
    }

    fun deleteChat(chatId: String) = viewModelScope.launch {
        repository.deleteChat(chatId)
        if (_activeChatId.value == chatId) startNewChat()
    }

    fun queueOrSendMessage(
        text: String,
        replyToText: String? = null,
        attachedBitmap: Bitmap? = null,
        attachmentLabel: String? = null,
        fromVoice: Boolean = false,
    ) {
        val clean = text.trim()
        if (clean.isEmpty() && attachedBitmap == null) return
        val profile = (profileState.value as? UiState.Success)?.data
        val useUndo = !fromVoice && profile?.undoSendEnabled == true && attachedBitmap == null

        if (useUndo) {
            undoJob?.cancel()
            _pendingSendText.value = clean
            undoJob = viewModelScope.launch {
                for (sec in 5 downTo 1) {
                    _pendingSendCountdown.value = sec
                    delay(1000L)
                }
                _pendingSendCountdown.value = 0
                val ready = _pendingSendText.value
                _pendingSendText.value = null
                if (!ready.isNullOrBlank()) {
                    executeSendMessage(ready, replyToText, null, attachmentLabel, fromVoice = false)
                }
            }
        } else {
            executeSendMessage(clean, replyToText, attachedBitmap, attachmentLabel, fromVoice = fromVoice)
        }
    }

    fun cancelPendingSend() {
        undoJob?.cancel()
        _pendingSendCountdown.value = 0
        _pendingSendText.value = null
        _snackbarMessage.value = "Send cancelled."
    }

    fun sendPendingImmediately() {
        val ready = _pendingSendText.value ?: return
        undoJob?.cancel()
        _pendingSendCountdown.value = 0
        _pendingSendText.value = null
        executeSendMessage(ready, null, null, null, fromVoice = false)
    }

    private fun executeSendMessage(
        text: String,
        replyToText: String?,
        attachedBitmap: Bitmap?,
        attachmentLabel: String?,
        fromVoice: Boolean = false,
    ) {
        if (agentJob?.isActive == true) {
            agentJob?.cancel()
        }
        agentJob = viewModelScope.launch {
            val profile = (profileState.value as? UiState.Success)?.data
            val assistantName = profile?.assistantName?.ifBlank { "Momo" } ?: "Momo"
            val lang = profile?.language ?: localPrefs.value.language

            // Ensure chat thread exists
            val chatId = _activeChatId.value ?: run {
                val created = repository.createChat(title = text.take(40).ifBlank { "Photo chat" })
                val id = created.getOrElse {
                    _snackbarMessage.value = it.localizedMessage ?: "Failed to create chat."
                    return@launch
                }
                selectChat(id)
                id
            }

            val isFirstMessage = _messages.value.isEmpty()
            repository.addMessage(
                chatId = chatId,
                role = "user",
                content = text.ifBlank { "Analyze this photo" },
                status = "done",
                replyToText = replyToText,
                attachmentLabel = attachmentLabel,
                updateChatTitle = if (isFirstMessage) text.take(42).ifBlank { "Photo chat" } else null,
            )

            _agentStatus.value = AgentRunStatus(running = true, label = "Thinking…", stepsCompleted = 0)
            if (localPrefs.value.floatingMomoEnabled) {
                onOverlayStatus("$assistantName: Thinking…")
            }

            val placeholderRes = repository.addMessage(
                chatId = chatId,
                role = "assistant",
                content = "Thinking…",
                status = "thinking",
            )
            val assistantMsgId = placeholderRes.getOrNull() ?: run {
                _agentStatus.value = AgentRunStatus()
                onOverlayStatus(null)
                return@launch
            }

            try {
                val conversationTurns = _messages.value
                    .filter { it.status == "done" && it.content.isNotBlank() }
                    .takeLast(12)
                    .map { ConversationTurn(role = if (it.role == "user") "user" else "assistant", content = it.content.take(500)) }
                val historyText = conversationTurns.takeLast(8).joinToString("\n") {
                    "${if (it.role == "user") "User" else assistantName}: ${it.content.take(300)}"
                }
                val mems = (memoriesState.value as? UiState.Success)?.data.orEmpty()
                val memorySummary = mems.take(12).joinToString("\n") { "[${it.category}] ${it.keyLabel}: ${it.valueText}" }

                val plan = aiEngine.planAndRespond(
                    userMessage = text.ifBlank { "Describe and help with this image." },
                    historyText = historyText,
                    assistantName = assistantName,
                    languageCode = lang,
                    memorySummary = memorySummary,
                    attachedBitmap = attachedBitmap,
                    conversationTurns = conversationTurns,
                    featureTag = if (attachedBitmap != null) "vision_chat" else "chat",
                )

                val executedSteps = plan.steps.toMutableList()
                var finalContent = plan.reply
                var actionHint: String? = null

                var finalOptions = plan.questionOptions

                if (plan.toolName == "generate_mini_app" && plan.miniAppHtml.isNotBlank()) {
                    _agentStatus.value = AgentRunStatus(true, "Building mini app…", 1)
                    val title = plan.miniAppTitle.ifBlank { plan.toolParamA.ifBlank { "Mini App" } }
                    val desc = plan.miniAppParamDesc(plan.toolParamB, assistantName)
                    val saved = repository.addMiniApp(title, desc, plan.miniAppHtml)
                    executedSteps.add("Created offline mini app: $title")
                    actionHint = "open_mini_apps"
                    if (saved.isSuccess) {
                        finalContent = "${plan.reply}\n\nSaved \"$title\" in Files → Mini apps."
                    }
                } else if (AutonomousTaskRunner.shouldTriggerAutonomous(text, plan.toolName)) {
                    val goal = if (plan.toolName.equals("run_autonomous_task", true) && plan.toolParamA.isNotBlank()) {
                        plan.toolParamA
                    } else {
                        text
                    }
                    val targetApp = if (plan.toolName.equals("run_autonomous_task", true)) {
                        plan.toolParamB
                    } else if (plan.toolName in setOf("play_media", "youtube_search") || text.contains("youtube", true)) {
                        "YouTube"
                    } else if (plan.toolName.equals("open_app", true)) {
                        plan.toolParamA
                    } else {
                        ""
                    }
                    val returnWhenDone = AutonomousTaskRunner.shouldReturnToSaarthi(
                        userRequest = text,
                        flagParam = if (plan.toolName.equals("run_autonomous_task", true)) plan.toolParamC else "",
                    )
                    val runner = AutonomousTaskRunner(agentTools, aiEngine)
                    val result = runner.run(
                        goal = goal,
                        targetApp = targetApp,
                        returnWhenDone = returnWhenDone,
                        languageCode = lang,
                        onStarted = { startMsg ->
                            _agentStatus.value = AgentRunStatus(true, "Starting task…", 0)
                            if (localPrefs.value.floatingMomoEnabled) onOverlayStatus("Starting: ${goal.take(40)}")
                            onTaskStarted(startMsg)
                            if (fromVoice || localPrefs.value.autoSpeakReplies) {
                                voiceEngine.speak("Task started. I'll notify you when it finishes.", lang)
                            }
                        },
                        onProgress = { stepIndex, maxSteps, statusLabel, liveSteps ->
                            _agentStatus.value = AgentRunStatus(true, statusLabel, stepIndex)
                            if (localPrefs.value.floatingMomoEnabled) onOverlayProgress(statusLabel, stepIndex, maxSteps)
                            onTaskProgress(stepIndex, maxSteps, statusLabel)
                            viewModelScope.launch {
                                repository.updateMessage(
                                    chatId = chatId,
                                    messageId = assistantMsgId,
                                    content = statusLabel,
                                    status = "thinking",
                                    stepsSummary = "Step $stepIndex/$maxSteps…",
                                    stepItems = executedSteps + liveSteps,
                                )
                            }
                        },
                        onFinished = { autoRes ->
                            val title = when {
                                autoRes.completed -> "Task finished"
                                autoRes.needsUserAction -> "Task needs your tap"
                                else -> "Task stopped"
                            }
                            if (autoRes.completed) {
                                recordActivity("task", goal.take(50))
                                updateMoodLabel("Happy")
                            } else if (!autoRes.needsUserAction) {
                                updateMoodLabel("Worried")
                            }
                            onTaskFinished(title, autoRes.summary)
                        },
                    )
                    executedSteps.addAll(result.steps)
                    finalContent = result.summary
                    actionHint = result.actionHint
                    if (result.questionOptions.isNotEmpty()) {
                        finalOptions = result.questionOptions
                    }
                    if (result.completed) {
                        repository.addLearnedTask(
                            name = text.take(60),
                            appName = targetApp.ifBlank { "Phone Task" },
                            steps = executedSteps.take(15),
                        )
                    }
                } else if (plan.toolName.isNotBlank() && plan.toolName != "none") {
                    _agentStatus.value = AgentRunStatus(true, "Running ${plan.toolName.replace('_', ' ')}…", 1)
                    if (localPrefs.value.floatingMomoEnabled) {
                        onOverlayStatus("Running ${plan.toolName.replace('_', ' ')}…")
                    }
                    val crudResult = handleInAppCrudTool(
                        toolName = plan.toolName,
                        paramA = plan.toolParamA,
                        paramB = plan.toolParamB,
                        paramC = plan.toolParamC,
                        chatId = chatId,
                        assistantMsgId = assistantMsgId,
                        executedSteps = executedSteps,
                    )
                    if (crudResult != null) {
                        executedSteps.add("${plan.toolName}: ${crudResult.take(120)}")
                        finalContent = crudResult
                    } else {
                        val params = buildToolParams(
                            toolName = plan.toolName,
                            paramA = plan.toolParamA,
                            paramB = plan.toolParamB,
                            paramC = plan.toolParamC,
                        )
                        val outcome = agentTools.execute(plan.toolName, params)
                        executedSteps.add("${plan.toolName}: ${outcome.summary.take(120)}")
                        actionHint = outcome.actionHint

                        if (plan.toolName.equals("reply_notification", true) && outcome.success && outcome.requiresUserConfirmation) {
                            val target = SaarthiNotificationListener.findByRefOrQuery(plan.toolParamA)
                            if (target != null) {
                                _pendingReplyConfirm.value = PendingNotificationReply(
                                    notificationId = target.id,
                                    appName = target.appName,
                                    senderTitle = target.title,
                                    originalPreview = target.text.take(220),
                                    replyText = plan.toolParamB.trim(),
                                    chatId = chatId,
                                    assistantMsgId = assistantMsgId,
                                    executedSteps = executedSteps.toList(),
                                )
                                finalContent = "Ready to send quick reply to ${target.appName} (${target.title}). Please confirm in the popup."
                            } else {
                                finalContent = outcome.summary
                            }
                        } else if (outcome.success && plan.toolName in setOf(
                                "read_clipboard", "get_notifications", "get_device_info",
                                "get_screen_info", "read_focused_text", "list_apps",
                            )
                        ) {
                            finalContent = aiEngine.summarizeToolResultStream(
                                userRequest = text,
                                toolName = plan.toolName,
                                toolSummary = outcome.summary,
                                languageCode = lang,
                            ) { partial ->
                                viewModelScope.launch {
                                    repository.updateMessage(
                                        chatId = chatId,
                                        messageId = assistantMsgId,
                                        content = partial,
                                        status = "thinking",
                                        stepsSummary = "Working… (${executedSteps.size} steps)",
                                        stepItems = executedSteps,
                                    )
                                }
                            }.ifBlank { outcome.summary }
                        } else {
                            finalContent = outcome.summary
                        }

                        // Record learned task macro & daily activity for successful phone actions
                        if (outcome.success) {
                            if (plan.toolName == "get_notifications") {
                                recordActivity("notification", "Checked notifications")
                            } else if (plan.toolName in setOf(
                                    "set_alarm", "set_timer", "open_app", "play_media",
                                    "maps", "open_settings", "open_camera", "open_contacts", "open_gallery",
                                )
                            ) {
                                recordActivity("task", text.take(50))
                                repository.addLearnedTask(
                                    name = text.take(60),
                                    appName = plan.toolParamA.ifBlank { plan.toolName },
                                    steps = executedSteps.take(15),
                                )
                            }
                        }
                    }
                }

                val stepsSummary = if (executedSteps.isNotEmpty()) {
                    "Done in ${executedSteps.size} step${if (executedSteps.size == 1) "" else "s"}"
                } else {
                    ""
                }

                repository.updateMessage(
                    chatId = chatId,
                    messageId = assistantMsgId,
                    content = finalContent,
                    status = "done",
                    stepsSummary = stepsSummary,
                    stepItems = executedSteps,
                    actionHint = actionHint,
                    questionOptions = finalOptions,
                )

                val approxTokens = ((text.length + finalContent.length) / 3).coerceAtLeast(25).toLong()
                repository.recordDailyStreakAndUsage(approxTokens)

                val shouldSpeak = (fromVoice || localPrefs.value.autoSpeakReplies) &&
                    _pendingReplyConfirm.value == null &&
                    _pendingDeleteConfirm.value == null
                if (shouldSpeak && finalContent.isNotBlank()) {
                    voiceEngine.speak(
                        text = finalContent,
                        languageCode = lang,
                        onFinished = if (fromVoice && localPrefs.value.handsFreeVoiceLoop) {
                            {
                                startVoiceInput { followUp ->
                                    queueOrSendMessage(followUp, fromVoice = true)
                                }
                            }
                        } else null,
                    )
                }
            } catch (e: CancellationException) {
                repository.updateMessage(
                    chatId = chatId,
                    messageId = assistantMsgId,
                    content = "Stopped by you.",
                    status = "stopped",
                )
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Agent execution failed", e)
                val errMsg = e.localizedMessage ?: "Something went wrong while calling Gemini AI."
                updateMoodLabel("Worried")
                repository.updateMessage(
                    chatId = chatId,
                    messageId = assistantMsgId,
                    content = "Couldn't finish: $errMsg",
                    status = "error",
                )
                _snackbarMessage.value = errMsg
            } finally {
                _agentStatus.value = AgentRunStatus()
                onOverlayStatus(null)
            }
        }
    }

    fun stopRunningTask() {
        TaskControlBus.reset()
        agentJob?.cancel()
        agentJob = null
        _agentStatus.value = AgentRunStatus()
        onOverlayStatus(null)
        onClearTaskProgress()
    }

    fun confirmPendingReply() {
        val pending = _pendingReplyConfirm.value ?: return
        _pendingReplyConfirm.value = null
        viewModelScope.launch {
            val outcome = agentTools.executeConfirmedNotificationReply(
                notificationId = pending.notificationId,
                replyText = pending.replyText,
            )
            val updatedSteps = pending.executedSteps + "reply_notification: ${outcome.summary}"
            val resultText = if (outcome.success) {
                "Sent reply to ${pending.appName} (${pending.senderTitle}): \"${pending.replyText}\""
            } else {
                outcome.summary
            }
            repository.updateMessage(
                chatId = pending.chatId,
                messageId = pending.assistantMsgId,
                content = resultText,
                status = "done",
                stepsSummary = "Done in ${updatedSteps.size} steps",
                stepItems = updatedSteps,
                actionHint = outcome.actionHint,
            )
            _snackbarMessage.value = outcome.summary
        }
    }

    fun cancelPendingReply() {
        val pending = _pendingReplyConfirm.value ?: return
        _pendingReplyConfirm.value = null
        viewModelScope.launch {
            val updatedSteps = pending.executedSteps + "Cancelled by user"
            repository.updateMessage(
                chatId = pending.chatId,
                messageId = pending.assistantMsgId,
                content = "Reply to ${pending.appName} (${pending.senderTitle}) was cancelled.",
                status = "done",
                stepsSummary = "Cancelled",
                stepItems = updatedSteps,
            )
            _snackbarMessage.value = "Reply cancelled."
        }
    }

    fun openAutoReplyPreviewFromNotification(shortRef: String, tone: String, autoDictate: Boolean = false) {
        viewModelScope.launch {
            val item = SaarthiNotificationListener.findByRefOrQuery(shortRef) ?: run {
                _snackbarMessage.value = "That notification is no longer available."
                return@launch
            }
            val lang = (profileState.value as? UiState.Success)?.data?.language ?: localPrefs.value.language
            val draft = if (autoDictate) {
                ""
            } else {
                runCatching {
                    aiEngine.draftReplyForMessage(
                        incomingSender = item.title,
                        incomingText = item.text,
                        tone = tone.ifBlank { "friendly" },
                        languageCode = lang,
                    )
                }.getOrElse {
                    "Thanks for your message! I'll get back to you shortly."
                }
            }
            val chatId = _activeChatId.value ?: run {
                repository.createChat(title = "Reply to ${item.title.take(24)}").getOrNull()?.also { selectChat(it) }
                    ?: return@launch
            }
            val msgId = repository.addMessage(
                chatId = chatId,
                role = "assistant",
                content = if (autoDictate) "Listening for your reply to ${item.appName} (${item.title})…" else "Drafted reply for ${item.appName} (${item.title}). Confirm in the popup to send.",
                status = "thinking",
            ).getOrNull() ?: return@launch
            val pending = PendingNotificationReply(
                notificationId = item.id,
                appName = item.appName,
                senderTitle = item.title,
                originalPreview = item.text.take(220),
                replyText = draft.ifBlank { "…" },
                chatId = chatId,
                assistantMsgId = msgId,
                executedSteps = listOf(if (autoDictate) "Voice reply dictation triggered from ${item.appName}" else "Auto-reply preview triggered from ${item.appName}"),
            )
            _pendingReplyConfirm.value = pending
            if (autoDictate) {
                startVoiceInput { spoken ->
                    val current = _pendingReplyConfirm.value
                    if (current != null && current.notificationId == item.id) {
                        _pendingReplyConfirm.value = current.copy(replyText = spoken.trim())
                    }
                }
            }
        }
    }

    private suspend fun handleInAppCrudTool(
        toolName: String,
        paramA: String,
        paramB: String,
        paramC: String,
        chatId: String,
        assistantMsgId: String,
        executedSteps: List<String>,
    ): String? {
        return when (toolName.lowercase().trim()) {
            "list_memories" -> {
                val mems = (memoriesState.value as? UiState.Success)?.data.orEmpty()
                if (mems.isEmpty()) "You have no saved notes or memories yet."
                else "Here are your saved notes (${mems.size}):\n" + mems.take(20).joinToString("\n") {
                    "• ${it.keyLabel} (${it.category}): ${it.valueText}"
                }
            }
            "add_memory" -> {
                val cat = paramA.lowercase().takeIf { it in setOf("about", "detail", "word", "rule") } ?: "detail"
                val key = paramB.ifBlank { "Note" }.take(100)
                val sanitized = SafetyGuard.sanitizeMemoryValue(paramC)
                    ?: return "Safety rule: passwords, OTPs, and card numbers are never stored."
                repository.addMemory(cat, key, sanitized).fold(
                    onSuccess = { "Saved note \"$key\": $sanitized" },
                    onFailure = { "Could not save note: ${it.localizedMessage}" },
                )
            }
            "edit_memory" -> {
                val mems = (memoriesState.value as? UiState.Success)?.data.orEmpty()
                val match = mems.firstOrNull {
                    it.keyLabel.contains(paramA, true) || it.valueText.contains(paramA, true)
                } ?: return "Could not find a saved note matching \"$paramA\"."
                val sanitized = SafetyGuard.sanitizeMemoryValue(paramB)
                    ?: return "Safety rule: passwords, OTPs, and card numbers are never stored."
                repository.updateMemory(match.id, valueText = sanitized).fold(
                    onSuccess = { "Updated note \"${match.keyLabel}\" to: $sanitized" },
                    onFailure = { "Could not update note: ${it.localizedMessage}" },
                )
            }
            "delete_memory" -> {
                val mems = (memoriesState.value as? UiState.Success)?.data.orEmpty()
                val match = mems.firstOrNull {
                    it.keyLabel.contains(paramA, true) || it.valueText.contains(paramA, true)
                } ?: return "Could not find a saved note matching \"$paramA\"."
                _pendingDeleteConfirm.value = PendingDeleteConfirm(
                    kind = "memory",
                    itemId = match.id,
                    label = "${match.keyLabel}: ${match.valueText.take(80)}",
                    chatId = chatId,
                    assistantMsgId = assistantMsgId,
                    executedSteps = executedSteps.toList(),
                )
                "Please confirm deleting note \"${match.keyLabel}\" in the popup."
            }
            "list_tasks" -> {
                val tasks = (tasksState.value as? UiState.Success)?.data.orEmpty()
                if (tasks.isEmpty()) "You have no scheduled tasks yet."
                else "Your scheduled tasks (${tasks.size}):\n" + tasks.take(20).joinToString("\n") {
                    "• ${it.instruction} (${it.scheduleLabel}, ${it.status})"
                }
            }
            "add_task" -> {
                val instr = paramA.ifBlank { return "Missing task instruction." }
                val label = paramB.ifBlank { "Scheduled" }
                val mins = paramC.toLongOrNull()?.coerceIn(1L, 525_600L) ?: 60L
                val triggerAt = System.currentTimeMillis() + mins * 60_000L
                repository.addScheduledTask(instr, label, "once", triggerAt).fold(
                    onSuccess = { id ->
                        onScheduleAlarm(id, instr, triggerAt)
                        "Added scheduled task: \"$instr\" ($label)."
                    },
                    onFailure = { "Could not add task: ${it.localizedMessage}" },
                )
            }
            "edit_task" -> {
                val tasks = (tasksState.value as? UiState.Success)?.data.orEmpty()
                val match = tasks.firstOrNull {
                    it.instruction.contains(paramA, true) || it.scheduleLabel.contains(paramA, true)
                } ?: return "Could not find a task matching \"$paramA\"."
                repository.updateScheduledTask(
                    taskId = match.id,
                    instruction = paramB.ifBlank { null },
                    scheduleLabel = paramC.ifBlank { null },
                ).fold(
                    onSuccess = { "Updated task to \"${paramB.ifBlank { match.instruction }}\"." },
                    onFailure = { "Could not update task: ${it.localizedMessage}" },
                )
            }
            "delete_task" -> {
                val tasks = (tasksState.value as? UiState.Success)?.data.orEmpty()
                val match = tasks.firstOrNull {
                    it.instruction.contains(paramA, true) || it.scheduleLabel.contains(paramA, true)
                } ?: return "Could not find a task matching \"$paramA\"."
                _pendingDeleteConfirm.value = PendingDeleteConfirm(
                    kind = "task",
                    itemId = match.id,
                    label = match.instruction.take(100),
                    chatId = chatId,
                    assistantMsgId = assistantMsgId,
                    executedSteps = executedSteps.toList(),
                )
                "Please confirm deleting task \"${match.instruction}\" in the popup."
            }
            "list_automations" -> {
                val rules = (automationsState.value as? UiState.Success)?.data.orEmpty()
                if (rules.isEmpty()) "You have no automation rules yet."
                else "Your automations (${rules.size}):\n" + rules.take(20).joinToString("\n") {
                    "• ${it.name} (${it.appFilter}) — ${if (it.active) "ON" else "OFF"}"
                }
            }
            "toggle_automation" -> {
                val rules = (automationsState.value as? UiState.Success)?.data.orEmpty()
                val match = rules.firstOrNull {
                    it.name.contains(paramA, true) || it.appFilter.contains(paramA, true)
                } ?: return "Could not find an automation rule matching \"$paramA\"."
                val active = paramB.lowercase() in setOf("on", "true", "enable", "enabled", "start")
                repository.setAutomationActive(match.id, active).fold(
                    onSuccess = { "Turned automation \"${match.name}\" ${if (active) "ON" else "OFF"}." },
                    onFailure = { "Could not update automation: ${it.localizedMessage}" },
                )
            }
            "delete_automation" -> {
                val rules = (automationsState.value as? UiState.Success)?.data.orEmpty()
                val match = rules.firstOrNull {
                    it.name.contains(paramA, true) || it.appFilter.contains(paramA, true)
                } ?: return "Could not find an automation rule matching \"$paramA\"."
                _pendingDeleteConfirm.value = PendingDeleteConfirm(
                    kind = "automation",
                    itemId = match.id,
                    label = match.name.take(100),
                    chatId = chatId,
                    assistantMsgId = assistantMsgId,
                    executedSteps = executedSteps.toList(),
                )
                "Please confirm deleting automation \"${match.name}\" in the popup."
            }
            else -> null
        }
    }

    fun confirmPendingDelete() {
        val pending = _pendingDeleteConfirm.value ?: return
        _pendingDeleteConfirm.value = null
        viewModelScope.launch {
            val res = when (pending.kind) {
                "memory" -> repository.deleteMemory(pending.itemId)
                "task" -> {
                    onCancelAlarm(pending.itemId)
                    repository.deleteScheduledTask(pending.itemId)
                }
                "automation" -> repository.deleteAutomation(pending.itemId)
                else -> Result.failure(IllegalArgumentException("Unknown delete type"))
            }
            val msg = if (res.isSuccess) {
                "Deleted ${pending.kind}: \"${pending.label}\"."
            } else {
                "Could not delete ${pending.kind}: ${res.exceptionOrNull()?.localizedMessage}"
            }
            val updatedSteps = pending.executedSteps + msg
            repository.updateMessage(
                chatId = pending.chatId,
                messageId = pending.assistantMsgId,
                content = msg,
                status = "done",
                stepsSummary = "Done in ${updatedSteps.size} steps",
                stepItems = updatedSteps,
            )
            _snackbarMessage.value = msg
        }
    }

    fun cancelPendingDelete() {
        val pending = _pendingDeleteConfirm.value ?: return
        _pendingDeleteConfirm.value = null
        viewModelScope.launch {
            val updatedSteps = pending.executedSteps + "Cancelled by user"
            repository.updateMessage(
                chatId = pending.chatId,
                messageId = pending.assistantMsgId,
                content = "Kept \"${pending.label}\" — nothing was deleted.",
                status = "done",
                stepsSummary = "Cancelled",
                stepItems = updatedSteps,
            )
            _snackbarMessage.value = "Delete cancelled."
        }
    }

    private fun buildToolParams(
        toolName: String,
        paramA: String,
        paramB: String,
        paramC: String,
    ): Map<String, String> = when (toolName.lowercase().trim()) {
        "set_alarm" -> mapOf("hour" to paramA, "minute" to paramB, "label" to paramC)
        "set_timer" -> mapOf("seconds" to paramA, "label" to paramB)
        "add_calendar_event" -> mapOf("title" to paramA, "minutes" to paramB, "description" to paramC)
        "get_notifications" -> mapOf("category" to paramA, "filter" to paramA, "query" to paramB)
        "reply_notification" -> mapOf("ref" to paramA, "to" to paramA, "text" to paramB)
        "dismiss_notification" -> mapOf("ref" to paramA, "query" to paramA)
        "send_sms", "send_message", "send_whatsapp", "send_telegram" -> mapOf("to" to paramA, "text" to paramB)
        "send_email" -> mapOf("to" to paramA, "subject" to paramB, "body" to paramC)
        "make_call" -> mapOf("number" to paramA)
        "open_app" -> mapOf("app" to paramA)
        "list_apps" -> mapOf("query" to paramA)
        "open_settings" -> mapOf("section" to paramA, "app" to paramA)
        "adjust_volume" -> mapOf("stream" to paramA, "action" to paramB)
        "toggle_flashlight" -> mapOf("state" to paramA, "action" to paramA)
        "write_clipboard", "tap_text" -> mapOf("text" to paramA, "query" to paramA)
        "play_media", "youtube_search", "web_search", "maps" -> mapOf("query" to paramA)
        "open_url" -> mapOf("url" to paramA)
        "tap_node", "long_press_node", "clear_field" -> mapOf("node_id" to paramA)
        "input_text", "edit_screen_text" -> mapOf("node_id" to paramA, "text" to paramB)
        "scroll_screen" -> mapOf("direction" to paramA)
        "system_key" -> mapOf("key" to paramA)
        else -> mapOf("a" to paramA, "b" to paramB, "c" to paramC)
    }

    fun speakText(text: String) {
        val lang = (profileState.value as? UiState.Success)?.data?.language ?: localPrefs.value.language
        voiceEngine.speak(text, lang)
    }

    fun stopSpeaking() = voiceEngine.stopSpeaking()

    fun refreshVoices() = voiceEngine.refreshVoices()

    fun setSelectedVoice(voiceId: String, preview: Boolean = true) = viewModelScope.launch {
        val resolvedId = voiceId.ifBlank { VoiceEngine.DEFAULT_VOICE_ID }
        preferences.setSelectedVoice(resolvedId)
        voiceEngine.applyVoiceSettings(resolvedId, localPrefs.value.ttsSpeechRate, localPrefs.value.ttsPitch)
        if (preview) {
            val preset = VoiceEngine.findBuiltInVoice(resolvedId)
            val lang = (profileState.value as? UiState.Success)?.data?.language ?: localPrefs.value.language
            val name = (profileState.value as? UiState.Success)?.data?.assistantName?.ifBlank { "Momo" } ?: "Momo"
            val sample = when {
                preset != null && (lang == "hi" || preset.localeTag.startsWith("hi")) -> preset.sampleHindi
                preset != null -> preset.sampleEnglish
                lang == "hi" -> "नमस्ते! मैं $name हूँ, आपकी आवाज़ तैयार है।"
                lang == "hi-Latn" -> "Namaste! Main $name hoon, aapki awaaz taiyaar hai."
                else -> "Hi! I am $name. This is how I will speak to you."
            }
            voiceEngine.speak(sample, lang, voiceIdOverride = resolvedId)
        }
    }

    fun setTtsSpeechRate(rate: Float) = viewModelScope.launch {
        preferences.setTtsSpeechRate(rate)
        voiceEngine.applyVoiceSettings(localPrefs.value.selectedVoiceName, rate, localPrefs.value.ttsPitch)
    }

    fun setTtsPitch(pitch: Float) = viewModelScope.launch {
        preferences.setTtsPitch(pitch)
        voiceEngine.applyVoiceSettings(localPrefs.value.selectedVoiceName, localPrefs.value.ttsSpeechRate, pitch)
    }

    fun setAutoSpeakReplies(enabled: Boolean) = viewModelScope.launch {
        preferences.setAutoSpeakReplies(enabled)
        if (!enabled) voiceEngine.stopSpeaking()
    }

    fun setHandsFreeVoiceLoop(enabled: Boolean) = viewModelScope.launch {
        preferences.setHandsFreeVoiceLoop(enabled)
    }

    fun startVoiceInput(onResult: (String) -> Unit) {
        val lang = (profileState.value as? UiState.Success)?.data?.language ?: localPrefs.value.speechLanguage
        voiceEngine.startListening(lang, onResult)
    }

    fun stopVoiceInput() = voiceEngine.stopListening()

    fun clearVoiceError() = voiceEngine.clearError()

    // --- Settings & Profile Updates ---

    fun updateTheme(themeId: String) = viewModelScope.launch {
        preferences.setTheme(themeId)
        repository.updateProfile(mapOf("themeId" to themeId))
    }

    fun updateLanguage(langCode: String) = viewModelScope.launch {
        preferences.setLanguage(langCode)
        repository.updateProfile(mapOf("language" to langCode))
    }

    fun updateProfileField(fields: Map<String, Any?>) = viewModelScope.launch {
        repository.updateProfile(fields).onFailure {
            _snackbarMessage.value = it.localizedMessage ?: "Failed to save setting."
        }
    }

    fun applyReferralCode(code: String) = viewModelScope.launch {
        val clean = code.trim().uppercase().take(24)
        if (clean.length < 4) {
            _snackbarMessage.value = "Enter a valid referral code."
            return@launch
        }
        repository.updateProfile(mapOf("referredByCode" to clean)).onSuccess {
            _snackbarMessage.value = "Referral code $clean saved!"
        }
    }

    // --- Tasks ---

    fun createScheduledTask(instruction: String, scheduleLabel: String, repeatRule: String, triggerAtMillis: Long) =
        viewModelScope.launch {
            repository.addScheduledTask(instruction, scheduleLabel, repeatRule, triggerAtMillis)
                .onSuccess { taskId ->
                    onScheduleSmartAlarm(taskId, instruction, triggerAtMillis, repeatRule, 0)
                    appContext?.let { SaarthiWidgetProvider.updateAllWidgets(it) }
                    _snackbarMessage.value = "Scheduled task added."
                }
                .onFailure {
                    _snackbarMessage.value = it.localizedMessage ?: "Failed to add task."
                }
        }

    fun createSmartReminder(naturalSentence: String) = viewModelScope.launch {
        val clean = naturalSentence.trim()
        if (clean.isEmpty()) return@launch
        val parsed = SmartReminderParser.parse(clean)
        repository.addScheduledTask(parsed.instruction, parsed.scheduleLabel, parsed.repeatRule, parsed.triggerAtMillis)
            .onSuccess { taskId ->
                onScheduleSmartAlarm(taskId, parsed.instruction, parsed.triggerAtMillis, parsed.repeatRule, parsed.intervalHours)
                recordActivity("task", "Scheduled: ${parsed.instruction.take(40)}")
                _snackbarMessage.value = "Reminder set: ${parsed.scheduleLabel}"
            }
            .onFailure {
                _snackbarMessage.value = it.localizedMessage ?: "Failed to add smart reminder."
            }
    }

    fun updateTaskStatus(taskId: String, status: String) = viewModelScope.launch {
        repository.updateScheduledTaskStatus(taskId, status)
        if (status == "stopped") onCancelAlarm(taskId)
        appContext?.let { SaarthiWidgetProvider.updateAllWidgets(it) }
    }

    fun deleteTask(taskId: String) = viewModelScope.launch {
        onCancelAlarm(taskId)
        repository.deleteScheduledTask(taskId)
        appContext?.let { SaarthiWidgetProvider.updateAllWidgets(it) }
    }

    // --- Automations ---

    fun addAutomationRule(
        name: String,
        appFilter: String,
        senderFilter: String?,
        keywordFilter: String?,
        daysRule: String,
        actionInstruction: String,
        frequency: String,
    ) = viewModelScope.launch {
        repository.addAutomation(name, appFilter, senderFilter, keywordFilter, null, daysRule, actionInstruction, frequency)
            .onSuccess { _snackbarMessage.value = "Automation rule saved." }
            .onFailure { _snackbarMessage.value = it.localizedMessage ?: "Failed to save rule." }
    }

    fun createRuleFromSentence(sentence: String, onDone: () -> Unit) = viewModelScope.launch {
        try {
            val parsed = aiEngine.parseAutomationRuleFromSentence(sentence)
            repository.addAutomation(
                name = parsed.name,
                appFilter = parsed.appFilter,
                senderFilter = parsed.senderFilter.ifBlank { null },
                keywordFilter = parsed.keywordFilter.ifBlank { null },
                timeWindow = null,
                daysRule = parsed.daysRule,
                actionInstruction = parsed.actionInstruction,
                frequency = parsed.frequency,
            ).onSuccess {
                _snackbarMessage.value = "Created rule: ${parsed.name}"
                onDone()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _snackbarMessage.value = e.localizedMessage ?: "Couldn't parse rule."
        }
    }

    fun toggleAutomation(ruleId: String, active: Boolean) = viewModelScope.launch {
        repository.setAutomationActive(ruleId, active)
    }

    fun deleteAutomation(ruleId: String) = viewModelScope.launch {
        repository.deleteAutomation(ruleId)
    }

    // --- Memory & Learned Tasks ---

    fun saveMemory(category: String, keyLabel: String, valueText: String) = viewModelScope.launch {
        val sanitized = SafetyGuard.sanitizeMemoryValue(valueText)
        if (sanitized == null) {
            _snackbarMessage.value = "Safety rule: passwords, OTPs, and card numbers are never stored."
            return@launch
        }
        repository.addMemory(category, keyLabel, sanitized)
            .onSuccess { _snackbarMessage.value = "Saved to memory." }
    }

    fun deleteMemory(memoryId: String) = viewModelScope.launch {
        repository.deleteMemory(memoryId)
    }

    fun deleteLearnedTask(id: String) = viewModelScope.launch {
        repository.deleteLearnedTask(id)
    }

    // --- Mini Apps & Files ---

    fun openMiniApp(app: MiniAppDoc) { _pendingMiniAppToOpen.value = app }
    fun closeMiniApp() { _pendingMiniAppToOpen.value = null }
    fun deleteMiniApp(id: String) = viewModelScope.launch { repository.deleteMiniApp(id) }

    fun addPhotoFileRecord(name: String, uriString: String) = viewModelScope.launch {
        repository.addFileEntry(
            name = name,
            category = "photo",
            source = "added",
            mimeType = "image/*",
            sizeBytes = 0L,
            localPath = uriString,
            chatId = _activeChatId.value,
        )
    }

    fun deleteFile(id: String) = viewModelScope.launch { repository.deleteFileEntry(id) }

    // --- Local Prefs & Encrypted Secrets ---

    fun setShake(enabled: Boolean, strength: String? = null, vibrate: Boolean? = null) =
        viewModelScope.launch { preferences.setShake(enabled, strength, vibrate) }

    fun setWakeWord(enabled: Boolean, noiseProfile: String? = null) =
        viewModelScope.launch { preferences.setWakeWord(enabled, noiseProfile) }

    fun setAutoReply(active: Boolean, app: String? = null, target: String? = null, tone: String? = null, duration: String? = null) =
        viewModelScope.launch { preferences.setAutoReply(active, app, target, tone, duration) }

    fun setTaskerBridge(enabled: Boolean) =
        viewModelScope.launch { preferences.setTaskerBridge(enabled) }

    fun setQuietNights(enabled: Boolean) =
        viewModelScope.launch { preferences.setQuietNights(enabled) }

    fun setFloatingMomo(enabled: Boolean) =
        viewModelScope.launch { preferences.setFloatingMomo(enabled) }

    fun setUseCustomEndpoint(enabled: Boolean) =
        viewModelScope.launch { preferences.setUseCustomEndpoint(enabled) }

    // --- 10 Power Features: Routines, Smart Triggers, Screen Reader, Recorder, Recap & Themes ---

    fun refreshLocalStores() {
        val ctx = appContext ?: return
        _routines.value = RoutineStore.loadAll(ctx)
        _smartTriggers.value = SmartTriggerStore.loadAll(ctx)
        _dailyActivity.value = DailyActivityStore.getToday(ctx)
    }

    private fun recordActivity(kind: String, highlight: String? = null) {
        val ctx = appContext ?: return
        _dailyActivity.value = DailyActivityStore.record(ctx, kind, highlight)
        SaarthiWidgetProvider.updateAllWidgets(ctx)
    }

    fun updateMoodLabel(mood: String) {
        viewModelScope.launch { preferences.setLastMoodLabel(mood) }
        appContext?.let { SaarthiWidgetProvider.updateAllWidgets(it) }
    }

    fun runRoutineById(routineId: String) {
        val ctx = appContext
        val list = if (ctx != null) RoutineStore.loadAll(ctx).also { _routines.value = it } else _routines.value
        val found = list.firstOrNull { it.id == routineId }
        if (found != null) runRoutine(found)
        else _snackbarMessage.value = "Routine not found."
    }

    fun runRoutine(routine: RoutineRecord) {
        if (routine.steps.isEmpty()) {
            _snackbarMessage.value = "Routine \"${routine.name}\" has no steps yet."
            return
        }
        viewModelScope.launch {
            val lang = (profileState.value as? UiState.Success)?.data?.language ?: localPrefs.value.language
            val total = routine.steps.size
            val logLines = mutableListOf<String>()
            onTaskStarted("Routine: ${routine.name}")
            if (localPrefs.value.floatingMomoEnabled) onOverlayProgress("Starting ${routine.name}…", 0, total)
            updateMoodLabel("Working")

            routine.steps.forEachIndexed { idx, step ->
                val stepNum = idx + 1
                _agentStatus.value = AgentRunStatus(true, "${routine.name}: ${step.label}", stepNum)
                onTaskProgress(stepNum, total, step.label)
                if (localPrefs.value.floatingMomoEnabled) onOverlayProgress(step.label, stepNum, total)

                when (step.type) {
                    "speak" -> {
                        voiceEngine.speak(step.payload, lang)
                        logLines.add("Spoke: ${step.payload}")
                    }
                    "volume" -> {
                        val parts = step.payload.split(":")
                        val outcome = agentTools.execute(
                            "adjust_volume",
                            mapOf("stream" to parts.getOrElse(0) { "notification" }, "action" to parts.getOrElse(1) { "mute" }),
                        )
                        logLines.add(outcome.summary)
                    }
                    "read_notifications" -> {
                        val outcome = agentTools.execute("get_notifications", mapOf("category" to "all"))
                        logLines.add(outcome.summary.take(180))
                        recordActivity("notification", "Routine checked notifications")
                    }
                    "unread_emails" -> {
                        val outcome = agentTools.execute("get_notifications", mapOf("category" to "email"))
                        logLines.add(outcome.summary.take(180))
                    }
                    "open_app" -> {
                        val outcome = agentTools.execute("open_app", mapOf("app" to step.payload))
                        logLines.add(outcome.summary)
                    }
                    "open_settings" -> {
                        val outcome = agentTools.execute("open_settings", mapOf("section" to step.payload))
                        logLines.add(outcome.summary)
                    }
                    "delay" -> {
                        val ms = (step.payload.toLongOrNull() ?: 1L).coerceIn(1L, 10L) * 1000L
                        delay(ms)
                        logLines.add("Waited ${ms / 1000}s")
                    }
                    else -> {
                        if (step.payload.isNotBlank()) {
                            logLines.add("Running: ${step.payload}")
                            queueOrSendMessage(step.payload)
                        }
                    }
                }
                delay(350L)
            }

            appContext?.let { ctx ->
                _routines.value = RoutineStore.markRun(ctx, routine.id)
            }
            recordActivity("routine", "Ran ${routine.name} routine")
            updateMoodLabel("Happy")
            _agentStatus.value = AgentRunStatus()
            onOverlayStatus(null)
            onTaskFinished("Routine complete", "${routine.name} finished ($total step${if (total == 1) "" else "s"}).")
            _snackbarMessage.value = "Ran \"${routine.name}\" routine."
        }
    }

    fun addRoutine(name: String, iconTag: String, steps: List<RoutineStep>) {
        val ctx = appContext ?: return
        val routine = RoutineRecord(
            name = name.trim().ifBlank { "Custom Routine" },
            iconTag = iconTag,
            description = steps.joinToString(" → ") { it.label }.take(100),
            steps = steps,
            isPreset = false,
        )
        _routines.value = RoutineStore.upsert(ctx, routine)
        _snackbarMessage.value = "Saved routine \"${routine.name}\"."
    }

    fun deleteRoutine(id: String) {
        val ctx = appContext ?: return
        _routines.value = RoutineStore.delete(ctx, id)
    }

    fun addSmartTrigger(record: SmartTriggerRecord) {
        val ctx = appContext ?: return
        _smartTriggers.value = SmartTriggerStore.upsert(ctx, record)
        _snackbarMessage.value = "Smart trigger \"${record.name}\" saved."
    }

    fun toggleSmartTrigger(id: String, enabled: Boolean) {
        val ctx = appContext ?: return
        _smartTriggers.value = SmartTriggerStore.toggle(ctx, id, enabled)
    }

    fun deleteSmartTrigger(id: String) {
        val ctx = appContext ?: return
        _smartTriggers.value = SmartTriggerStore.delete(ctx, id)
    }

    fun openScreenReader(payload: ScreenReaderPayload, needsAccessibility: Boolean) {
        _screenReaderNeedsA11y.value = needsAccessibility
        _screenReaderPayload.value = payload
        if (needsAccessibility || payload.pausedForSafety || payload.rawText.isBlank()) {
            _screenReaderLoading.value = false
            return
        }
        _screenReaderLoading.value = true
        viewModelScope.launch {
            val summary = runCatching {
                aiEngine.summarizeAndTranslateScreen(
                    rawScreenText = payload.rawText,
                    targetLanguage = payload.targetLanguage,
                    mode = "summary",
                )
            }.getOrElse { "Could not summarize right now: ${it.localizedMessage}" }
            _screenReaderPayload.value = _screenReaderPayload.value?.copy(summary = summary)
            _screenReaderLoading.value = false
            recordActivity("explain", "Explained ${payload.appPackage.substringAfterLast('.').ifBlank { "screen" }}")
        }
    }

    fun translateScreenReader(targetLanguage: String) {
        val current = _screenReaderPayload.value ?: return
        if (current.pausedForSafety || current.rawText.isBlank()) return
        _screenReaderPayload.value = current.copy(targetLanguage = targetLanguage)
        _screenReaderLoading.value = true
        viewModelScope.launch {
            val translated = runCatching {
                aiEngine.summarizeAndTranslateScreen(
                    rawScreenText = current.rawText,
                    targetLanguage = targetLanguage,
                    mode = "translate",
                )
            }.getOrElse { "Could not translate right now: ${it.localizedMessage}" }
            _screenReaderPayload.value = _screenReaderPayload.value?.copy(translated = translated, targetLanguage = targetLanguage)
            _screenReaderLoading.value = false
        }
    }

    fun dismissScreenReader() {
        _screenReaderPayload.value = null
        _screenReaderLoading.value = false
        _screenReaderNeedsA11y.value = false
    }

    fun saveRecordedTask(taskName: String) {
        val ctx = appContext ?: return
        val steps = RecordedTaskStore.loadLatest(ctx)
        if (steps.isEmpty()) {
            _snackbarMessage.value = "No recorded taps to save yet."
            return
        }
        val appPkg = steps.firstOrNull { it.appPackage.isNotBlank() }?.appPackage.orEmpty()
        val appLabel = appPkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }.ifBlank { "Recorded Task" }
        val humanSteps = steps.map { it.toHumanStep() }.take(20)
        viewModelScope.launch {
            repository.addLearnedTask(
                name = taskName.trim().ifBlank { "Recorded $appLabel task" },
                appName = appLabel,
                steps = humanSteps,
            ).onSuccess {
                RecordedTaskStore.clear(ctx)
                recordActivity("task", "Recorded: ${taskName.take(40)}")
                _snackbarMessage.value = "Saved \"${taskName.trim().ifBlank { appLabel }}\" to Learned Tasks!"
            }
        }
    }

    fun discardRecordedTask() {
        appContext?.let { RecordedTaskStore.clear(it) }
    }

    fun setMomoAccentTheme(accentId: String) = viewModelScope.launch {
        preferences.setMomoAccentTheme(accentId)
        appContext?.let { ctx ->
            FloatingMomoService.updateAccent(ctx, accentId)
            SaarthiWidgetProvider.updateAllWidgets(ctx)
        }
    }

    fun setVoiceReadMessages(enabled: Boolean, headphonesOnly: Boolean? = null) = viewModelScope.launch {
        preferences.setVoiceReadMessages(enabled, headphonesOnly)
    }

    fun setDailyRecap(enabled: Boolean) = viewModelScope.launch {
        preferences.setDailyRecap(enabled)
        appContext?.let { ctx ->
            if (enabled) DailyRecapScheduler.schedule(ctx, localPrefs.value.dailyRecapHour, localPrefs.value.dailyRecapMinute)
            else DailyRecapScheduler.cancel(ctx)
        }
    }

    fun setWakeWordPaused(paused: Boolean) = viewModelScope.launch {
        preferences.setWakeWordPaused(paused)
    }

    fun saveSecret(key: String, value: String) {
        keyStore.putSecret(key, value)
        _snackbarMessage.value = if (value.isBlank()) "Removed key." else "Saved securely with Android Keystore."
    }

    fun getSecret(key: String): String = keyStore.getSecret(key)

    // --- AI Brain Management ---

    fun runAutoConfigure() = viewModelScope.launch {
        val brain = brainManager ?: return@launch
        val report = brain.runAutoConfigure()
        _aiDiagnostics.value = report.diagnostics
        _snackbarMessage.value = report.summary
    }

    fun scanAndDiscoverAllModels() = viewModelScope.launch {
        val brain = brainManager ?: return@launch
        val msg = brain.scanAndDiscoverAll()
        _aiDiagnostics.value = brain.getDiagnostics()
        _snackbarMessage.value = msg
    }

    fun discoverModelsFor(providerId: ProviderId) = viewModelScope.launch {
        val brain = brainManager ?: return@launch
        val (_, msg) = brain.discoverModelsFor(providerId)
        _aiDiagnostics.value = brain.getDiagnostics()
        _snackbarMessage.value = msg
    }

    fun testProvider(providerId: ProviderId) = viewModelScope.launch {
        val brain = brainManager ?: return@launch
        val (_, msg) = brain.testProvider(providerId)
        _aiDiagnostics.value = brain.getDiagnostics()
        _snackbarMessage.value = msg
    }

    fun testAllProviders() = viewModelScope.launch {
        val brain = brainManager ?: return@launch
        val msg = brain.testAllProviders()
        _aiDiagnostics.value = brain.getDiagnostics()
        _snackbarMessage.value = msg
    }

    fun saveProviderConfig(
        providerId: ProviderId,
        apiKey: String?,
        baseUrl: String?,
        selectedModel: String?,
        enabled: Boolean? = null,
    ) = viewModelScope.launch {
        val brain = brainManager ?: return@launch
        brain.saveProviderCredentials(providerId, apiKey, baseUrl, selectedModel, enabled)
            .onSuccess {
                _aiDiagnostics.value = brain.getDiagnostics()
                _snackbarMessage.value = "${providerId.displayName} saved securely."
            }
            .onFailure { e ->
                _snackbarMessage.value = e.message ?: "Failed to save provider settings."
            }
    }

    fun removeProviderKey(providerId: ProviderId) = viewModelScope.launch {
        val brain = brainManager ?: return@launch
        brain.removeProviderKey(providerId)
        _aiDiagnostics.value = brain.getDiagnostics()
        _snackbarMessage.value = "Removed key for ${providerId.displayName}."
    }

    fun setProviderEnabled(providerId: ProviderId, enabled: Boolean) = viewModelScope.launch {
        val brain = brainManager ?: return@launch
        brain.setProviderEnabled(providerId, enabled)
        _aiDiagnostics.value = brain.getDiagnostics()
    }

    fun selectBrainModel(providerId: ProviderId, modelId: String) = viewModelScope.launch {
        val brain = brainManager ?: return@launch
        brain.selectModel(providerId, modelId)
        _aiDiagnostics.value = brain.getDiagnostics()
        _snackbarMessage.value = "Active model: ${providerId.displayName} • $modelId"
    }

    fun updateRoutingPolicy(transform: (RoutingPolicy) -> RoutingPolicy) = viewModelScope.launch {
        val brain = brainManager ?: return@launch
        brain.updatePolicy(transform)
        _aiDiagnostics.value = brain.getDiagnostics()
    }

    fun refreshDiagnostics() = viewModelScope.launch {
        val brain = brainManager ?: return@launch
        _aiDiagnostics.value = brain.getDiagnostics()
    }

    fun clearAiUsage() = viewModelScope.launch {
        brainManager?.clearUsage()
        _snackbarMessage.value = "AI usage history cleared."
    }

    fun clearAiLogs() = viewModelScope.launch {
        brainManager?.clearLogs()
        _snackbarMessage.value = "Debug logs cleared."
    }

    fun showMessage(msg: String) { _snackbarMessage.value = msg }
    fun clearSnackbar() { _snackbarMessage.value = null }

    override fun onCleared() {
        super.onCleared()
        messagesJob?.cancel()
        agentJob?.cancel()
        undoJob?.cancel()
        onOverlayStatus(null)
    }

    companion object {
        private const val TAG = "SaarthiViewModel"
    }
}

private fun com.example.agent.AgentPlan.miniAppParamDesc(paramB: String, assistantName: String): String =
    paramB.ifBlank { "Created by $assistantName" }
