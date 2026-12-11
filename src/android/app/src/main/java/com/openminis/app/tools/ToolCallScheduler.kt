package com.openminis.app.tools

import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Ordered read batches separated by exclusive mutation barriers. No permit is held while joining. */
internal object ToolCallScheduler {
    suspend fun execute(calls: List<Pair<ToolCallLane, suspend () -> Unit>>, concurrency: Int) = coroutineScope {
        val permits = Semaphore(concurrency.coerceAtLeast(1))
        var barrier: Job? = null
        val reads = ArrayList<Job>()
        for ((lane, execute) in calls) {
            val previous = barrier
            if (lane == ToolCallLane.BARRIER) {
                val previousReads = reads.toList()
                reads.clear()
                barrier = launch {
                    previous?.join()
                    previousReads.joinAll()
                    execute()
                }
            } else {
                reads += launch {
                    previous?.join()
                    permits.withPermit { execute() }
                }
            }
        }
    }
}
