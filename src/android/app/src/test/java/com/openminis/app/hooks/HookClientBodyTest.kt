package com.openminis.app.hooks

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [T-hook-dedupe] Wire contract for POST /hook/before_prompt: the additive
 * `injected.line_hashes` object the memory plugin reads to skip lines already
 * present in the system prompt.
 */
class HookClientBodyTest {

    private fun body(
        injected: List<String> = emptyList(),
    ): JSONObject = HookClient.beforePromptBody(
        sessionId = "sess-1",
        query = "hello memory",
        budgetChars = 1400,
        injectedLineHashes = injected,
    )

    @Test
    fun `injected object omitted when there are no anchors`() {
        val json = body(emptyList())
        assertFalse(json.has("injected"))
        // Legacy fields stay exactly as before.
        assertEquals("before_prompt", json.getString("event"))
        assertEquals("minis-ultra", json.getString("app"))
        assertEquals(1, json.getInt("version"))
        assertEquals(1400, json.getInt("budget_chars"))
        assertEquals("user", json.getJSONArray("messages").getJSONObject(0).getString("role"))
    }

    @Test
    fun `injected line_hashes travel with v1 envelope`() {
        val json = body(listOf("708ba00c06c02ff9", "380171cbea747570"))
        val injected = json.getJSONObject("injected")
        assertEquals(1, injected.getInt("v"))
        val hashes = injected.getJSONArray("line_hashes")
        assertEquals(2, hashes.length())
        assertEquals("708ba00c06c02ff9", hashes.getString(0))
        assertEquals("380171cbea747570", hashes.getString(1))
    }

    @Test
    fun `line_hashes capped at 600 entries`() {
        val many = (0 until 700).map { "%016x".format(it) }
        val hashes = body(many).getJSONObject("injected").getJSONArray("line_hashes")
        assertEquals(600, hashes.length())
        assertTrue(hashes.getString(599).matches(Regex("[0-9a-f]{16}")))
    }
}
