package com.openminis.app.provider

import com.openminis.app.autogroup.AutoGroupPlanner
import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.model.RoutingStrategy
import com.openminis.app.routing.PublicModelChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [T-model-catalog-single-source] The model page's wand reads the routing
 * catalog rows, not a settings-side re-aggregation.
 *
 * The bug this pins: the settings page merged entries by `displayName` while
 * the chat picker merged targets by public id (a SHA-256 of the public name).
 * A model whose two channels spelled the display name differently — or whose
 * display name differed from the id the picker groups by — produced one row in
 * one screen and two in the other, so "7 models in Settings, 6 in the picker"
 * had no explanation a user could act on.
 *
 * These tests only cover the grouping half (bucketing + which entry ids a group
 * ends up with). They do not assert that `ModelFacade` fills `memberEntryIds`;
 * that is `ModelFacadeTest.a merged row names every entry it merged`.
 */
class ModelCatalogGroupingTest {

    private fun choice(
        label: String,
        members: List<String> = listOf("entry-$label"),
        reasoning: Boolean? = null,
        inputs: List<String>? = null,
        outputs: List<String>? = null,
    ) = PublicModelChoice(
        id = "model:$label",
        label = label,
        model = LLMModel(label, label, "fake", supportsReasoning = reasoning,
            inputModalities = inputs, outputModalities = outputs),
        representativeEntryId = members.firstOrNull(),
        targetCount = members.size,
        memberEntryIds = members,
    )

    @Test fun `a text model lands in the chat bucket`() {
        val proposals = CatalogGrouping.propose(listOf(choice("gpt-5", inputs = listOf("text"))))
        assertEquals(listOf(AutoGroupPlanner.AUTO_PREFIX + "文本对话"), proposals.map { it.label })
    }

    @Test fun `a model that declares no modalities still counts as text`() {
        // Absent stays absent: a channel that says nothing is not a denial, and
        // the chat bucket is the one that has to keep working for it.
        val proposals = CatalogGrouping.propose(listOf(choice("mystery-model", inputs = null)))
        assertTrue(proposals.any { it.label.endsWith("文本对话") })
    }

    @Test fun `one model can land in several buckets`() {
        val proposals = CatalogGrouping.propose(
            listOf(choice("vision-pdf", inputs = listOf("text", "image", "pdf"))),
        )
        val labels = proposals.map { it.label }
        assertTrue(labels.any { it.endsWith("文本对话") })
        assertTrue(labels.any { it.endsWith("读图与 OCR") })
        assertTrue(labels.any { it.endsWith("读文档") })
    }

    @Test fun `an image generator is bucketed by declared output not by its name`() {
        // The whole point of reading declarations: "qwen-image" is not an image
        // generator because of the word in its name.
        val named = choice("qwen-image", inputs = listOf("text"), outputs = listOf("text"))
        val declared = choice("flux", inputs = listOf("text"), outputs = listOf("image"))
        assertFalse(CatalogGrouping.propose(listOf(named)).any { it.label.endsWith("图片生成") })
        assertTrue(CatalogGrouping.propose(listOf(declared)).any { it.label.endsWith("图片生成") })
    }

    @Test fun `empty buckets are never proposed`() {
        val proposals = CatalogGrouping.propose(listOf(choice("plain", inputs = listOf("text"))))
        assertEquals(1, proposals.size)
    }

    @Test fun `a proposal carries every entry id its rows merged`() {
        val proposals = CatalogGrouping.propose(
            listOf(
                choice("gpt-5", members = listOf("entry-a", "entry-b"), inputs = listOf("text")),
                choice("claude", members = listOf("entry-c"), inputs = listOf("text")),
            ),
        )
        val chat = proposals.single { it.label.endsWith("文本对话") }
        assertEquals(listOf("entry-a", "entry-b", "entry-c"),
            chat.models.flatMap { it.memberEntryIds })
    }

    @Test fun `a row with no entries contributes nothing to a group`() {
        // providerOrDeferred's placeholder has an id and a label but no entry
        // behind it; a group built from it would name a member that cannot be
        // resolved, so the row must be skippable at the entry-id level.
        val placeholder = choice("ghost", members = emptyList())
        assertEquals(emptyList<String>(), placeholder.memberEntryIds)
        val proposal = CatalogGroupProposal("x", listOf(placeholder), RoutingStrategy.loadBalance)
        assertEquals(emptyList<String>(), proposal.models.flatMap { it.memberEntryIds })
    }
}
