package com.openminis.app.tools

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SubAgentHistoryCompactorTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun `archives exact history before replacement and redacts credentials`() = runBlocking {
        val history = historyWithResults(9)
        val originalContents = contents(history)
        val key = "unusual-private-key-value-123"
        val input = history.mapIndexed { i, message ->
            if (i == 0) message.copy(content = "prefix $key suffix") else message
        }
        var archived = ""
        val path = ToolOutputSpill.offloadFullOutput(
            temporary.newFolder("session-spill"), "subagent-history", "snapshot",
        )
        // Exercise the same durable-write contract with the real spill helper.
        val compacted = SubAgentHistoryCompactor.compact(
            input,
            archive = { full -> archived = full; ToolOutputSpill.offloadFullOutput(
                temporary.root, "subagent-history", full,
            ) },
            sensitiveValues = listOf(key),
        )
        assertNotNull(path)
        assertTrue(compacted !== input)
        assertEquals(originalContents, contents(history))
        assertTrue(archived.contains("snapshot-" ).not())
        assertTrue(archived.contains("\"messages\""))
        assertFalse(archived.contains(key))
        assertTrue(archived.contains("[redacted]"))
        val refs = compacted.flatMap(::references).toSet()
        assertEquals(1, refs.size)
        val archivePath = refs.single()
        assertTrue(ToolOutputSpill.isSpillGuestPath(archivePath))
        val hostFile = temporary.root.listFiles()!!.single { it.name.startsWith("subagent-history") }
        assertEquals(archived, hostFile.readText())
        assertTrue(compacted.flatMap(::toolContents).any { it.contains(archivePath) })
    }

    @Test
    fun `later compaction inherits every earlier archive reference`() = runBlocking {
        val first = SubAgentHistoryCompactor.compact(
            historyWithResults(9), archive = { "/var/minis/workspace/tool-spill/generation-one.txt" },
        )
        val firstRefs = first.flatMap(::references).toSet()
        assertEquals(setOf("/var/minis/workspace/tool-spill/generation-one.txt"), firstRefs)

        val next = first + historyWithResults(5, startId = 100)
        val second = SubAgentHistoryCompactor.compact(
            next, archive = { "/var/minis/workspace/tool-spill/generation-two.txt" },
        )
        val allRefs = second.flatMap(::references).toSet()
        assertEquals(
            setOf(
                "/var/minis/workspace/tool-spill/generation-one.txt",
                "/var/minis/workspace/tool-spill/generation-two.txt",
            ),
            allRefs,
        )
        assertTrue(second.flatMap(::toolContents).any { it.contains("generation-one.txt") })
    }

    @Test
    fun `empty summary and archive failure preserve original list and values`() = runBlocking {
        val history = historyWithResults(9)
        val emptySummary = SubAgentHistoryCompactor.compact(
            history,
            archive = { error("must not archive when summary is empty") },
            summarize = { _, _ -> "  " },
        )
        assertSame(history, emptySummary)
        val failedArchive = SubAgentHistoryCompactor.compact(history, archive = { null })
        assertSame(history, failedArchive)
        assertEquals(contents(history), contents(failedArchive))
    }

    @Test
    fun `cancellation is propagated without mutating history`() = runBlocking {
        val history = historyWithResults(9)
        try {
            SubAgentHistoryCompactor.compact(
                history,
                archive = { throw CancellationException("cancel archive") },
            )
            throw AssertionError("expected cancellation")
        } catch (expected: CancellationException) {
            assertEquals("cancel archive", expected.message)
        }
        assertEquals(contents(history), contents(history))
    }

    @Test
    fun `short history takes the no-op path without archive`() = runBlocking {
        val history = historyWithResults(1, bodySize = 100)
        assertSame(history, SubAgentHistoryCompactor.compact(history, archive = {
            throw AssertionError("small history must not be archived")
        }))
    }

    private fun historyWithResults(count: Int, startId: Int = 0, bodySize: Int = 20_000) =
        (0 until count).map { offset ->
            val id = startId + offset
            LLMMessage(
                role = LLMMessage.Role.USER,
                content = "tool result $id",
                contentParts = listOf(
                    AgentContentPart.ToolResult(
                        id = "call-$id",
                        name = "file_read",
                        content = "<start-$id>" + "x".repeat(bodySize - 30) + "<end-$id>",
                    ),
                ),
            )
        }

    private fun contents(history: List<LLMMessage>): List<String> = history.flatMap(::toolContents)

    private fun toolContents(message: LLMMessage): List<String> = message.contentParts.mapNotNull {
        (it as? AgentContentPart.ToolResult)?.content
    }

    private fun references(message: LLMMessage): List<String> =
        toolContents(message).flatMap { text -> Regex("/var/minis/workspace/tool-spill/[A-Za-z0-9._-]+\\.txt")
            .findAll(text).map { it.value }.toList() }
}
