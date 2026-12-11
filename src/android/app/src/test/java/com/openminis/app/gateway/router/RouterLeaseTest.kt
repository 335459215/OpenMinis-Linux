package com.openminis.app.gateway.router

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class RouterLeaseTest {
    private fun candidate(id: String, priority: Int = 0, max: Int = 0) =
        RouteCandidate(id, "channel", "model", priority, 0, max)

    @Test fun `interleaved completions bind only their own session`() {
        val router = Router { 1_000L }
        val a = candidate("a")
        val b = candidate("b", 1)
        val leaseA = router.tryAcquire("A", listOf(b))!!
        val leaseB = router.tryAcquire("B", listOf(a))!!
        router.markSuccess(leaseB)
        router.markSuccess(leaseA)
        assertEquals("b", router.plan("A", listOf(a, b)).first().accountId)
        assertEquals("a", router.plan("B", listOf(a, b)).first().accountId)
    }

    @Test fun `concurrent reservations respect capacity and release exactly once`() {
        val router = Router()
        val start = CountDownLatch(1)
        val held = CountDownLatch(1)
        val allAttempted = CountDownLatch(32)
        val accepted = AtomicInteger()
        val executor = Executors.newFixedThreadPool(32)
        try {
            val futures = List(32) {
                executor.submit {
                    start.await()
                    val lease = router.tryAcquire(null, listOf(candidate("one", max = 1)))
                    if (lease != null) accepted.incrementAndGet()
                    allAttempted.countDown()
                    held.await()
                    if (lease != null) {
                        router.release(lease)
                        router.release(lease)
                    }
                }
            }
            start.countDown()
            assertTrue(allAttempted.await(10, TimeUnit.SECONDS))
            assertEquals(1, accepted.get())
            held.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
            val next = router.tryAcquire(null, listOf(candidate("one", max = 1)))
            assertNotNull(next)
            router.release(next!!)
        } finally {
            held.countDown()
            executor.shutdownNow()
        }
    }

    @Test fun `cancelled reservation does not penalize or bind an account`() {
        val router = Router { 1_000L }
        val a = candidate("a")
        val b = candidate("b", 1)
        router.release(router.tryAcquire("A", listOf(b))!!)
        assertEquals("a", router.plan("A", listOf(a, b)).first().accountId)
        assertEquals(RouterHealthState.HEALTHY, router.accountHealthSnapshot(listOf("b")).single().state)
    }

    @Test fun `execution rejects open breakers and admits one half open probe`() {
        var now = 1_000L
        val router = Router { now }
        val one = candidate("one")
        repeat(RouteParams.BREAKER_THRESHOLD) { router.markFailure(one, UpstreamVerdict.Retryable) }
        // The display may retain its degraded ordering; execution must not hammer an open circuit.
        assertEquals(1, router.plan("", listOf(one)).size)
        assertNull(router.tryAcquire("A", listOf(one)))
        now += RouteParams.BREAKER_TIMEOUT_MS + 1L
        val probe = router.tryAcquire("A", listOf(one))!!
        assertNull(router.tryAcquire("B", listOf(one)))
        router.markSuccess(probe)
        val confirmation = router.tryAcquire("B", listOf(one))!!
        assertNull(router.tryAcquire("C", listOf(one)))
        router.markSuccess(confirmation)
        val normal = router.tryAcquire("A", listOf(one))!!
        val parallel = router.tryAcquire("B", listOf(one))!!
        router.release(normal)
        router.release(parallel)
    }
}
