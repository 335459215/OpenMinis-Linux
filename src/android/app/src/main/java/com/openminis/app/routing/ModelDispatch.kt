package com.openminis.app.routing

import com.openminis.app.data.model.*
import com.openminis.app.provider.LLMProvider
import com.openminis.app.provider.SamplingIdentity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/** A source owns transport execution. Its already selected provider must not re-enter the public router. */
object RoutingBypass : AbstractCoroutineContextElement(Key) {
    object Key : CoroutineContext.Key<RoutingBypass>
}

/** Origin of the per-call headers, separate from the request's budget and final route. */
internal class CallerHeaderOwner(val attribution: CallAttribution?) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<CallerHeaderOwner>
}

/** Freeze the concrete source before dispatching through a public model facade. */
internal fun LLMProvider.frozenSourceAttribution(existing: CallAttribution?): CallAttribution? {
    val instanceId = SamplingIdentity.of(this).takeIf(String::isNotBlank) ?: return null
    val captured = CallAttribution.capture(this, null, instanceId, existing?.groupId)
    return existing?.takeIf {
        it.instanceId == instanceId && it.credentialFingerprint == captured.credentialFingerprint
    } ?: captured
}

private fun LLMProvider.callerHeaderOwner(existing: CallAttribution?) =
    CallerHeaderOwner(frozenSourceAttribution(existing))

/** Injection seam for a deterministic transport/router integration test; production uses the runtime registry. */
internal object ModelDispatchTestHook {
    @Volatile var resolver: (suspend (LLMProvider) -> LLMProvider?)? = null
}

private suspend fun resolveModelDispatch(provider: LLMProvider): LLMProvider? {
    val testResolver = ModelDispatchTestHook.resolver
    return if (testResolver != null) testResolver(provider) else ModelFacadeRuntime.forTransport(provider)
}

/** Captures one call without exposing prompt or credentials through a generated toString. */
class ModelCall(
    val messages: List<LLMMessage>, val systemPrompt: String?, val maxTokens: Int, val temperature: Double?,
    val imageParts: List<LLMMessage.ImagePart>, val tools: List<AgentToolDefinition>, val thinking: ThinkingLevel,
    val headers: Map<String,String>, val stablePrefixLen: Int = -1,
) {
    override fun toString(): String = "ModelCall(messages=${messages.size}, tools=${tools.size}, content=redacted)"
    suspend fun send(provider: LLMProvider) = provider.sendMessage(messages, systemPrompt, maxTokens, temperature,
        imageParts, tools, thinking, headers)
    fun stream(provider: LLMProvider) = provider.streamMessage(messages, systemPrompt, maxTokens, temperature,
        imageParts, tools, thinking, stablePrefixLen, headers)
}

suspend fun routeModelSend(provider: LLMProvider, call: ModelCall): LLMResponse? {
    if (coroutineContext[RoutingBypass.Key] != null) return null
    val routed = resolveModelDispatch(provider) ?: return null
    val existing = coroutineContext[RoutingExecutionContext]?.attribution
    return withContext(provider.callerHeaderOwner(existing)) { call.send(routed) }
}

fun routeModelStream(provider: LLMProvider, call: ModelCall, direct: () -> Flow<LLMStreamChunk>): Flow<LLMStreamChunk> {
    if (ModelDispatchTestHook.resolver == null && !ModelFacadeRuntime.knowsTransport(provider)) return direct()
    return channelFlow {
        val routed = if (coroutineContext[RoutingBypass.Key] == null) resolveModelDispatch(provider) else null
        if (routed == null) direct().collect { send(it) }
        else {
            val existing = coroutineContext[RoutingExecutionContext]?.attribution
            withContext(provider.callerHeaderOwner(existing)) { call.stream(routed).collect { send(it) } }
        }
    }
}
