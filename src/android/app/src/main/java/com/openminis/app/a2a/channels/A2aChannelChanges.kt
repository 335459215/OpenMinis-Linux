package com.openminis.app.a2a.channels

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex

/** In-process signal only: no account, model, cookie or token payload is broadcast. */
object A2aChannelChanges {
    private val mutableRevision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = mutableRevision.asStateFlow()
    internal val mappingMutation = Mutex()
    internal fun invalidate() { mutableRevision.update { it + 1 } }
}
