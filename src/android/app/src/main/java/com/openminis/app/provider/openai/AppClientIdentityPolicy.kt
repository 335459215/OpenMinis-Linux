package com.openminis.app.provider.openai

/** Module-owned hops are excluded before consulting any application-level client identity setting. */
internal fun appClientIdentity(enabled: Boolean, channelId: String?, legacyCodex: Boolean,
    configured: (String) -> String? = com.openminis.app.data.ClientDisguisePrefs::clientForChannel): String? {
    if (!enabled) return null
    return configured(channelId.orEmpty()) ?: if (legacyCodex) "codex-cli" else null
}
