package com.openminis.app.mcp.client

import com.openminis.app.mcp.client.McpJsonRpc.McpError
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class McpHttpCancellationTest {
    private class SlowServer : AutoCloseable {
        val entered = CountDownLatch(1)
        val calls = AtomicInteger()
        private val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val message = JSONObject(request.body.readUtf8())
                    return when (message.getString("method")) {
                        "initialize" -> MockResponse().setHeader("Content-Type", "application/json").setBody(
                            JSONObject().put("jsonrpc", "2.0").put("id", message.getInt("id"))
                                .put("result", JSONObject().put("protocolVersion", "2025-06-18")).toString(),
                        )
                        "tools/call" -> {
                            calls.incrementAndGet()
                            val result = JSONObject().put("jsonrpc", "2.0").put("id", message.getInt("id"))
                                .put("result", JSONObject())
                            MockResponse().setHeader("Content-Type", "text/event-stream")
                                .setBody("data: $result\n\n").setBodyDelay(2, TimeUnit.SECONDS)
                        }
                        else -> MockResponse().setResponseCode(202)
                    }
                }
            }
            start()
        }
        fun client() = McpHttpClient(
            "http", server.url("/mcp").toString(), emptyMap(), { null }, false,
            OkHttpClient.Builder().retryOnConnectionFailure(false).eventListener(object : EventListener() {
                override fun responseHeadersEnd(call: Call, response: Response) {
                    if (response.header("Content-Type") == "text/event-stream") entered.countDown()
                }
            }).build(),
        )
        override fun close() { server.close() }
    }

    @Test fun `HTTP abort closes its active call without replaying the tool`() {
        SlowServer().use { server ->
            val client = server.client()
            val abort = AtomicReference<(() -> Unit)?>()
            val failure = AtomicReference<Throwable?>()
            val call = thread(isDaemon = true) {
                runCatching {
                    client.callTool("side_effect", JSONObject(), McpRequestOptions(onAbortHandle = { abort.set(it) }))
                }.onFailure { failure.set(it) }
            }
            try {
                assertTrue(server.entered.await(2, TimeUnit.SECONDS))
                assertNotNull("transport must publish the active Call abort", abort.get())
                abort.get()!!.invoke()
                call.join(500)
                assertFalse("HTTP cancellation must unblock the caller", call.isAlive)
                assertEquals(McpError.ABORTED, (failure.get() as? McpError)?.code)
                assertEquals("a side-effecting tool is never replayed", 1, server.calls.get())
            } finally { client.close(); call.join(2_000) }
        }
    }

    @Test fun `HTTP stream is bounded by an absolute deadline`() {
        SlowServer().use { server ->
            val client = server.client()
            client.ensureInitialized()
            val failure = AtomicReference<Throwable?>()
            val call = thread(isDaemon = true) {
                runCatching {
                    client.callTool("slow", JSONObject(), McpRequestOptions(absoluteTimeoutMs = 400))
                }.onFailure { failure.set(it) }
            }
            try {
                assertTrue(server.entered.await(2, TimeUnit.SECONDS))
                call.join(1_000)
                assertFalse("stream cannot exceed total request budget", call.isAlive)
                assertEquals(McpError.TIMEOUT, (failure.get() as? McpError)?.code)
            } finally { client.close(); call.join(2_000) }
        }
    }
}
