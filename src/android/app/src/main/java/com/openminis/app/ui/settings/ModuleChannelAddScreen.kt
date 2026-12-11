package com.openminis.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openminis.app.R
import com.openminis.app.a2a.channels.A2aBundledCatalog
import com.openminis.app.a2a.channels.A2aChannel
import com.openminis.app.a2a.channels.A2aChannelRepository
import com.openminis.app.a2a.channels.A2aLoginPrompt
import com.openminis.app.a2a.channels.resolveLoginInputs
import com.openminis.app.ui.channels.OfficialLoginContract
import com.openminis.app.ui.components.MinisButton
import com.openminis.app.ui.components.RowLabel
import com.openminis.app.ui.components.SectionTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * [T-module-channel-add-flow] Step between "Module channels" and a module's sign-in page.
 *
 * The list comes from [A2aBundledCatalog], i.e. the packs shipped inside the APK, not from the
 * gateway: a module that has never been signed in is not "deployed" yet, so the gateway's own
 * snapshot cannot see it. Signing in is what deploys it — after that the row shows up on the
 * provider list like any other provider.
 */
@Composable
internal fun ModuleChannelPickerScreen(
    onBack: () -> Unit,
    onPick: (A2aChannel) -> Unit,
) {
    val context = LocalContext.current
    // Bundled catalog parsing touches assets and a small local directory; it is fast but it is
    // still disk work, so it happens once off the composition thread.
    var channels by remember { mutableStateOf<List<A2aChannel>?>(null) }
    // Modules already deployed show a quiet "Added" on the right, the way the rest of the
    // app marks an installed thing. It is read from the gateway snapshot and simply stays
    // empty when the local service is not running — the list itself never depends on it.
    var added by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(Unit) {
        val context2 = context.applicationContext
        val catalog = withContext(Dispatchers.IO) { A2aBundledCatalog.load(context2) }
        channels = catalog
        added = withContext(Dispatchers.IO) {
            runCatching {
                A2aChannelRepository.create(context2).snapshot().channels.map { it.id }.toSet()
            }.getOrDefault(emptySet())
        }
    }
    val loaded = channels
    SettingsScaffold(title = stringResource(R.string.add_provider_module_channels), onBack = onBack) {
        if (loaded == null) {
            Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                CircularProgressIndicator()
            }
            return@SettingsScaffold
        }
        if (loaded.isEmpty()) {
            Text(
                stringResource(R.string.module_channels_login_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 16.dp),
            )
            return@SettingsScaffold
        }
        Text(
            stringResource(R.string.module_channels_pick_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 6.dp, bottom = 2.dp),
        )
        // Web modules first: they are the ones that need a browser round-trip, which is the part
        // people look for by name. Account/token modules follow.
        val groups = listOf(
            "web" to R.string.module_channels_group_web,
            "agent" to R.string.module_channels_group_agent,
        )
        groups.forEach { (category, headerRes) ->
            val rows = loaded.filter { it.category == category }
            if (rows.isEmpty()) return@forEach
            SettingsSection(header = stringResource(headerRes)) {
                rows.forEachIndexed { index, channel ->
                    SettingsRow(
                        title = channel.label,
                        subtitle = stringResource(loginMethodRes(channel)),
                        onClick = { onPick(channel) },
                        showDivider = index != rows.lastIndex,
                        trailing = if (channel.id in added) {
                            {
                                Text(
                                    stringResource(R.string.module_channels_added),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}

/**
 * The subtitle describes how this module signs in. It is derived from the adapter the pack ships,
 * not from [A2aChannel.smsSupported] and friends: those flags are only filled in by the gateway
 * snapshot for already deployed channels, and every channel here is by definition not deployed yet.
 */
private fun loginMethodRes(channel: A2aChannel): Int {
    val adapter = channel.loginAdapter ?: return R.string.module_channels_login_unavailable
    return when {
        adapter.sms != null -> R.string.module_channels_login_sms
        adapter.official != null -> R.string.module_channels_login_official
        adapter.manualMethod != null && adapter.credentialFallbackAllowed -> R.string.module_channels_login_manual
        else -> R.string.module_channels_login_unavailable
    }
}

/**
 * [T-module-channel-add-flow] The per-module sign-in page, reached from the picker.
 *
 * One page, one primary action: the pack decides which of the three flows exists (SMS code,
 * official page, typed credentials), and the other available ones are offered underneath as
 * plain text rows rather than as competing buttons.
 */
@Composable
internal fun ModuleChannelLoginScreen(
    channel: A2aChannel,
    onBack: () -> Unit,
    onSignedIn: () -> Unit,
) {
    val context = LocalContext.current
    val vm: ModuleChannelLoginViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        key = channel.id,
        factory = ModuleChannelLoginViewModel.factory(context, channel.id),
    )
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(channel.id) { vm.load() }

    val adapter = channel.loginAdapter
    val smsAvailable = adapter?.sms != null
    val officialAvailable = adapter?.official != null
    val manualMethod = adapter?.manualMethod?.takeIf { adapter.credentialFallbackAllowed }
    val availableMethods = state.methods.filter { it.supported && manualMethod != null }
    var mode by remember(channel.id) { mutableStateOf(initialMode(channel)) }
    var name by remember(channel.id) { mutableStateOf("") }
    var phone by remember(channel.id) { mutableStateOf("") }
    var code by remember(channel.id) { mutableStateOf("") }
    val inputs = remember(channel.id) { mutableStateMapOf<String, String>() }
    val method = availableMethods.firstOrNull()
    val resolved = method?.let { resolveLoginInputs(it, inputs) }
    var retrySeconds by remember(state.challenge) { mutableIntStateOf(state.challenge?.retryAfterSeconds ?: 0) }
    LaunchedEffect(state.challenge) {
        retrySeconds = state.challenge?.retryAfterSeconds ?: 0
        while (retrySeconds > 0) {
            delay(1000)
            retrySeconds--
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val flow = state.official
        if (flow != null && result.resultCode == android.app.Activity.RESULT_OK &&
            result.data?.getStringExtra(OfficialLoginContract.FLOW_ID) == flow.id
        ) {
            val captured = result.data?.getStringExtra(OfficialLoginContract.CAPTURED)
                ?.let { raw -> runCatching { OfficialLoginContract.decodeCapture(raw) }.getOrNull() }
            vm.finishOfficial(flow.id, result.data?.getStringExtra(OfficialLoginContract.CALLBACK), captured)
        } else {
            vm.cancelOfficial()
        }
    }
    LaunchedEffect(state.official?.id) {
        state.official?.let { launcher.launch(OfficialLoginContract.intent(context, it)) }
    }
    LaunchedEffect(state.connected) {
        if (state.connected) onSignedIn()
    }

    // [T-module-login-scroll-owner] SettingsScaffold scrolls its own column by
    // default, so wrapping the form in a second verticalScroll gave the inner
    // one an infinite max height and Compose threw
    // "Vertically scrollable component was measured with an infinity maximum
    // height constraints" the moment any module was opened — the whole login
    // flow was unreachable. Exactly one scroll owner is allowed: the form keeps
    // it (it also carries imePadding, so the keyboard pushes the fields up
    // instead of covering them), and the scaffold stops scrolling.
    SettingsScaffold(title = channel.label, onBack = onBack, scrollable = false) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 20.dp),
        ) {
            Text(
                stringResource(R.string.module_channels_login_pending),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 14.dp, bottom = 18.dp),
            )
            if (state.loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            when (mode) {
                Mode.OFFICIAL -> OfficialPane(
                    busy = state.busy,
                    onOpen = { vm.beginOfficial(adapter?.official?.defaultMethodIndex) },
                )
                Mode.SMS -> SmsPane(
                    name = name,
                    onName = { name = it },
                    phone = phone,
                    onPhone = { phone = it },
                    code = code,
                    onCode = { code = it },
                    retrySeconds = retrySeconds,
                    busy = state.busy,
                    challengeSent = state.challenge != null,
                    onSend = { vm.sendSms(phone.trim()) },
                    onSubmit = { vm.verifySms(code.trim(), name.trim()) },
                )
                Mode.MANUAL -> ManualPane(
                    name = name,
                    onName = { name = it },
                    prompts = resolved?.prompts.orEmpty(),
                    inputs = inputs,
                    canSubmit = !state.busy && resolved != null && resolved.prompts.all {
                        it.optional || !resolved.inputs[it.key].isNullOrBlank()
                    },
                    onSubmit = { vm.submitCredentials(name.trim(), resolved?.inputs.orEmpty(), method?.index) },
                )
            }
            state.errorRes?.let { res ->
                Text(
                    stringResource(res),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            val alternates = buildList {
                if (officialAvailable && mode != Mode.OFFICIAL) add(Mode.OFFICIAL to R.string.module_channels_login_switch_official)
                if (smsAvailable && mode != Mode.SMS) add(Mode.SMS to R.string.module_channels_login_switch_sms)
                if (availableMethods.isNotEmpty() && mode != Mode.MANUAL) add(Mode.MANUAL to R.string.module_channels_login_switch_manual)
            }
            if (alternates.isNotEmpty()) {
                Spacer(Modifier.height(22.dp))
                alternates.forEach { (target, labelRes) ->
                    SettingsRow(
                        title = stringResource(labelRes),
                        onClick = { mode = target },
                        showDivider = false,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                stringResource(R.string.module_channels_login_privacy),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private enum class Mode { OFFICIAL, SMS, MANUAL }

private fun initialMode(channel: A2aChannel): Mode {
    val adapter = channel.loginAdapter
    return when {
        adapter?.sms != null -> Mode.SMS
        adapter?.official != null -> Mode.OFFICIAL
        else -> Mode.MANUAL
    }
}

@Composable
private fun OfficialPane(busy: Boolean, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.a2a_action_login),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        Text(
            stringResource(R.string.module_channels_login_official_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 16.dp),
        )
        MinisButton(onClick = onOpen, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.module_channels_login_open_official))
        }
    }
}

@Composable
private fun SmsPane(
    name: String,
    onName: (String) -> Unit,
    phone: String,
    onPhone: (String) -> Unit,
    code: String,
    onCode: (String) -> Unit,
    retrySeconds: Int,
    busy: Boolean,
    challengeSent: Boolean,
    onSend: () -> Unit,
    onSubmit: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        RowLabel(stringResource(R.string.native_account_name))
        SectionTextField(value = name, onValueChange = onName, placeholder = null)
        RowLabel(stringResource(R.string.native_phone))
        SectionTextField(
            value = phone,
            onValueChange = onPhone,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        )
        MinisButton(onClick = onSend, enabled = phone.isNotBlank() && !busy && retrySeconds == 0, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (retrySeconds > 0) stringResource(R.string.native_sms_retry, retrySeconds)
                else stringResource(R.string.native_sms_send),
            )
        }
        if (challengeSent) {
            RowLabel(stringResource(R.string.native_sms_code))
            SectionTextField(
                value = code,
                onValueChange = onCode,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
            MinisButton(
                onClick = onSubmit,
                enabled = code.isNotBlank() && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.native_login_submit)) }
        }
    }
}

@Composable
private fun ManualPane(
    name: String,
    onName: (String) -> Unit,
    prompts: List<A2aLoginPrompt>,
    inputs: MutableMap<String, String>,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        RowLabel(stringResource(R.string.native_account_name))
        SectionTextField(value = name, onValueChange = onName)
        prompts.forEach { prompt ->
            RowLabel(prompt.label)
            SectionTextField(
                value = inputs[prompt.key].orEmpty(),
                onValueChange = { inputs[prompt.key] = it },
                placeholder = prompt.placeholder.takeIf { it.isNotBlank() },
                visualTransformation = if (prompt.secret) PasswordVisualTransformation() else VisualTransformation.None,
            )
        }
        MinisButton(onClick = onSubmit, enabled = canSubmit, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.native_login_submit))
        }
    }
}
