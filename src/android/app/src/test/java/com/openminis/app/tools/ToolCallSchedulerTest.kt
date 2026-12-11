package com.openminis.app.tools

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ToolCallSchedulerTest {
    @Test fun writesWaitForEarlierReadsAndLaterReadsObserveTheWrite() = runTest {
        val release = CompletableDeferred<Unit>()
        var value = 0
        var firstRead = -1
        var lastRead = -1
        val work = launch {
            ToolCallScheduler.execute(listOf(
                ToolCallLane.CONCURRENT to { release.await(); firstRead = value },
                ToolCallLane.BARRIER to { value = 1 },
                ToolCallLane.CONCURRENT to { lastRead = value },
            ), 2)
        }
        runCurrent()
        assertEquals("write must not race an earlier read", 0, value)
        release.complete(Unit)
        work.join()
        assertEquals(0, firstRead)
        assertEquals(1, lastRead)
    }

    @Test fun independentReadsStayParallelAndBounded() = runTest {
        val release = CompletableDeferred<Unit>()
        var running = 0
        var peak = 0
        val work = launch {
            ToolCallScheduler.execute(List(8) {
                ToolCallLane.CONCURRENT to suspend {
                    running++
                    peak = maxOf(peak, running)
                    release.await()
                    running--
                    Unit
                }
            }, 3)
        }
        runCurrent()
        assertEquals(3, running)
        release.complete(Unit)
        work.join()
        assertEquals(3, peak)
        assertEquals(0, running)
    }

    @Test fun aFailedReadCancelsTheFollowingMutation() = runTest {
        var mutated = false
        val error = runCatching {
            ToolCallScheduler.execute(listOf(
                ToolCallLane.CONCURRENT to suspend { error("read failed") },
                ToolCallLane.BARRIER to suspend { mutated = true },
            ), 2)
        }.exceptionOrNull()
        assertNotNull(error)
        assertFalse(mutated)
    }
}
