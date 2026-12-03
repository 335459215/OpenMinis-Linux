package com.openminis.app.ui.chat

/**
 * Independent of tokens, UI paging and the global runaway ceiling. A round is
 * an actual model request, including retries; summaries do not mint more global
 * agent turns. Only a committed, forward-moving compact starts another cycle.
 */
internal class RoundCompactPolicy(enabled: Boolean, roundLimit: Int) {
    val enabled = enabled
    val roundLimit = roundLimit.coerceIn(20, 1_000)

    // At 100: prefer a finished stage from 80, require a handoff from 90.
    // Leave 4..20 request-equivalents for summarizing, retries and handoff.
    val reserveRounds = ((this.roundLimit + 9) / 10).coerceIn(4, 20)
    val earlyWindowRounds = ((this.roundLimit + 9) / 10).coerceIn(3, 20)
    val hardLine = this.roundLimit - reserveRounds
    val softLine = hardLine - earlyWindowRounds
    val minimumInterval = reserveRounds.coerceAtLeast(4)
    val retryInterval = 2

    data class State(
        val requests: Int = 0,
        val cycleStartedAt: Int = 0,
        val lastAttemptAt: Int? = null,
    ) {
        val cycleRounds: Int get() = (requests - cycleStartedAt).coerceAtLeast(0)
    }

    data class Boundary(
        val toolCycleComplete: Boolean = false,
        val stageCompleted: Boolean = false,
    )

    enum class Decision {
        PROCEED,
        COMPACT_AT_STAGE,
        COMPACT_FOR_RESERVE,
        /** Never dispatch through an unsafe boundary or a spent hard reserve. */
        STOP,
    }

    fun decide(state: State, boundary: Boundary): Decision {
        if (!enabled) return Decision.PROCEED
        val rounds = state.cycleRounds
        if (rounds < softLine || rounds < minimumInterval) return Decision.PROCEED
        val hard = rounds >= hardLine
        if (!boundary.toolCycleComplete) return if (hard) Decision.STOP else Decision.PROCEED
        // Failure/no-op may not move the cycle forward or cause immediate retries.
        if (state.lastAttemptAt?.let { state.requests - it < retryInterval } == true) {
            return if (hard) Decision.STOP else Decision.PROCEED
        }
        return when {
            hard -> Decision.COMPACT_FOR_RESERVE
            boundary.stageCompleted -> Decision.COMPACT_AT_STAGE
            else -> Decision.PROCEED
        }
    }

    fun requestDispatched(state: State): State = state.copy(requests = state.requests + 1)

    fun attemptStarted(state: State): State = state.copy(lastAttemptAt = state.requests)

    /** False includes cancellation, provider failure, marker-write failure and no-op. */
    fun compactionFinished(state: State, committed: Boolean): State =
        if (committed) state.copy(cycleStartedAt = state.requests) else state
}
