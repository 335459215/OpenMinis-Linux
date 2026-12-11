package com.openminis.app.provider.openai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [T-responses-reasoning-item] Reasoning text a relay carries on a finished
 * Responses item instead of streaming as deltas.
 *
 * The shape matters: for reasoning items `content` is an ARRAY of objects with
 * a `text` field, not a string. Anything that reads it as a string gets JSON
 * dumped into the Thinking region, which is why the "acknowledge only" branch
 * existed in the first place.
 */
class OpenAIResponsesReasoningTest {

    private fun item(vararg fields: Pair<String, Any>): JSONObject =
        JSONObject().apply { fields.forEach { (k, v) -> put(k, v) } }

    @Test
    fun `reads a summary array`() {
        val json = item(
            "type" to "reasoning",
            "summary" to org.json.JSONArray().put(JSONObject().put("text", "checked the ")).put(JSONObject().put("text", "config")),
        )
        assertEquals("checked the config", reasoningTextFromItem(json))
    }

    @Test
    fun `reads a content array too`() {
        val json = item(
            "type" to "reasoning",
            "content" to org.json.JSONArray().put(JSONObject().put("text", "looked it up")),
        )
        assertEquals("looked it up", reasoningTextFromItem(json))
    }

    @Test
    fun `summary and content are concatenated in that order`() {
        val json = item(
            "type" to "reasoning",
            "summary" to org.json.JSONArray().put(JSONObject().put("text", "a")),
            "content" to org.json.JSONArray().put(JSONObject().put("text", "b")),
        )
        assertEquals("ab", reasoningTextFromItem(json))
    }

    @Test
    fun `an item with no body yields null`() {
        assertNull(reasoningTextFromItem(item("type" to "reasoning")))
        assertNull(reasoningTextFromItem(item("type" to "reasoning", "summary" to org.json.JSONArray())))
    }

    @Test
    fun `pieces without text are skipped rather than read as empty strings`() {
        val json = item(
            "type" to "reasoning",
            "summary" to org.json.JSONArray()
                .put(JSONObject().put("text", "kept"))
                .put(JSONObject())
                .put(JSONObject().put("text", "")),
        )
        assertEquals("kept", reasoningTextFromItem(json))
    }

    @Test
    fun `the delta wrapper carries the same text`() {
        val json = item(
            "type" to "reasoning",
            "summary" to org.json.JSONArray().put(JSONObject().put("text", "thought")),
        )
        assertEquals("thought", reasoningThinkingDelta(json)?.text)
        assertNull(reasoningThinkingDelta(item("type" to "reasoning")))
    }
}
