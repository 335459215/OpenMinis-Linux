package com.openminis.app.mcp.client

import com.openminis.app.mcp.client.McpJsonRpc.McpError
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** A received POST has an uncertain side effect; transport follow-ups must not replay it. */
class McpHttpReplayTest {
    @Test
    fun `HTTP 408 does not transparently replay a tool with default OkHttp retries`() {
        refusesReplay(status = 408, retryOnConnectionFailure = true)
    }

    @Test
    fun `HTTP 503 Retry-After zero does not replay even when connection retries are disabled`() {
        refusesReplay(status = 503, retryOnConnectionFailure = false)
    }

    private fun refusesReplay(status: Int, retryOnConnectionFailure: Boolean) {
        val executions = AtomicInteger()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val payload = JSONObject(request.body.readUtf8())
                    return when (payload.getString("method")) {
                        "initialize" -> reply(payload.getInt("id"), JSONObject().put("protocolVersion", "2025-06-18"))
                        "tools/call" -> {
                            assertEquals("side_effect", payload.getJSONObject("params").getString("name"))
                            if (executions.incrementAndGet() == 1) {
                                MockResponse().setResponseCode(status).setHeader("Retry-After", "0")
                            } else {
                                reply(payload.getInt("id"), JSONObject())
                            }
                        }
                        else -> MockResponse().setResponseCode(202)
                    }
                }
            }
            server.start()
            val client = McpHttpClient(
                "replay-test", server.url("/mcp").toString(), emptyMap(), { null }, false,
                OkHttpClient.Builder().retryOnConnectionFailure(retryOnConnectionFailure).build(),
            )
            try {
                val failure = runCatching { client.callTool("side_effect", JSONObject()) }.exceptionOrNull()
                assertEquals("a received tools/call must execute only once", 1, executions.get())
                assertTrue("the original HTTP failure must be surfaced", failure is McpError)
                assertEquals(McpError.SERVER_ERROR, (failure as McpError).code)
                assertTrue(failure.message.orEmpty().contains("HTTP $status"))
            } finally {
                client.close()
            }
        }
    }

    private fun reply(id: Int, result: JSONObject): MockResponse = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result).toString())
}
