package com.openminis.app.data

import android.content.Context
import android.content.SharedPreferences

/**
 * App-level persisted "auto-compact on threshold" toggle.
 *
 * Mirrors iOS `AIChatViewModel.autoCompactEnabled`, whose backing store is the
 * UserDefaults key `autoCompactOnThreshold` (AIChatViewModel.swift:853). The
 * key name is reused verbatim so the two platforms stay greppable as one
 * feature.
 *
 * Semantics:
 *   - true (the default): crossing the compact threshold before a send
 *     compacts silently and then sends.
 *   - false: the same crossing PROMPTS the user.
 * Threshold percent defaults to 75 and is user-configurable.
 *
 * [GH#74] The default moved 90 → 75: at 90 a long tool-heavy turn can cross the
 * provider's real ceiling between the pre-send check and the next iteration,
 * which is exactly the `context_length_exceeded` case the loop then has to
 * recover from. 75 leaves room for the summary + re-appended recent turns
 * before the hard limit. Explicit per-model overrides (and previously saved
 * global values) still win; only the untouched default changed.
 *
 * Global rather than per-session on purpose: iOS persists it so "future
 * conversations inherit it", which is the whole point of the one-tap opt-in
 * offered on the prompt.
 */
object AutoCompactPrefs {
    private const val PREFS = "minis_auto_compact_prefs"
    private const val KEY_ENABLED = "autoCompactOnThreshold"
    private const val KEY_THRESHOLD = "autoCompactThresholdPercent"
    private const val KEY_ROUND_ENABLED = "autoCompactRoundEnabled"
    private const val KEY_ROUND_LIMIT = "autoCompactRoundLimit"
    const val DEFAULT_ROUND_LIMIT = 100
    const val MIN_ROUND_LIMIT = 20
    const val MAX_ROUND_LIMIT = 1000
    /** Cross-request round compaction is on unless the user explicitly disables it. */
    const val DEFAULT_ROUND_ENABLED = true
    private const val KEY_AUTO_NEW_SESSION_ENABLED = "autoNewSessionAfterCompaction"
    private const val KEY_AUTO_NEW_SESSION_THRESHOLD = "autoNewSessionCompactionThreshold"
    private const val KEY_PENDING_HANDOFF = "pendingHandoffSummary"
    const val DEFAULT_THRESHOLD_PERCENT = 75
    /** Lowest allowed "compactions before we auto-open a new session". */
    const val MIN_AUTO_NEW_SESSION_THRESHOLD = 1
    /**
     * Highest allowed "compactions before we auto-open a new session".
     * The cap is deliberately high (50, not 3): this setting only controls how
     * often we PROMPT to hand off into a fresh session — it does not change how
     * or when compaction itself runs, so a large value is a harmless preference
     * ("almost never nag me") rather than a behaviour change.
     */
    const val MAX_AUTO_NEW_SESSION_THRESHOLD = 50
    const val DEFAULT_AUTO_NEW_SESSION_THRESHOLD = 10

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var cachedEnabled: Boolean = true

    @Volatile
    private var cachedThresholdPercent: Int = DEFAULT_THRESHOLD_PERCENT

    @Volatile
    private var cachedRoundEnabled: Boolean = DEFAULT_ROUND_ENABLED

    @Volatile
    private var cachedRoundLimit: Int = DEFAULT_ROUND_LIMIT

    @Volatile
    private var cachedAutoNewSessionEnabled: Boolean = true

    @Volatile
    private var cachedAutoNewSessionThreshold: Int = DEFAULT_AUTO_NEW_SESSION_THRESHOLD

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Capture the app context and warm the cache. Called from MinisApp.onCreate,
     * so [isEnabled] is safe from call sites that have no Context — the same
     * arrangement [FastModePrefs] uses.
     */
    fun prime(context: Context) {
        appContext = context.applicationContext
        cachedEnabled = prefs(context).getBoolean(KEY_ENABLED, true)
        cachedThresholdPercent = prefs(context).getInt(KEY_THRESHOLD, DEFAULT_THRESHOLD_PERCENT)
            .coerceIn(50, 95)
        val roundPrefs = prefs(context)
        cachedRoundEnabled = try {
            roundPrefs.getBoolean(KEY_ROUND_ENABLED, DEFAULT_ROUND_ENABLED)
        } catch (_: ClassCastException) {
            roundPrefs.edit().putBoolean(KEY_ROUND_ENABLED, DEFAULT_ROUND_ENABLED).apply()
            DEFAULT_ROUND_ENABLED
        }
        val storedRoundLimit = try {
            roundPrefs.getInt(KEY_ROUND_LIMIT, DEFAULT_ROUND_LIMIT)
        } catch (_: ClassCastException) {
            roundPrefs.edit().putInt(KEY_ROUND_LIMIT, DEFAULT_ROUND_LIMIT).apply()
            DEFAULT_ROUND_LIMIT
        }
        cachedRoundLimit = normalizeRoundLimit(storedRoundLimit)
        if (cachedRoundLimit != storedRoundLimit) {
            roundPrefs.edit().putInt(KEY_ROUND_LIMIT, cachedRoundLimit).apply()
        }
        cachedAutoNewSessionEnabled = prefs(context).getBoolean(KEY_AUTO_NEW_SESSION_ENABLED, true)
        cachedAutoNewSessionThreshold = prefs(context)
            .getInt(KEY_AUTO_NEW_SESSION_THRESHOLD, DEFAULT_AUTO_NEW_SESSION_THRESHOLD)
            .coerceIn(MIN_AUTO_NEW_SESSION_THRESHOLD, MAX_AUTO_NEW_SESSION_THRESHOLD)
    }

    /** Context-free read. True before [prime] runs (auto-compact on by default). */
    fun isEnabled(): Boolean = cachedEnabled

    fun thresholdPercent(): Int = cachedThresholdPercent.coerceIn(50, 95)

        /** Context-free read. Enabled before [prime], matching the default-on feature. */
    fun roundEnabled(): Boolean = cachedRoundEnabled

    /**
     * Per-major-round ceiling, not the point at which compaction should start.
     * The runtime reserves budget in advance and compacts at a safe boundary.
     * The configured limit is retained even while round compaction is disabled.
     */
    fun roundLimit(): Int = cachedRoundLimit.coerceIn(MIN_ROUND_LIMIT, MAX_ROUND_LIMIT)

    /**
     * Pure normalization shared by the setter and [prime]. Extracted so the
     * clamp contract stays verifiable on hosts where Robolectric's native
     * runtime is unavailable (aarch64 Linux).
     */
    fun normalizeRoundLimit(limit: Int): Int = limit.coerceIn(MIN_ROUND_LIMIT, MAX_ROUND_LIMIT)

    fun setRoundEnabled(context: Context, enabled: Boolean) {
        cachedRoundEnabled = enabled
        prefs(context).edit().putBoolean(KEY_ROUND_ENABLED, enabled).apply()
    }

    fun setRoundLimit(context: Context, limit: Int) {
        cachedRoundLimit = normalizeRoundLimit(limit)
        prefs(context).edit().putInt(KEY_ROUND_LIMIT, cachedRoundLimit).apply()
    }

    fun autoNewSessionEnabled(): Boolean = cachedAutoNewSessionEnabled

    fun autoNewSessionThreshold(): Int =
        cachedAutoNewSessionThreshold.coerceIn(MIN_AUTO_NEW_SESSION_THRESHOLD, MAX_AUTO_NEW_SESSION_THRESHOLD)

    fun setAutoNewSessionEnabled(context: Context, enabled: Boolean) {
        cachedAutoNewSessionEnabled = enabled
        prefs(context).edit().putBoolean(KEY_AUTO_NEW_SESSION_ENABLED, enabled).apply()
    }

    fun setAutoNewSessionThreshold(context: Context, threshold: Int) {
        cachedAutoNewSessionThreshold =
            threshold.coerceIn(MIN_AUTO_NEW_SESSION_THRESHOLD, MAX_AUTO_NEW_SESSION_THRESHOLD)
        prefs(context).edit().putInt(KEY_AUTO_NEW_SESSION_THRESHOLD, cachedAutoNewSessionThreshold).apply()
    }

    /**
     * Records one successful compaction and returns true when this session has
     * reached the configured limit. Counters are per-session and survive
     * process restarts; they intentionally live outside the chat DB so no
     * schema migration is needed.
     */
    fun recordCompaction(sessionId: String): Boolean {
        val ctx = appContext ?: return false
        if (!cachedAutoNewSessionEnabled || sessionId.isBlank()) return false
        val key = "autoNewSessionCount:$sessionId"
        val count = prefs(ctx).getInt(key, 0) + 1
        prefs(ctx).edit().putInt(key, count).apply()
        return count >= cachedAutoNewSessionThreshold
    }

    /** Stores the latest compact summary so the next draft can continue the task. */
    fun saveHandoffSummary(summary: String) {
        val ctx = appContext ?: return
        prefs(ctx).edit().putString(KEY_PENDING_HANDOFF, summary).apply()
    }

    fun consumeHandoffSummary(): String? {
        val ctx = appContext ?: return null
        val value = prefs(ctx).getString(KEY_PENDING_HANDOFF, null)?.trim().orEmpty()
        if (value.isEmpty()) return null
        prefs(ctx).edit().remove(KEY_PENDING_HANDOFF).apply()
        return value
    }

    fun setThresholdPercent(percent: Int) {
        cachedThresholdPercent = percent.coerceIn(50, 95)
        appContext?.let {
            prefs(it).edit().putInt(KEY_THRESHOLD, cachedThresholdPercent).apply()
        }
    }

    fun setThresholdPercent(context: Context, percent: Int) {
        cachedThresholdPercent = percent.coerceIn(50, 95)
        prefs(context).edit().putInt(KEY_THRESHOLD, cachedThresholdPercent).apply()
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        cachedEnabled = enabled
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /**
     * Context-free write for the in-chat one-tap opt-in ("Compact & always
     * auto-compact"), which runs from the ViewModel where no Activity context
     * is at hand. No-ops the persist step if [prime] never ran, but still
     * updates the cache so the current process behaves as asked.
     */
    fun setEnabled(enabled: Boolean) {
        cachedEnabled = enabled
        appContext?.let { prefs(it).edit().putBoolean(KEY_ENABLED, enabled).apply() }
    }
}
