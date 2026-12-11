package com.openminis.app.routing

import com.openminis.app.gateway.router.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ModelOperationRouterTest {
    private val candidate = RouteCandidate("account", "channel", "model", 0, 0, maxConcurrent = 1)

    @Test fun `failed non idempotent operation is invoked exactly once and releases capacity`() = runTest {
        val router = Router()
        var calls = 0
        try {
            executeOwnedOperation(router, candidate, RoutingExecutionContext()) { calls++; throw java.io.IOException("uncertain result") }
            fail("expected failure")
        } catch (_: java.io.IOException) {}
        assertEquals(1, calls)
        val lease = router.tryAcquire(null, listOf(candidate))
        assertNotNull(lease)
        router.release(lease!!)
    }

    @Test fun `cancelled media operation does not penalize the account`() = runTest {
        val router = Router()
        try { executeOwnedOperation(router, candidate, RoutingExecutionContext()) { throw CancellationException("stop") } }
        catch (_: CancellationException) {}
        assertEquals(RouterHealthState.HEALTHY, router.accountHealthSnapshot(listOf("account")).single().state)
        val lease = router.tryAcquire(null, listOf(candidate))!!
        router.release(lease)
    }

    @Test fun `raw rate limit records the actual account without replay`() = runTest {
        val router = Router()
        var calls = 0
        val status = executeOwnedOperation(router, candidate, RoutingExecutionContext(),
            classifyResult = { code: Int -> if (code == 429) UpstreamVerdict.RateLimited(System.currentTimeMillis() + 60_000) else null }) {
            calls++; 429
        }
        assertEquals(429, status)
        assertEquals(1, calls)
        assertNull(router.tryAcquire(null, listOf(candidate)))
    }
}
