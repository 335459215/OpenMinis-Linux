package com.openminis.app.data

import com.openminis.app.data.model.LLMError
import com.openminis.app.ui.chat.ChatViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactFallbackPolicyTest {
    @Test
    fun firstByteWatchdogSplitsButGenericFiveXxDoesNot() {
        assertTrue(
            ChatViewModel.shouldSplitOnError(
                LLMError.TransientError("no response from server (120s TTFB) — check network/proxy"),
            ),
        )
        assertFalse(ChatViewModel.shouldSplitOnError(LLMError.TransientError("502 Bad Gateway")))
        assertTrue(ChatViewModel.isFirstByteTimeout(LLMError.TransientError("no response headers")))
        assertFalse(ChatViewModel.isFirstByteTimeout(LLMError.TransientError("503")))
    }

    @Test
    fun twoShotBudgetIsTwo() {
        // [P1-18] compactStageKinds (the stage-name projection) was deleted as
        // production-dead; the two-shot budget constant remains the tested
        // contract.
        assertEquals(2, ChatViewModel.COMPACT_STAGE_BUDGET)
    }

    @Test
    fun longHistorySplitsAbovePerModelBudgetWithoutAnOversizedMessage() {
        val messages = List(64) { index ->
            "Message $index: " + "ordinary history ".repeat(500)
        }
        val estimatedTokens = ChatViewModel.estimateCompactTokens(messages.joinToString("\n\n"))
        for (contextWindow in listOf(32_000, 128_000, 200_000)) {
            val tokenBudget = ChatViewModel.compactSegmentTokenBudget(contextWindow)
            // Only the combined history is oversized, not a giant source field.
            assertTrue(messages.all { ChatViewModel.estimateCompactTokens(it) < tokenBudget })
            assertEquals(
                estimatedTokens > tokenBudget,
                ChatViewModel.shouldProactivelySplit(
                    messageCount = messages.size,
                    estimatedTokens = estimatedTokens,
                    tokenBudget = tokenBudget,
                    depth = 0,
                    callsAlreadySpent = 0,
                    callBudget = ChatViewModel.compactCallBudgetFor(estimatedTokens, tokenBudget),
                    maxDepth = ChatViewModel.compactMaxDepthFor(estimatedTokens, tokenBudget),
                ),
            )
        }
        assertTrue(estimatedTokens > ChatViewModel.compactSegmentTokenBudget(128_000))
        assertTrue(estimatedTokens < ChatViewModel.compactSegmentTokenBudget(200_000))
    }

    @Test
    fun segmentBudgetClampsAndTriggersOnlyWhenOverBudget() {
        assertEquals(8_000, ChatViewModel.compactSegmentTokenBudget(20_000))
        assertEquals(750_000, ChatViewModel.compactSegmentTokenBudget(1_000_000))
        assertEquals(96_000, ChatViewModel.compactSegmentTokenBudget(128_000))
        assertTrue(
            ChatViewModel.shouldProactivelySplit(
                messageCount = 40,
                estimatedTokens = 40_000,
                tokenBudget = 32_000,
                depth = 0,
                callsAlreadySpent = 0,
            ),
        )
        assertFalse(
            ChatViewModel.shouldProactivelySplit(
                messageCount = 40,
                estimatedTokens = 10_000,
                tokenBudget = 32_000,
                depth = 0,
                callsAlreadySpent = 0,
            ),
        )
        assertFalse(
            ChatViewModel.shouldProactivelySplit(
                messageCount = 40,
                estimatedTokens = 40_000,
                tokenBudget = 32_000,
                depth = 0,
                callsAlreadySpent = 5,
            ),
        )
    }
}
