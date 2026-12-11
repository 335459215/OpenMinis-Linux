package com.openminis.app.routing

import com.openminis.app.data.model.*
import com.openminis.app.provider.LLMProvider
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import com.openminis.app.provider.ProviderKeyGate
import com.openminis.app.provider.SamplingIdentity
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class ModelDispatchTest {
    private open class Transport(override val callGateKey: String = "") : LLMProvider {
        override val name = "existing-transport"
        override var model = LLMModel("model", "Model", "openai")
        var sends = 0
        var streams = 0
        override suspend fun sendMessageClamped(messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int,
            temperature: Double?, imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>,
            thinkingLevel: ThinkingLevel, extraHeaders: Map<String,String>): LLMResponse {
            sends++; return LLMResponse("transport", "stop", null)
        }
        override fun streamMessageClamped(messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int,
            temperature: Double?, imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>,
            thinkingLevel: ThinkingLevel, systemStablePrefixLen: Int, extraHeaders: Map<String,String>) = flow {
            streams++; emit(LLMStreamChunk.Text("transport"))
        }
    }
    @After fun clear() { ModelDispatchTestHook.resolver = null }

    @Test fun `source attribution freezes instance and credential fingerprint`() {
        val provider = Transport(ProviderKeyGate.key("https://relay.example/v1", "secret", "model"))
        SamplingIdentity.bind(provider, "instance-a")
        val attribution = provider.frozenSourceAttribution(null)
        assertEquals("instance-a", attribution?.instanceId)
        assertEquals(ProviderKeyGate.fingerprint("secret"), attribution?.credentialFingerprint)
    }

    @Test fun `same-source caller headers survive facade dispatch without credential override`() {
        val merged = mergeApiRouteHeaders(
            mapOf("Authorization" to "selected-account", "X-Provider-Option" to "preserved"),
            mapOf("X-Request-Mode" to "compact", "Authorization" to "other-account"),
            "instance-a", "instance-a",
        )
        assertEquals("compact", merged["X-Request-Mode"])
        assertEquals("selected-account", merged["Authorization"])
        assertEquals("preserved", merged["X-Provider-Option"])
    }

    @Test fun `cross-source caller headers and private identity never reach target`(){
        val merged = mergeApiRouteHeaders(
            mapOf("X-Provider-Option" to "target"),
            mapOf("X-Request-Mode" to "caller", "X-Api-Key" to "caller-secret", "X-Minis-Account" to "caller-account"),
            "instance-b", "instance-a",
        )
        assertNull(merged["X-Request-Mode"])
        assertNull(merged["X-Api-Key"])
        assertNull(merged["X-Minis-Account"])
        assertEquals("target", merged["X-Provider-Option"])
    }

    @Test fun `removed registered transport fails closed for send and stream`() = runTest {
        val provider = Transport()
        SamplingIdentity.bind(provider, "known-instance")
        assertTrue(ModelFacadeRuntime.knowsTransport(provider))
        val call = ModelCall(emptyList(), null, 128, null, emptyList(), emptyList(), ThinkingLevel.OFF, emptyMap())
        try {
            routeModelSend(provider, call)
            fail("registered concrete providers must not fall through to the legacy direct call")
        } catch (_: LLMError.ProviderError) {}
        var directStreams = 0
        try {
            routeModelStream(provider, call) {
                directStreams++
                provider.streamMessageClamped(emptyList(), null, 128, null, emptyList(), emptyList(),
                    ThinkingLevel.OFF, -1, emptyMap())
            }.toList()
            fail("registered concrete providers must not fall through to the legacy stream")
        } catch (_: LLMError.ProviderError) {}
        assertEquals(0, provider.sends)
        assertEquals(0, provider.streams)
        assertEquals(0, directStreams)
    }

    @Test fun `public call dispatches once while source execution preserves the real transport type`() = runTest {
        val original = Transport()
        var resolutions = 0
        val routed = object : LLMProvider by original {
            override suspend fun sendMessage(messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int,
                temperature: Double?, imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>,
                thinkingLevel: ThinkingLevel, extraHeaders: Map<String,String>) = withContext(RoutingBypass) {
                assertTrue(original is Transport)
                original.sendMessage(messages, systemPrompt, maxTokens, temperature, imageParts, tools, thinkingLevel, extraHeaders)
            }
        }
        ModelDispatchTestHook.resolver = { if (it === original) { resolutions++; routed } else null }
        assertEquals("transport", original.sendMessage(emptyList(), null, 128).text)
        assertEquals(1, resolutions)
        assertEquals(1, original.sends)
    }

    @Test fun `source bypass avoids recursive stream dispatch`() = runTest {
        val original = Transport()
        var resolutions = 0
        ModelDispatchTestHook.resolver = { resolutions++; error("bypass must not re-enter routing") }
        val result = withContext(RoutingBypass) { original.streamMessage(emptyList(), null, 128).toList() }
        assertEquals(1, result.size)
        assertEquals(1, original.streams)
        assertEquals(0, resolutions)
    }
}
