package com.openminis.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User-facing caps for shell timeout, file_read size, sub-agent turns, and
 * the main-session agent-loop turn ceiling. SharedPreferences; no Room bump.
 * Unprimed reads return defaults so unit tests and early tool calls stay
 * safe.
 */
object ToolLimitPrefs {
    const val PREFS = "minis_tool_limits"

    const val DEFAULT_SHELL_TIMEOUT_SEC = 600
    const val MIN_SHELL_TIMEOUT_SEC = 30
    const val MAX_SHELL_TIMEOUT_SEC = 1_800
    const val SHELL_STEP_SEC = 30

    const val DEFAULT_FILE_READ_MAX_CHARS = 15_000
    const val MIN_FILE_READ_MAX_CHARS = 2_000
    const val MAX_FILE_READ_MAX_CHARS = 80_000
    const val FILE_CHARS_STEP = 1_000

    const val DEFAULT_FILE_READ_MAX_LINES = 0
    const val MAX_FILE_READ_MAX_LINES = 20_000
    const val FILE_LINES_STEP = 100

    const val DEFAULT_SUBAGENT_MAX_TURNS = 200
    const val MIN_SUBAGENT_MAX_TURNS = 10
    const val MAX_SUBAGENT_MAX_TURNS = 200
    const val TURNS_STEP = 10

    // [T-main-session-turn-cap] The main agent loop's runaway guard. It was a
    // hardcoded 200 with no user escape hatch — long autonomous runs hit it
    // with no way to raise it, while the sub-agent cap sat one screen away.
    // Floor 50 keeps the guard meaningful (multi-step tool loops need room);
    // ceiling 1000 still bounds a runaway model burning tokens forever.
    // Default 500: long autonomous tasks (research/ports) routinely exceed
    // 200 turns; 500 keeps them untruncated while the 1000 ceiling still
    // guards a runaway model.
    const val DEFAULT_MAIN_MAX_TURNS = 500
    const val MIN_MAIN_MAX_TURNS = 50
    const val MAX_MAIN_MAX_TURNS = 1_000
    const val MAIN_TURNS_STEP = 10

    // [T-parallel-tool-calls] How many CONCURRENT-lane tool calls (reads)
    // may overlap within one tool turn. Barriers (shell/writes/spawns) are
    // unaffected — they chain in emission order regardless of this value.
    // Floor 1 keeps a misconfigured device from serializing reads back to
    // the old behaviour; ceiling 8 matches commandConcurrency's ceiling so
    // the read lane can never out-grow the shell lane's own budget.
    const val DEFAULT_TOOL_CALL_CONCURRENCY = 4
    const val MIN_TOOL_CALL_CONCURRENCY = 1
    const val MAX_TOOL_CALL_CONCURRENCY = 8

    fun toolCallConcurrency(): Int = clampToolCallConcurrency(
        prefs?.getInt("toolCallConcurrency", DEFAULT_TOOL_CALL_CONCURRENCY) ?: DEFAULT_TOOL_CALL_CONCURRENCY,
    )
    fun setToolCallConcurrency(value: Int) = put("toolCallConcurrency", clampToolCallConcurrency(value))
    private fun clampToolCallConcurrency(value: Int): Int = value.coerceIn(MIN_TOOL_CALL_CONCURRENCY, MAX_TOOL_CALL_CONCURRENCY)

    fun idleShellCount(): Int = (prefs?.getInt("idleShellCount", 2) ?: 2).coerceIn(0, 8)
    fun idleShellMinutes(): Int = (prefs?.getInt("idleShellMinutes", 3) ?: 3).coerceIn(1, 30)
    fun setIdleShellCount(value: Int) = put("idleShellCount", value.coerceIn(0, 8))
    fun setIdleShellMinutes(value: Int) = put("idleShellMinutes", value.coerceIn(1, 30))

    fun autoConcurrency(): Boolean = prefs?.getBoolean("autoConcurrency", true) ?: true
    fun setAutoConcurrency(value: Boolean) {
        prefs?.edit()?.putBoolean("autoConcurrency", value)?.apply()
        _revision.value++
    }
    fun commandConcurrency(): Int = (prefs?.getInt("commandConcurrency", 4) ?: 4).coerceIn(1, 8)

    /**
     * [T-heavy-concurrency-default] Ceiling for heavy sandbox commands (any
     * command that is not on the read-only whitelist). This is a CEILING, not
     * a fixed slot count: with [autoConcurrency] on, [SandboxMemoryPressure]
     * picks a live limit from available memory and clamps it to this value.
     *
     * The old default of 1 made that adaptive path unreachable — auto mode
     * computed a memory-derived limit and then clamped it to one, so every
     * heavy command in every chat and every sub-agent lane serialized behind a
     * single permit. Field symptom: sub-agents could not work at the same time
     * even with multi-agent concurrency set higher.
     *
     * Default 4 matches [commandConcurrency]'s default; the 8 ceiling matches
     * its ceiling so the heavy lane can never out-grow the total lane. Memory
     * pressure still downshifts to 1 on its own when the device is tight, and
     * users who want strict serialization set the stepper to 1.
     */
    const val DEFAULT_HEAVY_CONCURRENCY = 4
    const val MIN_HEAVY_CONCURRENCY = 1
    const val MAX_HEAVY_CONCURRENCY = 8

    fun heavyConcurrency(): Int = (prefs?.getInt("heavyConcurrency", DEFAULT_HEAVY_CONCURRENCY)
        ?: DEFAULT_HEAVY_CONCURRENCY).coerceIn(MIN_HEAVY_CONCURRENCY, MAX_HEAVY_CONCURRENCY)
    fun queueTimeoutSec(): Int = (prefs?.getInt("queueTimeoutSec", 0) ?: 0).coerceIn(0, 1800)
    fun setCommandConcurrency(value: Int) = put("commandConcurrency", value.coerceIn(1, 8))
    fun setHeavyConcurrency(value: Int) = put(
        "heavyConcurrency",
        value.coerceIn(MIN_HEAVY_CONCURRENCY, MAX_HEAVY_CONCURRENCY),
    )
    fun setQueueTimeoutSec(value: Int) = put("queueTimeoutSec", value.coerceIn(0, 1800))

    private const val KEY_SHELL = "shellTimeoutSec"
    private const val KEY_CHARS = "fileReadMaxChars"
    private const val KEY_LINES = "fileReadMaxLines"
    private const val KEY_TURNS = "subagentMaxTurns"
    private const val KEY_MAIN_TURNS = "mainSessionMaxTurns"

    @Volatile private var prefs: android.content.SharedPreferences? = null

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun prime(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _revision.value++
    }

    fun shellTimeoutSec(): Int = clampShell(prefs?.getInt(KEY_SHELL, DEFAULT_SHELL_TIMEOUT_SEC) ?: DEFAULT_SHELL_TIMEOUT_SEC)
    fun fileReadMaxChars(): Int = clampChars(prefs?.getInt(KEY_CHARS, DEFAULT_FILE_READ_MAX_CHARS) ?: DEFAULT_FILE_READ_MAX_CHARS)
    fun fileReadMaxLines(): Int = clampLines(prefs?.getInt(KEY_LINES, DEFAULT_FILE_READ_MAX_LINES) ?: DEFAULT_FILE_READ_MAX_LINES)
    fun subagentMaxTurns(): Int = clampTurns(prefs?.getInt(KEY_TURNS, DEFAULT_SUBAGENT_MAX_TURNS) ?: DEFAULT_SUBAGENT_MAX_TURNS)
    fun mainSessionMaxTurns(): Int = clampMainTurns(prefs?.getInt(KEY_MAIN_TURNS, DEFAULT_MAIN_MAX_TURNS) ?: DEFAULT_MAIN_MAX_TURNS)

    fun setShellTimeoutSec(value: Int) = put(KEY_SHELL, clampShell(value))
    fun setFileReadMaxChars(value: Int) = put(KEY_CHARS, clampChars(value))
    fun setFileReadMaxLines(value: Int) = put(KEY_LINES, clampLines(value))
    fun setSubagentMaxTurns(value: Int) = put(KEY_TURNS, clampTurns(value))
    fun setMainSessionMaxTurns(value: Int) = put(KEY_MAIN_TURNS, clampMainTurns(value))

    fun clampShell(value: Int): Int = value.coerceIn(MIN_SHELL_TIMEOUT_SEC, MAX_SHELL_TIMEOUT_SEC)
    fun clampChars(value: Int): Int = value.coerceIn(MIN_FILE_READ_MAX_CHARS, MAX_FILE_READ_MAX_CHARS)
    fun clampLines(value: Int): Int = if (value <= 0) 0 else value.coerceIn(FILE_LINES_STEP, MAX_FILE_READ_MAX_LINES)
    fun clampTurns(value: Int): Int = value.coerceIn(MIN_SUBAGENT_MAX_TURNS, MAX_SUBAGENT_MAX_TURNS)
    fun clampMainTurns(value: Int): Int = value.coerceIn(MIN_MAIN_MAX_TURNS, MAX_MAIN_MAX_TURNS)

    fun resolveShellTimeoutSec(requested: Int?): Int {
        val cap = shellTimeoutSec()
        return if (requested == null || requested <= 0) cap else requested.coerceIn(1, cap)
    }

    private fun put(key: String, value: Int) {
        prefs?.edit()?.putInt(key, value)?.apply()
        _revision.value++
    }
}
