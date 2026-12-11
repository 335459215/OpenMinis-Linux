package com.openminis.app.routing

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Short-lived, single-flight protocol proof, invalidated immediately by the process generation. */
internal class ModuleRoutingCapabilityCache(
    private val ttlNanos: Long = 5_000_000_000L,
    private val now: () -> Long = System::nanoTime,
) {
    private val mutex = Mutex()
    @Volatile private var generation = Long.MIN_VALUE
    @Volatile private var checkedAt = 0L
    @Volatile private var version = 0

    suspend fun version(expectedGeneration: Long, ready: Boolean, stillCurrent: () -> Boolean,
        load: suspend () -> Int): Int {
        if (!ready) { generation = Long.MIN_VALUE; version = 0; return 0 }
        fun fresh() = generation == expectedGeneration && now() - checkedAt < ttlNanos && stillCurrent()
        if (fresh()) return version
        return mutex.withLock {
            if (fresh()) return@withLock version
            val fetched = try { load().coerceAtLeast(0) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { 0 }
            if (!stillCurrent()) return@withLock 0
            version = fetched
            checkedAt = now()
            generation = expectedGeneration
            fetched
        }
    }
}
