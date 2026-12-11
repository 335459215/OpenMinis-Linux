package com.openminis.app.data.repository

import java.util.concurrent.ConcurrentHashMap

/** Runtime cooldowns address credential identities, never mutable positions in a key list. */
internal class CredentialCooldowns {
    private data class Identity(val instanceId: String, val fingerprint: String)
    private val deadlines = ConcurrentHashMap<Identity, Long>()

    fun mark(instanceId: String, fingerprint: String, untilMs: Long) {
        if (fingerprint.isBlank() || fingerprint == "anon") return
        deadlines.merge(Identity(instanceId, fingerprint), untilMs, ::maxOf)
    }

    fun until(instanceId: String, fingerprint: String): Long = deadlines[Identity(instanceId, fingerprint)] ?: 0L

    fun retain(instanceId: String, fingerprints: Set<String>) {
        deadlines.keys.removeIf { it.instanceId == instanceId && it.fingerprint !in fingerprints }
    }

    fun clear(instanceId: String) { deadlines.keys.removeIf { it.instanceId == instanceId } }
    fun clear() = deadlines.clear()
}
