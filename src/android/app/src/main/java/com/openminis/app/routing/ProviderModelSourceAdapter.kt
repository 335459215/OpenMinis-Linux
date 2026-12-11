package com.openminis.app.routing

import android.content.Context
import com.openminis.app.data.GroupRoutingState
import com.openminis.app.data.model.LLMError
import com.openminis.app.data.model.ProviderCredential
import com.openminis.app.data.model.ProviderType
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.data.repository.poolKeys
import com.openminis.app.data.repository.credentialCooldownUntil
import com.openminis.app.gateway.router.RouteCandidate
import com.openminis.app.provider.ProviderFactory
import com.openminis.app.provider.ProviderKeyGate
import com.openminis.app.provider.ProviderHeaderStore
import com.openminis.app.provider.declared
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine

/** Reads existing configuration; it never creates or copies a provider, account or API key. */
class ProviderModelSourceAdapter(private val context: Context, private val repository: ProviderRepository) : ModelSourceAdapter {
    override val id = "provider"
    override val changes: Flow<Unit> get() = combine(repository.config, repository.credentialRevision) { _, _ -> Unit }

    override suspend fun targets(): List<RouteTarget> {
        val config = repository.config.value
        val instances = config.instances.filter { it.isEnabled && it.providerType != ProviderType.gateway &&
            it.id != com.openminis.app.a2a.A2aProviderBridge.INSTANCE_ID }.associateBy { it.id }
        // Multiple legacy override entries for the same wire model are one channel target.
        return config.modelEntries.filter { !it.isHidden && it.providerInstanceId in instances }
            .distinctBy { it.providerInstanceId to it.model.id }.mapIndexed { order, entry ->
                // [T-model-capability-union] `entry.model` is stamped; carry the
                // declared values alongside so the merged catalog row describes
                // what the channel actually stated instead of the unknown-model
                // defaults (which claim reasoning and text-only attachments).
                RouteTarget(RouteTargetRef(id, entry.providerInstanceId, entry.model.id), entry.model.id,
                    entry.model, entry.id, order, supportsTools = true, declaredModel = entry.declared)
            }
    }

    override suspend fun candidates(target: RouteTarget, request: ModelRouteRequest): List<RouteCandidate> {
        val instance = repository.instance(target.ref.channelId)?.takeIf { it.isEnabled } ?: return emptyList()
        if (!repository.hasAnyCredential(instance)) return emptyList()
        val pooled = if (instance.credentialType == ProviderCredential.apiKey) repository.poolKeys(instance.id) else emptyList()
        val fingerprints = if (instance.credentialType == ProviderCredential.oauth) listOf("oauth")
            else if (pooled.isNotEmpty()) pooled.map(ProviderKeyGate::fingerprint).distinct()
            else listOf(ProviderKeyGate.fingerprint(repository.usableApiKey(instance)))
        return fingerprints.filter { repository.credentialCooldownUntil(instance.id, it) <= System.currentTimeMillis() }
            .mapIndexed { order, fingerprint -> RouteCandidate(
            accountId = fingerprint, channelId = instance.id, wireModel = target.ref.remoteModel,
            priority = order, channelOrder = target.order,
        ) }
    }

    override suspend fun bind(target: RouteTarget, candidate: RouteCandidate, request: ModelRouteRequest): SourceBinding {
        val instance = repository.instance(target.ref.channelId)?.takeIf { it.isEnabled }
            ?: throw LLMError.ProviderError("Selected API channel is unavailable")
        val config = repository.config.value
        val entry = config.modelEntries.find { it.id == target.legacyEntryId && it.providerInstanceId == instance.id &&
            it.model.id == target.ref.remoteModel }
            ?: throw LLMError.ProviderError("Selected channel model is unavailable")
        val pooled = if (instance.credentialType == ProviderCredential.apiKey) repository.poolKeys(instance.id) else emptyList()
        val key = if (instance.credentialType == ProviderCredential.oauth) existingOAuthCredential(context, instance)
        else if (pooled.isNotEmpty()) pooled.firstOrNull { ProviderKeyGate.fingerprint(it) == candidate.accountId }
            ?: throw LLMError.InvalidApiKey("Selected credential was removed")
        else repository.usableApiKey(instance).orEmpty().also {
            if (instance.credentialType == ProviderCredential.apiKey && ProviderKeyGate.fingerprint(it) != candidate.accountId)
                throw LLMError.InvalidApiKey("Selected credential changed before execution")
        }
        val provider = ProviderFactory.create(instance, key, entry.model, context)
        (provider as? com.openminis.app.provider.anthropic.AnthropicProvider)?.let {
            request.execution.enhancedCache?.let { enabled -> it.enhancedCache = enabled }
        }
        val headers = ProviderHeaderStore.headersFor(instance.id) +
            com.openminis.app.provider.OpenCodeSessionHeader.sessionHeaders(instance.effectiveBaseURL,
                request.execution.sessionId.orEmpty(), ProviderHeaderStore.openCodeSessionEnabled(instance.id))
        return SourceBinding(provider, CallAttribution.capture(provider, entry.id, instance.id,
            request.execution.attribution?.groupId), headers)
    }

    override fun failed(binding: SourceBinding, error: Exception) {
        if (error is LLMError) GroupRoutingState.markRoutingCooldownFor(binding.attribution, error, repository)
    }
}
