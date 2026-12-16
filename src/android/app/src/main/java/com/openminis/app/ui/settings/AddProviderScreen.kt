package com.openminis.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.openminis.app.auth.OpenAIOAuthManager
import com.openminis.app.auth.OpenRouterOAuthManager
import com.openminis.app.data.model.ProviderCredential
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderType
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.R
import kotlinx.coroutines.launch
import java.util.UUID
import com.openminis.app.ui.components.MinisButton
import com.openminis.app.ui.components.SectionTextField
import com.openminis.app.ui.theme.m3Icon
import com.openminis.app.ui.theme.IosGreen

private enum class AddProviderStep {
    CHOOSE_TYPE,
    CHOOSE_CREDENTIAL,
    CONFIGURE,
    // [T-module-channel-add-flow] Module channels are picked and signed in inside this
    // screen rather than by jumping to the channel Activity: the add flow owns the list
    // of bundled modules, and the user asked to see them here, pick one, then land on
    // that module's own sign-in page.
    MODULE_LIST,
    MODULE_LOGIN,
}

@Composable
fun AddProviderScreen(
    providerRepository: ProviderRepository,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    var step by remember { mutableStateOf(AddProviderStep.CHOOSE_TYPE) }
    var selectedType by remember { mutableStateOf<ProviderType?>(null) }
    var selectedCredential by remember { mutableStateOf<ProviderCredential?>(null) }
    // [T-android-provider-voice] Non-null when the flow was entered from a
    // Voice Chat Provider template row — preseeds type/base URL/label/appendV1
    // on the configure step (mirrors iOS applyVoiceTemplate).
    var selectedVoiceTemplate by remember {
        mutableStateOf<com.openminis.app.data.model.VoiceProviderTemplate?>(null)
    }
    // [T-module-channel-add-flow] The module the user picked from the bundled catalog.
    var selectedModule by remember { mutableStateOf<com.openminis.app.a2a.channels.A2aChannel?>(null) }
    // [T-add-provider-three-groups] True when the flow came in through the
    // 自定义中转 row. That row reuses the openAI wire protocol (there is nothing
    // else to speak), so this flag is the only thing that keeps the configure
    // screen from presenting itself as an OpenAI preset.
    var selectedCustomRelay by remember { mutableStateOf(false) }

    // Unified back handler: reuse each step's onBack so predictive-back gesture
    // and the top-bar arrow behave identically (go back to prior step, not exit).
    val handleBack: () -> Unit = {
        when (step) {
            AddProviderStep.CHOOSE_TYPE -> onBack()
            AddProviderStep.MODULE_LIST -> {
                step = AddProviderStep.CHOOSE_TYPE
                selectedModule = null
            }
            AddProviderStep.MODULE_LOGIN -> {
                selectedModule = null
                step = AddProviderStep.MODULE_LIST
            }
            AddProviderStep.CHOOSE_CREDENTIAL -> {
                step = AddProviderStep.CHOOSE_TYPE
                selectedType = null
            }
            AddProviderStep.CONFIGURE -> {
                // Voice-template entry skipped the credential step entirely —
                // back returns straight to the type/template list.
                // [T-add-provider-three-groups] Same for the custom-relay row: it
                // forced apiKey and never showed a credential picker, so sending
                // the user back into one would be a step they never took.
                if (selectedVoiceTemplate != null || selectedCustomRelay) {
                    step = AddProviderStep.CHOOSE_TYPE
                    selectedType = null
                    selectedVoiceTemplate = null
                    selectedCustomRelay = false
                } else {
                    val creds = availableCredentials(selectedType!!)
                    if (creds.size == 1) {
                        step = AddProviderStep.CHOOSE_TYPE
                        selectedType = null
                    } else {
                        step = AddProviderStep.CHOOSE_CREDENTIAL
                    }
                }
                selectedCredential = null
            }
        }
    }

    // Intercept system back on inner steps; let outer handler pop the route on step 0.
    BackHandler(enabled = step != AddProviderStep.CHOOSE_TYPE) { handleBack() }

    when (step) {
        AddProviderStep.CHOOSE_TYPE -> ChooseProviderScreen(
            onBack = handleBack,
            onSelect = { type ->
                selectedType = type
                val creds = availableCredentials(type)
                if (creds.size == 1) {
                    // Skip credential picker if only one option
                    selectedCredential = creds.first()
                    step = AddProviderStep.CONFIGURE
                } else {
                    step = AddProviderStep.CHOOSE_CREDENTIAL
                }
            },
            onSelectVoiceTemplate = { template ->
                // Mirror iOS applyVoiceTemplate: pick the underlying protocol,
                // force API-key credential, jump straight to configure.
                selectedVoiceTemplate = template
                selectedType = template.providerType
                selectedCredential = ProviderCredential.apiKey
                step = AddProviderStep.CONFIGURE
            },
            // [T-add-provider-three-groups] Custom relay jumps straight to
            // configure as OpenAI-compatible, skipping the credential picker:
            // a custom endpoint has no OAuth path and no default label to
            // inherit — every field starts empty on purpose.
            onSelectCustomRelay = {
                selectedType = ProviderType.openAI
                selectedCredential = ProviderCredential.apiKey
                selectedCustomRelay = true
                step = AddProviderStep.CONFIGURE
            },
            // [T-module-channel-add-flow] Straight into the bundled module list: the user
            // picks a module here, then signs in on that module's own page. Signing in is
            // what makes the gateway deploy the channel, so it appears on the provider
            // list right after this screen closes.
            onOpenModuleChannels = { step = AddProviderStep.MODULE_LIST },

        )
        AddProviderStep.CHOOSE_CREDENTIAL -> ChooseCredentialScreen(
            providerType = selectedType!!,
            onBack = handleBack,
            onSelect = { credential ->
                selectedCredential = credential
                step = AddProviderStep.CONFIGURE
            },
        )
        AddProviderStep.CONFIGURE -> ConfigureProviderScreen(
            providerType = selectedType!!,
            credentialType = selectedCredential!!,
            providerRepository = providerRepository,
            voiceTemplate = selectedVoiceTemplate,
            // [T-add-provider-three-groups] The custom-relay row forces openAI as the
            // wire protocol, but the screen must not then title itself "配置 OpenAI"
            // and pre-fill a label called "OpenAI": the user picked 自定义中转, and a
            // custom endpoint inherits nothing from a vendor.
            customRelay = selectedCustomRelay,
            onBack = handleBack,
            onSaved = onSaved,
        )
        // [T-module-channel-add-flow] Two new steps: pick a bundled module, then sign it in.
        AddProviderStep.MODULE_LIST -> ModuleChannelPickerScreen(
            onBack = handleBack,
            onPick = { channel ->
                selectedModule = channel
                step = AddProviderStep.MODULE_LOGIN
            },
        )
        AddProviderStep.MODULE_LOGIN -> ModuleChannelLoginScreen(
            channel = selectedModule!!,
            onBack = handleBack,
            onSignedIn = onSaved,
        )
    }
}

// -- Step 1: Choose Provider Type --

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChooseProviderScreen(
    onBack: () -> Unit,
    onSelect: (ProviderType) -> Unit,
    onSelectVoiceTemplate: (com.openminis.app.data.model.VoiceProviderTemplate) -> Unit = {},
    // [T-add-provider-three-groups] Module channels are not ProviderInstances:
    // they are a2a channels whose accounts hold cookies/tokens. The row leaves
    // this screen entirely (it opens the channel list), so the caller supplies
    // the navigation, not the type list.
    onOpenModuleChannels: () -> Unit = {},
    // Custom relay: an OpenAI-compatible endpoint the user names and fills in
    // from scratch — straight to configure, no credential picker.
    onSelectCustomRelay: () -> Unit = {},

) {
    SettingsScaffold(
        title = stringResource(R.string.provider_list_add_provider),
        onBack = onBack,
    ) {
        // [T-add-provider-three-groups] Three groups, eight rows: the six
        // API-compatible providers, one module-channel row, one custom-relay
        // row. The gateway is deliberately absent — it is the routing layer
        // every channel already passes through, not something a user adds.
        //
        // [T-add-provider-no-help-bubble] No footer, so the group heading is a
        // plain label. The ? that carried "you can add several instances of the
        // same provider" sat alone beside a two-character heading and read as a
        // question about the page rather than an answer; the row subtitles now
        // say what each protocol reaches, which is the fact worth surfacing.
        SettingsSection(
            header = stringResource(R.string.add_provider_regular_providers),
        ) {
            providerDisplayOrder.forEachIndexed { index, type ->
                // [T-add-provider-plain-titles] Product names only. The
                // "/ Compatible API" suffix made "Anthropic / Compatible API"
                // three characters longer than the OpenAI row, so it wrapped to
                // two lines while every other row stayed on one — one row in
                // six taller than its neighbours, for a fact the footer below
                // already states ("OpenAI and Anthropic also accept compatible
                // third-party endpoints") and the ? bubble repeats per row.
                val displayTitle = when (type) {
                    ProviderType.openAI -> "OpenAI"
                    ProviderType.anthropic -> "Anthropic"
                    ProviderType.gemini -> "Google Gemini"
                    ProviderType.openRouter -> "OpenRouter"
                    ProviderType.xAI -> "xAI (Grok)"
                    ProviderType.kimiCode -> "Kimi Code"
                    // [T-android-provider-type-parity] Fall back to the enum's
                    // own display name for types this screen doesn't curate.
                    // Gateway is not offered here (it is the routing layer);
                    // its settings entry lives in SettingsCatalog, not this list.
                    ProviderType.gateway,
                    ProviderType.openAIResponses,
                    ProviderType.antigravity,
                    ProviderType.unsupported -> type.displayName
                }
                // Describe which vendors each protocol supports, rather than a
                // raw built-in model count.
                val subtitleRes = when (type) {
                    ProviderType.openAI -> R.string.add_provider_subtitle_openai
                    ProviderType.anthropic -> R.string.add_provider_subtitle_anthropic
                    ProviderType.gemini -> R.string.add_provider_subtitle_gemini
                    ProviderType.openRouter -> R.string.add_provider_subtitle_openrouter
                    ProviderType.xAI -> R.string.add_provider_subtitle_xai
                    ProviderType.kimiCode -> R.string.add_provider_subtitle_kimi
                    // [T-android-provider-type-parity] Not offered for
                    // creation; reuse the OpenAI copy for the Responses API and
                    // a generic line for the undrivable types.
                    ProviderType.openAIResponses -> R.string.add_provider_subtitle_openai
                    ProviderType.gateway,
                    ProviderType.antigravity,
                    ProviderType.unsupported -> R.string.add_provider_subtitle_openai
                }
                val (icon, iconColor) = providerIcon(type).let { (i, c) -> m3Icon(i) to c }
                SettingsRow(
                    title = displayTitle,
                    // [T-add-provider-row-subtitle] Wire the copy that was
                    // already computed two lines up. Without it the six rows
                    // read as six product names, and the only thing separating
                    // OpenAI from Anthropic — which vendors each protocol
                    // actually reaches — was buried in the section's ? bubble
                    // behind a paragraph about multiple instances.
                    subtitle = stringResource(subtitleRes),
                    icon = icon,
                    iconColor = iconColor,
                    onClick = { onSelect(type) },
                    showDivider = true,
                )
            }
        }

        // [T-add-provider-three-groups] Module channels: login by SMS code,
        // token or cookie. These are a2a channels with account pools, not
        // ProviderInstances — the row hands off to the channel list instead of
        // picking a ProviderType. Offered even when no channel is deployed yet,
        // because this is the only way to reach the login flow.
        SettingsSection(header = stringResource(R.string.add_provider_module_channels)) {
            SettingsRow(
                title = stringResource(R.string.add_provider_module_channels_action),
                // [T-add-provider-row-subtitle] Was the section's ? bubble. The
                // one fact that separates this row from the six above it — no
                // API key, you log in instead — is worth one visible line, not a
                // tap; it also keeps this row shaped like the six above it, which
                // now carry their own subtitle.
                subtitle = stringResource(R.string.add_provider_module_channels_subtitle),
                icon = m3Icon(Icons.Outlined.Extension),
                onClick = onOpenModuleChannels,
                showDivider = false,
            )
        }

        // [T-add-provider-three-groups] Custom relay: a user-named endpoint with
        // its own key — the same OpenAI-compatible configure screen, entered
        // with nothing pre-filled so every field starts empty.
        SettingsSection(header = stringResource(R.string.add_provider_custom_group)) {
            SettingsRow(
                title = stringResource(R.string.add_provider_custom_relay),
                // [T-add-provider-row-subtitle] The one row on this page with no
                // second line said less than the six product names above it,
                // which now each explain what they reach. This sentence is the
                // difference the user is choosing between — blank fields you
                // fill in yourself — and it was sitting unused in strings.xml.
                subtitle = stringResource(R.string.add_provider_custom_relay_subtitle),
                // [T-add-provider-distinct-icons] Hub, not AltRoute: OpenRouter
                // sits two cards up with the same forked arrow (mirrored), and
                // on this page they read as the same destination. A hub is what
                // a self-hosted relay actually is — one endpoint in front of
                // many upstreams.
                icon = m3Icon(Icons.Outlined.Hub),
                onClick = onSelectCustomRelay,
                showDivider = false,
            )
        }

        // [T-android-provider-voice] Voice Chat Providers — one row per voice
        // vendor template. Tapping prefills the underlying protocol + base URL
        // and jumps to configure (mirrors iOS voiceProviderSection).
        val templates = com.openminis.app.data.model.VoiceProviderTemplate.all
        val templateNotes = templates.mapNotNull { it.note }
        SettingsSection(
            header = stringResource(R.string.add_provider_voice_chat_providers),
            footer = (
                listOf(stringResource(R.string.add_provider_voice_templates_footer)) + templateNotes
                ).joinToString("\n"),
        ) {
            templates.forEachIndexed { index, template ->
                val capabilityRes = when (template.capability) {
                    com.openminis.app.data.model.VoiceProviderTemplate.Capability.TTS ->
                        R.string.add_provider_voice_capability_tts
                    com.openminis.app.data.model.VoiceProviderTemplate.Capability.ASR ->
                        R.string.add_provider_voice_capability_asr
                    com.openminis.app.data.model.VoiceProviderTemplate.Capability.BOTH ->
                        R.string.add_provider_voice_capability_both
                }
                SettingsRow(
                    title = template.name,
                    subtitle = stringResource(capabilityRes),
                    icon = Icons.Outlined.GraphicEq,
                    onClick = { onSelectVoiceTemplate(template) },
                    showDivider = index < templates.size - 1,
                )
            }
        }
    }
}

// -- Step 2: Choose Credential Type --

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChooseCredentialScreen(
    providerType: ProviderType,
    onBack: () -> Unit,
    onSelect: (ProviderCredential) -> Unit,
) {
    val credentials = availableCredentials(providerType)

    SettingsScaffold(
        title = stringResource(R.string.add_provider_auth_method),
        onBack = onBack,
    ) {
        // [T-auth-page-plain-rows] No section heading and no footer. The title
        // one centimetre above already says 认证方式, and the footer explained
        // OAuth-vs-key to someone looking at two rows labelled OAuth and
        // API 密钥 whose own subtitles say which one signs in where.
        SettingsSection {
            credentials.forEachIndexed { index, credential ->
                val (title, description, icon) = when (credential) {
                    ProviderCredential.apiKey -> Triple(
                        stringResource(R.string.provider_list_api_key),
                        apiKeyDescription(providerType),
                        m3Icon(Icons.Default.Key),
                    )
                    ProviderCredential.oauth -> Triple(
                        "OAuth",
                        oauthDescription(providerType),
                        m3Icon(Icons.Default.Person),
                    )
                }
                SettingsRow(
                    title = title,
                    // [T-add-provider-row-subtitle] Same omission as the six
                    // provider rows: `description` was resolved from
                    // apiKeyDescription/oauthDescription and then dropped, so
                    // the only thing telling these two rows apart sat in the
                    // section's ? bubble.
                    subtitle = description,
                    icon = icon,
                    onClick = { onSelect(credential) },
                    showDivider = index < credentials.size - 1,
                )
            }
        }
    }
}

// [T-hardcoded-strings] These descriptions resolve through stringResource so
// they follow the device locale; the per-type copy tables live in
// AddProviderPresets.kt beside providerDisplayOrder because this file is
// pinned at its architecture ceiling.
// -- Step 3: Configure & Save --

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigureProviderScreen(
    providerType: ProviderType,
    credentialType: ProviderCredential,
    providerRepository: ProviderRepository,
    voiceTemplate: com.openminis.app.data.model.VoiceProviderTemplate? = null,
    // [T-add-provider-three-groups] Entered through the 自定义中转 row: keep the
    // title and the default label vendor-neutral instead of borrowing OpenAI's.
    customRelay: Boolean = false,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    // Compute default label with auto-increment (e.g. "OpenAI", "OpenAI 2", ...)
    // A voice template preseeds its vendor name instead of the protocol name.
    // [T-add-provider-three-groups] A custom relay preseeds NOTHING: the row
    // promises every field starts empty, so the label stays blank and the user
    // decides. The blank-save fallback below is 「自定义中转」, not "OpenAI".
    val config by providerRepository.config.collectAsStateWithLifecycle()
    val customRelayName = stringResource(R.string.add_provider_custom_relay)
    val defaultLabel = remember(config, customRelay) {
        if (customRelay) "" else uniqueInstanceLabel(config.instances.map { it.label }.toSet(), voiceTemplate?.name ?: providerType.displayName)
    }

    var label by remember { mutableStateOf(defaultLabel) }
    // [T-provider-name-chinese-34602, port iOS 7b283951] Gate that stops the auto-incremented default label from clobbering what the user typed (incl. CJK) once the field is edited — the iOS "rejects Chinese" root cause (Telegram 34602).
    var labelEdited by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(defaultLabel, labelEdited) {
        if (!labelEdited) label = defaultLabel
    }
    // [T-android-vendor-presets] Chip pick = deliberate vendor-name label edit (auto-incremented like the default).
    val onVendorLabelPicked: (String) -> Unit = { vendorName ->
        label = uniqueInstanceLabel(config.instances.map { it.label }.toSet(), vendorName)
        labelEdited = true
    }
    var apiKey by remember { mutableStateOf("") }
    // [T-add-provider-default-endpoint] A vendor pick ships its endpoint, so
    // adding one is "paste the key, save": the field opens already carrying
    // https://api.openai.com (the user may still change it). Saving that
    // untouched value is normalised back to "no custom base URL" by
    // [isVendorDefaultEndpoint], so pre-filling changes nothing downstream.
    // 自定义中转 stays empty — that group's whole point is the user's endpoint —
    // and a voice template brings its own.
    var customBaseURL by remember {
        mutableStateOf(
            voiceTemplate?.baseURL
                ?: if (customRelay) "" else defaultEndpointFor(providerType).orEmpty(),
        )
    }

    // [T-voice-template-title] A voice template rides on a protocol type — its
    // `providerType` is openAI or anthropic purely because that is the wire
    // format the vendor speaks. Titling the page from that type announced
    // "配置 OpenAI" to someone who had just tapped ElevenLabs, and the vendor
    // name was the only thing they recognised on the screen.
    val configuredName = when {
        customRelay -> customRelayName
        voiceTemplate != null -> voiceTemplate.name
        else -> providerType.displayName
    }
    SettingsScaffold(
        title = stringResource(R.string.add_provider_configure_provider, configuredName),
        onBack = onBack,
    ) {
        // Identity section — Label only. Each provider auto-suggests a
        // unique label so users don't have to type one for the common case.
        // [T-identity-named-once] The header already names this field ("标识"),
        // and a RowLabel inside repeated it under a different word ("标签") one
        // line lower — one field, two names, three centimetres apart. The only
        // row in the card is the field itself, so the header carries the name.
        SettingsSection(
            header = stringResource(R.string.add_provider_identity),
            footer = stringResource(R.string.add_provider_the_label_is_shown_in_the_provider_list_),
        ) {
            SettingsCardBlock {
                SectionTextField(
                    value = label,
                    onValueChange = {
                        label = it
                        labelEdited = true
                    },
                    placeholder = if (customRelay) customRelayName else providerType.displayName,
                    singleLine = true,
                )
            }
        }

        when (credentialType) {
            ProviderCredential.apiKey -> ApiKeyConfigSection(
                providerType = providerType,
                label = label,
                apiKey = apiKey,
                onApiKeyChange = { apiKey = it },
                customBaseURL = customBaseURL,
                onCustomBaseURLChange = { customBaseURL = it },
                providerRepository = providerRepository,
                initialAppendV1 = voiceTemplate?.appendV1,
                onVendorLabelPicked = onVendorLabelPicked,
                blankLabelFallback = if (customRelay) customRelayName else providerType.displayName,
                // [T-add-provider-three-groups] 自定义中转 has no vendor to inherit
                // from: no preset chips, no default endpoint, and the endpoint is
                // required rather than "leave blank and we fill it in".
                customRelay = customRelay,
                isVoiceTemplate = voiceTemplate != null,
                onSaved = onSaved,
            )
            ProviderCredential.oauth -> OAuthConfigSection(
                providerType = providerType,
                label = label,
                providerRepository = providerRepository,
                onSaved = onSaved,
            )
        }

    }
}
