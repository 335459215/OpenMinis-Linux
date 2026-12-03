package com.openminis.app.provider

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.ArrayDeque
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * Bounded in-flight HTTP calls per rate-limit **bucket**:
 * `(relay host, credential fingerprint, model id)`.
 *
 * Capacity follows the user's multi-agent concurrency setting (default 3,
 * hard cap 8), including for teammates sharing the same model and credential.
 * Different hosts, credentials and models have independent capacity.
 *
 * The permit is held only for a single HTTP stream/request. The agent tool
 * loop runs *after* the stream completes, so nested spawn_agent calls cannot
 * deadlock waiting on the parent.
 *
 * Nested [withPermit] on the same coroutine and key is a no-op so
 * OpenAIProvider.sendMessageClamped → streamMessage cannot self-deadlock.
 */
object ProviderKeyGate {
    const val DEFAULT_PERMITS = 3
    const val MAX_PERMITS = 8

    /** [T-provider-keygate-bounded] Soft cap; busy / queued buckets stay live. */
    private const val MAX_GATES = 256

    // Lookup, admission, cancellation, resizing and eviction share this lock.
    // In particular an idle bucket cannot be evicted between lookup and acquire.
    private val lock = Any()
    private var permits = DEFAULT_PERMITS
    private val gates = mutableMapOf<String, Bucket>()

    private class Bucket {
        var inFlight = 0
        val waiters = ArrayDeque<Waiter>()
    }

    private class Waiter {
        val ready = CompletableDeferred<Unit>()
        var granted = false // Read / written only under lock, even on cancellation.
    }

    /**
     * Apply startup prefs / setting changes to the EXISTING buckets, not a new
     * semaphore generation. Increases admit FIFO waiters immediately; decreases
     * leave running requests alone and admit nothing until below the new limit.
     */
    fun setMaxConcurrent(value: Int) {
        val ready = synchronized(lock) {
            permits = value.coerceIn(1, MAX_PERMITS)
            gates.values.flatMap { admit(it) }
        }
        ready.forEach { it.ready.complete(Unit) }
    }

    /** Caller holds [lock]. Reservations count as in-flight before resumption. */
    private fun admit(bucket: Bucket): List<Waiter> = buildList {
        while (bucket.inFlight < permits && bucket.waiters.isNotEmpty()) {
            val waiter = bucket.waiters.removeFirst()
            waiter.granted = true
            bucket.inFlight++
            add(waiter)
        }
    }

    private class HeldKeys(val keys: Set<String>) : AbstractCoroutineContextElement(HeldKeys) {
        companion object Key : CoroutineContext.Key<HeldKeys>
    }

    fun key(host: String, secret: String?, modelId: String? = null): String {
        val h = hostOf(host)
        val fp = fingerprint(secret)
        val m = normalizeModel(modelId)
        return "$h|$fp|$m"
    }

    /**
     * [T-llm-error-401-model-scope] Credential scope of [key]: host +
     * fingerprint, **without** the model. Acceptance of a credential is a
     * property of the credential, so this is the scope
     * [CredentialAcceptance] records and queries.
     */
    fun credentialKey(host: String, secret: String?): String =
        "${hostOf(host)}|${fingerprint(secret)}"

    /**
     * Derive [credentialKey] from an already-built [key] by dropping its final
     * segment. Exact because neither [hostOf] (a lowercased DNS name) nor
     * [fingerprint] (lowercase hex, or `anon`) can contain `|`, and
     * [normalizeModel] now maps `|` to `/` — so the model is the only segment
     * that could ever hold one, and it is last.
     */
    fun credentialScopeOf(gateKey: String): String = gateKey.substringBeforeLast('|')

    fun normalizeModel(modelId: String?): String =
        modelId?.trim()?.lowercase()?.replace("|", "/").orEmpty()

    fun fingerprint(secret: String?): String {
        val s = secret?.trim().orEmpty()
        if (s.isEmpty()) return "anon"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(s.toByteArray(Charsets.UTF_8))
        return digest.take(8).joinToString("") { b -> "%02x".format(b.toInt() and 0xff) }
    }

    fun sameBucket(a: String?, b: String?): Boolean =
        !a.isNullOrBlank() && a == b

    fun hostOf(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        return try {
            val uri = java.net.URI(if ("://" in t) t else "https://$t")
            (uri.host ?: t).trimEnd('.').lowercase()
        } catch (_: Exception) {
            t.trimEnd('/').lowercase()
        }
    }

    /**
     * Run [block] with one permit. Queue time has deliberately no timeout; the
     * caller arms its stream watchdog only AFTER admission.
     *
     * Nested same-key calls pass through using the inherited [HeldKeys] context
     * (also across channelFlow / withContext used by the provider pipeline).
     * This context is for wrappers of ONE request, not independent requests:
     * never launch independent same-key work from inside a held block.
     */
    suspend fun <T> withPermit(key: String, block: suspend () -> T): T {
        if (key.isBlank()) return block()
        val held = coroutineContext[HeldKeys]?.keys
        if (held != null && key in held) return block()
        val waiter = Waiter()
        val (bucket, ready) = synchronized(lock) {
            // Idle-only eviction under the SAME lock as lookup + reservation.
            // Holders and waiters pin their bucket, even above the soft cap.
            if (gates.size >= MAX_GATES) {
                val iter = gates.entries.iterator()
                while (iter.hasNext() && gates.size > MAX_GATES / 2) {
                    val entry = iter.next()
                    if (entry.key != key && entry.value.inFlight == 0 &&
                        entry.value.waiters.isEmpty()
                    ) iter.remove()
                }
            }
            val bucket = gates.getOrPut(key) { Bucket() }
            bucket.waiters.addLast(waiter)
            bucket to admit(bucket)
        }
        try {
            // Never resume user code under the registry lock.
            ready.forEach { it.ready.complete(Unit) }
            waiter.ready.await()
            return withContext(HeldKeys((held ?: emptySet()) + key)) { block() }
        } finally {
            val next = synchronized(lock) {
                // Also covers cancellation AFTER reservation but BEFORE await
                // resumes: that reservation must be returned exactly once.
                if (waiter.granted) bucket.inFlight-- else bucket.waiters.remove(waiter)
                admit(bucket)
            }
            next.forEach { it.ready.complete(Unit) }
        }
    }
}
