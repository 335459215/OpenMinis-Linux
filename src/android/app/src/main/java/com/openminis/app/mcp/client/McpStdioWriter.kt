package com.openminis.app.mcp.client

import com.openminis.app.mcp.client.McpJsonRpc.McpError
import java.io.OutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

/** One bounded writer per live process. Request/lifecycle threads never write to a pipe. */
internal class McpStdioWriter(
    private val output: OutputStream,
    name: String,
    private val onFailure: () -> Unit,
) {
    class Frame internal constructor(val bytes: ByteArray) {
        private val state = AtomicInteger(0) // queued / writing / sent / discarded
        val sent: Boolean get() = state.get() == 2
        fun discard(): Boolean = state.compareAndSet(0, 3)
        internal fun begin() = state.compareAndSet(0, 1)
        internal fun finish() { state.set(2) }
    }

    private val lock = Any()
    private val queue = ArrayBlockingQueue<Frame>(32)
    private var queuedBytes = 0L
    private var closed = false
    private var writing: Frame? = null
    private val worker = Thread({ drain() }, "mcp-stdio-$name-writer").apply { isDaemon = true; start() }

    fun offer(payload: String): Frame {
        val bytes = (payload + "\n").toByteArray(Charsets.UTF_8)
        synchronized(lock) {
            if (closed) throw McpError(McpError.CONNECTION_ERROR, "stdio writer closed")
            if (queuedBytes + bytes.size > MAX_QUEUED_BYTES) {
                throw McpError("OUTBOUND_QUEUE_FULL", "stdio outbound byte budget exhausted")
            }
            val frame = Frame(bytes)
            if (!queue.offer(frame)) throw McpError("OUTBOUND_QUEUE_FULL", "stdio outbound queue full")
            queuedBytes += bytes.size
            return frame
        }
    }

    /** Stops accepting frames without acquiring the OutputStream's write/close monitor. */
    fun shutdown(): Boolean {
        val busy = synchronized(lock) {
            closed = true
            while (true) {
                val frame = queue.poll() ?: break
                frame.discard()
            }
            queuedBytes = 0
            writing != null
        }
        worker.interrupt()
        return busy
    }

    private fun drain() {
        try {
            while (true) {
                val frame = queue.take()
                val write = synchronized(lock) {
                    queuedBytes = (queuedBytes - frame.bytes.size).coerceAtLeast(0)
                    if (closed || !frame.begin()) false else { writing = frame; true }
                }
                if (!write) {
                    if (synchronized(lock) { closed }) return
                    continue
                }
                output.write(frame.bytes)
                output.flush()
                frame.finish()
                synchronized(lock) { writing = null }
            }
        } catch (_: InterruptedException) {
            // shutdown owns process teardown.
        } catch (_: Exception) {
            if (!synchronized(lock) { closed }) onFailure()
        }
    }

    companion object {
        private const val MAX_QUEUED_BYTES = 16L * 1024 * 1024
    }
}
