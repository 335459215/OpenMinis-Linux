package com.openminis.app.gateway

import com.openminis.app.data.model.ThinkingLevel
import com.openminis.app.gateway.router.RouteCandidate
import org.json.JSONObject

/** Unknown metadata is not an affirmative capability declaration; explicit denials are hard gates. */
internal object GatewayCandidatePolicy {
    fun thinking(raw: String, requested: ThinkingLevel): ThinkingLevel {
        val text = raw.trim()
        if (text.isEmpty()) return requested
        val token = if (text.startsWith("{")) {
            val json = JSONObject(text)
            require(json.length() == 1 && (json.has("effort") || json.has("level"))) {
                "unsupported gateway reasoning override"
            }
            json.getString(if (json.has("effort")) "effort" else "level")
        } else text
        return ThinkingLevel.entries.firstOrNull { it.name.equals(token, ignoreCase = true) }
            ?: throw IllegalArgumentException("unsupported gateway reasoning level")
    }

    fun validate(candidate: RouteCandidate, images: Boolean, tools: Boolean, thinking: ThinkingLevel) {
        val flags = JSONObject(candidate.capabilitiesJson.ifBlank { "{}" })
        fun denied(vararg keys: String): Boolean = keys.any { key ->
            if (!flags.has(key) || flags.isNull(key)) false
            else {
                val value = flags.get(key)
                require(value is Boolean) { "gateway capability flags must be booleans" }
                value == false
            }
        }
        require(!images || !denied("vision", "images", "image_input")) { "gateway candidate does not support image input" }
        require(!tools || !denied("tools", "tool_use", "tool_calling")) { "gateway candidate does not support tools" }
        require(!thinking.isEnabled || !denied("reasoning", "thinking")) { "gateway candidate does not support reasoning" }
        if (images) {
            val modalities = when {
                flags.has("inputModalities") -> flags.getJSONArray("inputModalities")
                flags.has("input_modalities") -> flags.getJSONArray("input_modalities")
                else -> null
            }
            if (modalities != null) require((0 until modalities.length()).any {
                    modalities.getString(it).lowercase(java.util.Locale.ROOT) in setOf("image", "image_input")
                }) { "gateway candidate does not declare image input" }
        }
    }
}
