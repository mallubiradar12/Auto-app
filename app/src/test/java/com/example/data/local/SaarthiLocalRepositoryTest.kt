package com.example.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.firebase.SaarthiRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SaarthiLocalRepositoryTest {
    private lateinit var db: SaarthiDatabase
    private lateinit var repo: SaarthiRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            SaarthiDatabase::class.java,
        )
            .allowMainThreadQueries()
            .build()
        repo = SaarthiRepository(db.saarthiDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun profile_ensuresUpdatesAndTracksUsageLocally() = runTest {
        repo.ensureProfile(displayName = "Aarav").getOrThrow()
        val initial = repo.observeProfile().first()
        assertNotNull(initial)
        assertEquals("Aarav", initial?.displayName)
        assertEquals("Momo", initial?.assistantName)
        assertEquals(false, initial?.onboardingCompleted)

        repo.updateProfile(
            mapOf(
                "assistantName" to "Saarthi",
                "onboardingCompleted" to true,
                "themeId" to "noir_dark",
            )
        ).getOrThrow()
        repo.recordDailyStreakAndUsage(42L).getOrThrow()

        val updated = repo.observeProfile().first()
        assertEquals("Saarthi", updated?.assistantName)
        assertEquals(true, updated?.onboardingCompleted)
        assertEquals("noir_dark", updated?.themeId)
        assertEquals(42L, updated?.monthlyPoolUsed)
    }

    @Test
    fun chatAndMessages_persistAndCascadeDelete() = runTest {
        val chatId = repo.createChat("Morning plan").getOrThrow()
        repo.addMessage(chatId, "user", "Remind me to drink water").getOrThrow()
        repo.addMessage(chatId, "assistant", "Done!", stepItems = listOf("Parsed time", "Saved alarm")).getOrThrow()

        val chats = repo.observeChats().first()
        assertEquals(1, chats.size)
        assertEquals(2L, chats.first().messageCount)
        assertEquals("Done!", chats.first().lastMessagePreview)

        val msgs = repo.observeMessages(chatId = chatId).first()
        assertEquals(2, msgs.size)
        assertEquals(listOf("Parsed time", "Saved alarm"), msgs[1].stepItems)

        repo.deleteChat(chatId).getOrThrow()
        assertTrue(repo.observeChats().first().isEmpty())
        assertTrue(repo.observeMessages(chatId = chatId).first().isEmpty())
    }

    @Test
    fun tasksAutomationsMemoriesAndMiniApps_persistLocally() = runTest {
        val taskId = repo.addScheduledTask("Backup photos", "Every Fri 6 PM", "weekly", 123456L).getOrThrow()
        repo.updateScheduledTaskStatus(taskId, "done", "Completed").getOrThrow()
        assertEquals("done", repo.observeTasks().first().first().status)

        val ruleId = repo.addAutomation("Boss alert", "WhatsApp", null, "urgent", null, "every_day", "Notify me", "every_time").getOrThrow()
        repo.setAutomationActive(ruleId, false).getOrThrow()
        assertEquals(false, repo.observeAutomations().first().first().active)

        repo.addLearnedTask("Open music", "YouTube Music", listOf("Open app", "Tap Play")).getOrThrow()
        assertEquals(1, repo.observeLearnedTasks().first().size)

        val memId = repo.addMemory("about", "City", "Bengaluru").getOrThrow()
        repo.updateMemory(memId, valueText = "Pune").getOrThrow()
        assertEquals("Pune", repo.observeMemories().first().first().valueText)

        repo.addMiniApp("Tip Calc", "Quick splitter", "<html><body>Hi</body></html>").getOrThrow()
        assertEquals(1, repo.observeMiniApps().first().size)
        assertEquals(1, repo.observeFiles().first().size)
    }
}
