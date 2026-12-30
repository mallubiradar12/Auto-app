package com.example.services

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FloatingMomoServiceTest {

    @Test
    fun computeSnapTarget_snapsToNearestHorizontalEdge() {
        val leftSnap = FloatingMomoService.computeSnapTarget(
            currentX = 120,
            currentY = 900,
            screenWidth = 1080,
            screenHeight = 2400,
            bubbleWidth = 168,
            bubbleHeight = 168,
            edgeMarginPx = 24,
        )
        assertEquals("left", leftSnap.edge)
        assertEquals(24, leftSnap.targetX)

        val rightSnap = FloatingMomoService.computeSnapTarget(
            currentX = 700,
            currentY = 900,
            screenWidth = 1080,
            screenHeight = 2400,
            bubbleWidth = 168,
            bubbleHeight = 168,
            edgeMarginPx = 24,
        )
        assertEquals("right", rightSnap.edge)
        assertEquals(1080 - 168 - 24, rightSnap.targetX)
    }

    @Test
    fun clampYBounds_keepsBubbleInsideSafeVerticalRange() {
        assertEquals(0.12f, FloatingMomoService.clampYFraction(-0.5f), 0.001f)
        assertEquals(0.82f, FloatingMomoService.clampYFraction(1.4f), 0.001f)

        val topClamped = FloatingMomoService.clampYPixel(rawY = 0, screenHeight = 2000, bubbleHeight = 160)
        assertEquals(240, topClamped)

        val bottomClamped = FloatingMomoService.clampYPixel(rawY = 2500, screenHeight = 2000, bubbleHeight = 160)
        assertEquals(1480, bottomClamped)
    }

    @Test
    fun buildLaunchIntent_setsVoiceExtraOnlyForMicAction() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val micIntent = FloatingMomoService.buildLaunchIntent(context, startVoice = true)
        assertTrue(micIntent.getBooleanExtra(FloatingMomoService.EXTRA_START_VOICE, false))

        val chatIntent = FloatingMomoService.buildLaunchIntent(context, startVoice = false)
        assertFalse(chatIntent.getBooleanExtra(FloatingMomoService.EXTRA_START_VOICE, false))
    }
}
