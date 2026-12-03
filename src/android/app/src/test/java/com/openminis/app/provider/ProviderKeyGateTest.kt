package com.openminis.app.provider

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

class ProviderKeyGateTest {

    @Before
    fun restoreDefaultBeforeTest() {
        ProviderKeyGate.setMaxConcurrent(ProviderKeyGate.DEFAULT_PERMITS)
    }

    @After
    fun restoreDefaultAfterTest() {
        ProviderKeyGate.setMaxConcurrent(ProviderKeyGate.DEFAULT_PERMITS)
    }

    @Test
    fun `same key serializes overlapping calls`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            val order = mutableListOf<String>()
            val release = CompletableDeferred<Unit>()
            val key = ProviderKeyGate.key("https://relay.example/v1", "sk-test", "flash")
            val a = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) {
                    order.add("a-start")
                    release.await()
                    order.add("a-end")
                }
            }
            val b = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { order.add("b") }
            }
            assertEquals(listOf("a-start"), order)
            release.complete(Unit)
            joinAll(a, b)
            assertEquals(listOf("a-start", "a-end", "b"), order)
        }
    }

    @Test
    fun `blank key does not block`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            val order = mutableListOf<String>()
            val release = CompletableDeferred<Unit>()
            val a = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit("") {
                    release.await()
                    order.add("a")
                }
            }
            val b = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit("") { order.add("b") }
            }
            b.join()
            assertEquals(listOf("b"), order)
            release.complete(Unit)
            a.join()
            assertEquals(listOf("b", "a"), order)
        }
    }

    @Test
    fun `default capacity is three rather than serial`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            assertEquals(3, ProviderKeyGate.DEFAULT_PERMITS)
            assertBucketCapacity("default-capacity", ProviderKeyGate.DEFAULT_PERMITS)
        }
    }

    @Test
    fun `configured N admits N and queues N plus one for every supported limit`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            for (capacity in 1..ProviderKeyGate.MAX_PERMITS) {
                ProviderKeyGate.setMaxConcurrent(capacity)
                assertBucketCapacity("configured-capacity", capacity)
            }
        }
    }

    @Test
    fun `out of range settings clamp to one through eight`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            assertEquals(8, ProviderKeyGate.MAX_PERMITS)
            for (requested in listOf(0, -1, Int.MIN_VALUE, 9, Int.MAX_VALUE)) {
                ProviderKeyGate.setMaxConcurrent(requested)
                assertBucketCapacity(
                    "clamped-capacity",
                    requested.coerceIn(1, ProviderKeyGate.MAX_PERMITS),
                )
            }
        }
    }

    @Test
    fun `cancelling queued waiter leaves holder and FIFO followers intact`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            val key = "cancel-queued"
            val holderRelease = CompletableDeferred<Unit>()
            val followerRelease = CompletableDeferred<Unit>()
            val cancelledEntered = CompletableDeferred<Unit>()
            val followerEntered = CompletableDeferred<Unit>()
            val order = mutableListOf<Int>()
            val holder = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { holderRelease.await() }
            }
            val cancelled = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { cancelledEntered.complete(Unit) }
            }
            val follower = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) {
                    order.add(1)
                    followerEntered.complete(Unit)
                    followerRelease.await()
                }
            }
            val last = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { order.add(2) }
            }
            assertFalse(cancelledEntered.isCompleted)
            assertFalse(followerEntered.isCompleted)
            cancelled.cancelAndJoin()
            assertFalse(holder.isCompleted)
            assertFalse(followerEntered.isCompleted)
            holderRelease.complete(Unit)
            holder.join()
            followerEntered.await()
            assertEquals(listOf(1), order)
            assertFalse(cancelledEntered.isCompleted)
            followerRelease.complete(Unit)
            joinAll(follower, last)
            assertEquals(listOf(1, 2), order)
            assertBucketCapacity(key, 1)
        }
    }

    @Test
    fun `cancelling after grant before dispatch returns reservation exactly once`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            val key = "cancel-granted"
            val dispatcher = PausedDispatcher()
            val entered = CompletableDeferred<Unit>()
            val followerEntered = CompletableDeferred<Unit>()
            val followerRelease = CompletableDeferred<Unit>()
            val holder = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { CompletableDeferred<Unit>().await() }
            }
            val granted = launch(dispatcher, start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { entered.complete(Unit) }
            }
            try {
                val follower = launch(start = CoroutineStart.UNDISPATCHED) {
                    ProviderKeyGate.withPermit(key) {
                        followerEntered.complete(Unit)
                        followerRelease.await()
                    }
                }
                assertFalse(dispatcher.hasTasks())
                holder.cancelAndJoin()
                // Holder has released and reserved capacity for `granted`, but its
                // continuation cannot run until this test explicitly dispatches it.
                assertTrue(dispatcher.hasTasks())
                assertFalse(entered.isCompleted)
                assertFalse(followerEntered.isCompleted)
                granted.cancel()
                dispatcher.runAll()
                granted.join()
                followerEntered.await()
                assertFalse(entered.isCompleted)
                followerRelease.complete(Unit)
                follower.join()
                assertBucketCapacity(key, 1)
            } finally {
                granted.cancel()
                dispatcher.runAll()
            }
        }
    }

    @Test
    fun `cancelling active holder releases permit to waiting request`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            val key = "cancel-active"
            val followerEntered = CompletableDeferred<Unit>()
            val holder = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { CompletableDeferred<Unit>().await() }
            }
            val follower = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { followerEntered.complete(Unit) }
            }
            assertFalse(followerEntered.isCompleted)
            holder.cancelAndJoin()
            followerEntered.await()
            follower.join()
            assertBucketCapacity(key, 1)
        }
    }

    @Test
    fun `block failure releases permit without swallowing exception`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            val key = "throwing-block"
            val failure = IllegalStateException("expected test failure")
            var caught: Throwable? = null
            try {
                ProviderKeyGate.withPermit(key) { throw failure }
            } catch (error: IllegalStateException) {
                caught = error
            }
            // The contract is "propagated, not swallowed". Reference identity is
            // NOT part of it: withContext runs user code in a child coroutine,
            // and kotlinx-coroutines' stack-trace recovery (on by default on
            // JVM) rebuilds the throwable at that boundary — a different
            // instance with the same type, message and (augmented) stack.
            assertTrue("block failure must reach the caller", caught is IllegalStateException)
            assertEquals(failure.message, caught?.message)
            assertBucketCapacity(key, 1)
        }
    }

    @Test
    fun `shrinking keeps running calls and admits only below new capacity`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(3)
            val key = "shrink-existing-bucket"
            val active = AtomicInteger()
            val releases = List(3) { CompletableDeferred<Unit>() }
            val holders = releases.map { release ->
                launch(start = CoroutineStart.UNDISPATCHED) {
                    ProviderKeyGate.withPermit(key) {
                        active.incrementAndGet()
                        try { release.await() } finally { active.decrementAndGet() }
                    }
                }
            }
            val queuedEntered = CompletableDeferred<Unit>()
            val queuedRelease = CompletableDeferred<Unit>()
            val queued = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) {
                    active.incrementAndGet()
                    try {
                        queuedEntered.complete(Unit)
                        queuedRelease.await()
                    } finally { active.decrementAndGet() }
                }
            }
            ProviderKeyGate.setMaxConcurrent(1)
            assertEquals(3, active.get())
            assertTrue(holders.none { it.isCancelled || it.isCompleted })
            for (index in 0..1) {
                releases[index].complete(Unit)
                holders[index].join()
                assertEquals(2 - index, active.get())
                assertFalse("shrunk bucket must not admit at or above one", queuedEntered.isCompleted)
            }
            releases[2].complete(Unit)
            holders[2].join()
            queuedEntered.await()
            assertEquals(1, active.get())
            queuedRelease.complete(Unit)
            queued.join()
            assertBucketCapacity(key, 1)
        }
    }

    @Test
    fun `expanding existing bucket immediately admits FIFO waiters without replacing holders`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            val key = "expand-existing-bucket"
            val active = AtomicInteger()
            val peak = AtomicInteger()
            val releases = List(4) { CompletableDeferred<Unit>() }
            val entered = List(4) { CompletableDeferred<Unit>() }
            val order = mutableListOf<Int>()
            val jobs = (0..3).map { index ->
                launch(start = CoroutineStart.UNDISPATCHED) {
                    ProviderKeyGate.withPermit(key) {
                        recordEntry(active, peak)
                        try {
                            order.add(index)
                            entered[index].complete(Unit)
                            releases[index].await()
                        } finally { active.decrementAndGet() }
                    }
                }
            }
            assertEquals(listOf(0), order)
            ProviderKeyGate.setMaxConcurrent(3)
            entered[1].await()
            entered[2].await()
            assertEquals(listOf(0, 1, 2), order)
            assertEquals(3, active.get())
            assertFalse(jobs[0].isCompleted)
            assertFalse(entered[3].isCompleted)
            releases[0].complete(Unit)
            jobs[0].join()
            entered[3].await()
            assertEquals(3, active.get())
            assertEquals(3, peak.get())
            releases.forEach { it.complete(Unit) }
            jobs.joinAll()
            assertBucketCapacity(key, 3)
        }
    }

    @Test
    fun `repeated resize on saturated bucket does not create a new permit generation`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(3)
            val key = "resize-generation"
            val releases = List(3) { CompletableDeferred<Unit>() }
            val holders = releases.map { release ->
                launch(start = CoroutineStart.UNDISPATCHED) {
                    ProviderKeyGate.withPermit(key) { release.await() }
                }
            }
            ProviderKeyGate.setMaxConcurrent(1)
            val entered = CompletableDeferred<Unit>()
            val next = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { entered.complete(Unit) }
            }
            for (capacity in listOf(2, 1, 3, 3, 2, 1)) {
                ProviderKeyGate.setMaxConcurrent(capacity)
                assertFalse(entered.isCompleted)
            }
            releases[0].complete(Unit)
            holders[0].join()
            releases[1].complete(Unit)
            holders[1].join()
            assertFalse(entered.isCompleted)
            ProviderKeyGate.setMaxConcurrent(2)
            entered.await()
            next.join()
            releases[2].complete(Unit)
            holders[2].join()
            assertBucketCapacity(key, 2)
        }
    }

    @Test
    fun `nested same key does not deadlock`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            val key = ProviderKeyGate.key("https://relay.example/v1", "sk-nested")
            val result = ProviderKeyGate.withPermit(key) {
                withContext(Dispatchers.Default) {
                    ProviderKeyGate.withPermit("nested-other-bucket") {
                        ProviderKeyGate.withPermit(key) { "ok" }
                    }
                }
            }
            assertEquals("ok", result)
            assertBucketCapacity(key, 1)
        }
    }

    @Test
    fun `same host different path shares a gate`() {
        val a = ProviderKeyGate.key("https://relay.example/v1", "sk-shared", "flash")
        val b = ProviderKeyGate.key("https://relay.example/openai/v1", "sk-shared", "FLASH")
        assertEquals(a, b)
        assertEquals("relay.example", ProviderKeyGate.hostOf("https://relay.example/v1"))
    }

    @Test
    fun `different models on same credential do not serialize`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            assertIndependentBuckets(
                ProviderKeyGate.key("https://relay.example/v1", "sk", "flash"),
                ProviderKeyGate.key("https://relay.example/v1", "sk", "v3"),
            )
        }
    }

    @Test
    fun `same model name on different keys is a different bucket`() {
        val a = ProviderKeyGate.key("https://relay.example/v1", "sk-alice", "flash")
        val b = ProviderKeyGate.key("https://relay.example/v1", "sk-bob", "flash")
        assertNotEquals(a, b)
        assertFalse(ProviderKeyGate.sameBucket(a, b))
        assertTrue(
            ProviderKeyGate.sameBucket(
                ProviderKeyGate.key("https://relay.example/v1", "sk-alice", "flash"),
                ProviderKeyGate.key("https://relay.example/openai/v1", "sk-alice", "FLASH"),
            ),
        )
    }

    @Test
    fun `same model on different keys does not serialize`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            assertIndependentBuckets(
                ProviderKeyGate.key("https://relay.example/v1", "sk-alice", "flash"),
                ProviderKeyGate.key("https://relay.example/v1", "sk-bob", "flash"),
            )
        }
    }

    @Test
    fun `same credential and model on different hosts do not serialize`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            assertIndependentBuckets(
                ProviderKeyGate.key("https://relay.example/v1", "sk", "flash"),
                ProviderKeyGate.key("https://other.example/v1", "sk", "flash"),
            )
        }
    }

    @Test
    fun `parallel contention never exceeds configured capacity`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            val capacity = 3
            ProviderKeyGate.setMaxConcurrent(capacity)
            val active = AtomicInteger()
            val peak = AtomicInteger()
            val start = CompletableDeferred<Unit>()
            val workers = List(24) {
                launch(Dispatchers.Default) {
                    start.await()
                    repeat(50) {
                        ProviderKeyGate.withPermit("parallel-contention") {
                            recordEntry(active, peak)
                            try {
                                assertTrue("same bucket exceeded $capacity", active.get() <= capacity)
                                yield()
                            } finally { active.decrementAndGet() }
                        }
                    }
                }
            }
            start.complete(Unit)
            workers.joinAll()
            assertEquals(0, active.get())
            assertTrue(peak.get() in 1..capacity)
            assertBucketCapacity("parallel-contention", capacity)
        }
    }

    @Test
    fun `registry churn cannot evict a busy bucket or split its capacity`() = runBlocking {
        withTimeout(TEST_TIMEOUT_MS) {
            ProviderKeyGate.setMaxConcurrent(1)
            val key = "pinned-bucket"
            val release = CompletableDeferred<Unit>()
            val entered = CompletableDeferred<Unit>()
            val holder = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { release.await() }
            }
            val waiter = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { entered.complete(Unit) }
            }
            repeat(600) { index ->
                ProviderKeyGate.withPermit("churn-$index") { Unit }
            }
            val newcomerEntered = CompletableDeferred<Unit>()
            val newcomer = launch(start = CoroutineStart.UNDISPATCHED) {
                ProviderKeyGate.withPermit(key) { newcomerEntered.complete(Unit) }
            }
            assertFalse(entered.isCompleted)
            assertFalse(newcomerEntered.isCompleted)
            release.complete(Unit)
            joinAll(holder, waiter, newcomer)
            assertTrue(entered.isCompleted)
            assertTrue(newcomerEntered.isCompleted)
            assertBucketCapacity(key, 1)
        }
    }

    /** All N blocks remain held until the test has observed the queued N+1 call. */
    private suspend fun assertBucketCapacity(key: String, capacity: Int): Unit = coroutineScope {
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val entered = Channel<Unit>(Channel.UNLIMITED)
        val releases = List(capacity) { CompletableDeferred<Unit>() }
        val holders = releases.map { release ->
            launch(Dispatchers.Default) {
                ProviderKeyGate.withPermit(key) {
                    recordEntry(active, peak)
                    try {
                        entered.send(Unit)
                        release.await()
                    } finally { active.decrementAndGet() }
                }
            }
        }
        repeat(capacity) { entered.receive() }
        assertEquals("N holders must enter for N=$capacity", capacity, active.get())
        val extraEntered = CompletableDeferred<Unit>()
        val extraRelease = CompletableDeferred<Unit>()
        // UNDISPATCHED executes gate registration before returning; an unentered
        // block here is queued, not merely a job the scheduler has not started.
        val extra = launch(start = CoroutineStart.UNDISPATCHED) {
            ProviderKeyGate.withPermit(key) {
                recordEntry(active, peak)
                try {
                    extraEntered.complete(Unit)
                    extraRelease.await()
                } finally { active.decrementAndGet() }
            }
        }
        assertFalse("N+1 entered before a release for N=$capacity", extraEntered.isCompleted)
        releases[0].complete(Unit)
        holders[0].join()
        extraEntered.await()
        assertEquals(capacity, active.get())
        assertEquals("same-bucket peak for N=$capacity", capacity, peak.get())
        releases.forEach { it.complete(Unit) }
        extraRelease.complete(Unit)
        holders.joinAll()
        extra.join()
        assertEquals(0, active.get())
        entered.close()
    }

    private suspend fun assertIndependentBuckets(first: String, second: String) = coroutineScope {
        assertNotEquals(first, second)
        val release = CompletableDeferred<Unit>()
        val sameBucketEntered = CompletableDeferred<Unit>()
        val holder = launch(start = CoroutineStart.UNDISPATCHED) {
            ProviderKeyGate.withPermit(first) { release.await() }
        }
        val queued = launch(start = CoroutineStart.UNDISPATCHED) {
            ProviderKeyGate.withPermit(first) { sameBucketEntered.complete(Unit) }
        }
        assertFalse(sameBucketEntered.isCompleted)
        val result = withContext(Dispatchers.Default) {
            ProviderKeyGate.withPermit(second) { "independent" }
        }
        assertEquals("independent", result)
        assertFalse(sameBucketEntered.isCompleted)
        release.complete(Unit)
        joinAll(holder, queued)
        assertTrue(sameBucketEntered.isCompleted)
    }

    private fun recordEntry(active: AtomicInteger, peak: AtomicInteger) {
        val now = active.incrementAndGet()
        peak.updateAndGet { previous -> maxOf(previous, now) }
    }

    /** Pauses precisely between permit reservation and the continuation resuming. */
    private class PausedDispatcher : CoroutineDispatcher() {
        private val tasks = ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            tasks.add(block)
        }
        fun hasTasks(): Boolean = tasks.isNotEmpty()
        fun runAll() {
            while (true) (tasks.poll() ?: return).run()
        }
    }

    private companion object {
        const val TEST_TIMEOUT_MS = 15_000L
    }
}
