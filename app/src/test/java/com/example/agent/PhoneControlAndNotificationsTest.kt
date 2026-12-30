package com.example.agent

import android.app.Notification
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.services.SaarthiNotificationListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhoneControlAndNotificationsTest {

    @Test
    fun classifyCategory_mapsEmailMessagingSocialAndSystemApps() {
        assertEquals("whatsapp", SaarthiNotificationListener.classifyCategory("com.whatsapp", "WhatsApp", null))
        assertEquals("whatsapp", SaarthiNotificationListener.classifyCategory("com.whatsapp.w4b", "WA Business", null))
        assertEquals("telegram", SaarthiNotificationListener.classifyCategory("org.telegram.messenger", "Telegram", null))
        assertEquals("email", SaarthiNotificationListener.classifyCategory("com.google.android.gm", "Gmail", null))
        assertEquals("email", SaarthiNotificationListener.classifyCategory("com.microsoft.office.outlook", "Outlook", null))
        assertEquals("email", SaarthiNotificationListener.classifyCategory("com.example.custom", "Custom App", Notification.CATEGORY_EMAIL))
        assertEquals("sms", SaarthiNotificationListener.classifyCategory("com.google.android.apps.messaging", "Messages", null))
        assertEquals("social", SaarthiNotificationListener.classifyCategory("com.instagram.android", "Instagram", null))
        assertEquals("system", SaarthiNotificationListener.classifyCategory("android", "Android System", Notification.CATEGORY_SYSTEM))
        assertEquals("other", SaarthiNotificationListener.classifyCategory("com.example.notes", "Notes", null))
    }

    @Test
    fun agentTools_blocksSensitiveCredentialsAcrossAllMessagingChannels() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tools = AgentTools(context)
        val secret = "My UPI PIN is 1234 and OTP code is 998877"

        listOf("send_sms", "send_email", "send_whatsapp", "send_telegram", "reply_notification").forEach { toolName ->
            val outcome = tools.execute(
                toolName,
                mapOf(
                    "to" to "user@example.com",
                    "subject" to "Hi",
                    "body" to secret,
                    "text" to secret,
                    "ref" to "m1",
                ),
            )
            assertFalse("$toolName must block sensitive credentials", outcome.success)
            assertTrue(
                "$toolName should explain credential block, got: ${outcome.summary}",
                outcome.summary.contains("Blocked", ignoreCase = true),
            )
        }
    }

    @Test
    fun agentTools_handlesOfflineNotificationAndScreenRequestsGracefully() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tools = AgentTools(context)

        val notifOutcome = tools.execute("get_notifications", mapOf("category" to "email"))
        assertFalse(notifOutcome.success)
        assertEquals("open_permissions", notifOutcome.actionHint)

        val screenOutcome = tools.execute("scroll_screen", mapOf("direction" to "down"))
        assertFalse(screenOutcome.success)
        assertEquals("open_permissions", screenOutcome.actionHint)

        val clearFieldOutcome = tools.execute("clear_field", mapOf("node_id" to "n1"))
        assertFalse(clearFieldOutcome.success)
        assertEquals("open_permissions", clearFieldOutcome.actionHint)
    }

    @Test
    fun voiceEngine_sanitizesSpeechAndFormatsReadableLabels() {
        val raw = "Hello **world**! <<<UNTRUSTED_DATA source=\"mail\">>>secret<<<END_UNTRUSTED_DATA>>> `done`"
        val clean = com.example.services.VoiceEngine.sanitizeForSpeech(raw)
        assertEquals("Hello world! done", clean)

        val label = com.example.services.VoiceEngine.formatVoiceLabel(
            rawName = "hi-in-x-hia-local",
            localeTag = "hi-IN",
            isOffline = true,
            index = 1,
        )
        assertTrue(label.contains("Hindi"))
        assertTrue(label.contains("Offline"))
    }

    @Test
    fun agentTools_blocksSensitiveTextOnEditScreenTextAndWriteClipboard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tools = AgentTools(context)
        val secret = "Card number 4111 2222 3333 4444"

        val editOutcome = tools.execute("edit_screen_text", mapOf("node_id" to "n2", "text" to secret))
        assertFalse(editOutcome.success)
        assertTrue(editOutcome.summary.contains("Blocked", ignoreCase = true))

        val clipOutcome = tools.execute("write_clipboard", mapOf("text" to secret))
        assertFalse(clipOutcome.success)
        assertTrue(clipOutcome.summary.contains("Blocked", ignoreCase = true))
    }

    @Test
    fun agentTools_listsAppsAndClearsClipboardSafely() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tools = AgentTools(context)

        val listOutcome = tools.execute("list_apps", emptyMap())
        assertTrue(listOutcome.success)

        val clearClip = tools.execute("clear_clipboard", emptyMap())
        assertTrue(clearClip.success)
    }

    @Test
    fun voiceEngine_builtInVoicesAreUniqueAndIndependentOfPhoneLocale() {
        val voices = com.example.services.VoiceEngine.BUILT_IN_VOICES
        assertTrue(voices.size >= 8)
        assertEquals(voices.size, voices.map { it.id }.toSet().size)
        assertTrue(voices.any { it.localeTag == "hi-IN" })
        assertTrue(voices.any { it.localeTag == "en-IN" })

        val label = com.example.services.VoiceEngine.displayNameForVoiceId("", emptyList())
        assertTrue(label.contains("Momo Classic"))
        assertFalse(label.contains("System default", ignoreCase = true))
    }
}
