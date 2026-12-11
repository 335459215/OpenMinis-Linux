package com.openminis.app.ui.channels

/** Main-thread lifecycle: keep the profile lease until its asynchronous clear has completed. */
internal class LoginDataCleanupSession(
    private val clear: (() -> Unit) -> Unit,
    private val release: () -> Unit,
    private val onFailure: () -> Unit = {},
) {
    private enum class State { IDLE, PREPARING, READY, ENDING, ENDED, FAILED }
    private var state = State.IDLE
    private var onEnded: (() -> Unit)? = null

    fun prepare(onReady: () -> Unit) {
        check(state == State.IDLE)
        state = State.PREPARING
        startClear {
            if (state == State.ENDING) complete()
            else if (state == State.PREPARING) {
                state = State.READY
                onReady()
            }
        }
    }

    fun finish(onComplete: () -> Unit = {}) {
        if (state == State.ENDING || state == State.ENDED || state == State.FAILED) return
        onEnded = onComplete
        val previous = state
        state = State.ENDING
        // A cancelled preparation has never navigated, so its existing clear
        // is also the final clear. Never overlap two deletion operations.
        if (previous != State.PREPARING) startClear { complete() }
    }

    private fun startClear(onComplete: () -> Unit) {
        try {
            clear(onComplete)
        } catch (_: Exception) {
            // A failed clear cannot safely hand the same storage to another
            // login. Keep the lease until process restart and surface failure.
            state = State.FAILED
            onEnded = null
            onFailure()
        }
    }

    private fun complete() {
        if (state != State.ENDING) return
        state = State.ENDED
        release()
        onEnded?.invoke()
        onEnded = null
    }
}
