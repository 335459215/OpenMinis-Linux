package com.openminis.app.provider.thinking

import com.openminis.app.data.model.ThinkingLevel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [T-thinking-no-upward-jump] (P2 3-9) Pins the ONE direction the wire clamp
 * may move a request: DOWN. The old `?: declared.first().second` fallback in
 * [ThinkingEffort.clampEffort] lifted a below-floor ask onto the declared
 * floor — a LOW request against a `[high,max]` catalog set went out as
 * `reasoning_effort:"high"` — the opposite of clamping, and invisible to the
 * user because the composer had already shown LOW as selected. The fix: the
 * clamp returns null and every emitter OMITS the thinking field, the same
 * policy the OFF branch already shipped for "no legal off tier"
 * (OpenMinis#377).
 *
 * These tests pin the invariant from both sides: the pure clamp (null, never
 * the floor) and the two emitter branches that consume it (generic
 * ReasoningEffort omits the tier; DeepSeekSibling keeps its explicit toggle
 * but omits the tier). A regression that re-introduces an upward jump fails
 * here before it can reach a provider.
 */
class ThinkingNoUpwardJumpTest {

    private fun ctx(
        modelId: String,
        declared: List<String>?,
        level: ThinkingLevel,
        offEffort: String? = null,
        endpointHost: String? = null,
    ) = ThinkingResolveContext(
        modelId = modelId,
        instanceId = null,
        supportsReasoning = true,
        declaredEffortValues = declared,
        level = level,
        maxTokens = 4096,
        isOpenRouter = false,
        usesUnifiedReasoningEffort = false,
        isMistral = false,
        isDashScope = false,
        offEffort = offEffort,
        endpointHost = endpointHost,
    )

    // ---- pure clamp: null below the floor, never the declared floor ----

    @Test
    fun `clampEffort returns null when the request sits below the entire declared set`() {
        // The exact case the old fallback turned into "high".
        assertNull(ThinkingEffort.clampEffort("low", listOf("high", "max")))
        assertNull(ThinkingEffort.clampEffort("medium", listOf("high", "max")))
        // Down-walk stays intact: nearest declared tier at or below the ask.
        assertEquals("high", ThinkingEffort.clampEffort("xhigh", listOf("high", "max")))
        assertEquals("medium", ThinkingEffort.clampEffort("high", listOf("low", "medium")))
        // Exact hits stay intact (case-insensitive, lowercased).
        assertEquals("low", ThinkingEffort.clampEffort("low", listOf("low", "high")))
        assertEquals("max", ThinkingEffort.clampEffort("Max", listOf("high", "max")))
    }

    @Test
    fun `clampEffort never returns a tier above the request across the ladder`() {
        val ladder = listOf("none", "minimal", "low", "medium", "high", "xhigh", "max", "ultra")
        val declaredSets = listOf(
            listOf("high", "max"),
            listOf("medium", "high"),
            listOf("low", "high", "max"),
            listOf("xhigh"),
        )
        for (declared in declaredSets) {
            for (ask in ladder) {
                val got = ThinkingEffort.clampEffort(ask, declared) ?: continue
                val askRank = ladder.indexOf(ask)
                val gotRank = ladder.indexOf(got)
                assertTrue(
                    "upward jump: ask=$ask declared=$declared -> $got",
                    gotRank <= askRank,
                )
            }
        }
    }

    @Test
    fun `clampRequested keeps the manual ultra bypass and nulls below the floor`() {
        // Manual override is a vocabulary assertion — passes through unchanged.
        assertEquals(
            "ultra",
            ThinkingEffort.clampRequested("ultra", listOf("high", "max"), ThinkingLevel.ULTRA),
        )
        // Without the override, below-floor stays null (no upward jump).
        assertNull(ThinkingEffort.clampRequested("low", listOf("high", "max"), null))
    }

    // ---- OFF branch semantics unchanged (within-off-ladder snap, no reasoning tier) ----

    @Test
    fun `clampOffEffort still snaps none onto the lowest declared off-family tier`() {
        // "none" unreadable by the endpoint degrades to the OFF ladder, never
        // upward onto a reasoning tier, and never to null while a legal off
        // tier exists.
        assertEquals("minimal", ThinkingEffort.clampOffEffort("none", listOf("minimal", "high")))
        assertEquals("low", ThinkingEffort.clampOffEffort("none", listOf("low", "high", "max")))
        assertEquals("none", ThinkingEffort.clampOffEffort("none", listOf("none", "high")))
        // No legal off tier at all: omitted (pre-existing #377 behaviour).
        assertNull(ThinkingEffort.clampOffEffort("none", listOf("high", "max")))
    }

    // ---- emitter branches: omit the field, never lift ----

    @Test
    fun `generic branch omits reasoning_effort when the ask sits below the declared floor`() {
        val body = JSONObject()
        val trace = ThinkingRuleResolver.apply(
            body,
            ctx(modelId = "glm-5.2", declared = listOf("high", "max"), level = ThinkingLevel.LOW),
        )
        assertFalse(
            "a LOW ask must never surface as the declared floor 'high': $body",
            body.has("reasoning_effort"),
        )
        assertNull(trace.clampedTo)
    }

    @Test
    fun `generic branch keeps exact hits and down-walks unchanged`() {
        val exact = JSONObject()
        ThinkingRuleResolver.apply(
            exact,
            ctx(modelId = "glm-5.2", declared = listOf("low", "high", "max"), level = ThinkingLevel.LOW),
        )
        assertEquals("low", exact.optString("reasoning_effort", null))

        val down = JSONObject()
        ThinkingRuleResolver.apply(
            down,
            ctx(modelId = "glm-5.2", declared = listOf("high", "max"), level = ThinkingLevel.XHIGH),
        )
        assertEquals("high", down.optString("reasoning_effort", null))
    }

    @Test
    fun `deepseek sibling keeps the toggle but omits the tier below the declared floor`() {
        val body = JSONObject()
        ThinkingRuleResolver.apply(
            body,
            ctx(
                modelId = "deepseek-v4-pro",
                declared = listOf("high", "max"),
                level = ThinkingLevel.LOW,
            ),
        )
        // V4 thinks by default: the explicit toggle must survive so the
        // request stays gated...
        assertEquals(
            "enabled",
            body.optJSONObject("thinking")?.optString("type"),
        )
        // ...but the tier is omitted rather than lifted onto the floor.
        assertFalse(
            "a LOW ask must not surface as reasoning_effort:'high': $body",
            body.has("reasoning_effort"),
        )
    }

    @Test
    fun `deepseek sibling keeps sibling tiers at or above the declared floor`() {
        val body = JSONObject()
        ThinkingRuleResolver.apply(
            body,
            ctx(
                modelId = "deepseek-v4-pro",
                declared = listOf("high", "max"),
                level = ThinkingLevel.HIGH,
            ),
        )
        assertEquals("enabled", body.optJSONObject("thinking")?.optString("type"))
        assertEquals("high", body.optString("reasoning_effort", null))
    }

    // ---- [T-thinking-one-contract] one request, one thinking contract ----
    //
    // Field evidence (relay susu.wiki, model deepseek-v4.1-flash, session level
    // HIGH): the body carried BOTH `thinking:{type:enabled}` (from the
    // `*deepseek-v4*` vendor rule, matched on model id alone) and
    // `reasoning_effort:"high"`, and the stream returned ~180 text chunks and
    // ZERO reasoning chunks — two conflicting contracts, honoured as neither.
    // A vendor-shaped rule is only correct on the vendor's own host; a relay
    // carrying the same id accepts only the effort tier it declares.

    @Test
    fun `a relay carrying a deepseek id gets the declared tier and no vendor toggle`() {
        val body = JSONObject()
        val trace = ThinkingRuleResolver.apply(
            body,
            ctx(
                modelId = "deepseek-v4.1-flash",
                declared = listOf("low", "medium", "high"),
                level = ThinkingLevel.HIGH,
                endpointHost = "https://susu.wiki/v1",
            ),
        )
        assertFalse(
            "the vendor toggle must not ride along on a relay: $body",
            body.has("thinking"),
        )
        assertEquals("high", body.optString("reasoning_effort", null))
        assertEquals("relayPortableFallback", trace.formatSource)
    }

    @Test
    fun `a relay whose path mentions the vendor is still a relay`() {
        // contains("deepseek") on the whole URL called this a vendor host, which
        // is how the private shape kept reaching relays.
        val body = JSONObject()
        val trace = ThinkingRuleResolver.apply(
            body,
            ctx(
                modelId = "deepseek-v4.1-flash",
                declared = listOf("low", "medium", "high"),
                level = ThinkingLevel.HIGH,
                endpointHost = "https://susu.wiki/deepseek/v1",
            ),
        )
        assertFalse("path is not ownership: $body", body.has("thinking"))
        assertEquals("relayPortableFallback", trace.formatSource)
    }

    @Test
    fun `the vendor host keeps the vendor toggle`() {
        val body = JSONObject()
        val trace = ThinkingRuleResolver.apply(
            body,
            ctx(
                modelId = "deepseek-v4.1-flash",
                declared = listOf("low", "medium", "high"),
                level = ThinkingLevel.HIGH,
                endpointHost = "https://api.deepseek.com/v1",
            ),
        )
        assertEquals("enabled", body.optJSONObject("thinking")?.optString("type"))
        assertEquals("high", body.optString("reasoning_effort", null))
        assertEquals("rule", trace.formatSource)
    }

    @Test
    fun `an unknown host keeps the old behaviour instead of guessing`() {
        // Call sites that do not know their endpoint must not be re-routed by
        // a null host — silence is not evidence of a relay.
        val body = JSONObject()
        ThinkingRuleResolver.apply(
            body,
            ctx(
                modelId = "deepseek-v4.1-flash",
                declared = listOf("low", "medium", "high"),
                level = ThinkingLevel.HIGH,
                endpointHost = null,
            ),
        )
        assertEquals("enabled", body.optJSONObject("thinking")?.optString("type"))
    }

    @Test
    fun `a portable shape is never host restricted`() {
        // A model that only ever had the portable contract must be unaffected by
        // the fallback: there is nothing vendor-private to downgrade.
        val body = JSONObject()
        val trace = ThinkingRuleResolver.apply(
            body,
            ctx(
                modelId = "glm-5.2",
                declared = listOf("low", "high"),
                level = ThinkingLevel.HIGH,
                endpointHost = "https://susu.wiki/v1",
            ),
        )
        assertEquals("high", body.optString("reasoning_effort", null))
        assertEquals("rule", trace.formatSource)
    }

    // ---- [T-thinking-vendor-shape-scope] host parsing and ownership data ----

    @Test
    fun `hostOf keeps only the host`() {
        assertEquals("susu.wiki", hostOf("https://susu.wiki/deepseek/v1"))
        assertEquals("susu.wiki", hostOf("susu.wiki/v1"))
        assertEquals("api.deepseek.com", hostOf("https://API.DeepSeek.com:443/v1"))
        assertEquals("api.deepseek.com", hostOf("https://api.deepseek.com./v1"))
        assertNull(hostOf(null))
        assertNull(hostOf("   "))
    }

    @Test
    fun `owningHostOf only restricts vendor private shapes`() {
        // Portable shapes make no vendor assumption.
        assertNull(owningHostOf(ThinkingWireFormat.ReasoningEffort(null), null))
        assertNull(owningHostOf(ThinkingWireFormat.OmitEverything, null))
        // A shape the user configured is never rewritten by host.
        assertNull(owningHostOf(ThinkingWireFormat.BooleanToggle("thinking"), null))

        val deepSeek = owningHostOf(ThinkingWireFormat.DeepSeekSibling, null)
        assertTrue(deepSeek!!("api.deepseek.com"))
        assertFalse(deepSeek("susu.wiki"))

        val gemini = owningHostOf(ThinkingWireFormat.GeminiThinkingLevel, null)
        assertTrue(gemini!!("generativelanguage.googleapis.com"))
        assertFalse(gemini("susu.wiki"))
    }

    @Test
    fun `a relayed deepseek id is clamped by the family even on the generic path`() {
        val body = JSONObject()
        ThinkingRuleResolver.apply(
            body,
            ctx(
                modelId = "deepseek-v4.1-flash",
                declared = listOf("low", "medium", "high", "max"),
                level = ThinkingLevel.XHIGH,
                endpointHost = "https://susu.wiki/v1",
            ),
        )
        assertFalse("the vendor toggle must not ride along: $body", body.has("thinking"))
        assertEquals("high", body.optString("reasoning_effort", null))
    }

    @Test
    fun `the V4 clamp survives the fallback to a portable effort field`() {
        // The legal set used to live only inside the DeepSeekSibling emitter, so a
        // relay that fell back to reasoning_effort lost it and an xhigh/ultra ask
        // reached a gateway that only knows the V4 ladder (400).
        assertEquals("high", ThinkingEffort.clampEffortForModel("xhigh", "deepseek-v4.1-flash"))
        assertEquals("max", ThinkingEffort.clampEffortForModel("ultra", "deepseek-v4.1-flash"))
        // The alias whose catalog row predates the model is served by V4 too.
        assertEquals("high", ThinkingEffort.clampEffortForModel("xhigh", "deepseek-flash"))
        // Its own ladder values pass through untouched.
        listOf("low", "medium", "high", "max").forEach { tier ->
            assertEquals(tier, ThinkingEffort.clampEffortForModel(tier, "deepseek-v4.1-flash"))
        }
        // Families with no published ladder keep the requested tier.
        assertEquals("xhigh", ThinkingEffort.clampEffortForModel("xhigh", "glm-5.2"))
        assertEquals("ultra", ThinkingEffort.clampEffortForModel("ultra", "gpt-5.5"))
    }
}
