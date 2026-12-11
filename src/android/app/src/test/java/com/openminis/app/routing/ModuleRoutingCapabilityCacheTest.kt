package com.openminis.app.routing

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ModuleRoutingCapabilityCacheTest {
    @Test fun `concurrent callers share one capability probe until TTL or generation changes`() = runTest {
        var now = 1L
        var probes = 0
        val cache = ModuleRoutingCapabilityCache(ttlNanos = 100, now = { now })
        val calls = List(16) { async { cache.version(1, true, { true }) { probes++; delay(1); 1 } } }
        assertEquals(List(16) { 1 }, calls.map { it.await() })
        assertEquals(1, probes)
        now += 101
        assertEquals(1, cache.version(1, true, { true }) { probes++; 1 })
        assertEquals(2, probes)
        assertEquals(1, cache.version(2, true, { true }) { probes++; 1 })
        assertEquals(3, probes)
    }

    @Test fun `not ready invalidates proof and a stale completion is not accepted`() = runTest {
        val cache = ModuleRoutingCapabilityCache()
        assertEquals(1, cache.version(1, true, { true }) { 1 })
        assertEquals(0, cache.version(1, false, { false }) { error("must not probe") })
        assertEquals(0, cache.version(2, true, { false }) { 1 })
    }
}
