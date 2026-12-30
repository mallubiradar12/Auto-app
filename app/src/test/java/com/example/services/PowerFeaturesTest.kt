package com.example.services

import com.example.data.local.DailyActivitySnapshot
import com.example.data.local.DailyActivityStore
import com.example.data.local.RoutineStore
import com.example.data.local.SmartTriggerRecord
import com.example.data.local.SmartTriggerStore
import com.example.data.local.SmartTriggerType
import com.example.ui.theme.MomoAccentTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PowerFeaturesTest {

    @Test
    fun wakeWord_matchesHeyMomoAndTrailingCommand() {
        val m1 = WakeWordService.matchWakePhrase("Hey Momo open YouTube")
        assertTrue(m1.matched)
        assertEquals("open YouTube", m1.trailingCommand)

        val m2 = WakeWordService.matchWakePhrase("ok saarthi")
        assertTrue(m2.matched)
        assertEquals("", m2.trailingCommand)

        val m3 = WakeWordService.matchWakePhrase("hello momo, set a timer for 5 minutes")
        assertTrue(m3.matched)
        assertEquals("set a timer for 5 minutes", m3.trailingCommand)

        val m4 = WakeWordService.matchWakePhrase("what is the weather today")
        assertFalse(m4.matched)
    }

    @Test
    fun smartReminderParser_handlesHourlyWeeklyDailyTomorrowAndRelative() {
        val nowCal = Calendar.getInstance().apply {
            set(2026, Calendar.WEDNESDAY, 2, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = nowCal.timeInMillis

        val hourly = SmartReminderParser.parse("every 2 hours drink water", now)
        assertEquals("hourly", hourly.repeatRule)
        assertEquals(2, hourly.intervalHours)
        assertTrue(hourly.instruction.contains("drink water", ignoreCase = true))
        assertEquals(now + 2 * 3_600_000L, hourly.triggerAtMillis)

        val weekly = SmartReminderParser.parse("remind me every Friday at 6 PM to back up photos", now)
        assertEquals("weekly", weekly.repeatRule)
        assertEquals(Calendar.FRIDAY, weekly.dayOfWeek)
        assertEquals(18, weekly.hourOfDay)
        assertEquals(0, weekly.minute)
        assertTrue(weekly.instruction.contains("back up photos", ignoreCase = true))
        assertTrue(weekly.scheduleLabel.contains("Fri"))

        val daily = SmartReminderParser.parse("daily at 7:30 am stretch", now)
        assertEquals("daily", daily.repeatRule)
        assertEquals(7, daily.hourOfDay)
        assertEquals(30, daily.minute)

        val tomorrow = SmartReminderParser.parse("tomorrow at 9 pm call mom", now)
        assertEquals("once", tomorrow.repeatRule)
        assertTrue(tomorrow.scheduleLabel.startsWith("Tomorrow"))

        val in30 = SmartReminderParser.parse("in 30 minutes check oven", now)
        assertEquals("once", in30.repeatRule)
        assertEquals(now + 30 * 60_000L, in30.triggerAtMillis)

        val nextWeekly = SmartReminderParser.computeNextOccurrence("weekly", 0, weekly.triggerAtMillis, weekly.triggerAtMillis + 60_000L)
        assertNotNull(nextWeekly)
        assertTrue(nextWeekly!! > weekly.triggerAtMillis)

        assertNull(SmartReminderParser.computeNextOccurrence("once", 0, now, now + 1000L))
    }

    @Test
    fun screenReaderAnalyzer_extractsDetailsAndProtectsSensitiveApps() {
        val sample = """
            Meeting on 14 Jan 2027 at 10:30 AM
            Call +91 98765 43210 or email team@example.com
            Venue: 42 MG Road, Bengaluru
            Your OTP is 123456
        """.trimIndent()
        val payload = ScreenReaderAnalyzer.captureFromText("com.android.chrome", sample)
        assertFalse(payload.pausedForSafety)
        assertTrue(payload.details.phoneNumbers.any { it.contains("98765") })
        assertTrue(payload.details.emails.contains("team@example.com"))
        assertTrue(payload.details.datesAndTimes.any { it.contains("14 Jan", ignoreCase = true) })
        assertTrue(payload.details.addresses.any { it.contains("MG Road", ignoreCase = true) })
        assertFalse(payload.rawText.contains("123456"))

        val blocked = ScreenReaderAnalyzer.captureFromText("com.phonepe.app", "Balance 10000")
        assertTrue(blocked.pausedForSafety)
        assertEquals("", blocked.rawText)
        ScreenReaderAnalyzer.consumePending()
    }

    @Test
    fun smartTriggerStore_enforcesTypeFilterAndCooldown() {
        val now = 1_000_000_000L
        val triggers = listOf(
            SmartTriggerRecord(
                id = "t1",
                name = "Bedside Charge",
                type = SmartTriggerType.CHARGING_CONNECTED,
                targetRoutineId = "preset_sleep",
                cooldownMinutes = 15,
                enabled = true,
                lastFiredMillis = 0L,
            ),
            SmartTriggerRecord(
                id = "t2",
                name = "Headphones",
                type = SmartTriggerType.BLUETOOTH_CONNECTED,
                filterLabel = "AirPods",
                targetInstruction = "Play music",
                cooldownMinutes = 10,
                enabled = true,
                lastFiredMillis = 0L,
            ),
            SmartTriggerRecord(
                id = "t3",
                name = "Cooldown Active",
                type = SmartTriggerType.CHARGING_CONNECTED,
                cooldownMinutes = 30,
                enabled = true,
                lastFiredMillis = now - 5 * 60_000L,
            ),
            SmartTriggerRecord(
                id = "t4",
                name = "Disabled",
                type = SmartTriggerType.WIFI_CONNECTED,
                enabled = false,
            ),
        )
        val chargeMatches = SmartTriggerStore.findMatchingTriggers(triggers, SmartTriggerType.CHARGING_CONNECTED, "Charger", now)
        assertEquals(listOf("t1"), chargeMatches.map { it.id })

        val btMiss = SmartTriggerStore.findMatchingTriggers(triggers, SmartTriggerType.BLUETOOTH_CONNECTED, "Car Audio", now)
        assertTrue(btMiss.isEmpty())

        val btHit = SmartTriggerStore.findMatchingTriggers(triggers, SmartTriggerType.BLUETOOTH_CONNECTED, "My AirPods Pro", now)
        assertEquals(listOf("t2"), btHit.map { it.id })

        val wifiOff = SmartTriggerStore.findMatchingTriggers(triggers, SmartTriggerType.WIFI_CONNECTED, "Wi-Fi", now)
        assertTrue(wifiOff.isEmpty())
    }

    @Test
    fun dailyActivitySnapshot_formatsSummaryAndRoundTrips() {
        val empty = DailyActivitySnapshot(dateKey = "2026-12-29")
        assertTrue(empty.summarySentence().contains("No completed actions"))

        val busy = DailyActivitySnapshot(
            dateKey = "2026-12-29",
            tasksCompleted = 3,
            routinesRun = 1,
            remindersDone = 2,
            screenExplains = 1,
            notificationsRead = 1,
            highlights = listOf("Ran Morning routine"),
        )
        assertEquals(8, busy.totalActions)
        val s = busy.summarySentence()
        assertTrue(s.contains("3 tasks"))
        assertTrue(s.contains("1 routine"))
        assertTrue(s.contains("2 reminders"))
    }

    @Test
    fun routinePresetsAndAccentThemes_areValid() {
        val presets = RoutineStore.defaultPresets()
        assertEquals(3, presets.size)
        assertEquals(setOf("Morning", "Work", "Sleep"), presets.map { it.name }.toSet())
        assertTrue(presets.all { it.steps.isNotEmpty() })

        assertEquals(4, MomoAccentTheme.entries.size)
        assertEquals(MomoAccentTheme.GOLD, MomoAccentTheme.fromId("unknown"))
        assertEquals(MomoAccentTheme.OCEAN, MomoAccentTheme.fromId("ocean"))
        assertEquals(MomoAccentTheme.EMERALD, MomoAccentTheme.fromId("emerald"))
        assertEquals(MomoAccentTheme.ROSE, MomoAccentTheme.fromId("rose"))
    }

    @Test
    fun taskControlBus_pauseResumeAndResetWork() {
        TaskControlBus.reset()
        assertFalse(TaskControlBus.isPaused.value)
        assertTrue(TaskControlBus.togglePause())
        assertTrue(TaskControlBus.isPaused.value)
        TaskControlBus.requestResume()
        assertFalse(TaskControlBus.isPaused.value)
        TaskControlBus.requestPause()
        assertTrue(TaskControlBus.isPaused.value)
        TaskControlBus.reset()
        assertFalse(TaskControlBus.isPaused.value)
    }

    @Test
    fun localAlarmStore_supportsRecurringRuleRoundTrip() {
        val items = listOf(
            SavedAlarmRecord("a1", "Drink water", 1_900_000_000_000L, repeatRule = "hourly", intervalHours = 2),
            SavedAlarmRecord("a2", "Backup photos", 1_900_000_060_000L, repeatRule = "weekly", intervalHours = 0),
        )
        val decoded = LocalAlarmStore.decode(LocalAlarmStore.encode(items))
        assertEquals(items, decoded)
    }

    @Test
    fun dailyRecapScheduler_computesFutureTimestamp() {
        val now = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 29, 22, 0, 0)
        }.timeInMillis
        val next = DailyRecapScheduler.nextTriggerMillis(21, 0, now)
        assertTrue(next > now)
        val cal = Calendar.getInstance().apply { timeInMillis = next }
        assertEquals(21, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }
}
