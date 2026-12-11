package com.openminis.app.ui.chat

import com.openminis.app.provider.LLMProvider
import com.openminis.app.routing.CallAttribution
import com.openminis.app.routing.RoutingExecutionContext
import com.openminis.app.data.model.LLMError
import com.openminis.app.data.GroupRoutingState

/** Called at selection/attempt boundaries, never from a failure using the current UI selection. */
internal fun ChatViewModel.captureRouteAttribution(
    provider: LLMProvider,
    entryId: String?,
    groupId: String?,
): CallAttribution {
    val entry = entryId?.let { id -> providerRepository.config.value.modelEntries.find { it.id == id } }
    return CallAttribution.capture(provider, entryId, entry?.providerInstanceId, groupId)
}

internal suspend fun ChatViewModel.initialRouteAttribution(provider: LLMProvider): CallAttribution =
    kotlin.coroutines.coroutineContext[RoutingExecutionContext]?.attribution
        ?: captureRouteAttribution(provider, _activeEntryId.value, _selectedGroupId.value)

internal fun ChatViewModel.routeAttemptContext(sessionId: String, attribution: CallAttribution) =
    RoutingExecutionContext(sessionId = sessionId, attribution = attribution, enhancedCache = _enhancedCacheEnabled.value)

internal fun ChatViewModel.coolRouteAttempt(attribution: CallAttribution, error: Throwable) {
    (error as? LLMError)?.let { GroupRoutingState.markRoutingCooldownFor(attribution, it, providerRepository) }
}

internal fun ChatViewModel.routeFirstEventTimeoutMs(attribution: CallAttribution, provider: LLMProvider): Long =
    GroupRoutingState.resolveFirstEventTimeoutMs(providerRepository, attribution.groupId,
        provider.clampThinkingLevel(_thinkingLevel.value).isEnabled)
