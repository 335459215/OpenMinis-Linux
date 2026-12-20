package com.openminis.app.routing

import com.openminis.app.data.model.*
import com.openminis.app.gateway.GatewayProvider
import com.openminis.app.gateway.router.RouteCandidate
import com.openminis.app.gateway.router.UpstreamVerdict
import com.openminis.app.provider.LLMProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.coroutineContext

/** Public model executor. It stores no channel credentials or mutable last-picked account. */
internal class FacadeModelProvider(private val facade: ModelFacade, private val choice: PublicModelChoice) : LLMProvider, RoutedStreamSemantics {
    override val name: String = choice.label
    override var model: LLMModel = choice.model
    override val streamTextIsMonolithic: Boolean get() = false
    private val streamFormats = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    override fun textIsMonolithic(sessionId: String): Boolean = streamFormats[sessionId] ?: false
    override val capabilities: com.openminis.app.provider.api.ProviderCapabilities
        get() = com.openminis.app.provider.api.ProviderCapabilities(streaming = true,
            images = model.hasImageInput, tools = choice.supportsTools, thinking = model.supportsReasoning == true, models = false)
    // The selected source owns masking, middleware, token clamping and call gates exactly once.
    override suspend fun sendMessage(messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int,
        temperature: Double?, imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>,
        thinkingLevel: ThinkingLevel, extraHeaders: Map<String,String>) = sendMessageClamped(
            messages, systemPrompt, maxTokens, temperature, imageParts, tools, thinkingLevel, extraHeaders)
    override fun streamMessage(messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int,
        temperature: Double?, imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>,
        thinkingLevel: ThinkingLevel, systemStablePrefixLen: Int, extraHeaders: Map<String,String>) = streamMessageClamped(
            messages, systemPrompt, maxTokens, temperature, imageParts, tools, thinkingLevel, systemStablePrefixLen, extraHeaders)
    override suspend fun generateImage(prompt: String, n: Int, size: String?, quality: String?): LLMResponse =
        facade.executeMedia(choice.id, ModelOperation.IMAGE_GENERATION) { it.generateImage(prompt, n, size, quality) }
    override suspend fun generateVideo(prompt: String): LLMResponse =
        facade.executeMedia(choice.id, ModelOperation.VIDEO_GENERATION) { it.generateVideo(prompt) }
    private data class Candidate(val target: RouteTarget, val source: ModelSourceAdapter, val original: RouteCandidate,
        val routed: RouteCandidate)

    private suspend fun candidates(request: ModelRouteRequest, images: Boolean): List<Candidate> {
        if (facade.targets(choice.id).isEmpty()) facade.refresh()
        return facade.targets(choice.id).filter { it.available && (!images || it.model.hasImageInput) &&
            (!request.tools || it.supportsTools != false) &&
            (!request.thinking.isEnabled || it.model.supportsReasoning != false) }.flatMap { target ->
            val source = facade.source(target.ref.sourceId)
            source.candidates(target, request).map { candidate -> Candidate(target, source, candidate,
                candidate.copy(accountId = "${target.ref.sourceId}:${target.ref.channelId}:${candidate.accountId}")) }
        }
    }

    override suspend fun sendMessageClamped(messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int,
        temperature: Double?, imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>,
        thinkingLevel: ThinkingLevel, extraHeaders: Map<String,String>): LLMResponse {
        val execution = coroutineContext[RoutingExecutionContext] ?: RoutingExecutionContext()
        val request = ModelRouteRequest(execution, choice.id, imageParts.isNotEmpty(), tools.isNotEmpty(), thinkingLevel)
        val candidates = candidates(request, imageParts.isNotEmpty())
        val tried = HashSet<String>()
        val failures = ArrayList<String>()
        while (true) {
            coroutineContext.ensureActive()
            if (!execution.claimAttempt()) throw GatewayProvider.aggregateError(choice.label, failures + "request budget exhausted")
            val lease = facade.router.tryAcquire(sticky(execution), candidates.map { it.routed }, tried)
                ?: throw GatewayProvider.aggregateError(choice.label, failures)
            val candidate = candidates.first { it.routed == lease.candidate }
            var binding: SourceBinding? = null
            try {
                val response = withTimeout((execution.deadlineAtMs - System.currentTimeMillis()).coerceAtLeast(1L)) {
                    val actual = candidate.source.bind(candidate.target, candidate.original, request).also { binding = it }
                    facade.record(execution, lease.token, candidate.target.ref, candidate.original.accountId, actual.attribution, "running")
                    if (candidate.source.kind == ModelSourceKind.MODULE) actual.provider.sendMessageClamped(
                        messages, systemPrompt, maxTokens, temperature, imageParts, tools,
                        actual.thinkingOverride ?: thinkingLevel, actual.headers)
                    else withContext(RoutingBypass) { actual.provider.sendMessage(messages, systemPrompt, maxTokens, temperature, imageParts, tools,
                        actual.thinkingOverride ?: thinkingLevel, headers(actual, extraHeaders, request)) }
                }
                facade.router.markSuccess(lease)
                binding?.let { facade.record(execution, lease.token, candidate.target.ref, candidate.original.accountId, it.attribution, "succeeded") }
                return response
            } catch (cancelled: CancellationException) {
                binding?.let { facade.record(execution, lease.token, candidate.target.ref, candidate.original.accountId, it.attribution, "cancelled") }
                throw cancelled
            } catch (error: Exception) {
                binding?.let { facade.record(execution, lease.token, candidate.target.ref, candidate.original.accountId, it.attribution, "failed") }
                binding?.let { candidate.source.failed(it, error) }
                val verdict = if (binding == null) UpstreamVerdict.Fatal else GatewayProvider.classify(error, false)
                facade.router.markFailure(lease, verdict)
                failures.add("${candidate.target.ref.channelId}@${GatewayProvider.verdictLabel(verdict)}: ${GatewayProvider.errorLabel(error)}")
                tried.add(lease.candidate.accountId)
            } finally { facade.router.release(lease) }
        }
    }

    override fun streamMessageClamped(messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int,
        temperature: Double?, imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>,
        thinkingLevel: ThinkingLevel, systemStablePrefixLen: Int, extraHeaders: Map<String,String>): Flow<LLMStreamChunk> = flow {
        val execution = coroutineContext[RoutingExecutionContext] ?: RoutingExecutionContext()
        val request = ModelRouteRequest(execution, choice.id, imageParts.isNotEmpty(), tools.isNotEmpty(), thinkingLevel)
        val candidates = candidates(request, imageParts.isNotEmpty())
        val tried = HashSet<String>()
        val failures = ArrayList<String>()
        while (true) {
            coroutineContext.ensureActive()
            if (!execution.claimAttempt()) throw GatewayProvider.aggregateError(choice.label, failures + "request budget exhausted")
            val lease = facade.router.tryAcquire(sticky(execution), candidates.map { it.routed }, tried)
                ?: throw GatewayProvider.aggregateError(choice.label, failures)
            val candidate = candidates.first { it.routed == lease.candidate }
            var binding: SourceBinding? = null
            var committed = false
            try {
                withTimeout((execution.deadlineAtMs - System.currentTimeMillis()).coerceAtLeast(1L)) {
                    val actual = candidate.source.bind(candidate.target, candidate.original, request).also { binding = it }
                    facade.record(execution, lease.token, candidate.target.ref, candidate.original.accountId, actual.attribution, "running")
                    execution.sessionId?.let { session ->
                        if (streamFormats.size >= 32 && !streamFormats.containsKey(session)) streamFormats.keys.firstOrNull()?.let(streamFormats::remove)
                        streamFormats[session] = actual.provider.streamTextIsMonolithic
                    }
                    val stream = if (candidate.source.kind == ModelSourceKind.MODULE) actual.provider.streamMessageClamped(
                        messages, systemPrompt, maxTokens, temperature, imageParts, tools,
                        actual.thinkingOverride ?: thinkingLevel, systemStablePrefixLen, actual.headers)
                    else actual.provider.streamMessage(messages, systemPrompt, maxTokens, temperature, imageParts, tools,
                        actual.thinkingOverride ?: thinkingLevel, systemStablePrefixLen, headers(actual, extraHeaders, request))
                    stream.flowOn(RoutingBypass).collect { chunk ->
                        if (GatewayProvider.commitsOutput(chunk)) committed = true
                        emit(chunk)
                    }
                }
                facade.router.markSuccess(lease)
                binding?.let { facade.record(execution, lease.token, candidate.target.ref, candidate.original.accountId, it.attribution, "succeeded") }
                return@flow
            } catch (cancelled: CancellationException) {
                binding?.let { facade.record(execution, lease.token, candidate.target.ref, candidate.original.accountId, it.attribution, "cancelled") }
                throw cancelled
            } catch (error: Exception) {
                binding?.let { facade.record(execution, lease.token, candidate.target.ref, candidate.original.accountId, it.attribution, "failed") }
                binding?.let { candidate.source.failed(it, error) }
                val verdict = if (binding == null) UpstreamVerdict.Fatal else GatewayProvider.classify(error, committed)
                facade.router.markFailure(lease, verdict)
                if (committed || error is PartialStreamFailure) throw PartialStreamFailure(error)
                failures.add("${candidate.target.ref.channelId}@${GatewayProvider.verdictLabel(verdict)}: ${GatewayProvider.errorLabel(error)}")
                tried.add(lease.candidate.accountId)
            } finally { facade.router.release(lease) }
        }
    }

    private fun sticky(execution: RoutingExecutionContext) = execution.sessionId?.let { "${choice.id}:$it" }

    private suspend fun headers(binding: SourceBinding, caller: Map<String,String>, request: ModelRouteRequest): Map<String,String> =
        mergeApiRouteHeaders(binding.headers, caller, binding.attribution.instanceId,
            coroutineContext[CallerHeaderOwner]?.attribution?.instanceId
                ?: request.execution.attribution?.instanceId)
}
