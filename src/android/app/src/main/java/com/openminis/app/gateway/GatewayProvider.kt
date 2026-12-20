package com.openminis.app.gateway

import com.openminis.app.data.model.*
import com.openminis.app.gateway.router.*
import com.openminis.app.gateway.store.GatewayRepository
import com.openminis.app.provider.LLMProvider
import com.openminis.app.provider.anthropic.AnthropicProvider
import com.openminis.app.provider.openai.OpenAIProvider
import com.openminis.app.routing.PartialStreamFailure
import com.openminis.app.routing.RoutingExecutionContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.coroutines.coroutineContext

/** Aggregates aliases using request-owned reservations; committed output is never replayed. */
class GatewayProvider(
    private val instance: ProviderInstance,
    private val repository: GatewayRepository,
    private val router: Router,
    override var model: LLMModel = LLMModel(id = "", displayName = "Gateway", provider = "gateway"),
    private val underlyingFactory: (protocol: String, apiKey: String, baseUrl: String, model: String) -> LLMProvider =
        Companion::defaultUnderlyingFactory,
) : LLMProvider {
    override val name: String = instance.label.ifBlank { "Gateway" }
    override val capabilities: com.openminis.app.provider.api.ProviderCapabilities
        get() = com.openminis.app.provider.api.ProviderCapabilities(
            streaming = true, images = model.hasImageInput, tools = false,
            thinking = model.supportsReasoning == true, models = false,
        )

    override suspend fun sendMessageClamped(
        messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int, temperature: Double?,
        imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>,
        thinkingLevel: ThinkingLevel, extraHeaders: Map<String, String>,
    ): LLMResponse = withCandidate(extraHeaders, imageParts.isNotEmpty(), tools.isNotEmpty(), thinkingLevel) { prepared ->
        prepared.provider.sendMessageClamped(messages, systemPrompt, maxTokens, temperature,
            imageParts, tools, prepared.thinking, prepared.headers)
    }

    override fun streamMessageClamped(
        messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int, temperature: Double?,
        imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>, thinkingLevel: ThinkingLevel,
        systemStablePrefixLen: Int, extraHeaders: Map<String, String>,
    ): Flow<LLMStreamChunk> = flow {
        val alias = model.id
        val execution = coroutineContext[RoutingExecutionContext] ?: RoutingExecutionContext()
        val candidates = repository.candidatesFor(alias)
        val tried = HashSet<String>()
        val failures = ArrayList<String>()
        while (true) {
            coroutineContext.ensureActive()
            if (!execution.claimAttempt()) throw aggregateError(alias, failures + "request attempt/deadline budget exhausted")
            val lease = router.tryAcquire(stickyKey(alias, execution), candidates, tried)
                ?: throw aggregateError(alias, failures)
            val candidate = lease.candidate
            var prepared = false
            var committed = false
            try {
                withTimeout((execution.deadlineAtMs - System.currentTimeMillis()).coerceAtLeast(1L)) {
                    val upstream = buildProvider(candidate, extraHeaders, imageParts.isNotEmpty(), tools.isNotEmpty(), thinkingLevel)
                    prepared = true
                    upstream.provider.streamMessageClamped(messages, systemPrompt, maxTokens, temperature,
                        imageParts, tools, upstream.thinking, systemStablePrefixLen, upstream.headers).collect { chunk ->
                        if (commitsOutput(chunk)) committed = true
                        emit(chunk)
                    }
                }
                router.markSuccess(lease)
                return@flow
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val verdict = if (prepared) classify(error, committed) else UpstreamVerdict.Fatal
                router.markFailure(lease, verdict)
                if (committed) throw PartialStreamFailure(error)
                tried.add(candidate.accountId)
                failures.add(failureSummary(candidate, verdict, error))
            } finally {
                router.release(lease)
            }
        }
    }

    private data class PreparedProvider(val provider: LLMProvider, val headers: Map<String, String>, val thinking: ThinkingLevel)

    private suspend fun <T> withCandidate(
        extraHeaders: Map<String, String>, images: Boolean, tools: Boolean, thinking: ThinkingLevel,
        block: suspend (PreparedProvider) -> T,
    ): T {
        val alias = model.id
        val execution = coroutineContext[RoutingExecutionContext] ?: RoutingExecutionContext()
        val candidates = repository.candidatesFor(alias)
        val tried = HashSet<String>()
        val failures = ArrayList<String>()
        while (true) {
            coroutineContext.ensureActive()
            if (!execution.claimAttempt()) throw aggregateError(alias, failures + "request attempt/deadline budget exhausted")
            val lease = router.tryAcquire(stickyKey(alias, execution), candidates, tried)
                ?: throw aggregateError(alias, failures)
            var prepared = false
            try {
                val result = withTimeout((execution.deadlineAtMs - System.currentTimeMillis()).coerceAtLeast(1L)) {
                    val upstream = buildProvider(lease.candidate, extraHeaders, images, tools, thinking)
                    prepared = true
                    block(upstream)
                }
                router.markSuccess(lease)
                return result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val verdict = if (prepared) classify(error, false) else UpstreamVerdict.Fatal
                router.markFailure(lease, verdict)
                tried.add(lease.candidate.accountId)
                failures.add(failureSummary(lease.candidate, verdict, error))
            } finally {
                router.release(lease)
            }
        }
    }

    private suspend fun buildProvider(candidate: RouteCandidate, callerHeaders: Map<String, String>,
        images: Boolean, tools: Boolean, thinking: ThinkingLevel): PreparedProvider {
        val effectiveThinking = GatewayCandidatePolicy.thinking(candidate.reasoning, thinking)
        GatewayCandidatePolicy.validate(candidate, images, tools, effectiveThinking)
        val connection = candidate.connection ?: repository.channelById(candidate.channelId)
            ?.takeIf { it.enabled == 1 }?.let { RouteConnection(it.protocol,
                it.baseUrl.trimEnd('/') + it.urlSuffix, it.headersJson) }
            ?: throw LLMError.ProviderError("gateway channel is unavailable")
        val apiKey = repository.apiKey(candidate.accountId)
            ?: throw LLMError.InvalidApiKey("no credential stored for gateway account")
        val headers = mergeHeaders(connection.headersJson, callerHeaders)
        return PreparedProvider(underlyingFactory(connection.protocol, apiKey, connection.baseUrl, candidate.wireModel), headers, effectiveThinking)
    }

    private fun stickyKey(alias: String, execution: RoutingExecutionContext): String? =
        execution.sessionId?.takeIf { it.isNotBlank() }?.let { "gateway:${instance.id}:$alias:$it" }

    companion object {
        fun defaultUnderlyingFactory(protocol: String, apiKey: String, baseUrl: String, model: String): LLMProvider {
            val wireModel = LLMModel(id = model, displayName = model, provider = protocol)
            return when (protocol) {
                "anthropic" -> AnthropicProvider(apiKey, wireModel, baseUrl)
                else -> OpenAIProvider(apiKey = apiKey, model = wireModel, basePath = baseUrl)
            }
        }

        fun commitsOutput(chunk: LLMStreamChunk): Boolean = when (chunk) {
            is LLMStreamChunk.Text -> chunk.text.isNotEmpty()
            is LLMStreamChunk.ThinkingDelta -> chunk.text.isNotEmpty()
            is LLMStreamChunk.ReasoningContent -> chunk.content.isNotEmpty()
            is LLMStreamChunk.ToolUseStart, is LLMStreamChunk.ToolInputDelta,
            is LLMStreamChunk.ToolCallComplete, is LLMStreamChunk.MediaAttachment -> true
            else -> false
        }

        /** Caller wins for public headers, case-insensitively; credentials belong to the selected account. */
        fun mergeHeaders(channelJson: String, caller: Map<String, String>): Map<String, String> {
            val merged = java.util.TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
            val blocked = setOf("authorization", "proxy-authorization", "x-api-key", "api-key")
            fun add(name: String, value: String) {
                if (name.lowercase(java.util.Locale.ROOT) !in blocked && name.isNotBlank() &&
                    '\r' !in name && '\n' !in name && '\r' !in value && '\n' !in value) merged[name] = value
            }
            if (channelJson.isNotBlank()) {
                val json = JSONObject(channelJson)
                json.keys().forEach { key -> add(key, json.getString(key)) }
            }
            caller.forEach(::add)
            return merged.toMap()
        }

        fun classify(error: Throwable, emitted: Boolean): UpstreamVerdict {
            if (error is CancellationException) throw error
            if (emitted) return UpstreamVerdict.StreamBroken
            return when (error) {
                is LLMError.RateLimited -> UpstreamVerdict.RateLimited(error.retryAfterSeconds?.let {
                    System.currentTimeMillis() + it.coerceAtLeast(0) * 1000L
                })
                is LLMError.InvalidApiKey -> UpstreamVerdict.Fatal
                else -> UpstreamVerdict.Retryable
            }
        }

        fun aggregateError(alias: String, failures: List<String>): LLMError = LLMError.ProviderError(
            "All gateway candidates failed for \"$alias\" — " + failures.ifEmpty {
                listOf("no routeable candidate (disabled, cooling, or at concurrency capacity)")
            }.joinToString("; "))

        fun verdictLabel(verdict: UpstreamVerdict): String = when (verdict) {
            is UpstreamVerdict.RateLimited -> "rate-limited"
            UpstreamVerdict.Retryable -> "retryable"
            UpstreamVerdict.Fatal -> "fatal(config/auth)"
            UpstreamVerdict.StreamBroken -> "stream-broken"
        }

        /**
         * Stable diagnostic kind for a provider error. R8 renames classes in
         * release builds (LLMError.TransientError surfaces as "x"), so our own
         * error types must never be named via reflection in user-facing text.
         */
        fun errorLabel(error: Throwable): String = when (error) {
            is LLMError.InvalidApiKey -> "InvalidApiKey"
            is LLMError.NetworkError -> "NetworkError"
            is LLMError.Timeout -> "Timeout"
            is LLMError.ProviderError -> "ProviderError"
            is LLMError.DecodingError -> "DecodingError"
            is LLMError.RateLimited -> "RateLimited"
            is LLMError.ContextLengthExceeded -> "ContextLengthExceeded"
            is LLMError.ContentFiltered -> "ContentFiltered"
            is LLMError.TransientError -> "TransientError"
            is LLMError.Cancelled -> "Cancelled"
            is LLMError.Unknown -> "Unknown"
            else -> error.javaClass.simpleName
        }

        private fun failureSummary(candidate: RouteCandidate, verdict: UpstreamVerdict, error: Throwable): String {
            // Upstream messages can contain URLs, credentials or response bodies. Only the kind is diagnostic here.
            return "${candidate.accountId}@${verdictLabel(verdict)}: ${errorLabel(error)}"
        }
    }
}
