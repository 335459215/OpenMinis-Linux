package com.openminis.app.routing

import com.openminis.app.data.model.LLMModel
import kotlinx.serialization.json.Json
import org.json.JSONObject

/** A session stores a public model identity and harmless display/capability metadata, never channel credentials. */
data class PublicModelBinding(val publicModelId: String, val model: LLMModel) {
    fun encode(): String = JSONObject().put("type", "publicModel").put("version", 1)
        .put("publicModelId", publicModelId).put("model", JSONObject(json.encodeToString(LLMModel.serializer(), model))).toString()

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        fun decode(raw: String?): PublicModelBinding? = try {
            if (raw == null) null else JSONObject(raw).takeIf { it.optString("type") == "publicModel" }?.let { obj ->
                val id = obj.getString("publicModelId")
                require(id.startsWith("model:") && id.length > 6)
                PublicModelBinding(id, json.decodeFromString(LLMModel.serializer(), obj.getJSONObject("model").toString()))
            }
        } catch (_: Exception) { null }
    }
}
