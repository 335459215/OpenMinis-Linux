package com.openminis.app.agent

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.ui.chat.RoundCompactPolicy

/** Per runAgentLoop; never shared between chats and never derived from UI rows. */
internal class RoundCompactRuntime(val policy: RoundCompactPolicy) {
    var state = RoundCompactPolicy.State()
        private set

    /**
     * Rounds already spent in this session's current cycle — i.e. assistant
     * requests persisted after the last committed compact anchor.
     *
     * A runAgentLoop covers ONE user request, so counting from zero would only
     * ever see that request's rounds and the 80/90 window would never open for
     * an ordinary chat. That is the "round compaction does nothing" report.
     *
     * [RoundCompactPolicy.State.cycleRounds] is `requests - cycleStartedAt`, so
     * leaving cycleStartedAt at 0 makes the seeded count the cycle's spent
     * budget — exactly the intent. A fresh session seeds 0 and behaves as before.
     */
    fun seedSpentRounds(spent: Int) {
        val baseline = spent.coerceAtLeast(0)
        if (baseline <= 0) return
        state = RoundCompactPolicy.State(
            requests = baseline,
            cycleStartedAt = 0,
            lastAttemptAt = state.lastAttemptAt,
        )
    }
    /**
     * At construction nothing is in flight: every row this run can see was
     * persisted before the run started, so the history is a settled boundary.
     * Starting empty made a seeded session that is already past the hard line
     * (the exact case round compaction exists for) answer STOP on its very
     * first iteration and kill the turn instead of compacting. The token path
     * compacts at that same point, so round pressure must too.
     */
    private var boundary = RoundCompactPolicy.Boundary(toolCycleComplete = true)
    var tokenCompactions: Int = 0
        private set
    var stopReason: String? = null
        internal set

    fun tokenAttemptStarted() {
        tokenCompactions++
        attemptStarted()
    }

    fun decision(): RoundCompactPolicy.Decision = policy.decide(state, boundary)

    /** Call immediately before EVERY streamMessage, including retry attempts. */
    fun requestDispatched() {
        state = policy.requestDispatched(state)
        boundary = RoundCompactPolicy.Boundary()
    }

    /**
     * Call only after BOTH rows are persisted and results appended to agentHistory.
     * Inspect the actual request's batch, not a possibly paged/trimmed history.
     * Missing, duplicated, extra or name-mismatched results are not safe to fold.
     */
    fun toolCyclePersisted(
        assistantParts: List<AgentContentPart>,
        resultParts: List<AgentContentPart>,
        assistantDbId: String?,
        toolResultDbId: String?,
    ) {
        val calls = assistantParts.filterIsInstance<AgentContentPart.ToolUse>()
        val results = resultParts.filterIsInstance<AgentContentPart.ToolResult>()
        val complete = !assistantDbId.isNullOrBlank() && !toolResultDbId.isNullOrBlank() &&
            calls.isNotEmpty() && calls.all { it.id.isNotBlank() } &&
            calls.map { it.id }.toSet().size == calls.size &&
            calls.size == results.size && results.map { it.id }.toSet().size == results.size &&
            calls.all { call -> results.any { it.id == call.id && it.name == call.name } }
        // Reuse the explicit plan-update completion signal. Never infer task
        // completion from free-form model prose or issue a classifier request.
        val stageDone = complete && calls.any { call ->
            call.name == "agent_plan" && call.input.optString("op") == "update" &&
                call.input.optString("status").lowercase() in setOf("done", "completed") &&
                results.any { it.id == call.id && !it.isError }
        }
        boundary = RoundCompactPolicy.Boundary(complete, stageDone)
    }

    /**
     * A turn that produced NO tool calls and WAS persisted is also a safe
     * boundary — and a finished stage.
     *
     * [requestDispatched] clears the boundary and only a completed tool cycle
     * restored it, so a run that continues through a prose-only turn (Goal
     * auto-continuation, stream-drop continuation, sub-agent collect nudge)
     * stayed "unsafe" for the rest of the run: past the hard line the policy
     * could only answer STOP, so compaction was unreachable exactly for the
     * prose-heavy sessions it exists for. A persisted reply with no pending
     * tool call has nothing to cut in half.
     *
     * Reporting `stageCompleted` too is what makes the soft line (80 of 100)
     * reachable for sessions that never call `agent_plan`: a finished reply IS
     * a finished stage. Callers must only invoke this when the turn had no
     * tool calls — a failed tool cycle is not a boundary.
     */
    fun textTurnPersisted(assistantDbId: String?) {
        if (assistantDbId.isNullOrBlank()) return
        boundary = RoundCompactPolicy.Boundary(toolCycleComplete = true, stageCompleted = true)
    }

    fun attemptStarted() {
        state = policy.attemptStarted(state)
    }

    /** Also called for token compactions, so a real token compact satisfies handoff. */
    fun compactionFinished(committed: Boolean) {
        state = policy.compactionFinished(state, committed)
        if (committed) boundary = RoundCompactPolicy.Boundary()
    }
}
