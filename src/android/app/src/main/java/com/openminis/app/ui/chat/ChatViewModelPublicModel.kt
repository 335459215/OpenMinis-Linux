package com.openminis.app.ui.chat

import com.openminis.app.routing.ModelFacade
import com.openminis.app.routing.ModelFacadeRuntime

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
