package com.openminis.app.routing

import com.openminis.app.a2a.channels.A2aChannelSnapshot
import com.openminis.app.a2a.channels.A2aModelMapping
import com.openminis.app.data.model.LLMModel
import com.openminis.app.gateway.router.RouteCandidate

/** Pure projection of an owner's coherent model/mapping/account snapshot. No login mechanism is inferred here. */
internal object ModuleTargetCatalog {
    fun targets(snapshot: A2aChannelSnapshot, mappings: List<A2aModelMapping>, now: Long = System.currentTimeMillis()): List<RouteTarget> {
        val channels = snapshot.channels.filter { it.available }.mapTo(HashSet()) { it.id }
        val identities = HashSet<Pair<String, String>>()
        val publicNames = HashSet<Pair<String, String>>()
        return snapshot.models.filter { it.channelId in channels }.flatMapIndexed { order, model ->
            require(identities.add(model.channelId to model.id)) { "duplicate model in a module channel" }
            val references = mappings.filter { it.channelId == model.channelId && it.target == model.id }
            // An explicitly disabled mapping cannot be bypassed by silently publishing its raw target name.
            val names = if (references.isEmpty()) listOf(model.id) else references.filter { it.enabled }.map { it.alias }
            val accounts = snapshot.accounts.filter { it.channelId == model.channelId && it.enabled && it.available &&
                !it.needsRelogin && (it.expiresAtMs == null || it.expiresAtMs > now || it.canRefresh) }
                .mapIndexed { index, account -> RouteCandidate(account.id, account.channelId, model.id, index, order) }
            names.map { alias ->
                require(alias.isNotBlank() && publicNames.add(model.channelId to alias)) { "duplicate public model name in module channel" }
                RouteTarget(RouteTargetRef("module", model.channelId, model.id), alias,
                    LLMModel(model.id, model.label, "module", supportsReasoning = model.supportsReasoning,
                        inputModalities = model.inputModalities), order = order, supportsTools = model.supportsTools,
                    candidateSnapshot = accounts.toList(), available = accounts.isNotEmpty())
            }
        }
    }
}
