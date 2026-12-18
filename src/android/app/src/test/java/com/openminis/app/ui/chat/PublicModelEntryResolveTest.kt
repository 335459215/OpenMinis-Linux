package com.openminis.app.ui.chat

import com.openminis.app.data.model.LLMModel
import com.openminis.app.routing.ModelFacade
import com.openminis.app.routing.PublicModelChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [T-public-model-entry-resolve] A session whose model was picked from the
 * public catalog stores `public-model:<model:…>` in `_activeEntryId` when the
 * merged row has no representative entry; raw `modelEntries.find { it.id ==
 * activeEntryId }` then returned null and the sub-agent resolver answered
 * "No model available for sub-agent".
 */
class PublicModelEntryResolveTest {

    private fun choice(
        id: String,
        representative: String?,
        members: List<String>,
    ) = PublicModelChoice(
        id = id,
        label = id,
        model = LLMModel(id, id, "fake"),
        representativeEntryId = representative,
        targetCount = members.size,
        memberEntryIds = members,
    )

    @Test
    fun `real entry id passes through unchanged`() {
        val out = resolveActiveEntryIdFrom(
            raw = "uuid-a/model-x",
            catalog = emptyList(),
            liveEntryIds = setOf("uuid-a/model-x"),
        )
        assertEquals("uuid-a/model-x", out)
    }

    @Test
    fun `null stays null`() {
        assertNull(resolveActiveEntryIdFrom(null, emptyList(), setOf("a")))
    }

    @Test
    fun `public-model sentinel resolves to the representative entry`() {
        val c = choice("model:abc", "uuid-a/model-x", listOf("uuid-a/model-x", "uuid-b/model-x"))
        val out = resolveActiveEntryIdFrom(
            raw = ModelFacade.ENTRY_PREFIX + "model:abc",
            catalog = listOf(c),
            liveEntryIds = setOf("uuid-a/model-x", "uuid-b/model-x"),
        )
        assertEquals("uuid-a/model-x", out)
    }

    @Test
    fun `representative entry that no longer exists falls back to a live member`() {
        val c = choice("model:abc", "gone/model-x", listOf("gone/model-x", "uuid-b/model-x"))
        val out = resolveActiveEntryIdFrom(
            raw = ModelFacade.ENTRY_PREFIX + "model:abc",
            catalog = listOf(c),
            liveEntryIds = setOf("uuid-b/model-x"),
        )
        assertEquals("uuid-b/model-x", out)
    }

    @Test
    fun `no representative and no live member yields null`() {
        val c = choice("model:abc", null, listOf("gone/model-x"))
        assertNull(
            resolveActiveEntryIdFrom(
                raw = ModelFacade.ENTRY_PREFIX + "model:abc",
                catalog = listOf(c),
                liveEntryIds = emptySet(),
            ),
        )
    }

    @Test
    fun `unknown public model id yields null rather than the raw sentinel`() {
        assertNull(
            resolveActiveEntryIdFrom(
                raw = ModelFacade.ENTRY_PREFIX + "model:missing",
                catalog = emptyList(),
                liveEntryIds = setOf("uuid-a/model-x"),
            ),
        )
    }
}
