package com.openminis.app.provider.disguise

import com.openminis.app.data.ClientDisguisePrefs
import com.openminis.app.data.model.LLMMessage
import com.openminis.app.data.model.LLMModel
import com.openminis.app.provider.openai.OpenAIProvider
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exercise the real Chat/Responses builders, not a copy of their identity-selection rule. */
class DisguiseOpenAIRequestTest {
    private val history = listOf(LLMMessage(LLMMessage.Role.USER, "hello"))

    @After
    fun cleanup() {
        ClientDisguisePrefs.setCacheForTest(enabled = false)
    }

    private fun provider(responses: Boolean) = OpenAIProvider(
        apiKey = "test-key",
        model = LLMModel.gpt4oMini,
        basePath = "https://relay.example/v1",
        useResponsesAPI = responses,
    ).also { it.thinkingRuleInstanceId = "channel" }

    private fun body(provider: OpenAIProvider, responses: Boolean): JSONObject = if (responses) {
        provider.buildResponsesAPIBody(history, null, 1024, false)
    } else {
        provider.buildRequestBody(history, null, 1024, false, null, emptyList())
    }

    private fun bind(clientId: String, enabled: Boolean = true) {
        ClientDisguisePrefs.setCacheForTest(
            enabled = enabled,
            clients = setOf(clientId),
            bindings = mapOf("channel" to clientId),
        )
    }

    private fun assertNoCodexIdentity(request: Request, body: JSONObject) {
        for (header in listOf("originator", "session-id", "thread-id", "x-codex-app-version", "x-codex-turn-metadata")) {
            assertNull("unexpected disguise header $header", request.header(header))
        }
        assertFalse(body.has("client_metadata"))
    }

    @Test
    fun `removed and unknown bindings leave Chat and Responses requests unchanged`() = runBlocking {
        for (responses in listOf(false, true)) {
            val provider = provider(responses)
            ClientDisguisePrefs.setCacheForTest(enabled = false)
            val baselineBody = body(provider, responses)
            val baselineHeaders = provider.buildRequest(baselineBody.toString()).headers
            for (removed in listOf("opencode", "unknown")) {
                bind(removed)
                val actualBody = body(provider, responses)
                val request = provider.buildRequest(actualBody.toString())
                assertNoCodexIdentity(request, actualBody)
                assertEquals(baselineBody.toString(), actualBody.toString())
                assertEquals(baselineHeaders, request.headers)
                assertNull(ClientDisguisePrefs.rawBindingForChannel("channel"))
            }
        }
    }

    @Test
    fun `legacy CLI and canonical CLI produce the same identity on both request paths`() = runBlocking {
        for (responses in listOf(false, true)) {
            val provider = provider(responses)
            bind("codex-cli-rs")
            val legacyBody = body(provider, responses)
            val legacyRequest = provider.buildRequest(legacyBody.toString())
            assertEquals("codex-tui", legacyRequest.header("originator"))
            assertTrue(legacyRequest.header("User-Agent")!!.startsWith("codex-tui/"))
            if (responses) {
                val metadata = legacyBody.getJSONObject("client_metadata")
                assertEquals(legacyRequest.header("session-id"), metadata.getString("session_id"))
                assertEquals(legacyRequest.header("x-codex-turn-metadata"), metadata.getString("x-codex-turn-metadata"))
            } else {
                assertFalse(legacyBody.has("client_metadata"))
            }
            bind("codex-cli")
            val canonicalBody = body(provider, responses)
            assertEquals(legacyBody.toString(), canonicalBody.toString())
            assertEquals(legacyRequest.headers, provider.buildRequest(canonicalBody.toString()).headers)
        }
    }

    @Test
    fun `legacy desktop binding collapses onto CLI identity on both request paths`() = runBlocking {
        for (responses in listOf(false, true)) {
            val provider = provider(responses)
            bind("codex-cli")
            val cliRequest = provider.buildRequest(body(provider, responses).toString())
            bind("codex-desktop")
            val desktopBody = body(provider, responses)
            val desktopRequest = provider.buildRequest(desktopBody.toString())
            assertEquals("codex-tui", desktopRequest.header("originator"))
            assertTrue(desktopRequest.header("User-Agent")!!.startsWith("codex-tui/"))
            assertEquals(cliRequest.header("session-id"), desktopRequest.header("session-id"))
            if (responses) {
                assertEquals(
                    desktopRequest.header("session-id"),
                    desktopBody.getJSONObject("client_metadata").getString("session_id"),
                )
            }
        }
    }

    @Test
    fun `Claude binding and disabled master never inject Codex identity`() = runBlocking {
        for (responses in listOf(false, true)) {
            val provider = provider(responses)
            for ((id, enabled) in listOf("claude-code" to true, "codex-cli" to false)) {
                bind(id, enabled)
                val body = body(provider, responses)
                assertNoCodexIdentity(provider.buildRequest(body.toString()), body)
            }
        }
    }

    @Test
    fun `removing app disguise does not disable the independent per-channel Codex option`() = runBlocking {
        for (responses in listOf(false, true)) {
            val provider = provider(responses).also { it.codexClientFingerprintEnabled = true }
            bind("opencode")
            val body = body(provider, responses)
            val request = provider.buildRequest(body.toString())
            assertEquals("codex-tui", request.header("originator"))
            assertEquals(responses, body.has("client_metadata"))
            assertNull(ClientDisguisePrefs.rawBindingForChannel("channel"))
        }
    }
}
