package com.openminis.app.agent

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.ui.chat.RoundCompactPolicy
import junit.framework.TestCase
import org.json.JSONObject

class RoundCompactRuntimeTest : TestCase() {
    private fun runtime(n: Int = 80) = RoundCompactRuntime(RoundCompactPolicy(true, 100)).also { r ->
        repeat(n) { r.requestDispatched() }
    }
    private fun call(id: String = "p", name: String = "agent_plan", status: String = "done") =
        AgentContentPart.ToolUse(id, name, JSONObject().put("op", "update").put("status", status))
    private fun result(id: String = "p", name: String = "agent_plan", error: Boolean = false) =
        AgentContentPart.ToolResult(id, name, "receipt", isError = error)
    private fun close(r: RoundCompactRuntime, calls: List<AgentContentPart> = listOf(call()),
        results: List<AgentContentPart> = listOf(result()), assistantId: String? = "a", resultId: String? = "r") =
        r.toolCyclePersisted(calls, results, assistantId, resultId)

    fun testStageReceiptEnablesEarlyHandoffWithoutExtraModelCall() {
        val r = runtime()
        close(r)
        assertEquals(RoundCompactPolicy.Decision.COMPACT_AT_STAGE, r.decision())
        assertEquals(80, r.state.requests)
    }

    fun testOnlySuccessfulPlanUpdateIsStageSignal() {
        for (status in listOf("active", "pending", "failed")) {
            val r = runtime()
            close(r, calls = listOf(call(status = status)))
            assertEquals(RoundCompactPolicy.Decision.PROCEED, r.decision())
        }
        val failed = runtime()
        close(failed, results = listOf(result(error = true)))
        assertEquals(RoundCompactPolicy.Decision.PROCEED, failed.decision())
        val read = runtime()
        close(read, calls = listOf(call(name = "file_read")), results = listOf(result(name = "file_read")))
        assertEquals(RoundCompactPolicy.Decision.PROCEED, read.decision())
    }

    fun testHardLineAcceptsAnyCompleteToolCycle() {
        val r = runtime(90)
        close(r, calls = listOf(call(name = "file_read")), results = listOf(result(name = "file_read")))
        assertEquals(RoundCompactPolicy.Decision.COMPACT_FOR_RESERVE, r.decision())
    }

    fun testMissingDuplicateExtraAndMismatchedResultsNeverFold() {
        val badResults = listOf(
            emptyList(), listOf(result(), result()), listOf(result("other")),
            listOf(result(name = "different")), listOf(result(), result("extra")),
        )
        for (results in badResults) {
            val r = runtime(90)
            close(r, results = results)
            assertEquals(RoundCompactPolicy.Decision.STOP, r.decision())
        }
        val duplicateCall = runtime(90)
        close(duplicateCall, calls = listOf(call(), call()), results = listOf(result(), result()))
        assertEquals(RoundCompactPolicy.Decision.STOP, duplicateCall.decision())
    }

    fun testBothPersistenceIdsRequiredBeforeBoundaryIsSafe() {
        for ((a, b) in listOf(null to "r", "a" to null, "" to "r", "a" to "")) {
            val r = runtime(90)
            close(r, assistantId = a, resultId = b)
            assertEquals(RoundCompactPolicy.Decision.STOP, r.decision())
        }
    }

    fun testParallelCallsMustAllHaveResultsRegardlessOfOrder() {
        val r = runtime()
        close(r, listOf(call(), call("read", "file_read")), listOf(result("read", "file_read"), result()))
        assertEquals(RoundCompactPolicy.Decision.COMPACT_AT_STAGE, r.decision())
        close(r, listOf(call(), call("read", "file_read")), listOf(result()))
        assertEquals(RoundCompactPolicy.Decision.PROCEED, r.decision())
    }

    fun testDispatchInvalidatesPreviousBoundaryIncludingRetries() {
        val r = runtime(90)
        close(r)
        r.requestDispatched()
        assertEquals(91, r.state.requests)
        assertEquals(RoundCompactPolicy.Decision.STOP, r.decision())
    }

    fun testFailureKeepsCycleAndRequiresRealProgressBeforeRetry() {
        val r = runtime()
        close(r)
        r.attemptStarted()
        val before = r.state
        r.compactionFinished(false)
        assertEquals(before, r.state)
        assertEquals(RoundCompactPolicy.Decision.PROCEED, r.decision())
        repeat(2) { r.requestDispatched(); close(r) }
        assertEquals(RoundCompactPolicy.Decision.COMPACT_AT_STAGE, r.decision())
    }

    fun testSeededHistoryRaisesTheWindowWithoutSpendingRequests() {        // A runAgentLoop only sees its own request. Without a seed an ordinary
        // chat never reaches the soft line, which is the "not working" report.
        val fresh = RoundCompactRuntime(RoundCompactPolicy(true, 100))
        assertEquals(RoundCompactPolicy.Decision.PROCEED, fresh.decision())
        val seeded = RoundCompactRuntime(RoundCompactPolicy(true, 100))
        seeded.seedSpentRounds(80)
        assertEquals(80, seeded.state.requests)
        // Rounds persisted since the last anchor ARE this cycle's spent budget.
        assertEquals(80, seeded.state.cycleRounds)
        close(seeded)
        assertEquals(RoundCompactPolicy.Decision.COMPACT_AT_STAGE, seeded.decision())
    }

    fun testSeedIsIgnoredForNonPositiveAndKeepsAttemptBookkeeping() {
        val r = RoundCompactRuntime(RoundCompactPolicy(true, 100))
        r.seedSpentRounds(0)
        r.seedSpentRounds(-5)
        assertEquals(0, r.state.requests)
        r.requestDispatched()
        r.attemptStarted()
        val attemptedAt = r.state.lastAttemptAt
        r.seedSpentRounds(70)
        assertEquals(70, r.state.requests)
        assertEquals(attemptedAt, r.state.lastAttemptAt)
    }

    fun testSeedKeepsTheHardLineReserveReachable() {
        val r = RoundCompactRuntime(RoundCompactPolicy(true, 100))
        r.seedSpentRounds(89)
        close(r, calls = listOf(call(name = "file_read")), results = listOf(result(name = "file_read")))
        assertEquals(RoundCompactPolicy.Decision.PROCEED, r.decision())
        r.requestDispatched()
        close(r, calls = listOf(call(name = "file_read")), results = listOf(result(name = "file_read")))
        assertEquals(RoundCompactPolicy.Decision.COMPACT_FOR_RESERVE, r.decision())
    }

    fun testSeedPastTheHardLineCompactsInsteadOfKillingTheFirstTurn() {
        // The whole point of seeding: a long-running session is already past
        // the hard line when the next user request starts. Nothing is in
        // flight at that moment, so the boundary is settled and the run must
        // compact — not STOP before dispatching a single request.
        val r = RoundCompactRuntime(RoundCompactPolicy(true, 100))
        r.seedSpentRounds(95)
        assertEquals(RoundCompactPolicy.Decision.COMPACT_FOR_RESERVE, r.decision())
        r.attemptStarted()
        r.compactionFinished(committed = true)
        assertEquals(0, r.state.cycleRounds)
        assertEquals(RoundCompactPolicy.Decision.PROCEED, r.decision())
    }

    fun testTextOnlyTurnRestoresTheBoundaryAndCountsAsAFinishedStage() {
        // requestDispatched() clears the boundary and only a completed tool
        // cycle used to restore it. A prose-only turn that the run continues
        // through (Goal / stream-drop / sub-agent nudge) therefore stayed
        // "unsafe" for the rest of the run: past the hard line the policy
        // could only STOP, so compaction was unreachable for exactly the
        // sessions round compaction exists for.
        val r = runtime(90)
        assertEquals(RoundCompactPolicy.Decision.STOP, r.decision())
        r.textTurnPersisted("assistant-row")
        assertEquals(RoundCompactPolicy.Decision.COMPACT_FOR_RESERVE, r.decision())

        // Soft line (80 of 100) is reachable without agent_plan: a finished
        // reply is a finished stage.
        val soft = runtime(80)
        soft.textTurnPersisted("assistant-row")
        assertEquals(RoundCompactPolicy.Decision.COMPACT_AT_STAGE, soft.decision())
    }

    fun testTextTurnWithoutAPersistedRowIsNotABoundary() {
        // An unpersisted turn is not foldable — it has no anchor to cut on.
        val r = runtime(90)
        r.textTurnPersisted(null)
        assertEquals(RoundCompactPolicy.Decision.STOP, r.decision())
        r.textTurnPersisted("")
        assertEquals(RoundCompactPolicy.Decision.STOP, r.decision())
    }

    fun testRoundCyclesDoNotSpendTokenCompactionBudget() {        val r = runtime()
        close(r)
        r.attemptStarted()
        r.compactionFinished(true)
        assertEquals(0, r.tokenCompactions)
        assertEquals(0, r.state.cycleRounds)
        assertEquals(RoundCompactPolicy.Decision.PROCEED, r.decision())
        repeat(80) { r.requestDispatched(); close(r) }
        assertEquals(RoundCompactPolicy.Decision.COMPACT_AT_STAGE, r.decision())
        r.tokenAttemptStarted()
        r.compactionFinished(true)
        assertEquals(1, r.tokenCompactions)
        assertEquals(160, r.state.requests)
        assertEquals(0, r.state.cycleRounds)
    }
}
