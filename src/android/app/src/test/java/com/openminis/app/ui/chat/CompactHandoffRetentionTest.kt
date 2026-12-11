package com.openminis.app.ui.chat

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CompactHandoffRetentionTest {
    @Test
    fun `restored marker memory wins over an unhydrated or stale flow`() {
        assertEquals("marker memory", CompactHandoffRetention.previousSummary("marker memory", null))
        assertEquals("marker memory", CompactHandoffRetention.previousSummary("marker memory", "stale"))
        assertEquals("legacy", CompactHandoffRetention.previousSummary(" ", "legacy"))
        assertNull(CompactHandoffRetention.previousSummary(null, ""))
    }

    @Test
    fun `three generations retain active state with new evidence and original locators`() = runBlocking {
        val memory = "Goal: fix /repo/a.kt; no Gradle; decided to keep raw history. " +
            "Done: diagnosis. Pending: tests. Next: edit. Evidence 【turn0search3】 citeturn0search3"
        var previous = memory
        repeat(3) { generation ->
            val transcript = "Generation $generation: edited /repo/a.kt; tests not run."
            val input = CompactHandoffRetention.conversationText(previous, transcript)
            val references = CompactHandoffRetention.originalReferences(sequenceOf(previous, transcript))
            previous = CompactHandoffRetention.summarizeWithFallback(
                stages = listOf("fake"), previousSummary = previous, references = references,
                acceptable = { it.contains("Pending") },
            ) {
                assertTrue(input.contains(previous))
                assertTrue(input.contains(transcript))
                // Fake summarizer exercises the handoff, not prompt obedience.
                "Goal: fix /repo/a.kt; no Gradle; keep raw history. Done: edit $generation. " +
                    "Pending: tests not run. Next: verify."
            }
            assertTrue(previous.contains("/repo/a.kt"))
            assertTrue(previous.contains("no Gradle"))
            assertTrue(previous.contains("Pending: tests not run"))
            assertTrue(previous.contains("【turn0search3】"))
            assertTrue(previous.contains("citeturn0search3"))
        }
    }

    @Test
    fun `fallback receives the same old memory and full new range`() = runBlocking {
        val previous = "Goal and pending work in /repo/old.kt"
        val transcript = "earliest new decision\n" + "middle evidence\n".repeat(400) + "latest result"
        val inputs = mutableListOf<String>()
        val failures = mutableListOf<String>()
        val output = CompactHandoffRetention.summarizeWithFallback(
            stages = listOf("primary", "independent"), previousSummary = previous,
            references = emptyList(), acceptable = { it.startsWith("Done") },
            onFailure = { stage, _ -> failures.add(stage) },
        ) { stage ->
            inputs.add(CompactHandoffRetention.conversationText(previous, transcript))
            if (stage == "primary") error("provider unavailable")
            "Done: retained full-range evidence. Pending: verification."
        }
        assertEquals(listOf("primary"), failures)
        assertEquals(2, inputs.size)
        assertEquals(inputs[0], inputs[1])
        assertTrue(inputs[1].contains("earliest new decision"))
        assertTrue(inputs[1].contains("latest result"))
        assertTrue(output.startsWith("Done"))
    }

    @Test
    fun `failed empty old-only or rejected output cannot commit a new marker`() = runBlocking {
        val original = listOf("goal", "new evidence", "tool result")
        val snapshot = original.toList()
        var marker = "old marker"
        var attempted = 0
        try {
            val output = CompactHandoffRetention.summarizeWithFallback(
                stages = listOf("old marker", "", "unacceptable"), previousSummary = marker,
                references = emptyList(), acceptable = { it != "unacceptable" },
            ) { attempted++; it }
            marker = output // Same ordering as compactAll: persistence is after success.
            fail("all providers failed; no summary can claim coverage")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("kept unchanged"))
        }
        assertEquals(3, attempted)
        assertEquals("old marker", marker)
        assertEquals(snapshot, original)
    }

    @Test
    fun `cancellation aborts without calling fallback`() = runBlocking {
        var calls = 0
        try {
            CompactHandoffRetention.summarizeWithFallback(
                stages = listOf("primary", "fallback"), previousSummary = null,
                references = emptyList(), acceptable = { true },
            ) { calls++; throw CancellationException("stopped") }
            fail("cancellation must escape")
        } catch (expected: CancellationException) {
            assertEquals("stopped", expected.message)
        }
        assertEquals(1, calls)
    }

    @Test
    fun `raw middle citations survive once without appending old narrative`() {
        val ref = "【word:550e8400-e29b-41d4-a716-446655440000|42†Evidence】"
        val raw = "prefix".repeat(300) + ref + "suffix".repeat(300)
        val references = CompactHandoffRetention.originalReferences(sequenceOf(raw, raw))
        assertEquals(listOf(ref), references)
        val summary = CompactHandoffRetention.retainedSummary("New compact state.", "obsolete narrative", references)
        assertTrue(summary.contains(ref))
        assertFalse(summary.contains("obsolete narrative"))
        assertEquals(summary, CompactHandoffRetention.retainedSummary(summary, null, references))
        assertTrue(summary.length < raw.length)
    }

    @Test
    fun `detached marker tail never cuts tool calls from results`() {
        val call = AgentContentPart.ToolUse("call-1", "file_read", JSONObject())
        val result = AgentContentPart.ToolResult("call-1", "file_read", "raw evidence")
        val history = listOf(
            LLMMessage(LLMMessage.Role.USER, "current request"),
            LLMMessage(LLMMessage.Role.ASSISTANT, "", contentParts = listOf(call)),
            LLMMessage(LLMMessage.Role.USER, "", contentParts = listOf(result)),
            LLMMessage(LLMMessage.Role.ASSISTANT, "completed read"),
        )
        val snapshot = history.toList()
        val compact = buildDetachedCompactHistory("summary", history, tailSize = 2)
        assertEquals(history.size, compact.size)
        assertEquals(history[1], compact[1])
        assertEquals(history[2], compact[2])
        assertEquals(snapshot, history)
    }
}
