package com.openminis.app.gateway

import com.openminis.app.data.model.LLMStreamChunk
import com.openminis.app.data.model.ThinkingLevel
import com.openminis.app.gateway.router.RouteCandidate
import org.junit.Assert.*
import org.junit.Test

class GatewayCandidatePolicyTest {
    private fun candidate(json: String) = RouteCandidate("account", "channel", "model", 0, 0, capabilitiesJson = json)

    @Test fun `explicit capability denial rejects a hard request`() {
        for ((json, image, tools, thinking) in listOf(
            Quad("{\"vision\":false}", true, false, ThinkingLevel.OFF),
            Quad("{\"tools\":false}", false, true, ThinkingLevel.OFF),
            Quad("{\"reasoning\":false}", false, false, ThinkingLevel.HIGH),
        )) {
            try { GatewayCandidatePolicy.validate(candidate(json), image, tools, thinking); fail("expected rejection") }
            catch (_: IllegalArgumentException) { }
        }
    }

    private data class Quad(val json: String, val image: Boolean, val tools: Boolean, val thinking: ThinkingLevel)

    @Test fun `reasoning accepts known levels and rejects unsupported override shapes`() {
        assertEquals(ThinkingLevel.OFF, GatewayCandidatePolicy.thinking("off", ThinkingLevel.HIGH))
        assertEquals(ThinkingLevel.HIGH, GatewayCandidatePolicy.thinking("{\"effort\":\"high\"}", ThinkingLevel.OFF))
        for (raw in listOf("mystery", "{\"budget\":1000}", "{\"effort\":\"high\",\"other\":1}")) {
            try { GatewayCandidatePolicy.thinking(raw, ThinkingLevel.OFF); fail("expected rejection") }
            catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun `headers merge without case duplicates or leaking another account auth`() {
        val merged = GatewayProvider.mergeHeaders("{\"X-Org\":\"channel\",\"Authorization\":\"wrong\"}",
            mapOf("x-org" to "caller", "X-API-Key" to "also-wrong", "X-Session" to "session"))
        assertEquals(2, merged.size)
        assertEquals("caller", merged.entries.single { it.key.equals("x-org", true) }.value)
        assertFalse(merged.keys.any { it.equals("authorization", true) || it.equals("x-api-key", true) })
    }

    @Test fun `started does not commit but text reasoning and tools commit output`() {
        assertFalse(GatewayProvider.commitsOutput(LLMStreamChunk.Started))
        assertFalse(GatewayProvider.commitsOutput(LLMStreamChunk.Text("")))
        assertTrue(GatewayProvider.commitsOutput(LLMStreamChunk.Text("visible")))
        assertTrue(GatewayProvider.commitsOutput(LLMStreamChunk.ThinkingDelta("reason")))
        assertTrue(GatewayProvider.commitsOutput(LLMStreamChunk.ToolUseStart("id", "tool")))
    }
}
