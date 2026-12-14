package com.openminis.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round-limit contract that must hold regardless of platform.
 *
 * [AutoCompactPrefsTest] covers the SharedPreferences round-trip but is
 * Robolectric-only, and Robolectric's native runtime does not support
 * aarch64 Linux — so on an ARM dev host that whole file errors out before
 * a single assertion runs. The clamp itself is pure arithmetic, so it gets
 * its own plain-JVM test that runs everywhere.
 */
class AutoCompactRoundLimitTest {

    @Test
    fun `defaults are on and one hundred rounds`() {
        assertTrue(AutoCompactPrefs.DEFAULT_ROUND_ENABLED)
        assertEquals(100, AutoCompactPrefs.DEFAULT_ROUND_LIMIT)
    }

    @Test
    fun `normalization clamps to twenty through one thousand`() {
        assertEquals(20, AutoCompactPrefs.normalizeRoundLimit(Int.MIN_VALUE))
        assertEquals(20, AutoCompactPrefs.normalizeRoundLimit(-1))
        assertEquals(20, AutoCompactPrefs.normalizeRoundLimit(19))
        assertEquals(20, AutoCompactPrefs.normalizeRoundLimit(20))
        assertEquals(550, AutoCompactPrefs.normalizeRoundLimit(550))
        assertEquals(1_000, AutoCompactPrefs.normalizeRoundLimit(1_000))
        assertEquals(1_000, AutoCompactPrefs.normalizeRoundLimit(1_001))
        assertEquals(1_000, AutoCompactPrefs.normalizeRoundLimit(Int.MAX_VALUE))
    }

    @Test
    fun `bounds match the documented settings range`() {
        assertEquals(20, AutoCompactPrefs.MIN_ROUND_LIMIT)
        assertEquals(1_000, AutoCompactPrefs.MAX_ROUND_LIMIT)
    }

    /**
     * The policy must never reserve more budget than the configured limit, or
     * a legal 20-round setting would compact on the very first request.
     */
    @Test
    fun `policy reserve stays inside every legal limit`() {
        for (limit in listOf(20, 21, 50, 100, 240, 999, 1_000)) {
            val policy = com.openminis.app.ui.chat.RoundCompactPolicy(enabled = true, roundLimit = limit)
            assertTrue("softLine must be positive at $limit", policy.softLine > 0)
            assertTrue("hardLine must be below the limit at $limit", policy.hardLine <= limit)
            assertTrue("softLine must be at or below hardLine at $limit", policy.softLine <= policy.hardLine)
            assertTrue("reserve must fit at $limit", policy.reserveRounds <= limit)
        }
    }

    /** A disabled policy never compacts and never stops the loop. */
    @Test
    fun `disabled policy always proceeds`() {
        val policy = com.openminis.app.ui.chat.RoundCompactPolicy(enabled = false, roundLimit = 100)
        var state = com.openminis.app.ui.chat.RoundCompactPolicy.State()
        repeat(500) { state = policy.requestDispatched(state) }
        val boundary = com.openminis.app.ui.chat.RoundCompactPolicy.Boundary(toolCycleComplete = true)
        assertEquals(
            com.openminis.app.ui.chat.RoundCompactPolicy.Decision.PROCEED,
            policy.decide(state, boundary),
        )
    }
}
