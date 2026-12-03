package com.openminis.app.ui.chat

import junit.framework.TestCase

class RoundCompactPolicyTest : TestCase() {
    private val safe = RoundCompactPolicy.Boundary(toolCycleComplete = true)
    private val stage = safe.copy(stageCompleted = true)
    private fun at(n: Int) = RoundCompactPolicy.State(requests = n)

    fun testHundredStartsAtFinishedStageBeforeLimit() {
        val p = RoundCompactPolicy(true, 100)
        assertEquals(10, p.reserveRounds)
        assertEquals(80, p.softLine)
        assertEquals(90, p.hardLine)
        assertEquals(RoundCompactPolicy.Decision.PROCEED, p.decide(at(79), stage))
        assertEquals(RoundCompactPolicy.Decision.COMPACT_AT_STAGE, p.decide(at(80), stage))
        assertEquals(RoundCompactPolicy.Decision.PROCEED, p.decide(at(80), safe))
    }

    fun testHardReserveDoesNotWaitForHundredOrStageSignal() {
        val p = RoundCompactPolicy(true, 100)
        assertEquals(RoundCompactPolicy.Decision.PROCEED, p.decide(at(89), safe))
        assertEquals(RoundCompactPolicy.Decision.COMPACT_FOR_RESERVE, p.decide(at(90), safe))
    }

    fun testDisabledNeverAddsRoundTriggerOrStop() {
        val p = RoundCompactPolicy(false, 100)
        for (n in listOf(0, 80, 90, 100, 1_000)) {
            assertEquals(RoundCompactPolicy.Decision.PROCEED, p.decide(at(n), stage))
            assertEquals(RoundCompactPolicy.Decision.PROCEED, p.decide(at(n), RoundCompactPolicy.Boundary()))
        }
    }

    fun testIncompleteToolCycleCannotBeCutEvenAtHardLine() {
        val p = RoundCompactPolicy(true, 100)
        val unsafe = RoundCompactPolicy.Boundary(stageCompleted = true)
        assertEquals(RoundCompactPolicy.Decision.PROCEED, p.decide(at(80), unsafe))
        assertEquals(RoundCompactPolicy.Decision.STOP, p.decide(at(90), unsafe))
    }

    fun testFailureAndNoopNeverMoveCycleOrResetCount() {
        val p = RoundCompactPolicy(true, 100)
        val attempt = p.attemptStarted(at(80))
        assertEquals(attempt, p.compactionFinished(attempt, false))
        assertEquals(80, attempt.cycleRounds)
        assertEquals(0, attempt.cycleStartedAt)
        assertEquals(RoundCompactPolicy.Decision.PROCEED, p.decide(attempt, stage))
        val oneLater = p.requestDispatched(attempt)
        assertEquals(RoundCompactPolicy.Decision.PROCEED, p.decide(oneLater, stage))
        val twoLater = p.requestDispatched(oneLater)
        assertEquals(RoundCompactPolicy.Decision.COMPACT_AT_STAGE, p.decide(twoLater, stage))
    }

    fun testHardFailureStopsRatherThanDispatchThroughReserve() {
        val p = RoundCompactPolicy(true, 100)
        val failed = p.compactionFinished(p.attemptStarted(at(90)), false)
        assertEquals(90, failed.requests)
        assertEquals(90, failed.cycleRounds)
        assertEquals(RoundCompactPolicy.Decision.STOP, p.decide(failed, safe))
    }

    fun testCommittedHandoffStartsNextCycleWithoutImmediateCompact() {
        val p = RoundCompactPolicy(true, 100)
        val next = p.compactionFinished(p.attemptStarted(at(80)), true)
        assertEquals(80, next.requests)
        assertEquals(80, next.cycleStartedAt)
        assertEquals(0, next.cycleRounds)
        assertEquals(RoundCompactPolicy.Decision.PROCEED, p.decide(next, stage))
        assertEquals(RoundCompactPolicy.Decision.PROCEED, p.decide(p.requestDispatched(next), stage))
    }

    fun testMultipleCyclesKeepMonotonicTotalAndFiniteOuterBudget() {
        val p = RoundCompactPolicy(true, 100)
        var state = RoundCompactPolicy.State()
        val handoffs = mutableListOf<Int>()
        // The production for-loop ceiling stays finite and is NOT reset here.
        repeat(500) {
            if (p.decide(state, stage) == RoundCompactPolicy.Decision.COMPACT_AT_STAGE) {
                handoffs += state.requests
                state = p.compactionFinished(p.attemptStarted(state), true)
            }
            state = p.requestDispatched(state)
        }
        assertEquals(listOf(80, 160, 240, 320, 400, 480), handoffs)
        assertEquals(500, state.requests)
        assertEquals(20, state.cycleRounds)
    }

    fun testLimitsAlwaysReserveSummaryAndHandoffRoom() {
        for (limit in 20..1_000) {
            val p = RoundCompactPolicy(true, limit)
            assertTrue(p.reserveRounds >= 4)
            assertTrue(p.softLine >= p.minimumInterval)
            assertTrue(p.softLine < p.hardLine)
            assertTrue(p.hardLine < limit)
            assertEquals(RoundCompactPolicy.Decision.COMPACT_AT_STAGE, p.decide(at(p.softLine), stage))
            assertEquals(RoundCompactPolicy.Decision.COMPACT_FOR_RESERVE, p.decide(at(p.hardLine), safe))
        }
        assertEquals(20, RoundCompactPolicy(true, -100).roundLimit)
        assertEquals(1_000, RoundCompactPolicy(true, Int.MAX_VALUE).roundLimit)
    }
}
