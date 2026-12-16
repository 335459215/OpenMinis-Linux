package com.openminis.app.ui.settings

import com.openminis.app.data.model.ProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [T-add-provider-default-endpoint] Guards the two rules behind the pre-filled
 * endpoint field:
 *
 *  1. a preset vendor has exactly one address worth pre-filling, and
 *  2. typing it (or leaving it) must resolve back to "no custom base URL",
 *     because a non-null customBaseURL switches providers onto custom-endpoint
 *     code paths (Anthropic's interleaved-thinking/beta headers, OpenAI's
 *     Codex path which only engages while the base is null, and the model
 *     catalog, which stops falling back to the bundled list).
 */
class AddProviderPresetsTest {

    private val allTypes = ProviderType.values().toList()

    @Test
    fun everyOfferedVendorHasAPrefill() {
        // gateway is deliberately excluded: it is a virtual aggregator, not a
        // channel, so there is no host to pre-fill.
        val noPrefill = allTypes.filter { defaultEndpointFor(it) == null }
        assertEquals(listOf(ProviderType.gateway, ProviderType.antigravity, ProviderType.unsupported), noPrefill)
    }

    @Test
    fun openAiOmitsVersionSegmentBecauseTheToggleAddsIt() {
        // Appending /v1 while the value already carried it would request
        // https://api.openai.com/v1/v1/...
        assertEquals("https://api.openai.com", defaultEndpointFor(ProviderType.openAI))
    }

    @Test
    fun geminiCarriesItsVersionPathBecauseItHasNoToggle() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta",
            defaultEndpointFor(ProviderType.gemini),
        )
    }

    @Test
    fun kimiStopsBeforeTheVersionSegmentTheFactoryAppends() {
        assertEquals("https://api.kimi.com/coding", defaultEndpointFor(ProviderType.kimiCode))
    }

    @Test
    fun untouchedPrefillResolvesToNull() {
        allTypes.filter { defaultEndpointFor(it) != null }.forEach { type ->
            val value = defaultEndpointFor(type)!!
            val appendV1 = type != ProviderType.gemini
            assertTrue(
                "$type wrote out unchanged must normalise to null",
                isVendorDefaultEndpoint(type, value, appendV1),
            )
        }
    }

    @Test
    fun trailingSlashAndCaseAreStillTheDefault() {
        assertTrue(
            isVendorDefaultEndpoint(ProviderType.openAI, "HTTPS://API.OPENAI.COM/", true),
        )
        // The version segment written out explicitly resolves to the same URL.
        assertTrue(
            isVendorDefaultEndpoint(ProviderType.openAI, "https://api.openai.com/v1", true),
        )
    }

    @Test
    fun realCustomEndpointIsKept() {
        assertFalse(
            isVendorDefaultEndpoint(ProviderType.openAI, "https://my-relay.example.com", true),
        )
        assertFalse(
            isVendorDefaultEndpoint(ProviderType.openAI, "https://api.deepseek.com", true),
        )
    }

    @Test
    fun flippingTheToggleTurnsTheDefaultIntoACustomEndpoint() {
        // The toggle is load-bearing: with it off the provider would query
        // <base>/chat/completions, so the same text is no longer "the default".
        assertFalse(
            isVendorDefaultEndpoint(ProviderType.openAI, "https://api.openai.com", false),
        )
    }

    @Test
    fun gatewayHasNothingToNormalise() {
        assertNull(defaultEndpointFor(ProviderType.gateway))
        assertFalse(isVendorDefaultEndpoint(ProviderType.gateway, "https://api.openai.com", true))
        // An empty field is not "the default" either — the caller nulls it anyway.
        assertFalse(isVendorDefaultEndpoint(ProviderType.openAI, "", true))
    }
}
