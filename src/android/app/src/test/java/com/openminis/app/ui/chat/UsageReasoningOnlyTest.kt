package com.openminis.app.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [T-thinking-tokens-only] The footer explains "reasoning was billed but no
 * reasoning text arrived".
 *
 * A gateway can reason server-side and still strip the reasoning body from the
 * stream. Before this, that state rendered as a reply from a model that simply
 * never thought — the user cannot tell "this model does not think" from "this
 * gateway is hiding its thinking". These cases pin the three-way decision:
 * explain only when the count exists AND no body was shown.
 */
class UsageReasoningOnlyTest {

    private fun stats(reasoning: Int, shown: Boolean) = MessageUsageStats(
        inputTokens = 100,
        outputTokens = 20,
        cacheReadTokens = 0,
        cacheCreationTokens = 0,
        reasoningTokens = reasoning,
        thinkingTextShown = shown,
    )

    @Test
    fun `billed reasoning without a body is explained`() {
        assertTrue(stats(reasoning = 312, shown = false).hasReasoningWithoutText)
    }

    @Test
    fun `a shown thinking body makes the count redundant`() {
        // The process card already renders "思考 312" when the text arrived;
        // repeating it in the metadata line would say the same thing twice.
        assertFalse(stats(reasoning = 312, shown = true).hasReasoningWithoutText)
    }

    @Test
    fun `no reasoning counter means nothing to explain`() {
        assertFalse(stats(reasoning = 0, shown = false).hasReasoningWithoutText)
    }

    @Test
    fun `a merged reply stops explaining only when every source showed a body`() {
        val textless = stats(reasoning = 100, shown = false)
        val withBody = stats(reasoning = 200, shown = true)

        val allTextless = textless.plus(textless)
        assertEquals(200, allTextless.reasoningTokens)
        assertTrue(allTextless.hasReasoningWithoutText)

        val allShown = withBody.plus(withBody)
        assertEquals(400, allShown.reasoningTokens)
        assertFalse(allShown.hasReasoningWithoutText)

        // One stripped turn inside a merged bubble is still a fact the user
        // cannot see anywhere else, so the mixed case keeps explaining.
        val mixed = textless.plus(withBody)
        assertEquals(300, mixed.reasoningTokens)
        assertTrue(mixed.hasReasoningWithoutText)
    }

    @Test
    fun `the stored count round trips through the token usage json`() {
        val parsed = MessageUsageStats.fromJson(
            """{"inputTokens":10,"outputTokens":2,"cacheCreationTokens":0,"cacheReadTokens":0,"reasoningTokens":88}""",
        )!!
        assertEquals(88, parsed.reasoningTokens)
        // Rows written before the column existed read as zero, which is the
        // correct answer for them: there is nothing to explain.
        val legacy = MessageUsageStats.fromJson("""{"inputTokens":10,"outputTokens":2}""")!!
        assertEquals(0, legacy.reasoningTokens)
    }

    @Test
    fun `the footer join notices a thinking block that carries text`() {
        val block = AssistantBlock(id = "k1", kind = "thinking", content = "let me look")
        val items = listOf<FlatChatItem>(
            FlatChatItem.AssistantThinking(
                messageId = "a1",
                block = block,
                isLast = true,
                messageIsStreaming = false,
            ),
        )
        val rows = computeUsageFooterRows(items, mapOf("a1" to stats(reasoning = 42, shown = false)))
        val landed = rows.values.single()
        assertTrue(landed.thinkingTextShown)
        assertFalse(landed.hasReasoningWithoutText)
    }

    @Test
    fun `a blank thinking block does not count as shown`() {
        // The gateway sent the block but no characters in it — the user still
        // saw no reasoning text, so the footer must explain the billed tokens.
        val block = AssistantBlock(id = "k2", kind = "thinking", content = "  ")
        val items = listOf<FlatChatItem>(
            FlatChatItem.AssistantThinking(
                messageId = "a1",
                block = block,
                isLast = true,
                messageIsStreaming = false,
            ),
        )
        val rows = computeUsageFooterRows(items, mapOf("a1" to stats(reasoning = 42, shown = true)))
        val landed = rows.values.single()
        assertFalse(landed.thinkingTextShown)
        assertTrue(landed.hasReasoningWithoutText)
    }

    @Test
    fun `reasoning folded into a process card still counts as shown`() {
        // A run with a tool call folds its thinking into the card: the standalone
        // thinking row disappears from the flat list, but the user can expand the
        // card and read the reasoning. Claiming "no text returned" there would be
        // a lie about what is on screen.
        val reasoning = AssistantBlock(id = "k3", kind = "thinking", content = "check the file first")
        val tool = AssistantBlock(id = "t3", kind = "tool_use", toolName = "read", content = "")
        val items = listOf<FlatChatItem>(
            FlatChatItem.AssistantProcessSummary(
                messageId = "a1",
                thinkingCount = 1,
                toolCount = 1,
                expanded = false,
                hasFailure = false,
                steps = listOf(
                    ProcessStepRef(
                        id = "k3",
                        kind = "thinking",
                        title = "",
                        status = null,
                        durationMs = 0L,
                        running = false,
                        block = reasoning,
                    ),
                    ProcessStepRef(
                        id = "t3",
                        kind = "tool_use",
                        title = "read",
                        status = null,
                        durationMs = 0L,
                        running = false,
                        block = tool,
                    ),
                ),
            ),
        )
        val rows = computeUsageFooterRows(items, mapOf("a1" to stats(reasoning = 42, shown = false)))
        val landed = rows.values.single()
        assertTrue(landed.thinkingTextShown)
        assertFalse(landed.hasReasoningWithoutText)
    }

    @Test
    fun `a process card holding only empty thinking still explains the tokens`() {
        // thinkingCount > 0 is not evidence of readable text — this is the exact
        // trap the card form introduces, so it gets its own case.
        val emptyReasoning = AssistantBlock(id = "k4", kind = "thinking", content = "")
        val items = listOf<FlatChatItem>(
            FlatChatItem.AssistantProcessSummary(
                messageId = "a1",
                thinkingCount = 1,
                toolCount = 0,
                expanded = false,
                hasFailure = false,
                steps = listOf(
                    ProcessStepRef(
                        id = "k4",
                        kind = "thinking",
                        title = "",
                        status = null,
                        durationMs = 0L,
                        running = false,
                        block = emptyReasoning,
                    ),
                ),
            ),
        )
        val rows = computeUsageFooterRows(items, mapOf("a1" to stats(reasoning = 42, shown = false)))
        assertTrue(rows.values.single().hasReasoningWithoutText)
    }
}
