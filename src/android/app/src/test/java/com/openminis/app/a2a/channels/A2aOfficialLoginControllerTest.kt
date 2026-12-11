package com.openminis.app.a2a.channels

import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class A2aOfficialLoginControllerTest {
    private class Fixture(capture: A2aSessionCaptureRule? = null, directUrl: String? = null) {
        val calls = mutableListOf<Triple<String, String, JSONObject?>>()
        val responses = mutableMapOf(
            "/api/session/login/start" to """{"state":"private-flow","authUrl":"https://official.example/login","allowedHosts":["official.example"],"pollIntervalMs":1000}""",
            "/api/session/login/wait?state=private-flow" to """{"pending":true}""",
        )
        var changes = 0
        val controller = A2aOfficialLoginController(A2aChannelClient { method, path, body ->
            calls += Triple(method, path, body)
            JSONObject(responses[path] ?: "{}")
        }, { id -> A2aChannel(id, "Channel", loginAdapter = A2aLoginAdapter("a".repeat(40), "module/login.rs",
            official = A2aOfficialAdapter(directImportUrl = directUrl, allowedHosts = setOf("official.example"), capture = capture))) }, { changes++ })
    }

    @Test fun `module flow stays opaque and cross channel callback is rejected before wire`() = runTest {
        val f = Fixture()
        val spec = f.controller.begin("one", null)
        assertFalse(spec.toString().contains("private-flow"))
        val before = f.calls.size
        assertTrue(runCatching { f.controller.callback("other", spec.id, "app://callback?code=secret") }.isFailure)
        assertEquals(before, f.calls.size)
    }

    @Test fun `canceling await cancels backend flow and late completion cannot revive it`() = runTest {
        val f = Fixture()
        val spec = f.controller.begin("one", null)
        val waiter = async { f.controller.await("one", spec.id) }
        runCurrent()
        waiter.cancelAndJoin()
        assertEquals("/api/session/login/cancel", f.calls.last().second)
        assertEquals("private-flow", f.calls.last().third!!.getString("state"))
        f.responses["/api/session/login/wait?state=private-flow"] = """{"done":true,"session":{}}"""
        assertTrue(runCatching { f.controller.await("one", spec.id) }.isFailure)
        assertEquals(0, f.changes)
    }

    @Test fun `await has one absolute five minute budget with backend cleanup`() = runTest {
        val f = Fixture()
        val spec = f.controller.begin("one", null)
        assertTrue(runCatching { f.controller.await("one", spec.id) }.isFailure)
        assertTrue(testScheduler.currentTime in 300_000..302_000)
        assertEquals("/api/session/login/cancel", f.calls.last().second)
    }

    @Test fun `capture only accepts module declared official domain and exact required cookie`() = runTest {
        val rule = A2aSessionCaptureRule(setOf("official.example"), setOf("session"))
        val f = Fixture(rule)
        val spec = f.controller.begin("one", null)
        assertTrue(runCatching { f.controller.captured("one", spec.id, A2aCapturedSession(listOf(A2aCapturedCookie("attacker.example", "session", "secret")))) }.isFailure)
        assertFalse(f.calls.any { it.second.endsWith("/callback") })
        f.controller.captured("one", spec.id, A2aCapturedSession(listOf(A2aCapturedCookie("official.example", "session", "secret"))))
        assertEquals("session=secret", f.calls.last().third!!.getString("callbackUrl"))
    }

    @Test fun `direct official capture imports through existing module account normalizer`() = runTest {
        val rule = A2aSessionCaptureRule(setOf("official.example"), setOf("session"), encoding = A2aCaptureEncoding.FIELDS_JSON,
            cookieFields = mapOf("accessToken" to "session"), importObject = true)
        val f = Fixture(rule, "https://official.example/login")
        val spec = f.controller.begin("one", null)
        assertTrue(f.calls.isEmpty())
        f.controller.captured("one", spec.id, A2aCapturedSession(listOf(A2aCapturedCookie("official.example", "session", "secret"))))
        assertEquals("/api/accounts", f.calls.single().second)
        assertEquals("one", f.calls.single().third!!.getString("provider"))
        assertEquals("secret", f.calls.single().third!!.getString("accessToken"))
    }
}
