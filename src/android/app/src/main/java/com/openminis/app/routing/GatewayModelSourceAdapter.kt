package com.openminis.app.routing

import com.openminis.app.data.model.LLMError
import com.openminis.app.data.model.LLMModel
import com.openminis.app.gateway.GatewayCandidatePolicy
import com.openminis.app.gateway.GatewayProvider
import com.openminis.app.gateway.router.RouteCandidate
import com.openminis.app.gateway.store.GatewayRepository
import com.openminis.app.provider.DeclaredCapabilities
import org.json.JSONObject

/** Native channels stay in their existing tables; the facade holds target references only. */
class GatewayModelSourceAdapter(private val repository: GatewayRepository,
    private val legacyEntry: (String) -> String? = { null }) : ModelSourceAdapter {
    override val id = "gateway"
    override val kind = ModelSourceKind.NATIVE_API

    override suspend fun targets(): List<RouteTarget> {
        val snapshotRevision = revision()
        val snapshot = repository.catalogData()
        check(revision() == snapshotRevision) { "channel configuration changed during catalog read" }
        val candidates = snapshot.mappings.asSequence().filter { it.enabled == 1 }.map { it.alias }.distinct()
            .associateWith { alias -> repository.candidatesFrom(snapshot, alias) }
        val rows = ArrayList<RouteTarget>()
        candidates.forEach { (alias, all) -> all.groupBy { it.channelId to it.wireModel }.forEach { (_, accounts) ->
            val first = accounts.first()
            val ref = RouteTargetRef(id, first.channelId, first.wireModel)
            val capabilities = JSONObject(first.capabilitiesJson.ifBlank { "{}" })
            fun declared(vararg names: String): Boolean? = names.firstNotNullOfOrNull { name ->
                capabilities.opt(name).let { it as? Boolean }
            }
            // [T-model-capability-union] Same lossy shorthand the routing facade
            // used to have: a vision flag collapsed to text+image and nothing else
            // survived, so a channel that declared pdf / audio / video announced
            // itself as text-only. Read the named list when the channel publishes
            // one, and only fall back to the boolean flags when it does not.
            val namedModalities = capabilities.optJSONArray("inputModalities")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    array.optString(index).takeIf { it.isNotBlank() }
                }
            } ?: capabilities.optJSONArray("input_modalities")?.let { array ->
                (0 until array.length()).mapNotNull { index ->
                    array.optString(index).takeIf { it.isNotBlank() }
                }
            }
            val modalities = when {
                !namedModalities.isNullOrEmpty() -> DeclaredCapabilities.orderedModalities(namedModalities)
                declared("vision", "images", "image_input") == true -> listOf("text", "image")
                else -> listOf("text")
            }
            rows.add(RouteTarget(ref, alias, LLMModel(first.wireModel, alias, "gateway",
                supportsReasoning = declared("reasoning", "thinking"),
                inputModalities = modalities), legacyEntryId = legacyEntry(alias), order = first.channelOrder,
                supportsTools = declared("tools", "tool_use", "tool_calling", "supportsToolCall"),
                candidateSnapshot = accounts.toList(), sourceRevision = snapshotRevision))
        } }
        return rows
    }

    override suspend fun candidates(target: RouteTarget, request: ModelRouteRequest): List<RouteCandidate> =
        if (target.sourceRevision == revision()) target.candidateSnapshot.orEmpty() else emptyList()

    override suspend fun bind(target: RouteTarget, candidate: RouteCandidate, request: ModelRouteRequest): SourceBinding {
        check(target.sourceRevision == revision()) { "channel configuration changed before execution" }
        val thinking = GatewayCandidatePolicy.thinking(candidate.reasoning, request.thinking)
        GatewayCandidatePolicy.validate(candidate, request.images, request.tools, thinking)
        val connection = candidate.connection ?: throw LLMError.ProviderError("Native channel snapshot is unavailable")
        val key = repository.apiKey(candidate.accountId)
            ?: throw LLMError.InvalidApiKey("Native channel account credential is unavailable")
        val provider = GatewayProvider.defaultUnderlyingFactory(connection.protocol, key, connection.baseUrl, candidate.wireModel)
        return SourceBinding(provider, CallAttribution(null, candidate.channelId, null,
            com.openminis.app.provider.ProviderKeyGate.fingerprint(key)),
            GatewayProvider.mergeHeaders(connection.headersJson, emptyMap()), thinking)
    }

    private fun revision() = com.openminis.app.data.repository.CatalogRuntimeRevision.capture(
        "", com.openminis.app.data.model.ProviderType.gateway)
}
