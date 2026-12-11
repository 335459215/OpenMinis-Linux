package com.openminis.app.gateway.catalog

import com.openminis.app.data.model.LLMModel
import com.openminis.app.gateway.router.RouteCandidate
import com.openminis.app.gateway.store.GatewayRepository
import com.openminis.app.provider.DeclaredCapabilities
import org.json.JSONObject

/** A public model route references independent channels; it never merges their configuration or accounts. */
data class GatewayModel(
    val alias: String,
    /** Representative target for legacy display only; execution always uses a candidate. */
    val wireModel: String,
    val candidates: List<RouteCandidate>,
    val primaryChannelId: String,
)

object ModelCatalog {
    /** All names and target references come from one coherent Room snapshot. */
    suspend fun models(repository: GatewayRepository): List<GatewayModel> {
        val snapshot = repository.catalogData()
        return snapshot.mappings.asSequence().filter { it.enabled == 1 }
            .map { it.alias }.distinct().sorted().mapNotNull { alias ->
                val candidates = repository.candidatesFrom(snapshot, alias)
                val representative = candidates.minWithOrNull(
                    compareBy<RouteCandidate>({ it.channelOrder }, { it.channelId }, { it.accountId }))
                    ?: return@mapNotNull null
                GatewayModel(alias, representative.wireModel, candidates, representative.channelId)
            }.toList()
    }
}

/**
 * [T-model-catalog-capabilities] Publishing an alias used to produce a bare
 * `LLMModel(id, displayName, provider = "gateway")` — every module channel's
 * model then read as text-only in the aggregated model list, regardless of what
 * the channel actually declared. The channel's own capability JSON sits on each
 * RouteCandidate, so the published entry can carry the union of what the
 * candidate set allows.
 *
 * Union, not intersection: the aggregated row answers "what can I ask for under
 * this name", and the gateway routes to a candidate that can serve it. Per-request
 * gating stays where it is — GatewayCandidatePolicy rejects a concrete candidate
 * that denies the capability.
 *
 * Absent keys stay absent (null), never false: gateway capability JSON is sparse,
 * and a missing flag means "not declared", which must not be shown as a denial.
 *
 * [T-model-capability-union] The list is built by DeclaredCapabilities so this
 * row, the routing facade's merged row and the settings model list all spell and
 * order a modality the same way. It used to sort alphabetically here and lowercase
 * elsewhere (without stripping the `_input` suffix the provider APIs use), so the
 * same model could read `["text","image","pdf"]` on one screen and `["text","pdf"]`
 * on another.
 */
fun GatewayModel.toLLMModel(): LLMModel {
    var modalities: Set<String>? = null
    var reasoning = false
    for (candidate in candidates) {
        if (candidate.reasoning.isNotBlank()) reasoning = true
        val flags = runCatching { JSONObject(candidate.capabilitiesJson.ifBlank { "{}" }) }.getOrNull() ?: continue
        if (flags.booleanTrue("reasoning", "thinking")) reasoning = true
        val declared = flags.stringList("inputModalities", "input_modalities")
        if (declared != null) {
            modalities = (modalities ?: emptySet()) + declared
        } else if (flags.booleanTrue("vision", "images", "image_input")) {
            modalities = (modalities ?: emptySet()) + "image"
        }
    }
    // Text is always implied, so it leads; anything the channel named follows in
    // reading order. Null (nothing declared anywhere) stays null rather than
    // collapsing to text-only, which would read as a denial.
    val ordered = modalities?.let { DeclaredCapabilities.orderedModalities(it + "text") }
    return LLMModel(
        id = alias,
        displayName = alias,
        provider = "gateway",
        supportsReasoning = if (reasoning) true else null,
        inputModalities = ordered,
    )
}

private fun JSONObject.booleanTrue(vararg keys: String): Boolean = keys.any { key ->
    has(key) && !isNull(key) && get(key) is Boolean && getBoolean(key)
}

private fun JSONObject.stringList(vararg keys: String): List<String>? {
    for (key in keys) {
        if (!has(key) || isNull(key)) continue
        val array = optJSONArray(key) ?: continue
        return (0 until array.length()).mapNotNull { index ->
            array.optString(index).takeIf { it.isNotBlank() }
        }
    }
    return null
}
