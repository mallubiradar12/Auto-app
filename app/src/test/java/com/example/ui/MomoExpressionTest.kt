package com.example.ui

import com.example.ui.components.MomoExpression
import com.example.ui.components.resolveMomoExpression
import org.junit.Assert.assertEquals
import org.junit.Test

class MomoExpressionTest {

    @Test
    fun resolveMomoExpression_respectsPriorityOrder() {
        assertEquals(MomoExpression.ERROR, resolveMomoExpression(hasError = true, isWorking = true, isListening = true))
        assertEquals(MomoExpression.WORKING, resolveMomoExpression(isWorking = true, isListening = true))
        assertEquals(MomoExpression.LISTENING, resolveMomoExpression(isListening = true, isSpeaking = true))
        assertEquals(MomoExpression.SPEAKING, resolveMomoExpression(isSpeaking = true, isThinking = true))
        assertEquals(MomoExpression.THINKING, resolveMomoExpression(isThinking = true, justCompleted = true))
        assertEquals(MomoExpression.CELEBRATE, resolveMomoExpression(justCompleted = true))
        assertEquals(MomoExpression.IDLE, resolveMomoExpression())
    }
}
