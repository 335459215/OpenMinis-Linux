package com.openminis.app.routing

import com.openminis.app.data.model.LLMError
import com.openminis.app.data.model.LLMModel
import com.openminis.app.gateway.router.Router
import com.openminis.app.provider.DeclaredCapabilities
import com.openminis.app.provider.LLMProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest

/** One service entry; independent sources retain their own channel, account and credential ownership. */
class ModelFacade(adapters: List<ModelSourceAdapter>, internal val router: Router = Router(),
    private val aliases: ModelAliasStore = MemoryModelAliasStore()) {
    private val lock = Any()
    private val refreshMutex = Mutex()
    private val sources = LinkedHashMap<String, ModelSourceAdapter>().apply {
        adapters.forEach { require(put(it.id, it) == null) { "duplicate model source" } }
    }
    private var routes = emptyMap<String, List<RouteTarget>>()
    private var entryRoutes = emptyMap<String, String>()
    private var selectedBySession = emptyMap<String, String>()
    private val lastGood = HashMap<String, List<RouteTarget>>()
    private val _catalog = MutableStateFlow(ModelCatalogState())
    val catalog: StateFlow<ModelCatalogState> = _catalog.asStateFlow()
    private val _execution = MutableStateFlow<ModelExecutionState?>(null)
    val execution: StateFlow<ModelExecutionState?> = _execution.asStateFlow()
    internal fun record(execution: RoutingExecutionContext, token: Long, target: RouteTargetRef,
        accountId: String, attribution: CallAttribution, phase: String) {
        _execution.value = ModelExecutionState(execution.requestId, token, execution.sessionId, target, accountId, attribution, phase)
    }

    fun register(adapter: ModelSourceAdapter) = synchronized(lock) {
        require(sources[adapter.id] == null || sources[adapter.id] === adapter) { "model source already registered" }
        sources[adapter.id] = adapter
    }

    suspend fun refresh() = refreshMutex.withLock {
        val adapters = synchronized(lock) { sources.values.toList() }
        val targets = adapters.flatMap { adapter ->
            try {
                adapter.targets().also { rows ->
                    require(rows.all { it.ref.sourceId == adapter.id }) { "source identity mismatch" }
                    lastGood[adapter.id] = rows.toList()
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { lastGood[adapter.id].orEmpty().map { it.copy(available = false) } }
        }.map { target -> aliases.alias(target.ref)?.let { target.copy(publicName = it) } ?: target }
        val identity = HashSet<Pair<RouteTargetRef, String>>()
        val names = HashSet<Triple<String, String, String>>()
        targets.forEach { target ->
            require(target.publicName.isNotBlank() && target.ref.remoteModel.isNotBlank()) { "model name is empty" }
            require(identity.add(target.ref to target.publicName)) { "duplicate model in one channel" }
            require(names.add(Triple(target.ref.sourceId, target.ref.channelId, target.publicName))) {
                "public model name must be unique within one channel"
            }
        }
        val grouped = targets.sortedWith(compareBy({ it.order }, { it.ref.stableKey })).groupBy { publicId(it.publicName) }
        val entries = HashMap<String, String>()
        val choices = grouped.map { (id, members) ->
            members.forEach { target -> target.legacyEntryId?.let { entries[it] = id } }
            val first = members.first()
            // [T-model-capability-union] The merged row describes what this public
            // name accepts, and it used to answer that with a two-value guess:
            // `if (any channel takes images) text+image else text`. Two things were
            // wrong with it. Any pdf / audio / video capability was dropped, so a
            // model that reads PDFs advertised itself as text-only in the picker and
            // through ProviderCapabilities. And it read `it.model`, which carries the
            // unknown-model stamp (applyUnrecognizedModelDefaults fills an undeclared
            // supportsReasoning with TRUE), so "supports reasoning" came out true for
            // essentially every model — the toggle was offered for models that never
            // claimed it.
            //
            // So: read declarations only. When no channel states a capability, the
            // merged row leaves it unstated rather than repeating the stamp. That is
            // safe for sending — OpenAIRequestBodies reads `supportsReasoning ?: true`
            // and LLMProvider clamping treats null as "not forbidden" — and it is the
            // only honest answer for a description.
            //
            // Per-request gating is unchanged: FacadeModelProvider still filters
            // candidates on each target's own model before binding.
            val declared = DeclaredCapabilities.union(members.map { it.declaredModel ?: it.model })
            // [T-catalog-readable-name] `label` stays the public name — it is the
            // routing identity, and ModelFacadeRuntime looks a transport back up
            // by matching it against `provider.model.id`. The DISPLAY name is a
            // different thing: the provider adapter's public name is the raw wire
            // id (`baidu/ernie-5.5-flash-preview:free`) while the model layer's
            // displayName is the catalog's readable one. Overwriting displayName
            // with the public name made every merged row print its id, and the
            // same model read differently here and on its detail page.
            //
            // The declared name wins over the stamped one for the same reason the
            // capability union reads declarations: the stamp exists to make an
            // unknown model usable, not to describe it.
            val displayName = (first.declaredModel ?: first.model).displayName.ifBlank { first.publicName }
            PublicModelChoice(id, first.publicName, first.model.copy(id = first.publicName,
                displayName = displayName,
                inputModalities = declared.inputModalities,
                outputModalities = declared.outputModalities,
                supportsReasoning = declared.supportsReasoning),
                members.firstNotNullOfOrNull { it.legacyEntryId }, members.size,
                supportsTools = members.any { it.available && it.supportsTools == true },
                available = members.any { it.available },
                memberEntryIds = members.mapNotNull { it.legacyEntryId })
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        synchronized(lock) {
            routes = grouped
            entryRoutes = entries
            _catalog.value = ModelCatalogState(_catalog.value.revision + 1, choices)
        }
    }

    fun publicModelIdForEntry(entryId: String?): String? = synchronized(lock) {
        if (entryId == null) null else if (entryId.startsWith(ENTRY_PREFIX))
            entryId.removePrefix(ENTRY_PREFIX).takeIf { it.startsWith("model:") } else entryRoutes[entryId]
    }

    /** Same-channel uniqueness is checked before persisting a mapping; different channels may share it. */
    suspend fun mapAlias(target: RouteTargetRef, alias: String?) {
        val value = alias?.trim()?.takeIf { it.isNotEmpty() }
        synchronized(lock) {
            val all = routes.values.flatten()
            val own = all.filter { it.ref == target }
            require(own.size == 1) { "edit multiple channel mappings in their owning source" }
            val effective = value ?: own.single().sourcePublicName
            require(all.none { it.ref != target && it.ref.sourceId == target.sourceId &&
                it.ref.channelId == target.channelId && (aliases.alias(it.ref) ?: it.publicName) == effective }) {
                "public model name already exists in this channel"
            }
            aliases.put(target, value)
        }
        refresh()
    }

    fun targetReferences(publicModelId: String): List<RouteTargetRef> = targets(publicModelId).map { it.ref }

    fun select(sessionId: String, publicModelId: String) = synchronized(lock) {
        require(publicModelId in routes) { "public model is unavailable" }
        selectedBySession = selectedBySession + (sessionId to publicModelId)
    }

    fun selectedModelId(sessionId: String, legacyEntryId: String?): String? = synchronized(lock) {
        selectedBySession[sessionId] ?: publicModelIdForEntry(legacyEntryId)
    }

    fun restoreSelection(sessionId: String, publicModelId: String) = synchronized(lock) {
        require(publicModelId.startsWith("model:"))
        selectedBySession = selectedBySession + (sessionId to publicModelId)
    }

    fun providerOrDeferred(publicModelId: String, displayModel: LLMModel): LLMProvider =
        _catalog.value.models.find { it.id == publicModelId }?.let { provider(it.id) }
            ?: FacadeModelProvider(this, PublicModelChoice(publicModelId, displayModel.displayName, displayModel, null, 0, available = false))

    fun provider(publicModelId: String): LLMProvider {
        val choice = _catalog.value.models.find { it.id == publicModelId }
            ?: throw LLMError.ProviderError("Selected public model is unavailable")
        return FacadeModelProvider(this, choice)
    }

    fun providerForEntry(entryId: String?): LLMProvider? = publicModelIdForEntry(entryId)?.let(::provider)
    internal fun targets(id: String): List<RouteTarget> = synchronized(lock) { routes[id].orEmpty().toList() }
    internal fun source(id: String): ModelSourceAdapter = synchronized(lock) { sources[id] }
        ?: throw LLMError.ProviderError("Model source is unavailable")

    fun publicModelIdForTarget(source: String, channelId: String, remoteModel: String): String? = synchronized(lock) {
        routes.entries.firstOrNull { (_, targets) -> targets.any {
            it.ref.sourceId == source && it.ref.channelId == channelId && it.ref.remoteModel == remoteModel
        } }?.key
    }

    companion object {
        const val ENTRY_PREFIX = "public-model:"
        fun publicId(name: String): String = "model:" + MessageDigest.getInstance("SHA-256")
            .digest(name.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}
