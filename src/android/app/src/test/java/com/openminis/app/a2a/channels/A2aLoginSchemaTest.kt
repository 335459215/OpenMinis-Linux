package com.openminis.app.a2a.channels

import org.junit.Assert.*
import org.junit.Test

class A2aLoginSchemaTest {
    @Test fun nonSecretDefaultsSelectTheConditionalFieldsInOrder() {
        val method = A2aLoginMethod(0, "prompt", "Login", listOf(
            A2aLoginPrompt("mode", "Mode", secret = false, defaultValue = "cookie"),
            A2aLoginPrompt("cookie", "Cookie", condition = A2aPromptCondition("mode", "eq", "cookie")),
            A2aLoginPrompt("token", "Token", condition = A2aPromptCondition("mode", "neq", "cookie")),
        ))
        val resolved = resolveLoginInputs(method, mapOf("cookie" to "fixture", "token" to "hidden-value"))
        assertEquals(listOf("mode", "cookie"), resolved.prompts.map { it.key })
        assertEquals(mapOf("mode" to "cookie", "cookie" to "fixture"), resolved.inputs)
    }

    @Test fun secretDefaultsAndUndeclaredKeysAreNeverSubmitted() {
        val method = A2aLoginMethod(0, "prompt", "Login", listOf(A2aLoginPrompt("secret", "Secret", defaultValue = "must-not-fill")))
        assertTrue(resolveLoginInputs(method, mapOf("other" to "must-not-send")).inputs.isEmpty())
    }

    @Test fun absentConditionDoesNotEqualAnEmptyString() {
        val method = A2aLoginMethod(0, "prompt", "Login", listOf(
            A2aLoginPrompt("hidden", "Hidden", condition = A2aPromptCondition("missing", "eq", "")),
        ))
        assertTrue(resolveLoginInputs(method, mapOf("hidden" to "old")).prompts.isEmpty())
    }
}
