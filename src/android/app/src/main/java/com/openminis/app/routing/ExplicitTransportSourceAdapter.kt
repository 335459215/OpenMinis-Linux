package com.openminis.app.routing

import com.openminis.app.data.GroupRoutingState
import com.openminis.app.data.model.LLMError
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.gateway.router.RouteCandidate
import com.openminis.app.provider.LLMProvider
import com.openminis.app.provider.ProviderKeyGate

/** An explicit, non-catalog API model uses the same router without inventing a persisted provider/model. */
internal class ExplicitTransportSourceAdapter(
    private val provider: LLMProvider,
    private val instanceId: String,
    private val repository: ProviderRepository,
) : ModelSourceAdapter {
    override val id = "provider"
    private val target = RouteTarget(RouteTargetRef(id, instanceId, provider.model.id), provider.model.id,
        provider.model, supportsTools = provider.capabilities.tools)
    override suspend fun targets() = listOf(target)
    override suspend fun candidates(target: RouteTarget, request: ModelRouteRequest) = listOf(RouteCandidate(
        ModelFacadeRuntime.stableAccountRef(instanceId, provider.credentialGateKey.substringAfter('|', "anon")),
        instanceId, provider.model.id, 0, 0))
    override suspend fun bind(target: RouteTarget, candidate: RouteCandidate, request: ModelRouteRequest): SourceBinding {
        requireEnabledTransport(instanceId, repository::instance)
        return SourceBinding(provider, CallAttribution.capture(provider, null, instanceId, request.execution.attribution?.groupId))
    }
    override fun failed(binding: SourceBinding, error: Exception) {
        if (error is LLMError) GroupRoutingState.markRoutingCooldownFor(binding.attribution, error, repository)
    }
}
