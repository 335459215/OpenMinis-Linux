package com.openminis.app.routing

import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.model.ThinkingLevel
import com.openminis.app.gateway.router.RouteCandidate
import com.openminis.app.provider.LLMProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

enum class ModelSourceKind { API, NATIVE_API, MODULE }

/** A reference preserves the channel's ownership; a public model never owns copied channels/accounts. */
data class RouteTargetRef(val sourceId: String, val channelId: String, val remoteModel: String) {
    val stableKey: String get() = listOf(sourceId, channelId, remoteModel).joinToString(":") { "${it.length}:$it" }
}

data class RouteTarget(
    val ref: RouteTargetRef,
    val publicName: String,
    val model: LLMModel,
    val legacyEntryId: String? = null,
    val order: Int = 0,
    val sourcePublicName: String = publicName,
    val available: Boolean = true,
    val supportsTools: Boolean? = null,
    /**
     * [T-model-capability-union] The model exactly as its owner declared it,
     * without the unknown-model stamp. `model` above must stay stamped — it is
     * what a request is built from, and the model layer's "unknown id → assume
     * it can reason" default exists so a silent catalog entry still works. But
     * describing a model ("this name reads PDFs") must not read that default,
     * or every undeclared model claims reasoning. Null means `model` is already
     * declared (the gateway and module adapters build theirs from declarations).
     */
    val declaredModel: LLMModel? = null,
    /** Non-secret request snapshot; it is not a second persisted channel/account configuration. */
    val candidateSnapshot: List<RouteCandidate>? = null,
    val sourceRevision: Long? = null,
)

data class PublicModelChoice(
    val id: String,
    val label: String,
    val model: LLMModel,
    val representativeEntryId: String?,
    val targetCount: Int,
    val supportsTools: Boolean = false,
    val available: Boolean = true,
    /**
     * Every `ModelEntry` behind this row, in catalog order — the same members
     * `targetCount` counts, but by id. [representativeEntryId] is only the one
     * the picker sends with; a model group needs all of them, and a settings
     * screen that recomputed the grouping itself would answer with a different
     * set (and therefore a different row count) than the picker shows.
     *
     * Empty for a deferred/unknown choice, which has no entry behind it yet.
     */
    val memberEntryIds: List<String> = emptyList(),
) {
    /**
     * [T-catalog-readable-name] The readable name to put on screen, when it
     * differs from [label]. [label] is the routing identity (the public name,
     * which for a provider channel is the raw wire id); [model]'s displayName
     * is what the catalog calls the model. A UI that prints `label` shows
     * `baidu/ernie-5.5-flash-preview:free`, while the same model's detail page
     * shows `Baidu: ERNIE-5.5-Flash-Preview (free)`.
     *
     * It is a separate field rather than a rewritten [label] because
     * `ModelFacadeRuntime` matches a transport by `label == provider.model.id`;
     * renaming the identity to fix a caption would break that lookup.
     */
    val displayLabel: String get() = model.displayName.ifBlank { label }
}

data class ModelCatalogState(val revision: Long = 0L, val models: List<PublicModelChoice> = emptyList())
data class ModelExecutionState(val requestId: String, val attemptId: Long, val sessionId: String?,
    val target: RouteTargetRef, val accountId: String, val attribution: CallAttribution, val phase: String)

data class ModelRouteRequest(val execution: RoutingExecutionContext, val publicModelId: String,
    val images: Boolean = false, val tools: Boolean = false, val thinking: ThinkingLevel = ThinkingLevel.OFF)

/** Secret material stays inside the existing source/provider; this value contains only opaque identity. */
class SourceBinding(
    val provider: LLMProvider,
    val attribution: CallAttribution,
    val headers: Map<String, String> = emptyMap(),
    val thinkingOverride: ThinkingLevel? = null,
) {
    override fun toString(): String = "SourceBinding(entry=${attribution.entryId}, credentials=redacted)"
}

interface ModelSourceAdapter {
    val id: String
    val kind: ModelSourceKind get() = ModelSourceKind.API
    val changes: Flow<Unit> get() = emptyFlow()
    suspend fun targets(): List<RouteTarget>
    suspend fun candidates(target: RouteTarget, request: ModelRouteRequest): List<RouteCandidate>
    suspend fun bind(target: RouteTarget, candidate: RouteCandidate, request: ModelRouteRequest): SourceBinding
    fun failed(binding: SourceBinding, error: Exception) {}
}
