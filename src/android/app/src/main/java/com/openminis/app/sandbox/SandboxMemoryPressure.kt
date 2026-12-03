package com.openminis.app.sandbox

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * [T-heavy-concurrency-default] Pure ramp arithmetic for the adaptive heavy
 * permit count, split out of [SandboxMemoryPressure] so it is testable on
 * plain JUnit (the probe itself needs ActivityManager, which on Linux aarch64
 * would drag in Robolectric's unsupported native runtime).
 *
 * Two behaviours matter and both used to be wrong:
 *
 *  1. **Seeding.** The counter started at 1 and only ever grew by one permit
 *     per [GROWTH_INTERVAL_MS]. Combined with a shipped ceiling of 1, auto mode
 *     computed a memory-derived target and then clamped it to one permit, so
 *     every non-read-only command in every chat and every sub-agent lane
 *     queued behind a single slot. The first sample now seeds the counter with
 *     the measured target instead of inventing a pessimistic 1.
 *  2. **Growth after a downshift.** Recovery still ramps one permit at a time
 *     on an interval — that part is deliberate, it keeps a device that just
 *     ran out of memory from slamming four JVMs back in at once.
 */
internal object HeavyLimitRamp {
    /** One extra permit per interval while recovering from a downshift. */
    const val GROWTH_INTERVAL_MS = 10_000L

    data class State(val limit: Int, val recoverySince: Long)

    /**
     * @param current permits in force right now
     * @param target capacity the memory probe says is affordable
     * @param auto false when the user pinned an explicit ceiling — then the
     *   setting is taken verbatim, with no ramp and no pressure gating
     * @param now monotonic clock reading (ms)
     * @param recoverySince when the current recovery window opened, 0 if none
     */
    fun step(
        current: Int,
        target: Int,
        auto: Boolean,
        now: Long,
        recoverySince: Long,
    ): State {
        // Shrink (or pinned mode) is immediate: never hold a permit the
        // device can no longer afford, and never second-guess an explicit
        // user setting.
        if (target <= current || !auto) return State(target.coerceAtLeast(1), 0L)
        val since = if (recoverySince == 0L) now else recoverySince
        return if (now - since >= GROWTH_INTERVAL_MS) {
            State(current + 1, now)
        } else {
            State(current, since)
        }
    }
}

/** Event-scoped admission probe, not a permanent polling service. */
internal object SandboxMemoryPressure {
    private var currentLimit = 1
    private var seeded = false
    private var recoverySince = 0L
    private var lastSample = Long.MIN_VALUE
    private var sampledRevision = -1
    private var cachedLimits = 1 to 1
    @Synchronized
    fun executionLimits(context: Context): Pair<Int, Int> {
        val prefs = com.openminis.app.data.ToolLimitPrefs
        val sampledAt = android.os.SystemClock.elapsedRealtime()
        if (sampledRevision == prefs.revision.value && lastSample != Long.MIN_VALUE && sampledAt - lastSample < 1000L) return cachedLimits
        lastSample = sampledAt
        sampledRevision = prefs.revision.value
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        val reserve = maxOf(info.threshold, (info.totalMem / 10).coerceIn(256L shl 20, 1024L shl 20))
        val target = when {
            info.lowMemory || info.availMem < reserve -> 1
            !prefs.autoConcurrency() -> prefs.heavyConcurrency()
            else -> ((info.availMem - reserve) / (512L shl 20)).toInt()
                .coerceIn(1, prefs.heavyConcurrency())
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (!seeded) {
            // First observation of this process: adopt the measured capacity.
            // Starting from a hardcoded 1 is what turned a 4-permit ceiling
            // into permanent serialization.
            seeded = true
            currentLimit = target.coerceAtLeast(1)
            recoverySince = 0L
        } else {
            val next = HeavyLimitRamp.step(
                current = currentLimit,
                target = target,
                auto = prefs.autoConcurrency(),
                now = now,
                recoverySince = recoverySince,
            )
            currentLimit = next.limit
            recoverySince = next.recoverySince
        }
        cachedLimits = currentLimit to minOf(currentLimit, prefs.heavyConcurrency())
        return cachedLimits
    }

    fun isCritical(context: Context): Boolean = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        val reserve = maxOf(info.threshold, (info.totalMem / 10).coerceIn(256L shl 20, 1024L shl 20))
        info.lowMemory || info.availMem < reserve
    }.getOrDefault(false)

    suspend fun reason(context: Context): String? = withContext(Dispatchers.IO) {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also(am::getMemoryInfo)
        val reserve = maxOf(info.threshold, (info.totalMem / 10).coerceIn(256L shl 20, 1024L shl 20))
        if (info.lowMemory || info.availMem < reserve) {
            return@withContext "Waiting for memory before starting a heavy task (${info.availMem / (1024 * 1024)} MiB available)"
        }
        // Admission owns foreground heavy permits. Do not reject every JVM:
        // that would prevent configured independent heavy tasks from coexisting.
        null
    }
}
