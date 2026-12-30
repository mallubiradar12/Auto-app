package com.example.data.firebase

import android.content.Context
import android.util.Log
import com.example.data.local.AutomationRuleEntity
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatThreadEntity
import com.example.data.local.FileEntryEntity
import com.example.data.local.LearnedTaskEntity
import com.example.data.local.MemoryEntryEntity
import com.example.data.local.MiniAppEntity
import com.example.data.local.SaarthiDao
import com.example.data.local.SaarthiDatabase
import com.example.data.local.ScheduledTaskEntity
import com.example.data.local.UserProfileEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val TAG = "SaarthiLocalRepo"

/**
 * 100% local on-device Room repository for Saarthi.
 * No login, no Google Sign-In, and no cloud database required.
 */
class SaarthiRepository(
    private val dao: SaarthiDao,
) {
    constructor(context: Context) : this(
        SaarthiDatabase.getInstance(context.applicationContext).saarthiDao()
    )

    private fun newId(): String = UUID.randomUUID().toString()

    // --- Profile ---

    fun observeProfile(@Suppress("UNUSED_PARAMETER") userId: String = LOCAL_USER_ID): Flow<UserProfile?> =
        dao.observeProfile(LOCAL_USER_ID).map { it?.toDomain() }

    suspend fun ensureProfile(
        @Suppress("UNUSED_PARAMETER") userId: String = LOCAL_USER_ID,
        displayName: String = "Friend",
    ): Result<Unit> = runCatchingLocal("ensureProfile") {
        val existing = dao.getProfileOnce(LOCAL_USER_ID)
        if (existing == null) {
            val now = System.currentTimeMillis()
            val safeName = displayName.trim().take(80).ifEmpty { "Friend" }
            dao.upsertProfile(
                UserProfileEntity(
                    id = LOCAL_USER_ID,
                    userId = LOCAL_USER_ID,
                    displayName = safeName,
                    assistantName = "Momo",
                    language = "en",
                    themeId = "sunrise_light",
                    momoGender = "boy",
                    momoStyle = "3d",
                    activityLevel = "normal",
                    speechBubbles = true,
                    funLines = true,
                    showIdeas = true,
                    soundsEnabled = true,
                    onboardingCompleted = false,
                    askBeforeSend = true,
                    undoSendEnabled = true,
                    streakDays = 1L,
                    lastStreakDate = todayIso(),
                    monthlyPoolLimit = 100000L,
                    monthlyPoolUsed = 0L,
                    planName = "Free",
                    referralCode = "SAARLOCAL",
                    referredByCode = "",
                    createdAtMillis = now,
                    updatedAtMillis = now,
                )
            )
        }
    }

    suspend fun updateProfile(fields: Map<String, Any?>): Result<Unit> = runCatchingLocal("updateProfile") {
        val now = System.currentTimeMillis()
        val current = dao.getProfileOnce(LOCAL_USER_ID) ?: UserProfileEntity(
            id = LOCAL_USER_ID,
            userId = LOCAL_USER_ID,
            lastStreakDate = todayIso(),
            createdAtMillis = now,
            updatedAtMillis = now,
        )
        val updated = current.copy(
            displayName = (fields["displayName"] as? String)?.trim()?.take(80) ?: current.displayName,
            assistantName = (fields["assistantName"] as? String)?.trim()?.take(24)?.ifEmpty { "Momo" } ?: current.assistantName,
            language = (fields["language"] as? String)?.trim()?.take(16) ?: current.language,
            themeId = (fields["themeId"] as? String)?.trim()?.take(40) ?: current.themeId,
            momoGender = (fields["momoGender"] as? String)?.trim()?.take(16) ?: current.momoGender,
            momoStyle = (fields["momoStyle"] as? String)?.trim()?.take(16) ?: current.momoStyle,
            activityLevel = (fields["activityLevel"] as? String)?.trim()?.take(24) ?: current.activityLevel,
            speechBubbles = (fields["speechBubbles"] as? Boolean) ?: current.speechBubbles,
            funLines = (fields["funLines"] as? Boolean) ?: current.funLines,
            showIdeas = (fields["showIdeas"] as? Boolean) ?: current.showIdeas,
            soundsEnabled = (fields["soundsEnabled"] as? Boolean) ?: current.soundsEnabled,
            onboardingCompleted = (fields["onboardingCompleted"] as? Boolean) ?: current.onboardingCompleted,
            askBeforeSend = (fields["askBeforeSend"] as? Boolean) ?: current.askBeforeSend,
            undoSendEnabled = (fields["undoSendEnabled"] as? Boolean) ?: current.undoSendEnabled,
            streakDays = (fields["streakDays"] as? Number)?.toLong() ?: current.streakDays,
            lastStreakDate = (fields["lastStreakDate"] as? String) ?: current.lastStreakDate,
            monthlyPoolLimit = (fields["monthlyPoolLimit"] as? Number)?.toLong() ?: current.monthlyPoolLimit,
            monthlyPoolUsed = (fields["monthlyPoolUsed"] as? Number)?.toLong() ?: current.monthlyPoolUsed,
            planName = (fields["planName"] as? String) ?: current.planName,
            referralCode = (fields["referralCode"] as? String) ?: current.referralCode,
            referredByCode = (fields["referredByCode"] as? String) ?: current.referredByCode,
            updatedAtMillis = now,
        )
        dao.upsertProfile(updated)
    }

    suspend fun recordDailyStreakAndUsage(tokensUsedDelta: Long): Result<Unit> =
        runCatchingLocal("recordDailyStreakAndUsage") {
            val now = System.currentTimeMillis()
            val today = todayIso()
            val current = dao.getProfileOnce(LOCAL_USER_ID) ?: UserProfileEntity(
                id = LOCAL_USER_ID,
                userId = LOCAL_USER_ID,
                lastStreakDate = today,
                createdAtMillis = now,
                updatedAtMillis = now,
            )
            val nextStreak = if (current.lastStreakDate == today) current.streakDays else current.streakDays + 1L
            val nextUsed = (current.monthlyPoolUsed + tokensUsedDelta.coerceAtLeast(1L)).coerceAtMost(10000000L)
            dao.upsertProfile(
                current.copy(
                    streakDays = nextStreak,
                    lastStreakDate = today,
                    monthlyPoolUsed = nextUsed,
                    updatedAtMillis = now,
                )
            )
        }

    // --- Chats & Messages ---

    fun observeChats(@Suppress("UNUSED_PARAMETER") userId: String = LOCAL_USER_ID): Flow<List<ChatThread>> =
        dao.observeChats().map { list -> list.map { it.toDomain() } }

    suspend fun createChat(title: String = "New chat"): Result<String> = runCatchingLocal("createChat") {
        val id = newId()
        val now = System.currentTimeMillis()
        dao.insertChat(
            ChatThreadEntity(
                id = id,
                title = title.trim().take(120).ifEmpty { "New chat" },
                pinned = false,
                lastMessagePreview = "",
                messageCount = 0L,
                createdAtMillis = now,
                updatedAtMillis = now,
            )
        )
        id
    }

    suspend fun updateChat(chatId: String, title: String? = null, pinned: Boolean? = null): Result<Unit> =
        runCatchingLocal("updateChat") {
            val current = dao.getChatOnce(chatId) ?: return@runCatchingLocal
            dao.updateChat(
                current.copy(
                    title = title?.trim()?.take(120)?.ifEmpty { "Chat" } ?: current.title,
                    pinned = pinned ?: current.pinned,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            )
        }

    suspend fun deleteChat(chatId: String): Result<Unit> = runCatchingLocal("deleteChat") {
        dao.deleteChat(chatId)
    }

    fun observeMessages(
        @Suppress("UNUSED_PARAMETER") userId: String = LOCAL_USER_ID,
        chatId: String,
    ): Flow<List<ChatMessage>> = dao.observeMessages(chatId).map { list -> list.map { it.toDomain() } }

    suspend fun addMessage(
        chatId: String,
        role: String,
        content: String,
        status: String = "done",
        stepsSummary: String? = null,
        stepItems: List<String> = emptyList(),
        actionHint: String? = null,
        questionOptions: List<String> = emptyList(),
        replyToText: String? = null,
        attachmentLabel: String? = null,
        updateChatTitle: String? = null,
    ): Result<String> = runCatchingLocal("addMessage") {
        val now = System.currentTimeMillis()
        val safeContent = content.take(39000)
        val chat = dao.getChatOnce(chatId) ?: ChatThreadEntity(
            id = chatId,
            title = updateChatTitle?.trim()?.take(120)?.ifEmpty { "New chat" } ?: "New chat",
            pinned = false,
            lastMessagePreview = "",
            messageCount = 0L,
            createdAtMillis = now,
            updatedAtMillis = now,
        ).also { dao.insertChat(it) }

        val msgId = newId()
        dao.upsertMessage(
            ChatMessageEntity(
                id = msgId,
                chatId = chatId,
                role = role,
                content = safeContent,
                status = status,
                stepsSummary = stepsSummary?.take(200).orEmpty(),
                stepItems = stepItems.take(60),
                actionHint = actionHint?.take(100).orEmpty(),
                questionOptions = questionOptions.take(10),
                replyToText = replyToText?.take(300).orEmpty(),
                attachmentLabel = attachmentLabel?.take(200).orEmpty(),
                createdAtMillis = now,
            )
        )
        dao.updateChat(
            chat.copy(
                title = updateChatTitle?.trim()?.take(120)?.ifEmpty { chat.title } ?: chat.title,
                lastMessagePreview = safeContent.replace("\n", " ").take(280),
                messageCount = chat.messageCount + 1L,
                updatedAtMillis = now,
            )
        )
        msgId
    }

    suspend fun updateMessage(
        chatId: String,
        messageId: String,
        content: String,
        status: String,
        stepsSummary: String? = null,
        stepItems: List<String>? = null,
        actionHint: String? = null,
        questionOptions: List<String>? = null,
    ): Result<Unit> = runCatchingLocal("updateMessage") {
        val now = System.currentTimeMillis()
        val safeContent = content.take(39000)
        val current = dao.getMessageOnce(messageId) ?: return@runCatchingLocal
        dao.updateMessage(
            current.copy(
                content = safeContent,
                status = status,
                stepsSummary = stepsSummary?.take(200) ?: current.stepsSummary,
                stepItems = stepItems?.take(60) ?: current.stepItems,
                actionHint = actionHint?.take(100) ?: current.actionHint,
                questionOptions = questionOptions?.take(10) ?: current.questionOptions,
            )
        )
        dao.getChatOnce(chatId)?.let { chat ->
            dao.updateChat(
                chat.copy(
                    lastMessagePreview = safeContent.replace("\n", " ").take(280),
                    updatedAtMillis = now,
                )
            )
        }
    }

    // --- Scheduled Tasks ---

    fun observeTasks(@Suppress("UNUSED_PARAMETER") userId: String = LOCAL_USER_ID): Flow<List<ScheduledTaskDoc>> =
        dao.observeTasks().map { list -> list.map { it.toDomain() } }

    suspend fun addScheduledTask(
        instruction: String,
        scheduleLabel: String,
        repeatRule: String,
        triggerAtMillis: Long,
        status: String = "scheduled",
        lastResult: String? = null,
    ): Result<String> = runCatchingLocal("addScheduledTask") {
        val id = newId()
        val now = System.currentTimeMillis()
        dao.upsertTask(
            ScheduledTaskEntity(
                id = id,
                instruction = instruction.trim().take(1000).ifEmpty { "Task" },
                scheduleLabel = scheduleLabel.trim().take(120).ifEmpty { "Once" },
                repeatRule = repeatRule,
                triggerAtMillis = triggerAtMillis,
                status = status,
                lastResult = lastResult?.take(500).orEmpty(),
                runCount = 0L,
                createdAtMillis = now,
                updatedAtMillis = now,
            )
        )
        id
    }

    suspend fun updateScheduledTaskStatus(taskId: String, status: String, lastResult: String? = null): Result<Unit> =
        runCatchingLocal("updateScheduledTaskStatus") {
            val current = dao.getTaskOnce(taskId) ?: return@runCatchingLocal
            dao.upsertTask(
                current.copy(
                    status = status,
                    lastResult = lastResult?.take(500) ?: current.lastResult,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            )
        }

    suspend fun updateScheduledTask(
        taskId: String,
        instruction: String? = null,
        scheduleLabel: String? = null,
    ): Result<Unit> = runCatchingLocal("updateScheduledTask") {
        val current = dao.getTaskOnce(taskId) ?: return@runCatchingLocal
        dao.upsertTask(
            current.copy(
                instruction = instruction?.trim()?.take(1000)?.ifEmpty { current.instruction } ?: current.instruction,
                scheduleLabel = scheduleLabel?.trim()?.take(120)?.ifEmpty { current.scheduleLabel } ?: current.scheduleLabel,
                updatedAtMillis = System.currentTimeMillis(),
            )
        )
    }

    suspend fun deleteScheduledTask(taskId: String): Result<Unit> = runCatchingLocal("deleteScheduledTask") {
        dao.deleteTask(taskId)
    }

    // --- Automations ---

    fun observeAutomations(@Suppress("UNUSED_PARAMETER") userId: String = LOCAL_USER_ID): Flow<List<AutomationRuleDoc>> =
        dao.observeAutomations().map { list -> list.map { it.toDomain() } }

    suspend fun addAutomation(
        name: String,
        appFilter: String,
        senderFilter: String?,
        keywordFilter: String?,
        timeWindow: String?,
        daysRule: String,
        actionInstruction: String,
        frequency: String,
    ): Result<String> = runCatchingLocal("addAutomation") {
        val id = newId()
        val now = System.currentTimeMillis()
        dao.upsertAutomation(
            AutomationRuleEntity(
                id = id,
                name = name.trim().take(100).ifEmpty { "Rule" },
                appFilter = appFilter.trim().take(120),
                senderFilter = senderFilter?.trim()?.take(120).orEmpty(),
                keywordFilter = keywordFilter?.trim()?.take(240).orEmpty(),
                timeWindow = timeWindow?.trim()?.take(60).orEmpty(),
                daysRule = daysRule,
                actionInstruction = actionInstruction.trim().take(1000).ifEmpty { "Notify me" },
                frequency = frequency,
                active = true,
                runCount = 0L,
                lastRunAtMillis = 0L,
                createdAtMillis = now,
                updatedAtMillis = now,
            )
        )
        id
    }

    suspend fun setAutomationActive(ruleId: String, active: Boolean): Result<Unit> =
        runCatchingLocal("setAutomationActive") {
            val current = dao.getAutomationOnce(ruleId) ?: return@runCatchingLocal
            dao.upsertAutomation(
                current.copy(
                    active = active,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            )
        }

    suspend fun deleteAutomation(ruleId: String): Result<Unit> = runCatchingLocal("deleteAutomation") {
        dao.deleteAutomation(ruleId)
    }

    // --- Learned Tasks ---

    fun observeLearnedTasks(@Suppress("UNUSED_PARAMETER") userId: String = LOCAL_USER_ID): Flow<List<LearnedTaskDoc>> =
        dao.observeLearnedTasks().map { list -> list.map { it.toDomain() } }

    suspend fun addLearnedTask(name: String, appName: String, steps: List<String>): Result<String> =
        runCatchingLocal("addLearnedTask") {
            val id = newId()
            val now = System.currentTimeMillis()
            dao.upsertLearnedTask(
                LearnedTaskEntity(
                    id = id,
                    name = name.trim().take(120).ifEmpty { "Learned task" },
                    appName = appName.trim().take(80),
                    steps = steps.take(15),
                    mastery = if (steps.size <= 3) "mastered" else "learning",
                    useCount = 1L,
                    lastUsedAtMillis = now,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                )
            )
            id
        }

    suspend fun deleteLearnedTask(learnedId: String): Result<Unit> = runCatchingLocal("deleteLearnedTask") {
        dao.deleteLearnedTask(learnedId)
    }

    // --- Memory Entries ---

    fun observeMemories(@Suppress("UNUSED_PARAMETER") userId: String = LOCAL_USER_ID): Flow<List<MemoryEntryDoc>> =
        dao.observeMemories().map { list -> list.map { it.toDomain() } }

    suspend fun addMemory(category: String, keyLabel: String, valueText: String): Result<String> =
        runCatchingLocal("addMemory") {
            val id = newId()
            val now = System.currentTimeMillis()
            dao.upsertMemory(
                MemoryEntryEntity(
                    id = id,
                    category = category,
                    keyLabel = keyLabel.trim().take(100).ifEmpty { "Note" },
                    valueText = valueText.trim().take(1000).ifEmpty { "-" },
                    createdAtMillis = now,
                    updatedAtMillis = now,
                )
            )
            id
        }

    suspend fun updateMemory(memoryId: String, keyLabel: String? = null, valueText: String? = null): Result<Unit> =
        runCatchingLocal("updateMemory") {
            val current = dao.getMemoryOnce(memoryId) ?: return@runCatchingLocal
            dao.upsertMemory(
                current.copy(
                    keyLabel = keyLabel?.trim()?.take(100)?.ifEmpty { current.keyLabel } ?: current.keyLabel,
                    valueText = valueText?.trim()?.take(1000)?.ifEmpty { current.valueText } ?: current.valueText,
                    updatedAtMillis = System.currentTimeMillis(),
                )
            )
        }

    suspend fun deleteMemory(memoryId: String): Result<Unit> = runCatchingLocal("deleteMemory") {
        dao.deleteMemory(memoryId)
    }

    // --- Mini Apps ---

    fun observeMiniApps(@Suppress("UNUSED_PARAMETER") userId: String = LOCAL_USER_ID): Flow<List<MiniAppDoc>> =
        dao.observeMiniApps().map { list -> list.map { it.toDomain() } }

    suspend fun addMiniApp(title: String, description: String, htmlContent: String): Result<String> =
        runCatchingLocal("addMiniApp") {
            val id = newId()
            val now = System.currentTimeMillis()
            dao.upsertMiniApp(
                MiniAppEntity(
                    id = id,
                    title = title.trim().take(80).ifEmpty { "Mini App" },
                    description = description.trim().take(300),
                    htmlContent = htmlContent.take(119000),
                    createdAtMillis = now,
                    updatedAtMillis = now,
                )
            )
            addFileEntry(
                name = "${title.trim().take(60).ifEmpty { "mini_app" }}.html",
                category = "mini_app",
                source = "made",
                mimeType = "text/html",
                sizeBytes = htmlContent.toByteArray().size.toLong(),
            )
            id
        }

    suspend fun deleteMiniApp(appId: String): Result<Unit> = runCatchingLocal("deleteMiniApp") {
        dao.deleteMiniApp(appId)
    }

    // --- Files ---

    fun observeFiles(@Suppress("UNUSED_PARAMETER") userId: String = LOCAL_USER_ID): Flow<List<FileEntryDoc>> =
        dao.observeFiles().map { list -> list.map { it.toDomain() } }

    suspend fun addFileEntry(
        name: String,
        category: String,
        source: String,
        mimeType: String,
        sizeBytes: Long,
        localPath: String? = null,
        chatId: String? = null,
    ): Result<String> = runCatchingLocal("addFileEntry") {
        val id = newId()
        dao.upsertFile(
            FileEntryEntity(
                id = id,
                name = name.trim().take(200).ifEmpty { "file" },
                category = category,
                source = source,
                mimeType = mimeType.take(120),
                localPath = localPath?.take(500).orEmpty(),
                chatId = chatId?.take(128).orEmpty(),
                sizeBytes = sizeBytes.coerceAtLeast(0L),
                createdAtMillis = System.currentTimeMillis(),
            )
        )
        id
    }

    suspend fun deleteFileEntry(fileId: String): Result<Unit> = runCatchingLocal("deleteFileEntry") {
        dao.deleteFile(fileId)
    }

    private inline fun <T> runCatchingLocal(op: String, block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Local DB operation failed: $op", e)
            Result.failure(e)
        }

    companion object {
        const val LOCAL_USER_ID = UserProfileEntity.LOCAL_USER_ID
        fun todayIso(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }
}

private fun UserProfileEntity.toDomain() = UserProfile(
    id = id,
    userId = userId,
    displayName = displayName,
    assistantName = assistantName,
    language = language,
    themeId = themeId,
    momoGender = momoGender,
    momoStyle = momoStyle,
    activityLevel = activityLevel,
    speechBubbles = speechBubbles,
    funLines = funLines,
    showIdeas = showIdeas,
    soundsEnabled = soundsEnabled,
    onboardingCompleted = onboardingCompleted,
    askBeforeSend = askBeforeSend,
    undoSendEnabled = undoSendEnabled,
    streakDays = streakDays,
    lastStreakDate = lastStreakDate,
    monthlyPoolLimit = monthlyPoolLimit,
    monthlyPoolUsed = monthlyPoolUsed,
    planName = planName,
    referralCode = referralCode,
    referredByCode = referredByCode,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

private fun ChatThreadEntity.toDomain() = ChatThread(
    id = id,
    title = title,
    pinned = pinned,
    lastMessagePreview = lastMessagePreview,
    messageCount = messageCount,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

private fun ChatMessageEntity.toDomain() = ChatMessage(
    id = id,
    role = role,
    content = content,
    status = status,
    stepsSummary = stepsSummary,
    stepItems = stepItems,
    actionHint = actionHint,
    questionOptions = questionOptions,
    replyToText = replyToText,
    attachmentLabel = attachmentLabel,
    createdAtMillis = createdAtMillis,
)

private fun ScheduledTaskEntity.toDomain() = ScheduledTaskDoc(
    id = id,
    instruction = instruction,
    scheduleLabel = scheduleLabel,
    repeatRule = repeatRule,
    triggerAtMillis = triggerAtMillis,
    status = status,
    lastResult = lastResult,
    runCount = runCount,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

private fun AutomationRuleEntity.toDomain() = AutomationRuleDoc(
    id = id,
    name = name,
    appFilter = appFilter,
    senderFilter = senderFilter,
    keywordFilter = keywordFilter,
    timeWindow = timeWindow,
    daysRule = daysRule,
    actionInstruction = actionInstruction,
    frequency = frequency,
    active = active,
    runCount = runCount,
    lastRunAtMillis = lastRunAtMillis,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

private fun LearnedTaskEntity.toDomain() = LearnedTaskDoc(
    id = id,
    name = name,
    appName = appName,
    steps = steps,
    mastery = mastery,
    useCount = useCount,
    lastUsedAtMillis = lastUsedAtMillis,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

private fun MemoryEntryEntity.toDomain() = MemoryEntryDoc(
    id = id,
    category = category,
    keyLabel = keyLabel,
    valueText = valueText,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

private fun MiniAppEntity.toDomain() = MiniAppDoc(
    id = id,
    title = title,
    description = description,
    htmlContent = htmlContent,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
)

private fun FileEntryEntity.toDomain() = FileEntryDoc(
    id = id,
    name = name,
    category = category,
    source = source,
    mimeType = mimeType,
    localPath = localPath,
    chatId = chatId,
    sizeBytes = sizeBytes,
    createdAtMillis = createdAtMillis,
)
