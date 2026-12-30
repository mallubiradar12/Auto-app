package com.example.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AutonomousTaskRunnerTest {

    @Test
    fun shouldTriggerAutonomous_detectsMultiStepAndYouTubeDownloads() {
        assertTrue(AutonomousTaskRunner.shouldTriggerAutonomous("download inception movie in youtube", "none"))
        assertTrue(AutonomousTaskRunner.shouldTriggerAutonomous("downloude this move in youtube", "play_media"))
        assertTrue(AutonomousTaskRunner.shouldTriggerAutonomous("open youtube and search trailer and come back", "open_app"))
        assertTrue(AutonomousTaskRunner.shouldTriggerAutonomous("anything", "run_autonomous_task"))
        assertFalse(AutonomousTaskRunner.shouldTriggerAutonomous("hello how are you", "none"))
        assertFalse(AutonomousTaskRunner.shouldTriggerAutonomous("set alarm for 7am", "set_alarm"))
    }

    @Test
    fun shouldReturnToSaarthi_respectsFlagAndPhrasing() {
        assertTrue(AutonomousTaskRunner.shouldReturnToSaarthi("open youtube", "return_back"))
        assertTrue(AutonomousTaskRunner.shouldReturnToSaarthi("download it and come back", ""))
        assertTrue(AutonomousTaskRunner.shouldReturnToSaarthi("search and go back to app", ""))
        assertFalse(AutonomousTaskRunner.shouldReturnToSaarthi("open youtube and play music", ""))
    }

    @Test
    fun extractYouTubeSearchQuery_extractsMovieTitleCleanly() {
        assertEquals(
            "inception movie",
            AutonomousTaskRunner.extractYouTubeSearchQuery("download inception movie in youtube and come back", "YouTube"),
        )
        assertEquals(
            "kgf chapter 2 trailer",
            AutonomousTaskRunner.extractYouTubeSearchQuery("open youtube and search kgf chapter 2 trailer", "YouTube"),
        )
        assertNull(
            AutonomousTaskRunner.extractYouTubeSearchQuery("open settings and turn on wifi", "Settings"),
        )
    }

    @Test
    fun parseAutonomousDecision_handlesFencedJsonAndSafeFallback() {
        val fenced = """
            ```json
            {"thought":"Tap Download button","action":"tap_text","paramA":"Download","paramB":"","statusLabel":"Tapping Download","questionOptions":["360p","720p"]}
            ```
        """.trimIndent()
        val parsed = AutonomousTaskRunner.parseAutonomousDecision(fenced)
        assertEquals("tap_text", parsed.action)
        assertEquals("Download", parsed.paramA)
        assertEquals("Tapping Download", parsed.statusLabel)
        assertEquals(listOf("360p", "720p"), parsed.questionOptions)

        val fallback = AutonomousTaskRunner.parseAutonomousDecision("Not JSON at all")
        assertEquals("ask_user", fallback.action)
    }
}
