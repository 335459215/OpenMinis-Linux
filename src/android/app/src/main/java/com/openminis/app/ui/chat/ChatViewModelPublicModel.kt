package com.openminis.app.ui.chat

import com.openminis.app.data.model.ModelEntry
import com.openminis.app.routing.ModelFacade
import com.openminis.app.routing.ModelFacadeRuntime

/**
 * [T-public-model-entry-resolve] `_activeEntryId` is overloaded: a group pick
 * stores a real entry id (`<uuid>/<model>`), but picking a public model stores
 * either its `representativeEntryId` OR the `public-model:<id>` sentinel (when
 * the merged row has no single representative entry). Every consumer that
 * looked the value up with `modelEntries.find { it.id == id }` therefore got
 * null on a public-model session — the sub-agent resolver then fell through to
 * "No model available for sub-agent", and thinking ceiling / context window /
 * attribution silently degraded to defaults.
 *
 * Resolve the sentinel through the facade catalog (representative entry, or
 * the first member entry of the merged row) so all callers see a real entry.
 */
internal fun ChatViewModel.resolveActiveEntryId(): String? = resolveActiveEntryIdFrom(
    raw = _activeEntryId.value,
    catalog = ModelFacadeRuntime.get(context, providerRepository).catalog.value.models,
    liveEntryIds = providerRepository.config.value.modelEntries.map { it.id }.toSet(),
)

/**
 * Pure resolver behind [resolveActiveEntryId] — pinned by a JVM test.
 * Returns [raw] unchanged unless it is a `public-model:` sentinel; resolves
 * the sentinel to a representative entry id, then to the first still-live
 * member entry id, else null.
 */
internal fun resolveActiveEntryIdFrom(
    raw: String?,
    catalog: List<com.openminis.app.routing.PublicModelChoice>,
    liveEntryIds: Set<String>,
): String? {
    if (raw == null) return null
    if (!raw.startsWith(ModelFacade.ENTRY_PREFIX)) return raw
    val publicId = raw.removePrefix(ModelFacade.ENTRY_PREFIX)
    val choice = catalog.find { it.id == publicId } ?: return null
    val preferred = choice.representativeEntryId?.takeIf { it in liveEntryIds }
    return preferred ?: choice.memberEntryIds.firstOrNull { it in liveEntryIds }
}

/** [T-public-model-entry-resolve] Entry behind the current model selection, or null. */
internal fun ChatViewModel.resolveActiveEntry(): ModelEntry? {
    val id = resolveActiveEntryId() ?: return null
    return providerRepository.config.value.modelEntries.find { it.id == id }
}

/** Selecting a public model fixes the model route; the runtime chooses its independent channel/account. */
fun ChatViewModel.selectPublicModel(publicModelId: String) {
    val facade = ModelFacadeRuntime.get(context, providerRepository)
    val choice = facade.catalog.value.models.find { it.id == publicModelId } ?: return
    val session = realSessionId.ifEmpty { sessionId }
    facade.select(session, publicModelId)
    choice.representativeEntryId?.let { selectEntry(it) }
        ?: claimModelSelectionEpoch()
    _selectedGroupId.value = null
    _selectedGroupName.value = ""
    _activeEntryId.value = choice.representativeEntryId ?: (ModelFacade.ENTRY_PREFIX + publicModelId)
    currentModel = choice.model
    currentProvider = facade.provider(publicModelId)
    // [T-catalog-readable-name] The composer shows what the user picked, so it
    // gets the readable name, not the routing identity (which is the wire id).
    _modelName.value = choice.displayLabel
    _providerName.value = ""
    persistBinding(com.openminis.app.routing.PublicModelBinding(choice.id, choice.model).encode())
}

internal fun ChatViewModel.publicModelProvider(entryId: String?): com.openminis.app.provider.LLMProvider? {
    if (_selectedGroupId.value != null) return null
    val facade = ModelFacadeRuntime.get(context, providerRepository)
    return facade.selectedModelId(realSessionId.ifEmpty { sessionId }, entryId)?.let {
        facade.providerOrDeferred(it, currentModel ?: com.openminis.app.data.model.LLMModel(it, _modelName.value, "router"))
    }
}

internal suspend fun ChatViewModel.readyPublicModelProvider(entryId: String?): com.openminis.app.provider.LLMProvider? {
    if (_selectedGroupId.value != null) return null
    val facade = ModelFacadeRuntime.get(context, providerRepository)
    if (facade.catalog.value.models.isEmpty()) facade.refresh()
    return publicModelProvider(entryId)
}

/** Unavailable sources retain the explicit binding and fail visibly on execution instead of choosing a default model. */
internal fun ChatViewModel.restorePublicModelBinding(raw: String?): Boolean {
    val binding = com.openminis.app.routing.PublicModelBinding.decode(raw) ?: return false
    val facade = ModelFacadeRuntime.get(context, providerRepository)
    facade.restoreSelection(realSessionId.ifEmpty { sessionId }, binding.publicModelId)
    _selectedGroupId.value = null
    _selectedGroupName.value = ""
    _activeEntryId.value = ModelFacade.ENTRY_PREFIX + binding.publicModelId
    currentModel = binding.model
    currentProvider = facade.providerOrDeferred(binding.publicModelId, binding.model)
    _modelName.value = binding.model.displayName
    _providerName.value = ""
    ModelFacadeRuntime.refreshAsync(context, providerRepository)
    return true
}

internal fun ChatViewModel.publicModelBindingJson(): String? {
    if (_selectedGroupId.value != null) return null
    val facade = ModelFacadeRuntime.get(context, providerRepository)
    val id = facade.selectedModelId(realSessionId.ifEmpty { sessionId }, _activeEntryId.value) ?: return null
    return currentModel?.let { com.openminis.app.routing.PublicModelBinding(id, it).encode() }
}
