package com.openminis.app.ui.channels

/** One suffix initialization and one active fallback flow per dedicated process. */
internal class IsolatedLoginProcessLease {
    private var suffixInitialized = false
    private var owner: String? = null

    @Synchronized fun acquire(id: String, initializeSuffix: () -> Unit): Boolean {
        if (owner != null) return false
        if (!suffixInitialized) {
            initializeSuffix()
            suffixInitialized = true
        }
        owner = id
        return true
    }

    @Synchronized fun release(id: String) { if (owner == id) owner = null }
}
