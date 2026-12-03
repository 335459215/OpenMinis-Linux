package com.openminis.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolLimitPrefsTest {

    @Test
    fun clampsStayInRange() {
        assertEquals(ToolLimitPrefs.MIN_SHELL_TIMEOUT_SEC, ToolLimitPrefs.clampShell(1))
        assertEquals(ToolLimitPrefs.MAX_SHELL_TIMEOUT_SEC, ToolLimitPrefs.clampShell(99_000))
        assertEquals(600, ToolLimitPrefs.clampShell(600))
        assertEquals(0, ToolLimitPrefs.clampLines(0))
        assertEquals(0, ToolLimitPrefs.clampLines(-4))
        assertEquals(100, ToolLimitPrefs.clampLines(50))
        assertEquals(ToolLimitPrefs.MAX_FILE_READ_MAX_LINES, ToolLimitPrefs.clampLines(99_999))
        assertEquals(ToolLimitPrefs.MIN_SUBAGENT_MAX_TURNS, ToolLimitPrefs.clampTurns(1))
        assertEquals(ToolLimitPrefs.MAX_SUBAGENT_MAX_TURNS, ToolLimitPrefs.clampTurns(9_000))
    }

    /**
     * [T-main-session-turn-cap] The main agent loop's runaway guard is a
     * user setting now, not a hardcoded 200. Unprimed reads (unit tests,
     * early app startup) must fall back to the shipped default so behavior
     * is unchanged until the user touches the slider. Default is 500 since
     * [T-main-session-turn-cap-500]: long autonomous runs exceeded 200 turns.
     */
    @Test
    fun mainSessionTurnCapClampsAndDefaults() {
        assertEquals(500, ToolLimitPrefs.DEFAULT_MAIN_MAX_TURNS)
        assertEquals(ToolLimitPrefs.MIN_MAIN_MAX_TURNS, ToolLimitPrefs.clampMainTurns(1))
        assertEquals(ToolLimitPrefs.MAX_MAIN_MAX_TURNS, ToolLimitPrefs.clampMainTurns(9_000))
        assertEquals(500, ToolLimitPrefs.clampMainTurns(500))
        // Unprimed prefs: the getter must return the default, not crash.
        assertEquals(ToolLimitPrefs.DEFAULT_MAIN_MAX_TURNS, ToolLimitPrefs.mainSessionMaxTurns())
        // The loop's legacy const must stay pinned to the same default so
        // log lines and the const itself never drift from the setting.
        assertEquals(
            ToolLimitPrefs.DEFAULT_MAIN_MAX_TURNS,
            com.openminis.app.ui.chat.ChatViewModel.MAX_AGENT_TURNS,
        )
    }

    @Test
    fun unprimedShellTimeoutUsesDefaultCap() {
        assertEquals(ToolLimitPrefs.DEFAULT_SHELL_TIMEOUT_SEC, ToolLimitPrefs.resolveShellTimeoutSec(null))
        assertEquals(30, ToolLimitPrefs.resolveShellTimeoutSec(30))
        assertEquals(ToolLimitPrefs.DEFAULT_SHELL_TIMEOUT_SEC, ToolLimitPrefs.resolveShellTimeoutSec(9_000))
    }

    /**
     * [T-heavy-concurrency-default] The heavy lane used to ship with a default
     * of 1, which capped the memory-adaptive limit at one permit and serialized
     * every non-read-only command across all chats and sub-agent lanes. The
     * default must now allow parallel heavy work, the ceiling must match the
     * total command ceiling, and unprimed reads must not throw.
     */
    @Test
    fun heavyConcurrencyDefaultsToParallelAndClampsToTotalLane() {
        assertEquals(4, ToolLimitPrefs.DEFAULT_HEAVY_CONCURRENCY)
        assertEquals(ToolLimitPrefs.DEFAULT_HEAVY_CONCURRENCY, ToolLimitPrefs.heavyConcurrency())
        assertEquals(8, ToolLimitPrefs.MAX_HEAVY_CONCURRENCY)
        assertEquals(1, ToolLimitPrefs.MIN_HEAVY_CONCURRENCY)
        // The heavy lane may never out-grow the total command lane.
        assertTrue(ToolLimitPrefs.MAX_HEAVY_CONCURRENCY <= 8)
        // Auto-concurrency is the default path, and it now has room above 1.
        assertTrue(ToolLimitPrefs.autoConcurrency())
        assertTrue(ToolLimitPrefs.DEFAULT_HEAVY_CONCURRENCY > 1)
    }
}
