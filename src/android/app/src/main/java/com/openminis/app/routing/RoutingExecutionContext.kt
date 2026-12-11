package com.openminis.app.routing

import com.openminis.app.provider.LLMProvider
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Frozen identity of the provider that actually received a call, independent of UI selection. */
data class CallAttribution(
    val entryId: String?,
    val instanceId: String?,
    val groupId: String?,
    val credentialFingerprint: String?,
) {
    companion object {
        fun capture(provider: LLMProvider, entryId: String?, instanceId: String?, groupId: String?) =
            CallAttribution(entryId, instanceId, groupId,
                provider.credentialGateKey.split('|').takeIf { it.size == 2 }?.get(1)
                    ?.takeIf { it.isNotBlank() && it != "anon" })
    }
}

/** Internal coroutine metadata; never sent as HTTP headers or stored on a cached provider. */
class RoutingExecutionContext(
    val requestId: String = UUID.randomUUID().toString(),
    val sessionId: String? = null,
    val attribution: CallAttribution? = null,
    val deadlineAtMs: Long = System.currentTimeMillis() + 900_000L,
    maxAttempts: Int = 32,
    val enhancedCache: Boolean? = null,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<RoutingExecutionContext>
    private val remaining = AtomicInteger(maxAttempts.coerceAtLeast(1))

    fun claimAttempt(): Boolean {
        if (System.currentTimeMillis() >= deadlineAtMs) return false
        while (true) {
            val current = remaining.get()
            if (current <= 0) return false
            if (remaining.compareAndSet(current, current - 1)) return true
        }
    }
}

/** Output is already visible. Retrying the original request would duplicate it. */
class PartialStreamFailure(cause: Throwable) : Exception("Stream interrupted after output was committed", cause)
