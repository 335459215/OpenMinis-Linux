package com.openminis.app.ui.chat

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SummaryTextRetentionTest {
    @Test
    fun `long normal message keeps a middle decision and path`() {
        val message = "prefix requirement\n" +
            "filler ".repeat(160) +
            "DECISION: preserve /repo/important-middle.kt and do not run Gradle\n" +
            "tail confirmation"

        val transcript = buildConversationTextForSummary(
            listOf(LLMMessage(LLMMessage.Role.USER, message, dbMessageId = "db-user-1")),
            contextWindow = 128_000,
        )

        assertEquals("user: $message\n", transcript)
        assertTrue(transcript.contains("DECISION: preserve /repo/important-middle.kt"))
        assertTrue(transcript.contains("do not run Gradle"))
    }

    @Test
    fun `limited budget truncates only oversized output with locator and marker`() {
        val callId = "call-archive-7"
        val archivePath = "/var/minis/offloads/tools/full-output-7.txt"
        val output = "output head\n" +
            // ~80k chars ≈ 20k tokens: it must exceed the 8k-token segment
            // floor that a 10k window resolves to, or truncation (and with it
            // the locator) never fires and the test asserts nothing real.
            "x ".repeat(40_000) +
            "middle fact that is recoverable from the archive\n" +
            archivePath + "\n" +
            "output tail"
        val history = listOf(
            LLMMessage(
                role = LLMMessage.Role.ASSISTANT,
                content = "",
                contentParts = listOf(
                    AgentContentPart.ToolUse(
                        id = callId,
                        name = "shell",
                        input = JSONObject("{\"cmd\":\"cat archive\"}"),
                    ),
                ),
                dbMessageId = "db-tool-use-7",
            ),
            LLMMessage(
                role = LLMMessage.Role.USER,
                content = "",
                contentParts = listOf(
                    AgentContentPart.ToolResult(
                        id = callId,
                        name = "shell",
                        content = output,
                    ),
                ),
                dbMessageId = "db-tool-result-7",
            ),
        )

        val transcript = buildConversationTextForSummary(history, contextWindow = 10_000)
        val budget = ChatViewModel.compactSegmentTokenBudget(10_000)

        assertTrue(transcript.contains("assistant [tool:shell]:"))
        assertTrue(transcript.contains(callId))
        assertTrue(transcript.contains("[SUMMARY TRUNCATED:"))
        assertTrue(transcript.contains("db_message_id=db-tool-result-7"))
        assertTrue(transcript.contains("tool_call_id=$callId"))
        assertTrue(transcript.contains("archive_path=$archivePath"))
        assertTrue(ChatViewModel.estimateCompactTokens(transcript) <= budget)
    }

    @Test
    fun `short messages retain the existing transcript shape`() {
        val history = listOf(
            LLMMessage(LLMMessage.Role.USER, "keep this request", dbMessageId = "u1"),
            LLMMessage(
                role = LLMMessage.Role.ASSISTANT,
                content = "done",
                contentParts = listOf(
                    AgentContentPart.ToolUse(
                        id = "call-1",
                        name = "read_file",
                        input = JSONObject("{\"path\":\"/repo/a.kt\"}"),
                    ),
                ),
                dbMessageId = "a1",
            ),
            LLMMessage(
                role = LLMMessage.Role.USER,
                content = "",
                contentParts = listOf(
                    AgentContentPart.ToolResult("call-1", "read_file", "short evidence"),
                ),
                dbMessageId = "r1",
            ),
        )

        assertEquals(
            "user: keep this request\n" +
                "assistant: done\n" +
                "assistant [tool:read_file]: {\"path\":\"/repo/a.kt\"}\n" +
                "user [result:read_file]: short evidence\n",
            buildConversationTextForSummary(history, contextWindow = 128_000),
        )
    }
}
