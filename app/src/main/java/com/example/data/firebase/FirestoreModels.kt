package com.example.data.firebase

/**
 * Plain Kotlin models used across Saarthi's UI, ViewModel, and local Room storage.
 * All data stays locally on the device (no cloud database or sign-in required).
 */
data class UserProfile(
    val id: String = "local_user",
    val userId: String = "local_user",
    val displayName: String = "Friend",
    val assistantName: String = "Momo",
    val language: String = "en",
    val themeId: String = "sunrise_light",
    val momoGender: String = "boy",
    val momoStyle: String = "3d",
    val activityLevel: String = "normal",
    val speechBubbles: Boolean = true,
    val funLines: Boolean = true,
    val showIdeas: Boolean = true,
    val soundsEnabled: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val askBeforeSend: Boolean = true,
    val undoSendEnabled: Boolean = true,
    val streakDays: Long = 1L,
    val lastStreakDate: String = "",
    val monthlyPoolLimit: Long = 100000L,
    val monthlyPoolUsed: Long = 0L,
    val planName: String = "Free",
    val referralCode: String = "",
    val referredByCode: String = "",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

data class ChatThread(
    val id: String = "",
    val title: String = "New chat",
    val pinned: Boolean = false,
    val lastMessagePreview: String = "",
    val messageCount: Long = 0L,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

data class ChatMessage(
    val id: String = "",
    val role: String = "user",
    val content: String = "",
    val status: String = "done",
    val stepsSummary: String = "",
    val stepItems: List<String> = emptyList(),
    val actionHint: String = "",
    val questionOptions: List<String> = emptyList(),
    val replyToText: String = "",
    val attachmentLabel: String = "",
    val createdAtMillis: Long = 0L,
)

data class ScheduledTaskDoc(
    val id: String = "",
    val instruction: String = "",
    val scheduleLabel: String = "",
    val repeatRule: String = "once",
    val triggerAtMillis: Long = 0L,
    val status: String = "scheduled",
    val lastResult: String = "",
    val runCount: Long = 0L,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

data class AutomationRuleDoc(
    val id: String = "",
    val name: String = "",
    val appFilter: String = "",
    val senderFilter: String = "",
    val keywordFilter: String = "",
    val timeWindow: String = "",
    val daysRule: String = "every_day",
    val actionInstruction: String = "",
    val frequency: String = "every_time",
    val active: Boolean = true,
    val runCount: Long = 0L,
    val lastRunAtMillis: Long = 0L,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

data class LearnedTaskDoc(
    val id: String = "",
    val name: String = "",
    val appName: String = "",
    val steps: List<String> = emptyList(),
    val mastery: String = "learning",
    val useCount: Long = 0L,
    val lastUsedAtMillis: Long = 0L,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

data class MemoryEntryDoc(
    val id: String = "",
    val category: String = "about",
    val keyLabel: String = "",
    val valueText: String = "",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

data class MiniAppDoc(
    val id: String = "",
    val title: String = "",
    val description: String = "",
    val htmlContent: String = "",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
)

data class FileEntryDoc(
    val id: String = "",
    val name: String = "",
    val category: String = "other",
    val source: String = "added",
    val mimeType: String = "application/octet-stream",
    val localPath: String = "",
    val chatId: String = "",
    val sizeBytes: Long = 0L,
    val createdAtMillis: Long = 0L,
)
