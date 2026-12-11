package com.openminis.app.routing

import com.openminis.app.data.model.LLMError
import com.openminis.app.gateway.GatewayProvider
import com.openminis.app.gateway.router.RouteCandidate
import com.openminis.app.gateway.router.Router
import com.openminis.app.gateway.router.UpstreamVerdict
import com.openminis.app.provider.LLMProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.coroutineContext

enum class ModelOperation { IMAGE_GENERATION, IMAGE_EDIT, VIDEO_GENERATION, RAW_REQUEST }
class RoutedOperationResult<T>(val value: T)

/** Non-idempotent media/raw operations reserve exactly once and are never automatically replayed. */
internal suspend fun <T> executeOwnedOperation(router: Router, candidate: RouteCandidate,
    execution: RoutingExecutionContext, classifyResult: (T) -> UpstreamVerdict? = { null }, block: suspend () -> T): T {
    if (!execution.claimAttempt()) throw LLMError.ProviderError("Operation request budget exhausted")
    val lease = router.tryAcquire(null, listOf(candidate))
        ?: throw LLMError.ProviderError("Selected channel/account is unavailable or at capacity")
    try {
        val result = withTimeout((execution.deadlineAtMs - System.currentTimeMillis()).coerceAtLeast(1L)) {
            withContext(RoutingBypass) { block() }
        }
        val failure = classifyResult(result)
        if (failure == null) router.markSuccess(lease) else router.markFailure(lease, failure)
        return result
    } catch (cancelled: CancellationException) { throw cancelled
    } catch (error: Exception) {
        router.markFailure(lease, GatewayProvider.classify(error, false))
        throw error
    } finally { router.release(lease) }
}

suspend fun <T> routeTransportOperation(provider: LLMProvider, operation: ModelOperation,
    classifyResult: (T) -> UpstreamVerdict? = { null }, block: suspend () -> T): RoutedOperationResult<T>? {
    if (coroutineContext[RoutingBypass.Key] != null) return null
    val owner = ModelFacadeRuntime.operationOwner(provider) ?: return null
    val fingerprint = ModelFacadeRuntime.stableAccountRef(owner.first, provider.credentialGateKey.substringAfter('|', "anon"))
    val candidate = RouteCandidate("provider:${owner.first}:$fingerprint", owner.first, provider.model.id, 0, 0)
    val execution = coroutineContext[RoutingExecutionContext] ?: RoutingExecutionContext()
    return RoutedOperationResult(executeOwnedOperation(owner.second, candidate, execution, classifyResult, block))
}

internal suspend fun <T> ModelFacade.executeMedia(publicModelId: String, operation: ModelOperation,
    block: suspend (LLMProvider) -> T): T {
    if (targets(publicModelId).isEmpty()) refresh()
    val execution = coroutineContext[RoutingExecutionContext] ?: RoutingExecutionContext()
    val request = ModelRouteRequest(execution, publicModelId)
    for (target in targets(publicModelId).filter { it.available }) {
        val source = source(target.ref.sourceId)
        if (source.kind == ModelSourceKind.MODULE) continue // no generic media endpoint is implied by module chat support
        for (candidate in source.candidates(target, request)) {
            val bound = try { source.bind(target, candidate, request) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { continue }
            val routed = candidate.copy(accountId = "${target.ref.sourceId}:${target.ref.channelId}:${candidate.accountId}")
            return executeOwnedOperation(router, routed, execution) { block(bound.provider) }
        }
    }
    throw LLMError.ProviderError("Selected public model has no available native ${operation.name.lowercase()} target")
}
