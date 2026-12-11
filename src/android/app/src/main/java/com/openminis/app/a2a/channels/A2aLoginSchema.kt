package com.openminis.app.a2a.channels

data class A2aResolvedLogin(val prompts: List<A2aLoginPrompt>, val inputs: Map<String, String>)

/** One ordered schema evaluator for the form, ViewModel validation and request body. */
fun resolveLoginInputs(method: A2aLoginMethod, inputs: Map<String, String>): A2aResolvedLogin {
    val evaluated = inputs.toMutableMap()
    val visible = ArrayList<A2aLoginPrompt>()
    val accepted = linkedMapOf<String, String>()
    for (prompt in method.prompts) {
        val condition = prompt.condition
        val show = condition == null || when (condition.op) {
            "eq" -> evaluated[condition.key] == condition.value
            "neq" -> evaluated[condition.key] != condition.value
            else -> false
        }
        if (!show) { evaluated.remove(prompt.key); continue }
        visible += prompt
        val value = inputs[prompt.key] ?: prompt.defaultValue?.takeUnless { prompt.secret }
        if (value != null) {
            evaluated[prompt.key] = value
            accepted[prompt.key] = value
        }
    }
    return A2aResolvedLogin(visible, accepted)
}

fun visibleLoginPrompts(method: A2aLoginMethod, inputs: Map<String, String>): List<A2aLoginPrompt> =
    resolveLoginInputs(method, inputs).prompts
