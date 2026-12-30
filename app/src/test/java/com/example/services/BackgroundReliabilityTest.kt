package com.example.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackgroundReliabilityTest {

    @Test
    fun localAlarmStore_encodeDecodeRoundTripsSafely() {
        val original = listOf(
            SavedAlarmRecord("t1", "Morning weather", 1_900_000_000_000L),
            SavedAlarmRecord("t2", "Read emails", 1_900_000_360_000L),
        )
        val encoded = LocalAlarmStore.encode(original)
        val decoded = LocalAlarmStore.decode(encoded)
        assertEquals(original, decoded)
        assertTrue(LocalAlarmStore.decode("not json").isEmpty())
    }

    @Test
    fun matchesAutoReplyFilter_matchesAppAndTargetCorrectly() {
        val waMsg = CapturedNotification(
            id = "k1",
            shortRef = "m1",
            appPackage = "com.whatsapp",
            appName = "WhatsApp",
            category = "whatsapp",
            title = "Rohan",
            text = "Are we meeting today?",
            timestampMillis = 123L,
            canReplyInline = true,
        )
        assertTrue(SaarthiNotificationListener.matchesAutoReplyFilter(waMsg, "WhatsApp", "All messages"))
        assertTrue(SaarthiNotificationListener.matchesAutoReplyFilter(waMsg, "All apps", "Rohan"))
        assertFalse(SaarthiNotificationListener.matchesAutoReplyFilter(waMsg, "Telegram", "All messages"))
        assertFalse(SaarthiNotificationListener.matchesAutoReplyFilter(waMsg, "WhatsApp", "Priya"))
    }
}
