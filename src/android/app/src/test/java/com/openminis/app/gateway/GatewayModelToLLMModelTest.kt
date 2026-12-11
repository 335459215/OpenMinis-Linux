package com.openminis.app.gateway

import android.app.Application
import com.openminis.app.gateway.catalog.GatewayModel
import com.openminis.app.gateway.catalog.toLLMModel
import com.openminis.app.gateway.router.RouteCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [T-model-capability-union] `GatewayModel.toLLMModel` is what publishes a module
 * channel's models into the provider catalog, so whatever it says here is what the
 * model list, the picker and every capability check read.
 *
 * It used to keep only `text` plus `image` (`is any vision flag set`) and sort the
 * rest alphabetically, dropping pdf / audio / video entirely. A channel that could
 * read a PDF therefore looked text-only.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GatewayModelToLLMModelTest {

    private fun candidate(capabilitiesJson: String, reasoning: String = "") = RouteCandidate(
        accountId = "account",
        channelId = "channel",
        wireModel = "wire",
        priority = 0,
        channelOrder = 0,
        capabilitiesJson = capabilitiesJson,
        reasoning = reasoning,
    )

    private fun model(vararg candidates: RouteCandidate) = GatewayModel(
        alias = "qwen3-max",
        wireModel = "wire",
        candidates = candidates.toList(),
        primaryChannelId = "channel",
    )

    @Test fun `every named modality survives, in reading order`() {
        val published = model(candidate("""{"inputModalities":["text","pdf","image","audio","video"]}""")).toLLMModel()
        assertEquals(listOf("text", "image", "pdf", "audio", "video"), published.inputModalities)
    }

    @Test fun `provider spellings like image_input are normalized before comparison`() {
        val published = model(candidate("""{"input_modalities":["TEXT","IMAGE_INPUT"]}""")).toLLMModel()
        assertEquals(listOf("text", "image"), published.inputModalities)
    }

    @Test fun `a bare vision flag still means text plus image`() {
        val published = model(candidate("""{"vision":true}""")).toLLMModel()
        assertEquals(listOf("text", "image"), published.inputModalities)
    }

    @Test fun `nothing declared stays null rather than claiming text only`() {
        val published = model(candidate("{}")).toLLMModel()
        assertNull(published.inputModalities)
    }

    @Test fun `modalities are unioned across candidates`() {
        val published = model(
            candidate("""{"inputModalities":["pdf"]}"""),
            candidate("""{"inputModalities":["image"]}"""),
        ).toLLMModel()
        assertEquals(listOf("text", "image", "pdf"), published.inputModalities)
    }

    @Test fun `a declared reasoning flag is reported, silence is not`() {
        assertEquals(true, model(candidate("""{"reasoning":true}""")).toLLMModel().supportsReasoning)
        assertNull(model(candidate("{}")).toLLMModel().supportsReasoning)
    }
}
