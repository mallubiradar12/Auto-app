package com.example.services

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import com.example.agent.SafetyGuard
import com.example.data.prefs.AppPreferences
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

data class CapturedNotification(
    val id: String,
    val shortRef: String,
    val appPackage: String,
    val appName: String,
    val category: String, // email, whatsapp, telegram, sms, social, system, other
    val title: String,
    val text: String,
    val subText: String = "",
    val timestampMillis: Long,
    val canReplyInline: Boolean = false,
)

private data class ReplyActionHandle(
    val actionIntent: PendingIntent,
    val remoteInputs: Array<RemoteInput>,
)

class SaarthiNotificationListener : NotificationListenerService() {

    private val listenerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val alertedReplyTimestamps = LinkedHashMap<String, Long>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        _connected.value = true
        refreshActiveNotifications()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (instance === this) instance = null
        _connected.value = false
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching {
            alertTts?.stop()
            alertTts?.shutdown()
        }
        alertTts = null
        listenerScope.cancel()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.packageName == packageName) return
        val item = parseNotification(sbn) ?: return
        upsertNotification(item, extractReplyHandle(sbn.notification))
        maybeNotifyAutoReplyPreview(item)
    }

    private var alertTts: TextToSpeech? = null
    private var alertTtsReady = false

    private fun ensureAlertTts() {
        if (alertTts != null) return
        runCatching {
            alertTts = TextToSpeech(applicationContext) { status ->
                alertTtsReady = status == TextToSpeech.SUCCESS
                if (alertTtsReady) {
                    runCatching { alertTts?.language = Locale("en", "IN") }
                }
            }
        }
    }

    private fun isHeadsetOrBluetoothAudioConnected(): Boolean {
        val am = getSystemService(AudioManager::class.java) ?: return false
        val outputs = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull() ?: return false
        return outputs.any { dev ->
            dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
    }

    private fun maybeNotifyAutoReplyPreview(item: CapturedNotification) {
        if (!item.canReplyInline) return
        if (SafetyGuard.isBankingOrPaymentPackage(item.appPackage)) return
        if (item.text.startsWith("[Hidden sensitive")) return

        val now = System.currentTimeMillis()
        val lastAt = alertedReplyTimestamps[item.id] ?: 0L
        if (now - lastAt < 30_000L) return

        listenerScope.launch {
            val prefs = runCatching { AppPreferences(applicationContext).stateFlow.first() }.getOrNull() ?: return@launch
            val shouldVoiceRead = prefs.voiceReadMessages &&
                item.category in setOf("whatsapp", "telegram", "sms", "email") &&
                (!prefs.voiceReadHeadphonesOnly || isHeadsetOrBluetoothAudioConnected())

            if (shouldVoiceRead) {
                ensureAlertTts()
                if (alertTtsReady) {
                    val spoken = "Message on ${item.appName} from ${item.title}: ${item.text.take(140)}. Open the notification to dictate a reply."
                    runCatching {
                        alertTts?.speak(spoken, TextToSpeech.QUEUE_ADD, null, "msg_${item.shortRef}")
                    }
                }
                TaskNotificationHelper.notifyAutoReplyPreview(
                    context = applicationContext,
                    shortRef = item.shortRef,
                    appName = item.appName,
                    sender = item.title,
                    messagePreview = item.text,
                    tone = prefs.autoReplyTone,
                    withVoiceDictate = true,
                )
            }

            if (!prefs.autoReplyActive) return@launch
            if (!matchesAutoReplyFilter(item, prefs.autoReplyApp, prefs.autoReplyTarget)) return@launch

            alertedReplyTimestamps[item.id] = now
            if (alertedReplyTimestamps.size > 100) {
                alertedReplyTimestamps.keys.firstOrNull()?.let { alertedReplyTimestamps.remove(it) }
            }
            TaskNotificationHelper.notifyAutoReplyPreview(
                context = applicationContext,
                shortRef = item.shortRef,
                appName = item.appName,
                sender = item.title,
                messagePreview = item.text,
                tone = prefs.autoReplyTone,
                withVoiceDictate = prefs.voiceReadMessages,
            )
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        val key = sbn.key ?: return
        replyHandles.remove(key)
        _notifications.value = _notifications.value.filterNot { it.id == key }
    }

    fun refreshActiveNotifications(): List<CapturedNotification> {
        val active = runCatching { activeNotifications }.getOrNull().orEmpty()
        for (sbn in active) {
            if (sbn.packageName == packageName) continue
            val item = parseNotification(sbn) ?: continue
            upsertNotification(item, extractReplyHandle(sbn.notification))
        }
        return _notifications.value
    }

    fun dismissById(key: String): Boolean {
        return runCatching {
            cancelNotification(key)
            replyHandles.remove(key)
            _notifications.value = _notifications.value.filterNot { it.id == key }
            true
        }.getOrDefault(false)
    }

    fun sendInlineReply(notificationId: String, replyText: String): Pair<Boolean, String> {
        val handle = replyHandles[notificationId]
            ?: return false to "This notification does not support quick reply. Open the app to reply."
        val remoteInput = handle.remoteInputs.firstOrNull()
            ?: return false to "No reply input found on this notification."
        if (SafetyGuard.containsSensitiveCredential(replyText)) {
            return false to "Blocked: Saarthi never sends passwords, OTPs, UPI PINs, or card numbers."
        }
        val fillIn = Intent()
        val bundle = Bundle().apply {
            putCharSequence(remoteInput.resultKey, replyText.trim())
        }
        RemoteInput.addResultsToIntent(arrayOf(remoteInput), fillIn, bundle)
        return try {
            handle.actionIntent.send(this, 0, fillIn)
            true to "Reply sent."
        } catch (e: PendingIntent.CanceledException) {
            replyHandles.remove(notificationId)
            false to "Notification expired before replying. Open the app to send your message."
        } catch (e: Exception) {
            false to "Could not send quick reply: ${e.localizedMessage}"
        }
    }

    private fun parseNotification(sbn: StatusBarNotification): CapturedNotification? {
        val extras = sbn.notification.extras ?: return null
        val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty().trim()
        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val title = when {
            convTitle.isNotEmpty() && rawTitle.isNotEmpty() && convTitle != rawTitle -> "$convTitle ($rawTitle)"
            convTitle.isNotEmpty() -> convTitle
            else -> rawTitle
        }
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty().trim()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty().trim()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().trim()
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()

        val messagingLines = extractMessagingLines(extras)

        val bodyText = when {
            messagingLines.isNotEmpty() -> messagingLines.takeLast(5).joinToString(" | ")
            bigText.length > normalText.length -> bigText
            textLines.isNotEmpty() -> textLines.take(6).joinToString(" | ")
            else -> normalText
        }.take(600)

        if (title.isEmpty() && bodyText.isEmpty()) return null

        val pkg = sbn.packageName.orEmpty()
        val appLabel = runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))

        val category = classifyCategory(pkg, appLabel, sbn.notification.category)
        val hasReply = extractReplyHandle(sbn.notification) != null
        val redactedBody = if (SafetyGuard.containsSensitiveCredential(bodyText)) {
            "[Hidden sensitive message / OTP / credential]"
        } else {
            bodyText
        }

        val id = sbn.key ?: "${pkg}_${sbn.postTime}"
        val shortRef = refForKey(id)

        return CapturedNotification(
            id = id,
            shortRef = shortRef,
            appPackage = pkg,
            appName = appLabel,
            category = category,
            title = title.ifBlank { appLabel },
            text = redactedBody,
            subText = subText,
            timestampMillis = sbn.postTime,
            canReplyInline = hasReply,
        )
    }

    private fun extractMessagingLines(extras: Bundle): List<String> {
        return runCatching {
            val rawMessages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.filterIsInstance<Bundle>()?.toTypedArray()
            } ?: return@runCatching emptyList()
            rawMessages.mapNotNull { msg ->
                val text = msg.getCharSequence("text")?.toString()?.trim().orEmpty()
                val sender = msg.getCharSequence("sender")?.toString()?.trim().orEmpty()
                when {
                    text.isEmpty() -> null
                    sender.isNotEmpty() -> "$sender: $text"
                    else -> text
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun extractReplyHandle(notification: Notification): ReplyActionHandle? {
        val actions = notification.actions ?: return null
        for (action in actions) {
            val inputs = action.remoteInputs
            val intent = action.actionIntent
            if (!inputs.isNullOrEmpty() && intent != null) {
                val title = action.title?.toString()?.lowercase().orEmpty()
                if (title.contains("reply") || title.contains("respond") || inputs.any { it.allowFreeFormInput }) {
                    return ReplyActionHandle(intent, inputs)
                }
            }
        }
        return null
    }

    private fun upsertNotification(item: CapturedNotification, replyHandle: ReplyActionHandle?) {
        if (replyHandle != null) replyHandles[item.id] = replyHandle
        val current = _notifications.value.toMutableList()
        current.removeAll { it.id == item.id }
        current.add(0, item)
        _notifications.value = current.take(100)
    }

    private fun refForKey(key: String): String {
        val existing = keyToRef[key]
        if (existing != null) return existing
        val ref = "m${refCounter++}"
        keyToRef[key] = ref
        if (keyToRef.size > 200) {
            val oldest = keyToRef.keys.firstOrNull()
            if (oldest != null) keyToRef.remove(oldest)
        }
        return ref
    }

    companion object {
        @Volatile
        var instance: SaarthiNotificationListener? = null
            private set

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        private val _notifications = MutableStateFlow<List<CapturedNotification>>(emptyList())
        val notifications: StateFlow<List<CapturedNotification>> = _notifications.asStateFlow()

        private val replyHandles = mutableMapOf<String, ReplyActionHandle>()
        private val keyToRef = LinkedHashMap<String, String>()
        private var refCounter = 1

        fun findByRefOrQuery(refOrQuery: String): CapturedNotification? {
            val q = refOrQuery.trim().lowercase()
            if (q.isEmpty()) return _notifications.value.firstOrNull { it.canReplyInline }
            return _notifications.value.firstOrNull { it.shortRef.equals(q, true) || it.id == refOrQuery }
                ?: _notifications.value.firstOrNull { it.canReplyInline && (it.title.contains(q, true) || it.appName.contains(q, true)) }
                ?: _notifications.value.firstOrNull { it.title.contains(q, true) || it.appName.contains(q, true) }
        }

        fun classifyCategory(pkg: String, label: String, notifCat: String?): String {
            val p = pkg.lowercase()
            val l = label.lowercase()
            return when {
                p == "com.whatsapp" || p == "com.whatsapp.w4b" || "whatsapp" in l -> "whatsapp"
                p.startsWith("org.telegram") || "telegram" in l -> "telegram"
                p == "com.google.android.gm" || "outlook" in p || "yahoo.mobile.client.android.mail" in p ||
                    "protonmail" in p || "k9" in p || "email" in p || "mail" in l ||
                    notifCat == Notification.CATEGORY_EMAIL -> "email"
                p.contains("messaging") || p.contains(".mms") || p.contains("sms") || "messages" == l -> "sms"
                p.contains("instagram") || p.contains("facebook") || p.contains("twitter") || p.contains("snapchat") -> "social"
                notifCat == Notification.CATEGORY_SYSTEM || p == "android" || p == "com.android.systemui" -> "system"
                else -> "other"
            }
        }

        fun matchesAutoReplyFilter(item: CapturedNotification, appFilter: String, targetFilter: String): Boolean {
            val af = appFilter.trim().lowercase()
            val appMatches = af.isEmpty() || af == "all" || af == "any" || af == "all apps" ||
                item.appName.lowercase().contains(af) ||
                item.category.equals(af, true) ||
                (af.contains("whatsapp") && item.category == "whatsapp") ||
                (af.contains("telegram") && item.category == "telegram") ||
                ((af.contains("mail") || af.contains("email") || af.contains("gmail")) && item.category == "email") ||
                ((af.contains("sms") || af.contains("message")) && item.category == "sms")
            if (!appMatches) return false

            val tf = targetFilter.trim().lowercase()
            if (tf.isEmpty() || tf == "all" || tf == "all messages" || tf == "everyone") return true
            return item.title.lowercase().contains(tf) || item.text.lowercase().contains(tf)
        }
    }
}
