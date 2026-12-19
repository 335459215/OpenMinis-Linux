package com.openminis.app.data.repository

import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderType
import com.openminis.app.provider.ProviderHeaderStore
import com.openminis.app.provider.anthropic.AnthropicModelsApi
import com.openminis.app.provider.gemini.GeminiModelsApi
import com.openminis.app.provider.openai.OpenAIModelsApi
import com.openminis.app.provider.openrouter.OpenRouterModelsApi

/**
 * [T-model-pick-after-refresh] Fetch the vendor model list WITHOUT touching
 * the stored entries. The provider detail page calls this on Refresh, shows a
 * checklist, and only the ticked models get written (via addEntry).
 *
 * Mirrors the fetch switch of [ModelCatalogCache.refreshModelsSnapshot]; the
 * write-back / built-in seeding / models.dev fallback stay in the normal
 * refresh path.
 */
suspend fun ProviderRepository.previewModels(
    instance: ProviderInstance,
    forceRefresh: Boolean = true,
): List<LLMModel> {
    val apiKey = usableApiKey(instance) ?: return emptyList()
    val baseURL = instance.effectiveBaseURL
    val userHeaders = ProviderHeaderStore.headersFor(instance.id)
    val isOAuth = instance.credentialType == com.openminis.app.data.model.ProviderCredential.oauth
    return try {
        when (instance.providerType) {
            ProviderType.openAI, ProviderType.openAIResponses -> OpenAIModelsApi.fetchModels(
                apiKey, baseURL, context = context, forceRefresh = forceRefresh,
                customUserAgent = instance.customUserAgent, cacheScope = instance.id, extraHeaders = userHeaders,
            )
            ProviderType.anthropic -> AnthropicModelsApi.fetchModels(
                apiKey, baseURL, isOAuth = isOAuth, context = context, forceRefresh = forceRefresh,
                customUserAgent = instance.customUserAgent, cacheScope = instance.id, extraHeaders = userHeaders,
            )
            ProviderType.gemini -> GeminiModelsApi.fetchModels(
                apiKey, isOAuth = isOAuth, context = context, forceRefresh = forceRefresh,
                cacheScope = instance.id, baseURL = baseURL, extraHeaders = userHeaders,
            )
            ProviderType.openRouter -> OpenRouterModelsApi.fetchModels(
                apiKey, context = context, forceRefresh = forceRefresh,
                cacheScope = instance.id, extraHeaders = userHeaders,
            )
            ProviderType.xAI -> OpenAIModelsApi.fetchModels(
                apiKey, baseURL ?: "https://api.x.ai/v1", context = context, forceRefresh = forceRefresh,
                customUserAgent = instance.customUserAgent, cacheScope = instance.id, extraHeaders = userHeaders,
            )
            ProviderType.kimiCode -> OpenAIModelsApi.fetchModels(
                apiKey, baseURL ?: "${com.openminis.app.auth.KimiDeviceFlow.CODING_API_BASE}/v1",
                context = context, forceRefresh = forceRefresh,
                customUserAgent = instance.customUserAgent, cacheScope = instance.id, extraHeaders = userHeaders,
            )
            else -> emptyList()
        }
    } catch (e: Exception) {
        android.util.Log.w("ProviderRepo", "previewModels failed for ${instance.label}: ${e.message}")
        emptyList()
    }
}
