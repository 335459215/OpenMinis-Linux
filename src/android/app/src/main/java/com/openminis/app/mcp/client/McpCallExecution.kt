package com.openminis.app.mcp.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Coroutine boundary shared by the product bridge and both transports. */
internal suspend fun <T> awaitMcpRequest(block: (McpRequestOptions) -> T): T =
    coroutineScope {
        suspendCancellableCoroutine { continuation ->
            val cancelled = AtomicBoolean(false)
            val abort = AtomicReference<(() -> Unit)?>()
            val options = McpRequestOptions(
                onProgress = {},
                onAbortHandle = { handle ->
                    abort.set(handle)
                    if (cancelled.get()) handle()
                },
                abortReason = "Cancelled by caller",
            ).withDeadline()
            continuation.invokeOnCancellation {
                cancelled.set(true)
                abort.get()?.invoke()
            }
            launch(Dispatchers.IO) {
                try {
                    val result = runInterruptible { block(options) }
                    if (continuation.isActive) continuation.resume(result)
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
            }
        }
    }
