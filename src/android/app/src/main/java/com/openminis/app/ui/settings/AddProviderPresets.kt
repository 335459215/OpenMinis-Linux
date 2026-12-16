package com.openminis.app.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Diamond
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.openminis.app.R
import com.openminis.app.data.model.ProviderType
import com.openminis.app.ui.theme.m3Icon

/** Display order matching iOS. */
internal val providerDisplayOrder = listOf(
    ProviderType.openAI,
    ProviderType.anthropic,
    ProviderType.gemini,
    ProviderType.xAI,
    ProviderType.kimiCode,
    ProviderType.openRouter,
    // [T-gateway-is-not-a-channel] The gateway is NOT offered here. It is the
    // protocol-conversion + routing layer every channel already goes through;
    // it is not a channel a user adds. The enum case stays (saved instances and
    // iOS packages must still decode), and AddProviderScreen's `when` folds it
    // into the shared fallback arm, but nothing creates a new one from this list.
)

/**
 * Icon and color per provider type, matching iOS SF Symbols.
 *
 * Brand data rather than screen layout, so it lives beside [providerDisplayOrder]
 * instead of inside AddProviderScreen — that file is pinned at its architecture
 * ceiling, and the pair is also what renders an already-restored instance.
 */
internal fun providerIcon(type: ProviderType): Pair<ImageVector, Color> = when (type) {
    ProviderType.openAI -> Icons.Default.Hub to Color(0xFF4CAF50)           // green
    ProviderType.anthropic -> Icons.Default.AutoAwesome to Color(0xFFAB47BC) // purple
    ProviderType.gemini -> Icons.Default.Diamond to Color(0xFF42A5F5)        // blue
    ProviderType.openRouter -> Icons.Default.AltRoute to Color(0xFF00BCD4)    // cyan
    ProviderType.xAI -> Icons.Default.FlashOn to Color(0xFFFF7043)           // orange — Grok visual cue
    // [T-kimi-oauth] Indigo — matches iOS's Kimi accent.
    ProviderType.kimiCode -> Icons.Default.Terminal to Color(0xFF5C6BC0)
    // [T-android-provider-type-parity] Types that arrive only from an iOS
    // package / newer build; never offered in addableProviderTypes, but the
    // icon helper is also used to render an already-restored instance.
    ProviderType.openAIResponses -> Icons.Default.Hub to Color(0xFF4CAF50)
    // [G-P3] Gateway — multi-channel router visual cue.
    ProviderType.gateway -> Icons.Default.AltRoute to Color(0xFF7E57C2)
    ProviderType.antigravity,
    ProviderType.unsupported -> Icons.Default.Cloud to Color(0xFF9E9E9E)
}

/**
 * Auto-increment [base] against already-used instance labels ("X", "X 2", …).
 * Shared by the protocol-default label and the [T-android-vendor-presets]
 * chip fill, so picking "DeepSeek" twice yields "DeepSeek", "DeepSeek 2"
 * exactly like adding "OpenAI" twice does. Lives here rather than in
 * AddProviderScreen because that file is pinned at its architecture ceiling.
 */
internal fun uniqueInstanceLabel(existing: Set<String>, base: String): String {
    if (base !in existing) return base
    var n = 2
    while ("$base $n" in existing) n++
    return "$base $n"
}

/**
 * The endpoint a provider type ships with, so [ConfigureProviderScreen] can
 * pre-fill the 端点 field: picking "OpenAI" then means "paste key, save"
 * instead of asking the user to type a host they may not know by heart.
 *
 * The value is plain data, deliberately not a Compose string — it is compared
 * against user input on save ([isVendorDefaultEndpoint]) and must match the
 * senders' constants byte for byte.
 *
 * Shape follows `ProviderConfig.effectiveBaseURL`: a bare host for every type
 * whose "/v1" toggle is shown (the toggle appends the version segment), the
 * full version path only for Gemini, whose toggle is hidden. null means the
 * type has no vendor default — the gateway and the types that only arrive from
 * an iOS package never had one, and 自定义中转 must inherit nothing.
 */
internal fun defaultEndpointFor(type: ProviderType): String? = when (type) {
    // ProviderFactory falls back to "https://api.openai.com/v1"; the toggle
    // supplies the /v1 here, so a bare host is the honest pre-fill.
    ProviderType.openAI,
    ProviderType.openAIResponses -> "https://api.openai.com"
    // AnthropicProvider's own default: no version segment; buildRequest strips
    // a trailing /v1 and appends /v1/messages itself.
    ProviderType.anthropic -> "https://api.anthropic.com"
    // Gemini has no toggle, so the version path belongs in the value.
    ProviderType.gemini -> "https://generativelanguage.googleapis.com/v1beta"
    ProviderType.xAI -> "https://api.x.ai"
    // KimiDeviceFlow.CODING_API_BASE — the /v1 the factory appends is
    // load-bearing, so the pre-fill stops at the host.
    ProviderType.kimiCode -> "https://api.kimi.com/coding"
    // OpenRouter is the one type whose base URL carries its version segment
    // already: ProviderFactory hardcodes https://openrouter.ai/api/v1 and the
    // provider keys off the host. Its endpoint section is not rendered in the
    // API-key flow at all, so this value only ever reaches the OAuth manual
    // field and [isVendorDefaultEndpoint].
    ProviderType.openRouter -> "https://openrouter.ai/api/v1"
    ProviderType.gateway,
    ProviderType.antigravity,
    ProviderType.unsupported -> null
}

/**
 * Whether [value] is merely the vendor default written out, in which case it
 * must be persisted as `null` instead of as a custom base URL.
 *
 * This is not cosmetic. A non-null `customBaseURL` changes the provider:
 * Anthropic flips [isCustomEndpoint]-style behaviour (interleaved thinking,
 * beta headers), the OpenAI OAuth/Codex path is only taken while the base is
 * null, and `AnthropicModelsApi` treats a set base URL as "custom endpoint" and
 * stops falling back to its bundled model catalog. Pre-filling the field must
 * therefore leave a saved instance byte-identical to one where the user never
 * touched it.
 *
 * [appendV1] is part of the identity: with the "/v1" toggle off, the bare host
 * no longer resolves to the vendor default, so the value is genuinely custom
 * and has to be stored.
 */
internal fun isVendorDefaultEndpoint(
    type: ProviderType,
    value: String,
    appendV1: Boolean,
): Boolean {
    if (appendV1 != (type != ProviderType.gemini)) return false
    val default = defaultEndpointFor(type)?.trimEnd('/') ?: return false
    val normalized = value.trim().trimEnd('/')
    if (normalized.equals(default, ignoreCase = true)) return true
    // With the toggle on, `effectiveBaseURL` appends the version segment, so
    // the same endpoint written out in full resolves identically — clear it.
    // Harmless for OpenRouter, whose base already ends in /v1: the check there
    // is skipped because "…/api/v1/v1" is not what anyone typed.
    return appendV1 && normalized.equals("$default/v1", ignoreCase = true)
}

// [T-hardcoded-strings] These descriptions were English-only string
// literals; now resolved through stringResource so they follow the device
// locale. @Composable — the call sites already run inside composition.
// Moved here from AddProviderScreen beside [providerDisplayOrder]: the same
// per-protocol catalog shape, and AddProviderScreen is pinned at its
// architecture ceiling.
@Composable
internal fun apiKeyDescription(type: ProviderType): String = when (type) {
    ProviderType.openAI -> stringResource(R.string.add_provider_api_key_desc_openai)
    ProviderType.anthropic -> stringResource(R.string.add_provider_api_key_desc_anthropic)
    ProviderType.gemini -> stringResource(R.string.add_provider_api_key_desc_gemini)
    ProviderType.openRouter -> stringResource(R.string.add_provider_api_key_desc_openrouter)
    ProviderType.xAI -> stringResource(R.string.add_provider_api_key_desc_xai)
    ProviderType.kimiCode -> stringResource(R.string.add_provider_api_key_desc_kimicode)
    ProviderType.openAIResponses -> stringResource(R.string.add_provider_api_key_desc_openai_responses)
    // [G-P3] Keys are managed per channel account, not on the instance.
    ProviderType.gateway -> stringResource(R.string.add_provider_api_key_desc_gateway)
    ProviderType.antigravity,
    ProviderType.unsupported -> stringResource(R.string.add_provider_api_key_desc_unsupported)
}

@Composable
internal fun oauthDescription(type: ProviderType): String = when (type) {
    ProviderType.anthropic -> stringResource(R.string.add_provider_oauth_desc_anthropic)
    ProviderType.gemini -> stringResource(R.string.add_provider_oauth_desc_gemini)
    ProviderType.openAI -> stringResource(R.string.add_provider_oauth_desc_openai)
    ProviderType.xAI -> stringResource(R.string.add_provider_oauth_desc_xai)
    ProviderType.openRouter -> stringResource(R.string.add_provider_oauth_desc_openrouter)
    ProviderType.kimiCode -> stringResource(R.string.add_provider_oauth_desc_kimicode)
    ProviderType.openAIResponses -> stringResource(R.string.add_provider_oauth_desc_openai)
    // [G-P3] Gateway has no OAuth flow; keys live on channel accounts.
    ProviderType.gateway -> stringResource(R.string.add_provider_api_key_desc_gateway)
    ProviderType.antigravity,
    ProviderType.unsupported -> stringResource(R.string.add_provider_api_key_desc_unsupported)
}
