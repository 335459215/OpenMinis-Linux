package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [T-heavy-concurrency-default] The adaptive heavy-permit ramp, tested as a
 * pure function. Robolectric cannot run on Linux aarch64, so the probe itself
 * is not exercised here — only the arithmetic that decided "1 permit forever".
 */
class HeavyLimitRampTest {

    @Test
    fun shrinkIsImmediateAndDropsTheRecoveryWindow() {
        val s = HeavyLimitRamp.step(
            current = 4, target = 1, auto = true,
            now = 50_000, recoverySince = 20_000,
        )
        assertEquals(1, s.limit)
        assertEquals(0L, s.recoverySince)
    }

    @Test
    fun pinnedCeilingIsTakenVerbatimWithNoRamp() {
        // auto=false: the user pinned a ceiling, so even a higher target is
        // applied at once instead of ramping one permit per interval.
        val s = HeavyLimitRamp.step(
            current = 2, target = 6, auto = false,
            now = 1_000, recoverySince = 0,
        )
        assertEquals(6, s.limit)
        assertEquals(0L, s.recoverySince)
    }

    @Test
    fun growthOpensAWindowThenAddsOnePermitPerInterval() {
        val opened = HeavyLimitRamp.step(
            current = 1, target = 4, auto = true,
            now = 1_000, recoverySince = 0,
        )
        assertEquals(1, opened.limit)
        assertEquals(1_000L, opened.recoverySince)

        // Inside the interval nothing changes.
        val inside = HeavyLimitRamp.step(
            current = opened.limit, target = 4, auto = true,
            now = 1_000 + HeavyLimitRamp.GROWTH_INTERVAL_MS - 1,
            recoverySince = opened.recoverySince,
        )
        assertEquals(1, inside.limit)

        // At the boundary exactly one permit is added, and the window restarts.
        val grown = HeavyLimitRamp.step(
            current = opened.limit, target = 4, auto = true,
            now = 1_000 + HeavyLimitRamp.GROWTH_INTERVAL_MS,
            recoverySince = opened.recoverySince,
        )
        assertEquals(2, grown.limit)
        assertEquals(1_000 + HeavyLimitRamp.GROWTH_INTERVAL_MS, grown.recoverySince)
    }

    @Test
    fun targetNeverBelowOne() {
        val s = HeavyLimitRamp.step(current = 1, target = 0, auto = true, now = 0, recoverySince = 0)
        assertEquals(1, s.limit)
        assertTrue(s.limit >= 1)
    }
}
