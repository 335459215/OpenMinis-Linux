package com.openminis.app.a2a.channels

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class A2aChannelHttpTest {
    @Test fun `cancellation still closes a response after its headers arrived`() = runBlocking {
        val headersReceived = CountDownLatch(1)
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{}").setBodyDelay(2, TimeUnit.SECONDS))
            val http = OkHttpClient.Builder().eventListener(object : EventListener() {
                override fun responseHeadersEnd(call: Call, response: Response) { headersReceived.countDown() }
            }).build()
            val call = http.newCall(Request.Builder().url(server.url("/slow")).build())
            val result = async(Dispatchers.IO) { call.awaitA2aJson() }
            try {
                assertTrue(withContext(Dispatchers.IO) { headersReceived.await(3, TimeUnit.SECONDS) })
                assertFalse("response body must still be pending", result.isCompleted)
            } finally { result.cancelAndJoin() }
            assertTrue("cancel must reach the active HTTP call", call.isCanceled())
        }
    }
}
