package com.openminis.app.routing

import com.openminis.app.gateway.router.RouteCandidate
import com.openminis.app.provider.ProviderKeyGate
import kotlin.coroutines.coroutineContext

/** Voice keeps vendor HTTP/WebSocket serializers and compound credentials in their existing owner. */
suspend fun <T> routeVoiceOperation(providerId: String, credential: String?, model: String,
    block: suspend () -> T): RoutedOperationResult<T>? {
    if (coroutineContext[RoutingBypass.Key] != null) return null
    val owner = ModelFacadeRuntime.operationOwnerById(providerId) ?: return null
    val account = ModelFacadeRuntime.stableAccountRef(providerId, ProviderKeyGate.fingerprint(credential))
    val candidate = RouteCandidate("provider:$providerId:$account", providerId, model, 0, 0)
    val execution = coroutineContext[RoutingExecutionContext] ?: RoutingExecutionContext()
    return RoutedOperationResult(executeOwnedOperation(owner.second, candidate, execution, block = block))
}

suspend fun <T> runVoiceOperation(provider: com.openminis.app.provider.voice.VoiceProvider, model: String,
    block: suspend () -> T): T = routeVoiceOperation(provider.providerId, provider.apiKey, model, block)?.value ?: block()
