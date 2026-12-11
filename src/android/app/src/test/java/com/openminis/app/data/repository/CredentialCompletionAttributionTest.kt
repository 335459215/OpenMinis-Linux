package com.openminis.app.data.repository

import com.openminis.app.provider.ProviderKeyGate
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Test

class CredentialCompletionAttributionTest {
    private fun fingerprint(key: String) = ProviderKeyGate.fingerprint(key)

    @Test fun `failure after another pick or a reorder cools the original credential`() {
        val state = CredentialCooldowns()
        val first = fingerprint("synthetic-A")
        val second = fingerprint("synthetic-B")
        // A was sent first; B was selected by another request, then the pool was reordered.
        state.mark("instance", first, 10_000L)
        val reordered = listOf("synthetic-B", "synthetic-A")
        val picked = poolPickKey(reordered, AtomicInteger(0), { state.until("instance", fingerprint(it)) }, 1_000L)
        assertEquals("synthetic-B", picked!!.first)
        assertEquals(0L, state.until("instance", second))
        assertEquals(0L, state.until("other-instance", first))
    }

    @Test fun `removed credential cannot transfer cooldown to the next slot`() {
        val state = CredentialCooldowns()
        state.mark("instance", fingerprint("synthetic-A"), 10_000L)
        state.retain("instance", setOf(fingerprint("synthetic-B")))
        assertEquals(0L, state.until("instance", fingerprint("synthetic-A")))
        assertEquals(0L, state.until("instance", fingerprint("synthetic-B")))
    }
}
