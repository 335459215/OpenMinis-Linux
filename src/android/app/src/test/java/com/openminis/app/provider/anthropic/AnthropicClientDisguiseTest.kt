package com.openminis.app.provider.anthropic

import com.openminis.app.auth.ClaudeCliMimicryHeaders
import com.openminis.app.data.ClientDisguisePrefs
import com.openminis.app.data.model.LLMMessage
import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.model.LLMStreamChunk
import com.openminis.app.data.model.ProviderCredential
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderType
import com.openminis.app.provider.LLMProvider
import com.openminis.app.provider.MinisUserAgent
import com.openminis.app.provider.ProviderFactory
import com.openminis.app.provider.SamplingIdentity
import com.openminis.app.provider.disguise.DisguiseClients
import com.openminis.app.routing.ModelDispatchTestHook
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Real outgoing requests: exercise the same Factory identity and preference lookup as chat/QuickTest. */
class AnthropicClientDisguiseTest {
    private lateinit var server: MockWebServer
    private val channelId = "anthropic-disguise-test"
    private val clientId = DisguiseClients.CLAUDE_CODE.id
    private val messages = listOf(LLMMessage(LLMMessage.Role.USER, "hello"))

    @Before
    fun setUp() {
        ClientDisguisePrefs.setCacheForTest(enabled = false)
        ProviderFactory.invalidateAll()
        // These cases call the provider directly, the way chat and QuickTest used to:
        // there is no ModelFacadeRuntime in a unit test, so the routing layer would
        // refuse the send with "Model routing runtime is unavailable for this
        // channel". A resolver that answers null means "no route — send the provider
        // as constructed", which is exactly the path under test here.
        ModelDispatchTestHook.resolver = { null }
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        ModelDispatchTestHook.resolver = null
        ClientDisguisePrefs.setCacheForTest(enabled = false)
        ProviderFactory.invalidateAll()
        server.shutdown()
    }

    private fun configure(
        enabled: Boolean = true,
        bindings: Map<String, String> = mapOf(channelId to clientId),
    ) {
        ClientDisguisePrefs.setCacheForTest(
            enabled = enabled,
            clients = setOf(clientId),
            bindings = bindings,
        )
    }

    private fun instance(id: String = channelId, userAgent: String? = null) = ProviderInstance(
        id = id,
        label = "Anthropic disguise test",
        providerType = ProviderType.anthropic,
        credentialType = ProviderCredential.apiKey,
        createdAt = 0L,
        customBaseURL = server.url("/").toString(),
        customUserAgent = userAgent,
    )

    private fun factoryProvider(id: String = channelId, userAgent: String? = null): LLMProvider =
        ProviderFactory.create(instance(id, userAgent), "test-relay-key", LLMModel.claudeHaiku45)

    private suspend fun send(provider: LLMProvider, prompt: String? = "user system"): RecordedRequest {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(
            """{"content":[{"type":"text","text":"ok"}],"stop_reason":"end_turn","usage":{"input_tokens":1,"output_tokens":1}}""",
        ))
        assertEquals("ok", provider.sendMessage(messages, prompt, 128).text)
        return takeRequest()
    }

    private fun takeRequest(): RecordedRequest =
        requireNotNull(server.takeRequest(5, TimeUnit.SECONDS)) { "No outgoing Anthropic request" }

    private fun assertCliFingerprint(request: RecordedRequest) {
        for ((name, value) in ClaudeCliMimicryHeaders.ALL) {
            assertEquals(name, value, request.getHeader(name))
            assertEquals("$name must not be duplicated", 1, request.headers.values(name).size)
        }
    }

    private fun assertPlainFingerprint(request: RecordedRequest) {
        assertEquals(MinisUserAgent.DEFAULT, request.getHeader("User-Agent"))
        for ((name, _) in ClaudeCliMimicryHeaders.ALL) {
            if (!name.equals("User-Agent", ignoreCase = true)) {
                assertNull("Unbound requests must not inherit $name", request.getHeader(name))
            }
        }
    }

    @Test
    fun `factory bound API key channel sends complete CLI fingerprint without OAuth capabilities`() = runBlocking {
        configure()
        val provider = factoryProvider()
        assertEquals(channelId, SamplingIdentity.of(provider))
        assertFalse((provider as AnthropicProvider).isOAuth)

        val request = send(provider)
        assertCliFingerprint(request)
        assertEquals("POST", request.method)
        assertEquals("/v1/messages", request.path)
        assertEquals("Bearer test-relay-key", request.getHeader("Authorization"))
        assertNull(request.getHeader("x-api-key"))
        assertEquals("2023-06-01", request.getHeader("anthropic-version"))
        assertNull("Identity must not opt an API key into OAuth betas", request.getHeader("anthropic-beta"))
        val body = JSONObject(request.body.readUtf8())
        assertEquals(LLMModel.claudeHaiku45.id, body.getString("model"))
        assertEquals(128, body.getInt("max_tokens"))
        assertFalse(body.getBoolean("stream"))
        val system = body.getJSONArray("system")
        assertEquals(1, system.length())
        assertEquals("user system", system.getJSONObject(0).getString("text"))
    }

    @Test
    fun `factory bound stream sends the same CLI headers as ordinary requests`() = runBlocking {
        configure()
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
            "data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"ok\"}}\n\n" +
                "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"},\"usage\":{\"output_tokens\":1}}\n\n" +
                "data: [DONE]\n\n",
        ))
        val chunks = factoryProvider().streamMessage(messages, null, 128).toList()
        assertTrue(chunks.any { it is LLMStreamChunk.Text && it.text == "ok" })
        val request = takeRequest()
        assertCliFingerprint(request)
        assertEquals("/v1/messages", request.path)
        assertTrue(JSONObject(request.body.readUtf8()).getBoolean("stream"))
        assertNull(request.getHeader("anthropic-beta"))
    }

    @Test
    fun `master switch takes effect on the same memoized provider and does not change request body`() = runBlocking {
        configure()
        val provider = factoryProvider()
        val on = send(provider)
        assertCliFingerprint(on)
        val bodyOn = on.body.readUtf8()

        configure(enabled = false)
        assertSame("No provider rebuild needed for preference changes", provider, factoryProvider())
        val off = send(provider)
        assertPlainFingerprint(off)
        assertEquals(bodyOn, off.body.readUtf8())
        assertEquals("Bearer test-relay-key", off.getHeader("Authorization"))

        configure(enabled = true)
        assertSame(provider, factoryProvider())
        assertCliFingerprint(send(provider))
    }

    @Test
    fun `removing binding affects an existing provider immediately`() = runBlocking {
        configure()
        val provider = factoryProvider()
        assertCliFingerprint(send(provider))
        configure(bindings = emptyMap())
        assertPlainFingerprint(send(provider))
    }

    @Test
    fun `global selection alone does not disguise unbound channels or another channel`() = runBlocking {
        configure()
        assertPlainFingerprint(send(factoryProvider(id = "another-channel")))
        configure(bindings = emptyMap())
        assertPlainFingerprint(send(factoryProvider()))
    }

    @Test
    fun `providers without a factory identity cannot inherit a channel binding`() = runBlocking {
        configure()
        val provider = AnthropicProvider(
            apiKey = "test-relay-key",
            model = LLMModel.claudeHaiku45,
            basePath = server.url("/").toString(),
        )
        assertEquals("", SamplingIdentity.of(provider))
        assertPlainFingerprint(send(provider))
    }

    @Test
    fun `other client or unknown legacy bindings never enable Claude fingerprint`() = runBlocking {
        for (other in listOf("codex-cli", "opencode", "unknown-client")) {
            ClientDisguisePrefs.setCacheForTest(
                enabled = true,
                clients = setOf(other),
                bindings = mapOf(channelId to other),
            )
            assertPlainFingerprint(send(factoryProvider()))
        }
    }

    @Test
    fun `binding is headers only and leaves null system prompt absent for QuickTest`() = runBlocking {
        configure()
        val request = send(factoryProvider(), prompt = null)
        assertCliFingerprint(request)
        assertFalse(JSONObject(request.body.readUtf8()).has("system"))
    }

    @Test
    fun `explicit custom user agent still overrides the selected CLI default`() = runBlocking {
        configure()
        val request = send(factoryProvider(userAgent = "configured-relay-client/1"))
        assertEquals("configured-relay-client/1", request.getHeader("User-Agent"))
        assertEquals("cli", request.getHeader("X-App"))
    }

    @Test
    fun `blank custom user agent does not overwrite the selected CLI identity`() = runBlocking {
        configure()
        assertCliFingerprint(send(factoryProvider(userAgent = "  ")))
    }

    @Test
    fun `keyless bound relay retains no auth headers`() = runBlocking {
        configure()
        val provider = ProviderFactory.create(instance(), "", LLMModel.claudeHaiku45)
        val request = send(provider)
        assertCliFingerprint(request)
        assertNull(request.getHeader("Authorization"))
        assertNull(request.getHeader("x-api-key"))
        assertNull(request.getHeader("anthropic-beta"))
    }

    @Test
    fun `binding retains API key thinking and cache betas without OAuth flags`() = runBlocking {
        configure()
        val provider = factoryProvider() as AnthropicProvider
        provider.enhancedCache = true
        server.enqueue(MockResponse().setBody(
            """{"content":[{"type":"text","text":"ok"}],"usage":{"input_tokens":1,"output_tokens":1}}""",
        ))
        provider.sendMessage(
            messages, "user system", 4096,
            thinkingLevel = com.openminis.app.data.model.ThinkingLevel.MEDIUM,
        )
        val request = takeRequest()
        assertCliFingerprint(request)
        val beta = request.getHeader("anthropic-beta").orEmpty().split(',').toSet()
        assertEquals(setOf("interleaved-thinking-2025-05-14", "extended-cache-ttl-2025-04-11"), beta)
        val body = JSONObject(request.body.readUtf8())
        assertEquals("enabled", body.getJSONObject("thinking").getString("type"))
        val system = body.getJSONArray("system")
        assertEquals(1, system.length())
        assertEquals("1h", system.getJSONObject(0).getJSONObject("cache_control").getString("ttl"))
    }

    @Test
    fun `user supplied headers retain their existing final precedence`() = runBlocking {
        configure()
        val provider = AnthropicProvider(
            apiKey = "test-relay-key",
            model = LLMModel.claudeHaiku45,
            basePath = server.url("/").toString(),
            customUserAgent = "configured-relay-client/1",
            extraHeaders = mapOf("User-Agent" to "explicit-header/2", "X-App" to "explicit-app"),
        )
        SamplingIdentity.bind(provider, channelId)
        val request = send(provider)
        assertEquals("explicit-header/2", request.getHeader("User-Agent"))
        assertEquals("explicit-app", request.getHeader("X-App"))
        assertEquals("js", request.getHeader("X-Stainless-Lang"))
    }

    @Test
    fun `OAuth retains CLI identity auth betas and system prefix regardless of disguise settings`() = runBlocking {
        val provider = AnthropicProvider(
            apiKey = "test-oauth-token",
            model = LLMModel.claudeHaiku45,
            basePath = server.url("/").toString(),
            isOAuth = true,
            oauthIdentifierPromptProvider = { "test OAuth Claude Code identity" },
        )
        SamplingIdentity.bind(provider, channelId)
        for ((enabled, bindings) in listOf(
            false to mapOf(channelId to clientId),
            true to emptyMap(),
            true to mapOf(channelId to clientId),
        )) {
            configure(enabled, bindings)
            val request = send(provider)
            assertCliFingerprint(request)
            assertEquals("Bearer test-oauth-token", request.getHeader("Authorization"))
            assertNull(request.getHeader("x-api-key"))
            val beta = request.getHeader("anthropic-beta").orEmpty()
            assertTrue(beta.contains("oauth-2025-04-20"))
            assertTrue(beta.contains("claude-code-20250219"))
            assertFalse(beta.contains("redact-thinking"))
            val system = JSONObject(request.body.readUtf8()).getJSONArray("system")
            assertEquals("test OAuth Claude Code identity", system.getJSONObject(0).getString("text"))
            assertFalse(system.getJSONObject(0).has("cache_control"))
            assertEquals("user system", system.getJSONObject(1).getString("text"))
        }
    }
}
