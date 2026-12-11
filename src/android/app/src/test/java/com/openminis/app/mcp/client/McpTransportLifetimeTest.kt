package com.openminis.app.mcp.client

import com.openminis.app.mcp.client.McpJsonRpc.McpError
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.*

/** Real transport + a process seam whose pipe stops accepting bytes after initialize. */
class McpTransportLifetimeTest {
    private class BackpressuredTarget : StdioProcessTarget {
        private val captured = ByteArrayOutputStream()
        private val stdoutWriter = PipedOutputStream()
        override val stdout = PipedInputStream(stdoutWriter)
        private val stderrWriter = PipedOutputStream()
        override val stderr = PipedInputStream(stderrWriter)
        val writeEntered = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        @Volatile var blockWrites = false
        @Volatile var alive = true
        override val stdin = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                if (blockWrites) {
                    writeEntered.countDown()
                    // Kernel pipe writes may ignore Thread.interrupt. Process death releases them.
                    while (unblock.count > 0) {
                        try { unblock.await() } catch (_: InterruptedException) { }
                    }
                    if (!alive) throw java.io.IOException("process ended")
                }
                synchronized(captured) { captured.write(bytes, offset, length) }
            }
            override fun close() { }
        }
        fun wire(): String = synchronized(captured) { captured.toString("UTF-8") }
        fun reply(id: Int) {
            stdoutWriter.write(("{\"jsonrpc\":\"2.0\",\"id\":$id,\"result\":{\"protocolVersion\":\"2025-06-18\"}}\n").toByteArray())
            stdoutWriter.flush()
        }
        override fun pid(): Int? = null
        override fun isAlive() = alive
        override fun awaitExit(timeoutMs: Long) = !alive
        override fun sigterm() { alive = false; unblock.countDown() }
        override fun sigkill() { alive = false; unblock.countDown() }
        override fun onTerminated(graceful: Boolean) {
            runCatching { stdoutWriter.close() }
            runCatching { stderrWriter.close() }
        }
    }

    private fun initialized(target: BackpressuredTarget, timeoutMs: Long = 100): McpStdioClient {
        val client = McpStdioClient(
            "blocked", McpStdioClient.SpawnSpec(listOf("fake"), emptyMap(), emptyMap()),
            targetFactory = { target }, requestTimeoutMs = timeoutMs,
            stdinCloseGraceMs = 5, closeTimeoutMs = 10,
        )
        val error = AtomicReference<Throwable?>()
        val worker = thread(isDaemon = true) { runCatching { client.ensureInitialized() }.onFailure { error.set(it) } }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (!target.wire().contains("\"initialize\"") && System.nanoTime() < deadline) Thread.yield()
        val line = target.wire().lineSequence().first { it.contains("\"initialize\"") }
        target.reply(JSONObject(line).getInt("id"))
        worker.join(2_000)
        assertFalse("initialize completed", worker.isAlive)
        error.get()?.let { throw it }
        // Wait for the handshake notification to leave before closing the pipe.
        val notificationDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (!target.wire().contains("notifications/initialized") && System.nanoTime() < notificationDeadline) Thread.yield()
        target.blockWrites = true
        return client
    }

    @Test fun `deadline ends a request even when stdin never consumes its bytes`() {
        val target = BackpressuredTarget()
        val client = initialized(target)
        val failure = AtomicReference<Throwable?>()
        val call = thread(isDaemon = true) {
            runCatching { client.callTool("side_effect", JSONObject()) }.onFailure { failure.set(it) }
        }
        try {
            assertTrue("write reached backpressure", target.writeEntered.await(1, TimeUnit.SECONDS))
            call.join(600)
            assertFalse("request must leave blocked pipe by its deadline", call.isAlive)
            assertEquals(McpError.TIMEOUT, (failure.get() as? McpError)?.code)
        } finally {
            target.unblock.countDown()
            call.join(1_000)
            client.close()
        }
    }

    @Test fun `close bypasses a blocked writer and settles its waiting caller`() {
        val target = BackpressuredTarget()
        val client = initialized(target)
        val call = thread(isDaemon = true) { runCatching { client.callTool("side_effect", JSONObject()) } }
        var closer: Thread? = null
        try {
            assertTrue(target.writeEntered.await(1, TimeUnit.SECONDS))
            closer = thread(isDaemon = true) { client.close() }
            closer.join(500)
            assertFalse("close must not acquire the pipe writer's monitor", closer.isAlive)
            call.join(500)
            assertFalse("closed request is settled", call.isAlive)
        } finally {
            target.unblock.countDown()
            call.join(1_000)
            closer?.join(1_000)
            client.close()
        }
    }

    @Test fun `simultaneous first initialization cannot exceed the live process cap`() {
        val created = java.util.concurrent.atomic.AtomicInteger()
        val start = CountDownLatch(1)
        val targets = List(12) { BackpressuredTarget() }
        val clients = targets.mapIndexed { index, target ->
            McpStdioClient(
                "server-$index", McpStdioClient.SpawnSpec(listOf("fake"), emptyMap(), emptyMap()),
                startupTimeoutMs = 500, targetFactory = { created.incrementAndGet(); target },
                stdinCloseGraceMs = 1, closeTimeoutMs = 1,
            )
        }
        val workers = clients.map { client ->
            thread(isDaemon = true) { start.await(); runCatching { client.ensureInitialized() } }
        }
        try {
            start.countDown()
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(250)
            while (created.get() < 12 && System.nanoTime() < deadline) Thread.yield()
            assertTrue("process permits must be acquired before targetFactory", created.get() <= 8)
            assertTrue("requests actually reached spawn", created.get() > 0)
        } finally {
            clients.forEach { it.close() }
            workers.forEach { it.join(1_000) }
        }
    }

    @Test fun `coroutine cancellation reaches the server and product requests advertise progress`() = runBlocking {
        val target = BackpressuredTarget()
        val client = initialized(target, 10_000)
        target.blockWrites = false
        val worker = async(SupervisorJob()) {
            awaitMcpRequest { client.callTool("side_effect", JSONObject(), it) }
        }
        try {
            withTimeout(2_000) {
                while (!target.wire().contains("tools/call")) delay(1)
            }
            val request = JSONObject(target.wire().lineSequence().first { it.contains("tools/call") })
            assertNotNull("product calls must carry progress metadata", request.getJSONObject("params").optJSONObject("_meta"))
            val started = System.nanoTime()
            worker.cancel()
            assertTrue("cancelling must release the calling lane promptly",
                withTimeoutOrNull(500) { worker.join(); true } == true)
            withTimeout(1_000) {
                while (!target.wire().contains("notifications/cancelled")) delay(1)
            }
            val notice = JSONObject(target.wire().lineSequence().first { it.contains("notifications/cancelled") })
            assertEquals("Cancelled by caller", notice.getJSONObject("params").getString("reason"))
            assertEquals(1, target.wire().lineSequence().count { it.contains("notifications/cancelled") })
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 500)
        } finally {
            client.close()
            worker.cancelAndJoin()
        }
    }

    @Test fun `cancellation can leave a handshake owned by another caller`() = runBlocking {
        val target = BackpressuredTarget()
        val client = McpStdioClient(
            "handshake", McpStdioClient.SpawnSpec(listOf("fake"), emptyMap(), emptyMap()),
            startupTimeoutMs = 10_000, targetFactory = { target },
            stdinCloseGraceMs = 1, closeTimeoutMs = 1,
        )
        val owner = thread(isDaemon = true) { runCatching { client.ensureInitialized() } }
        withTimeout(2_000) { while (!target.wire().contains("initialize")) delay(1) }
        val waiter = async(SupervisorJob()) { awaitMcpRequest { client.callTool("x", JSONObject(), it) } }
        try {
            // The owner has a real outstanding handshake; the waiter must not own/close it.
            delay(20)
            waiter.cancel()
            assertTrue("waiting for initialize is cancellable",
                withTimeoutOrNull(500) { waiter.join(); true } == true)
            assertTrue("another caller's handshake stays live", owner.isAlive)
        } finally {
            client.close()
            owner.join(1_000)
            waiter.cancelAndJoin()
        }
    }

    @Test fun `outbound backpressure rejects excess work without growing a writer pool`() {
        val target = BackpressuredTarget()
        target.blockWrites = true
        val writer = McpStdioWriter(target.stdin, "bounded") { }
        try {
            writer.offer("first")
            assertTrue(target.writeEntered.await(1, TimeUnit.SECONDS))
            var rejected: McpError? = null
            for (index in 0..100) {
                try { writer.offer("queued-$index") } catch (error: McpError) { rejected = error; break }
            }
            assertEquals("OUTBOUND_QUEUE_FULL", rejected?.code)
        } finally { writer.shutdown(); target.sigkill() }
    }

    @Test fun `failed initialization returns its process permit`() {
        repeat(12) {
            val target = BackpressuredTarget()
            val client = McpStdioClient(
                "fail-$it", McpStdioClient.SpawnSpec(listOf("fake"), emptyMap(), emptyMap()),
                startupTimeoutMs = 10, targetFactory = { target },
                stdinCloseGraceMs = 1, closeTimeoutMs = 1,
            )
            try {
                val failure = runCatching { client.ensureInitialized() }.exceptionOrNull() as? McpError
                assertEquals("each attempt reaches handshake instead of exhausting leaked permits", McpError.TIMEOUT, failure?.code)
            } finally { client.close() }
        }
    }

    @Test fun `failed pipe setup kills the owned process and returns its permit`() {
        repeat(12) {
            val target = BackpressuredTarget()
            val broken = object : StdioProcessTarget by target {
                override val stdin: OutputStream get() = throw java.io.IOException("pipe setup failed")
            }
            val client = McpStdioClient(
                "broken-$it", McpStdioClient.SpawnSpec(listOf("fake"), emptyMap(), emptyMap()),
                targetFactory = { broken },
            )
            try {
                val failure = runCatching { client.ensureInitialized() }.exceptionOrNull()
                assertFalse("setup failure must not leave an owned process alive", target.alive)
                assertEquals(McpError.CONNECTION_ERROR, (failure as? McpError)?.code)
            } finally { client.close() }
        }
    }

    @Test fun `handshake queue wait cannot consume more than the request absolute budget`() {
        val target = BackpressuredTarget()
        val client = McpStdioClient(
            "handshake-budget", McpStdioClient.SpawnSpec(listOf("fake"), emptyMap(), emptyMap()),
            startupTimeoutMs = 10_000, targetFactory = { target }, stdinCloseGraceMs = 1, closeTimeoutMs = 1,
        )
        val owner = thread(isDaemon = true) { runCatching { client.ensureInitialized() } }
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        while (!target.wire().contains("initialize") && System.nanoTime() < until) Thread.yield()
        val failure = AtomicReference<Throwable?>()
        val waiter = thread(isDaemon = true) {
            runCatching { client.callTool("x", JSONObject(), McpRequestOptions(absoluteTimeoutMs = 100)) }
                .onFailure { failure.set(it) }
        }
        try {
            waiter.join(500)
            assertFalse("queue wait is included in absolute budget", waiter.isAlive)
            assertEquals(McpError.TIMEOUT, (failure.get() as? McpError)?.code)
        } finally { client.close(); waiter.join(1_000); owner.join(1_000) }
    }
}
