package com.openminis.app.ui.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.auth.OpenAIOAuthManager
import com.openminis.app.auth.OpenRouterOAuthManager
import com.openminis.app.data.model.ProviderCredential
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderType
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.provider.ProviderHeaderStore
import com.openminis.app.provider.ResponseIdleTimeoutSetting
import com.openminis.app.ui.components.MinisButton
import com.openminis.app.ui.components.RowLabel
import com.openminis.app.ui.components.SectionTextField
import com.openminis.app.ui.theme.IosGreen
import com.openminis.app.ui.theme.m3Icon
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * The two ways an API-key provider gets configured: a pasted key, or an OAuth
 * sign-in with a manual bearer-token fallback.
 *
 * Split out of AddProviderScreen.kt purely to stay under the architecture
 * line ceiling. The step machine (choose type -> choose credential ->
 * configure) and the three pickers stay in that file; everything below the
 * configure header lives here. Both sections are ColumnScope extensions
 * because they emit straight into the configure page's column.
 */
@Composable
internal fun ColumnScope.ApiKeyConfigSection(
    providerType: ProviderType,
    label: String,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    customBaseURL: String,
    onCustomBaseURLChange: (String) -> Unit,
    providerRepository: ProviderRepository,
    // [T-android-provider-voice] Voice templates carry their own v1-suffix
    // policy (e.g. MiMo appends /v1, ElevenLabs must not). null = type default.
    initialAppendV1: Boolean? = null,
    onVendorLabelPicked: (String) -> Unit = {},
    // [T-add-provider-three-groups] Blank-label fallback when this screen was
    // reached through 自定义中转 (defaultLabel = "" by design there).
    blankLabelFallback: String,
    // [T-add-provider-three-groups] 自定义中转 fills every field itself, so the
    // endpoint must not offer a vendor preset or a default host to fall back on.
    customRelay: Boolean = false,
    // [T-voice-template-title] A voice template already names its vendor and
    // carries its own base URL. The chip row under it listed the twelve OpenAI
    // relays — providers that have nothing to do with ElevenLabs and, if
    // tapped, would silently rewrite the endpoint to api.deepseek.com. The key
    // placeholder is the same bug in miniature: `sk-...` is inferred from the
    // wire protocol, and Deepgram's 40-char hex or Azure's 32-char key look
    // nothing like it.
    isVoiceTemplate: Boolean = false,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showApiKeyPlaintext by remember { mutableStateOf(false) }
    // [T-add-provider-custom-params] Collapsed by default and empty by default —
    // "paste key, save" must stay the shape of the common case.
    var customParams by remember { mutableStateOf(AddProviderCustomParams()) }
    // [OpenMinis#306] Non-null when addInstance refused (config not loaded);
    // surfaced instead of silently navigating away.
    var saveError by remember { mutableStateOf<String?>(null) }
    var appendV1Suffix by remember {
        mutableStateOf(initialAppendV1 ?: (providerType != ProviderType.gemini))
    }
    // OpenAI API Format: false = Chat Completions, true = Responses API
    var useResponsesAPI by remember { mutableStateOf(false) }
    // [T-fingerprint-on-add] 官方客户端指纹开关直接放在添加页（用户要求），
    // OpenAI 兼容渠道默认开启 Codex CLI 伪装（中转站按 x-codex-app-version 放行）。
    var codexFingerprint by remember { mutableStateOf(providerType == ProviderType.openAI || providerType in CLI_FINGERPRINT_TYPES) }
    val keyFocusRequester = remember { FocusRequester() }  // [T-android-vendor-presets] vendor-chip focus target

    // ── Credential ──────────────────────────────────────────────────────
    // [T-voice-template-title] A voice vendor's key shape follows its own
    // console, not the OpenAI-compatible wire format it happens to speak.
    val keyPlaceholder = if (isVoiceTemplate) "API Key..." else when (providerType) {
        ProviderType.anthropic -> "sk-ant-..."
        ProviderType.openAI -> "sk-..."
        ProviderType.gemini -> "Gemini API Key..."
        ProviderType.openRouter -> "sk-or-..."
        ProviderType.xAI -> "xai-..."
        ProviderType.kimiCode -> "sk-..."
        ProviderType.openAIResponses -> "sk-..."
        ProviderType.gateway -> ""
        ProviderType.antigravity,
        ProviderType.unsupported -> "API Key..."
    }
    SettingsSection(
        header = stringResource(R.string.add_provider_credential),
        footer = stringResource(R.string.add_provider_your_key_is_stored_securely_in_encrypted),
    ) {
        SettingsCardBlock {
            RowLabel(text = stringResource(R.string.provider_list_api_key))
            SectionTextField(
                value = apiKey,
                onValueChange = onApiKeyChange,
                placeholder = keyPlaceholder,
                singleLine = true,
                fieldModifier = Modifier.focusRequester(keyFocusRequester),  // [T-android-vendor-presets] vendor-chip focus target
                visualTransformation = if (showApiKeyPlaintext) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showApiKeyPlaintext = !showApiKeyPlaintext }) {
                        Icon(
                            if (showApiKeyPlaintext) m3Icon(Icons.Default.VisibilityOff) else m3Icon(Icons.Default.Visibility),
                            contentDescription = if (showApiKeyPlaintext) stringResource(R.string.a11y_hide) else stringResource(R.string.a11y_show),
                        )
                    }
                },
            )
        }
    }

    // ── Endpoint (skip for OpenRouter — fixed base URL) ─────────────────
    if (providerType != ProviderType.openRouter) {
        // [T-add-provider-three-groups] 自定义中转 inherits nothing: every field
        // starts empty and stays the user's to fill. Falling through to the
        // openAI defaults here produced "配置 OpenAI"-style copy — the endpoint
        // said "leave empty to use the default" while the whole point of this
        // group is that the user supplies the endpoint.
        //
        // [T-add-provider-default-endpoint] Every other type now opens with its
        // vendor endpoint already written into the field (see [defaultEndpointFor]).
        // The placeholder keeps that same value, so clearing the field still
        // shows what an empty save falls back to.
        val defaultUrl = if (customRelay) {
            ""
        } else {
            defaultEndpointFor(providerType) ?: "https://api.example.com"
        }
        // T-mimo-anthropic-endpoint-android: Anthropic third-party
        // compatible services (e.g. Mimo) frequently host the Anthropic
        // surface under a path suffix like "/anthropic" rather than at
        // the host root. Users routinely paste just the host
        // (https://token-plan-cn.xiaomimimo.com) and hit 404 because
        // /v1/messages then resolves to the wrong route. Surface a hint
        // on the Anthropic endpoint footer so this can be discovered
        // without scraping issue threads. Default Anthropic + other
        // provider types keep their original footer copy.
        // [T-custom-relay-footer-follows-toggle] The 自定义中转 footer promised
        // "/v1 is appended automatically" no matter where the toggle above it
        // stood — with the switch off the help bubble described the opposite of
        // what the field would do. The relay's own copy now forks on the same
        // flag the sender reads.
        val baseUrlFooter = if (customRelay) {
            stringResource(
                if (appendV1Suffix) R.string.add_provider_custom_relay_endpoint_hint
                else R.string.add_provider_custom_relay_endpoint_hint_verbatim,
            )
        } else if (providerType == ProviderType.gemini) {
            stringResource(R.string.add_provider_endpoint_gemini_hint)
        } else if (providerType == ProviderType.anthropic) {
            stringResource(R.string.add_provider_endpoint_anthropic_hint)
        } else if (appendV1Suffix) {
            stringResource(R.string.add_provider_endpoint_default_v1_hint)
        } else {
            stringResource(R.string.add_provider_endpoint_verbatim_hint)
        }
        SettingsSection(
            header = stringResource(R.string.add_provider_endpoint),
            footer = baseUrlFooter,
        ) {
            SettingsCardBlock {
                // [T-android-vendor-presets] Vendor chips: pick one to prefill endpoint + /v1 policy + name, then focus the key.
                // [T-add-provider-three-groups] No chips for 自定义中转 — there is
                // no vendor whose endpoint this could be.
                if (!customRelay && !isVoiceTemplate) {
                    VendorPresetChipSection(
                        providerType = providerType,
                        currentBaseUrl = customBaseURL,
                        onPick = { preset, presetLabel ->
                            onCustomBaseURLChange(preset.baseUrl ?: "")
                            appendV1Suffix = preset.appendV1
                            onVendorLabelPicked(presetLabel)
                            keyFocusRequester.requestFocus()
                        },
                    )
                }
                RowLabel(
                    text = stringResource(
                        if (customRelay) R.string.add_provider_custom_api_base_required
                        else R.string.add_provider_custom_api_base_optional,
                    ),
                )
                SectionTextField(
                    value = customBaseURL,
                    onValueChange = onCustomBaseURLChange,
                    placeholder = defaultUrl,
                    singleLine = true,
                )
            }
            // Auto Append "/v1" toggle (not for Gemini — Gemini uses full path)
            if (providerType != ProviderType.gemini) {
                SettingsSwitchRow(
                    title = stringResource(R.string.add_provider_auto_append_v1_quoted),
                    checked = appendV1Suffix,
                    onCheckedChange = { appendV1Suffix = it },
                    showDivider = false,
                )
            }
        }
    }

    // ── Client fingerprint (OpenAI-compatible first) ────────────────────
    if (providerType == ProviderType.openAI || providerType in CLI_FINGERPRINT_TYPES) {
        SettingsSection {
            SettingsSwitchRow(
                title = stringResource(cliFingerprintTitle(providerType)),
                helpText = stringResource(cliFingerprintFooter(providerType)),
                checked = codexFingerprint,
                onCheckedChange = { codexFingerprint = it },
                showDivider = false,
            )
        }
    }

    // ── API Format (OpenAI only) ────────────────────────────────────────
    if (providerType == ProviderType.openAI) {
        SettingsSection(
            header = stringResource(R.string.provider_detail_api_format),
            footer = if (useResponsesAPI) {
                stringResource(R.string.provider_detail_api_format_footer_responses)
            } else {
                stringResource(R.string.provider_detail_api_format_footer_chat)
            },
        ) {
            SettingsCardBlock {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !useResponsesAPI,
                        onClick = { useResponsesAPI = false },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    ) { Text(stringResource(R.string.provider_detail_chat_completions)) }
                    SegmentedButton(
                        selected = useResponsesAPI,
                        onClick = { useResponsesAPI = true },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    ) { Text(stringResource(R.string.provider_detail_responses_api)) }
                }
            }
        }
    }

    // ── Custom parameters (collapsed by default) ───────────────────────
    // [T-add-provider-custom-params] The three relay-facing knobs live on the
    // detail page today, which means a relay is configured in two passes: save
    // it, reopen it, then hunt three separate sections. They are offered here
    // because the person typing a custom endpoint is exactly the person who
    // needs them — but folded away, so a vendor add stays "paste key, save".
    //
    // Gates mirror the detail page's, not each other: the idle timeout only
    // reaches the Chat Completions stream loop (so not under Responses API),
    // and only the OpenAI and Anthropic senders inject a custom UA.
    AddProviderCustomParamsSection(
        params = customParams,
        onParamsChange = { customParams = it },
        showIdleTimeout = providerType == ProviderType.openAI && !useResponsesAPI,
        showUserAgent = providerType == ProviderType.openAI || providerType == ProviderType.anthropic,
    )

    // ── Save button (outside any section — terminal action) ────────────
    Spacer(Modifier.height(20.dp))
    MinisButton(
        onClick = {
            // [T-add-provider-default-endpoint] The field now opens carrying the
            // vendor's own endpoint, so an untouched save would otherwise write
            // that host as a *custom* base URL and change how the provider
            // behaves (custom-endpoint code paths, no bundled model catalog).
            // Written out default → null, exactly as if it had never been typed.
            // A voice template's base URL is never "the default" — it is the only
            // address that vendor answers on — so it is exempt.
            val trimmedBase = customBaseURL.trim()
            val resolvedBase = if (
                !customRelay &&
                !isVoiceTemplate &&
                isVendorDefaultEndpoint(providerType, trimmedBase, appendV1Suffix)
            ) {
                null
            } else {
                trimmedBase.ifEmpty { null }
            }
            val instance = ProviderInstance(
                id = UUID.randomUUID().toString(),
                label = label.ifBlank { blankLabelFallback },
                providerType = providerType,
                credentialType = ProviderCredential.apiKey,
                customBaseURL = resolvedBase,
                appendV1Suffix = appendV1Suffix,
                // Only OpenAI-family providers expose the Responses API toggle.
                useResponsesAPI = providerType == ProviderType.openAI && useResponsesAPI,
                // [T-add-provider-custom-params] Unlike headers and the idle
                // timeout, this one is a column on the instance itself, so it
                // has to go in at construction — it cannot be filled in later
                // without an UPDATE of the row that was just inserted.
                customUserAgent = customParams.userAgent.trim().ifEmpty { null },
                codexClientFingerprint = (providerType == ProviderType.openAI || providerType in CLI_FINGERPRINT_TYPES) && codexFingerprint,
            )
            // [OpenMinis#306] False = cold-start placeholder; key/refresh/nav must not run.
            // The helper saves the key only on success and refreshes on IO.
            saveError = providerRepository.addInstanceFromUi(
                instance = instance,
                credential = {
                    providerRepository.saveApiKey(instance.id, apiKey.trim())
                    // [T-add-provider-custom-params] The other two are per-device
                    // stores keyed by instance id, and the id only exists now.
                    // Headers go through save() on IO and bump the ProviderFactory
                    // revision so the first request already sees them; a write
                    // that lands after the model refresh simply applies from the
                    // next call on. The idle timeout is a plain pref write where
                    // "the default value" means "never set", so passing it
                    // unconditionally is the correct clear-the-key behaviour.
                    if (customParams.headersText.isNotBlank()) {
                        val headersText = customParams.headersText
                        scope.launch { ProviderHeaderStore.save(instance.id, headersText) }
                    }
                    ResponseIdleTimeoutSetting.set(context, instance.id, customParams.idleTimeoutSeconds)
                },
                scope = scope,
                onAdded = onSaved,
            )
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        // [T-api-key-required] A key is mandatory on every API-key provider,
        // including third-party OpenAI/Anthropic-compatible endpoints: an
        // instance saved without one shows up in the provider list as "no key"
        // and cannot serve a request. This replaces the earlier
        // [T-empty-key-compat-endpoints] allowance for keyless local relays.
        // [T-add-provider-three-groups] 自定义中转 also requires an endpoint:
        // unlike a vendor preset there is no default host to fall back on, so
        // an empty field would save an instance that cannot resolve anywhere.
        enabled = apiKey.isNotBlank() && (!customRelay || customBaseURL.isNotBlank()),
    ) {
        Text(stringResource(R.string.provider_list_add_provider))
    }
    SaveFailureMessage(saveError)
}

@Composable
internal fun ColumnScope.OAuthConfigSection(
    providerType: ProviderType,
    label: String,
    providerRepository: ProviderRepository,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pendingInstanceId = remember { UUID.randomUUID().toString() }
    var isAuthenticating by remember { mutableStateOf(false) }
    var isAuthenticated by remember { mutableStateOf(false) }
    // [OpenMinis#306] addInstance refusal surface for both save buttons here.
    var saveError by remember { mutableStateOf<String?>(null) }
    var maskedToken by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Manual OAuth token entry state
    var manualToken by remember { mutableStateOf("") }
    // [T-add-provider-default-endpoint] Same promise as the API-key flow: the
    // endpoint opens on the vendor's own address so a manual token is the only
    // thing left to fill. Saving it untouched stores null (see the save button),
    // which the Codex/OAuth path in ProviderFactory requires.
    var customBaseURL by remember {
        mutableStateOf(defaultEndpointFor(providerType).orEmpty())
    }
    var appendV1Suffix by remember { mutableStateOf(providerType != ProviderType.gemini) }

    val signInLabel = when (providerType) {
        ProviderType.anthropic -> "Sign in with Claude"
        ProviderType.gemini -> "Sign in with Google"
        ProviderType.openAI -> "Sign in with OpenAI"
        ProviderType.openRouter -> "Sign in with OpenRouter"
        ProviderType.xAI -> "Sign in with xAI"
        ProviderType.kimiCode -> "Sign in with Kimi Code"
        ProviderType.openAIResponses -> "Sign in with OpenAI"
        ProviderType.gateway -> "Sign in"
        ProviderType.antigravity,
        ProviderType.unsupported -> "Sign in"
    }

    // [T-kimi-oauth] Device-code dialog state: non-null while a Kimi login is
    // waiting for the user to authorize on auth.kimi.com. Set by the login
    // coroutine's onDeviceCode callback and RENDERED below — the iOS lesson
    // was a write-only state nobody displayed ("button does nothing").
    var kimiDeviceAuth by remember {
        mutableStateOf<com.openminis.app.auth.KimiDeviceFlow.DeviceAuthorization?>(null)
    }
    var kimiLoginJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    kimiDeviceAuth?.let { auth ->
        KimiDeviceLoginDialog(
            userCode = auth.userCode,
            verificationUrl = auth.openUrl,
            onCancel = {
                kimiLoginJob?.cancel()
                kimiDeviceAuth = null
            },
        )
    }

    if (isAuthenticated) {
        // ── Authenticated state — Token + Save ─────────────────────────
        SettingsSection(
            header = stringResource(R.string.add_provider_authentication),
            footer = stringResource(R.string.add_provider_sign_in_succeeded_the_token_is_stored_in),
        ) {
            SettingsCardBlock {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        m3Icon(Icons.Default.CheckCircle),
                        contentDescription = null,
                        tint = IosGreen,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.add_provider_authenticated), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                }
                if (maskedToken != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.add_provider_token), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        maskedToken!!,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        MinisButton(
            onClick = {
                val instance = ProviderInstance(
                    id = pendingInstanceId,
                    label = label.ifBlank { providerType.displayName },
                    providerType = providerType,
                    credentialType = ProviderCredential.oauth,
                )
                // [OpenMinis#306] Token already stored; only add/refresh when loaded.
                // A refusal renders below the button instead of navigating away.
                saveError = providerRepository.addInstanceFromUi(instance, {}, scope, onSaved)
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            Text(stringResource(R.string.add_provider_save_provider))
        }
        SaveFailureMessage(saveError)
    } else {
        // ── Sign In ────────────────────────────────────────────────────
        SettingsSection(
            header = stringResource(R.string.provider_detail_sign_in),
            footer = stringResource(R.string.add_provider_opens_the_provider_s_web_sign_in_flow_af),
        ) {
            SettingsCardBlock {
                MinisButton(
                    onClick = {
                        isAuthenticating = true
                        errorMessage = null
                        kimiLoginJob = scope.launch {
                            try {
                                when (providerType) {
                                    ProviderType.kimiCode -> {
                                        // [T-kimi-oauth] Device-code flow: the
                                        // onDeviceCode callback flips the dialog
                                        // state as soon as the code is issued;
                                        // login() keeps polling underneath and
                                        // returns once the user authorizes.
                                        val key = com.openminis.app.auth.KimiOAuthManager.login(
                                            context, pendingInstanceId, providerRepository,
                                            onDeviceCode = { auth -> kimiDeviceAuth = auth },
                                        )
                                        kimiDeviceAuth = null
                                        maskedToken = maskOAuthToken(key)
                                    }
                                    ProviderType.openRouter -> {
                                        val key = OpenRouterOAuthManager.login(context, pendingInstanceId, providerRepository)
                                        maskedToken = maskOAuthToken(key)
                                    }
                                    ProviderType.anthropic -> {
                                        val key = com.openminis.app.auth.ClaudeOAuthManager.login(context, pendingInstanceId, providerRepository)
                                        maskedToken = maskOAuthToken(key)
                                    }
                                    ProviderType.openAI -> {
                                        val key = OpenAIOAuthManager.login(context, pendingInstanceId, providerRepository)
                                        maskedToken = maskOAuthToken(key)
                                    }
                                    ProviderType.xAI -> {
                                        val key = com.openminis.app.auth.XAIOAuthManager.login(context, pendingInstanceId, providerRepository)
                                        maskedToken = maskOAuthToken(key)
                                    }
                                    else -> {
                                        throw Exception("OAuth not yet implemented for ${providerType.displayName}")
                                    }
                                }
                                isAuthenticated = true
                            } catch (e: kotlinx.coroutines.CancellationException) {
                                // [T-kimi-oauth] User dismissed the device-code
                                // dialog — not an error; just reset the button.
                                kimiDeviceAuth = null
                                throw e
                            } catch (e: Exception) {
                                kimiDeviceAuth = null
                                // T-android-codex-oauth-dns: surface a
                                // localized "check network / proxy" hint
                                // when the OAuth manager flags a DNS /
                                // socket-timeout failure. Other failures
                                // (4xx, token format) keep their raw
                                // message so we don't lose diagnostic
                                // signal.
                                errorMessage = if (e is com.openminis.app.auth.OAuthNetworkUnreachableException) {
                                    context.getString(R.string.add_provider_oauth_network_unreachable)
                                } else {
                                    e.message ?: "Authentication failed"
                                }
                            } finally {
                                isAuthenticating = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isAuthenticating,
                ) {
                    if (isAuthenticating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.add_provider_signing_in))
                    } else {
                        Text(signInLabel)
                    }
                }
                if (errorMessage != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        // ── Or Configure Manually ──────────────────────────────────────
        // [T-add-provider-default-endpoint] Shared with the API-key flow so the
        // four types that used to fall through to api.example.com
        // (openRouter/xAI/kimiCode and the iOS-only ones) show a real hint.
        val defaultUrl = defaultEndpointFor(providerType) ?: ""
        SettingsSection(
            header = stringResource(R.string.add_provider_or_configure_manually),
            footer = stringResource(R.string.add_provider_for_third_party_coding_plans_e_g_minimax),
        ) {
            SettingsCardBlock {
                RowLabel(text = stringResource(R.string.add_provider_custom_api_base_optional))
                SectionTextField(
                    value = customBaseURL,
                    onValueChange = { customBaseURL = it },
                    placeholder = defaultUrl,
                    singleLine = true,
                )
                Spacer(Modifier.height(12.dp))
                RowLabel(text = stringResource(R.string.add_provider_bearer_token))
                SectionTextField(
                    value = manualToken,
                    onValueChange = { manualToken = it },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
            if (providerType != ProviderType.gemini) {
                SettingsSwitchRow(
                    title = stringResource(R.string.add_provider_auto_append_v1_quoted),
                    checked = appendV1Suffix,
                    onCheckedChange = { appendV1Suffix = it },
                    showDivider = false,
                )
            }
        }

        Spacer(Modifier.height(20.dp))
        MinisButton(
            onClick = {
                // [T-add-provider-default-endpoint] Unchanged pre-filled default →
                // null, so a manual-token instance is stored exactly like one
                // where the field had been left empty. The Codex path in
                // ProviderFactory only engages while the base is null.
                val trimmedBase = customBaseURL.trim()
                val resolvedBase = if (isVendorDefaultEndpoint(providerType, trimmedBase, appendV1Suffix)) {
                    null
                } else {
                    trimmedBase.ifEmpty { null }
                }
                val instance = ProviderInstance(
                    id = UUID.randomUUID().toString(),
                    label = label.ifBlank { providerType.displayName },
                    providerType = providerType,
                    credentialType = ProviderCredential.oauth,
                    customBaseURL = resolvedBase,
                    appendV1Suffix = appendV1Suffix,
                )
                // [OpenMinis#306] Never write bearer/refresh on a refused add.
                saveError = providerRepository.addInstanceFromUi(
                    instance = instance,
                    credential = { providerRepository.saveApiKey(instance.id, manualToken.trim()) },
                    scope = scope,
                    onAdded = onSaved,
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            enabled = manualToken.isNotBlank(),
        ) {
            Text(stringResource(R.string.provider_list_add_provider))
        }
        SaveFailureMessage(saveError)
    }
}

/**
 * [T-cli-fingerprint-all-providers] 使用各自官方 CLI 指纹的常规提供商
 * （OpenAI 的 Codex 指纹单独走 [ProviderType.openAI] 分支）。
 */
internal val CLI_FINGERPRINT_TYPES = setOf(
    ProviderType.anthropic,
    ProviderType.gemini,
    ProviderType.xAI,
    ProviderType.kimiCode,
)

/** 添加页 / 详情页指纹开关的标题（按 providerType 选文案）。 */
internal fun cliFingerprintTitle(providerType: ProviderType): Int = when (providerType) {
    ProviderType.anthropic -> R.string.provider_detail_claude_code_fingerprint
    ProviderType.gemini -> R.string.provider_detail_gemini_cli_fingerprint
    ProviderType.xAI -> R.string.provider_detail_grok_cli_fingerprint
    ProviderType.kimiCode -> R.string.provider_detail_kimi_cli_fingerprint
    else -> R.string.provider_detail_codex_fingerprint
}

/** 添加页 / 详情页指纹开关的说明（按 providerType 选文案）。 */
internal fun cliFingerprintFooter(providerType: ProviderType): Int = when (providerType) {
    ProviderType.anthropic -> R.string.provider_detail_claude_code_fingerprint_footer
    ProviderType.gemini -> R.string.provider_detail_gemini_cli_fingerprint_footer
    ProviderType.xAI -> R.string.provider_detail_grok_cli_fingerprint_footer
    ProviderType.kimiCode -> R.string.provider_detail_kimi_cli_fingerprint_footer
    else -> R.string.provider_detail_codex_fingerprint_footer
}
