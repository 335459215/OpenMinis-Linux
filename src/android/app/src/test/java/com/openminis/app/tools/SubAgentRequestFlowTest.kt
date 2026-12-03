package com.openminis.app.tools

import com.openminis.app.data.model.LLMStreamChunk
import com.openminis.app.provider.ProviderKeyGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Integration-level tests of the real request-flow wrapper, gate and watchdog. */
class SubAgentRequestFlowTest {
    @After
    fun restoreProviderCapacity() {
        ProviderKeyGate.setMaxConcurrent(ProviderKeyGate.DEFAULT_PERMITS)
    }

    @Test
    fun `request factory waits for gate before stream watchdog is armed`() = runBlocking {
        ProviderKeyGate.setMaxConcurrent(1)
        val key = "subagent-queue-test"
        val held = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val queuedFactoryRan = CompletableDeferred<Unit>()

        val holder = async {
            ProviderKeyGate.withPermit(key) {
                held.complete(Unit)
                release.await()
            }
        }
        withTimeout(2_000) { held.await() }
        val queued = async {
            subAgentRequestFlow(
                gateKey = key,
                firstTimeoutMs = 30,
                idleTimeoutMs = 60,
            ) {
                queuedFactoryRan.complete(Unit)
                flow {
                    started.complete(Unit)
                    emit(LLMStreamChunk.Text("admitted"))
                }
            }.collect { }
        }
        try {
            // Longer than the stream budget: because acquisition is outside
            // watchdog timing, queued work must remain queued rather than fail.
            kotlinx.coroutines.delay(120)
            assertFalse(queuedFactoryRan.isCompleted)
            release.complete(Unit)
            withTimeout(2_000) { started.await() }
            withTimeout(2_000) { queued.await() }
            assertTrue(queuedFactoryRan.isCompleted)
        } finally {
            release.complete(Unit)
            holder.cancelAndJoin()
            queued.cancelAndJoin()
        }
    }

    @Test
    fun `only admitted stream is covered by first content watchdog`() = runBlocking {
        val emissions = AtomicInteger()
        try {
            subAgentRequestFlow(
                gateKey = "subagent-first-content-test",
                firstTimeoutMs = 150,
                idleTimeoutMs = 300,
                firstContentTimeoutMs = 30,
                firstContentReason = "waiting for first content",
            ) {
                flow {
                    emit(LLMStreamChunk.Started)
                    kotlinx.coroutines.delay(500)
                    emissions.incrementAndGet()
                    emit(LLMStreamChunk.Text("too late"))
                }
            }.collect { }
            throw AssertionError("expected watchdog to reject delayed content")
        } catch (e: com.openminis.app.data.model.LLMError.TransientError) {
            assertEquals("waiting for first content", e.message)
        }
        assertEquals(0, emissions.get())
    }

    @Test
    fun `cancelled queued request never constructs provider stream and frees gate`() = runBlocking {
        ProviderKeyGate.setMaxConcurrent(1)
        val key = "subagent-cancel-gate-test"
        val release = CompletableDeferred<Unit>()
        val holderEntered = CompletableDeferred<Unit>()
        val factoryCalls = AtomicInteger()
        val holder = async {
            ProviderKeyGate.withPermit(key) {
                holderEntered.complete(Unit)
                release.await()
            }
        }
        withTimeout(2_000) { holderEntered.await() }
        val queued = async {
            subAgentRequestFlow(key, 100, 100) {
                factoryCalls.incrementAndGet()
                emptyFlow()
            }.collect { }
        }
        kotlinx.coroutines.delay(30)
        queued.cancelAndJoin()
        assertEquals(0, factoryCalls.get())
        release.complete(Unit)
        withTimeout(2_000) { holder.await() }
        val followUpItems = mutableListOf<LLMStreamChunk>()
        subAgentRequestFlow(key, 1_000, 1_000) {
            flow { emit(LLMStreamChunk.Text("follow-up")) }
        }.collect { followUpItems += it }
        assertEquals(listOf(LLMStreamChunk.Text("follow-up")), followUpItems)
    }
}
