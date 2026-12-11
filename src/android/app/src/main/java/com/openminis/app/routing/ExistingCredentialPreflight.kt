package com.openminis.app.routing

import android.content.Context
import com.openminis.app.auth.*
import com.openminis.app.data.model.LLMError
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderType

/** Only refreshes an already stored token. There is no login/OAuth onboarding operation in this path. */
internal suspend fun existingOAuthCredential(context: Context, instance: ProviderInstance): String =
    requireExistingOAuthCredential {
        val manager = OAuthManager.forInstance(context, instance) ?: when (instance.providerType) {
            ProviderType.gemini -> GeminiOAuthManager(context, instance.id)
            ProviderType.openAIResponses -> OpenAIOAuthManager(context, instance.id)
            else -> null
        }
        manager?.validAccessToken()
    }

internal suspend fun requireExistingOAuthCredential(refresh: suspend () -> String?): String =
    refresh()?.takeIf { it.isNotBlank() }
        ?: throw LLMError.InvalidApiKey("Stored OAuth credential is unavailable; update this channel in connection settings")
