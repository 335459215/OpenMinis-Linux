package com.openminis.app.ui.channels

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SettingsInputComponent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.a2a.channels.*
import com.openminis.app.ui.settings.SettingsRow
import com.openminis.app.ui.settings.SettingsScaffold
import com.openminis.app.ui.settings.SettingsSection
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Independent module channels. Account ownership never changes when a tab changes. */
@Composable
fun A2aChannelsScreen(
    viewModel: A2aChannelsViewModel,
    onBack: () -> Unit,
    // [T-provider-list-module-marker] Set when the provider list opened a
    // specific channel row; the screen lands on that channel's detail instead
    // of its channel list. Null keeps the old list-first behaviour.
    initialChannelId: String? = null,
) {
    com.openminis.app.ui.glass.GlassPage {
        A2aChannelsContent(viewModel, onBack, initialChannelId)
    }
}

@Composable
private fun A2aChannelsContent(
    viewModel: A2aChannelsViewModel,
    onBack: () -> Unit,
    initialChannelId: String? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var detail by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var showLogin by remember { mutableStateOf(false) }
    var waitingForLogin by remember { mutableStateOf(false) }
    var showRuntime by remember { mutableStateOf(false) }
    val runtime by com.openminis.app.a2a.A2aGateway.state.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val officialLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val flow = viewModel.state.value.officialLogin
        if (flow != null && result.resultCode == Activity.RESULT_OK && result.data?.getStringExtra(OfficialLoginContract.FLOW_ID) == flow.id) {
            val captured = result.data?.getStringExtra(OfficialLoginContract.CAPTURED)?.let { raw -> runCatching { OfficialLoginContract.decodeCapture(raw) }.getOrNull() }
            viewModel.finishOfficialLogin(flow.id, result.data?.getStringExtra(OfficialLoginContract.CALLBACK), captured)
        } else viewModel.cancelOfficialLogin()
    }
    var account by remember { mutableStateOf<A2aAccount?>(null) }
    val channel = state.channels.firstOrNull { it.id == state.selectedChannelId }
    fun back() { if (detail) detail = false else onBack() }
    BackHandler(enabled = detail) { detail = false }
    LaunchedEffect(Unit) { viewModel.refresh() }
    // [T-provider-list-module-marker] Honour the channel the caller asked for
    // once the catalog has arrived: refresh() populates state.channels and
    // selects nothing, so without this the row the user tapped would open the
    // generic channel list instead of that channel.
    LaunchedEffect(initialChannelId, state.channels) {
        val wanted = initialChannelId ?: return@LaunchedEffect
        if (state.channels.none { it.id == wanted }) return@LaunchedEffect
        if (detail && state.selectedChannelId == wanted) return@LaunchedEffect
        viewModel.selectChannel(wanted)
        tab = 0
        detail = true
    }
    LaunchedEffect(state.officialLogin?.id) {
        state.officialLogin?.let { officialLauncher.launch(OfficialLoginContract.intent(context, it)) }
    }
    LaunchedEffect(detail, tab, state.selectedChannelId, state.busy) {
        if (detail && !state.busy && tab != 0) viewModel.loadDetails(models = tab == 1)
    }
    LaunchedEffect(account?.id, state.busy) {
        if (!state.busy) account?.let { viewModel.loadAccountTasks(it.id) }
    }
    LaunchedEffect(state.lastResult) {
        if (waitingForLogin && state.lastResult?.success == true) {
            showLogin = false
            waitingForLogin = false
        }
    }
    SettingsScaffold(
        title = if (detail) channel?.label.orEmpty() else stringResource(R.string.native_channels_title),
        onBack = ::back,
        actions = {
            IconButton(onClick = { showRuntime = true }) {
                Icon(Icons.Outlined.SettingsInputComponent, stringResource(R.string.native_runtime), Modifier.size(18.dp))
            }
            IconButton(onClick = { viewModel.refresh() }, enabled = !state.loading && !state.busy) {
                Icon(Icons.Outlined.Refresh, stringResource(R.string.a2a_action_refresh), Modifier.size(19.dp))
            }
            if (detail && tab == 0) {
                IconButton(onClick = { showLogin = true }, enabled = !state.busy && channel != null) {
                    Icon(Icons.Outlined.Add, stringResource(R.string.native_account_add), Modifier.size(20.dp))
                }
            }
        },
    ) {
        TextButton(onClick = { showRuntime = true }, modifier = Modifier.padding(horizontal = 12.dp)) {
            Text(stringResource(runtimeLabel(runtime.phase)), style = MaterialTheme.typography.labelSmall)
        }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { error ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                // [T-a2a-chinese-messages] The view model stores the repository's raw message;
                // it is classified here so a Chinese screen never shows an English sentence.
                Text(a2aMessageText(error) ?: error, Modifier.weight(1f).testTag("channel-error"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                IconButton(onClick = viewModel::dismissError) { Icon(Icons.Outlined.Close, stringResource(R.string.common_close), Modifier.size(16.dp)) }
            }
        }
        if (!detail) {
            state.channels.groupBy { it.category }.forEach { (category, channels) ->
                // [T-a2a-chinese-messages] The category is the pack's `provider_category`:
                // "web" for browser sign-in, "agent" for account/token modules.
                SettingsSection(header = categoryLabel(category)) {
                    channels.forEachIndexed { index, item ->
                        SettingsRow(
                            title = item.label,
                            subtitle = if (item.available) null else stringResource(R.string.native_channel_unavailable),
                            onClick = { viewModel.selectChannel(item.id); detail = true; tab = 0 },
                            showDivider = index != channels.lastIndex,
                        )
                    }
                }
            }
            if (!state.loading && state.channels.isEmpty()) ChannelEmpty()
        } else if (channel != null) {
            TabRow(selectedTabIndex = tab, containerColor = androidx.compose.ui.graphics.Color.Transparent) {
                listOf(R.string.native_accounts, R.string.native_models, R.string.native_tasks).forEachIndexed { index, label ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(stringResource(label), style = MaterialTheme.typography.labelMedium) })
                }
            }
            when (tab) {
                0 -> {
                    SettingsSection {
                        state.accounts.forEachIndexed { index, item ->
                            SettingsRow(
                                title = item.name.ifBlank { item.id },
                                subtitle = stringResource(when {
                                    item.needsRelogin -> R.string.native_account_needs_login
                                    item.available -> R.string.native_account_available
                                    else -> R.string.native_account_unavailable
                                }),
                                onClick = { account = item },
                                showDivider = index != state.accounts.lastIndex,
                            )
                        }
                    }
                    if (state.accounts.isEmpty()) ChannelEmpty()
                }
                1 -> ChannelModelsSection(state, onSave = viewModel::saveMapping, onDelete = viewModel::deleteMapping)
                2 -> {
                    ChannelSchedulesSection(state, onSave = viewModel::saveSchedule, onDelete = viewModel::deleteSchedule, onRun = viewModel::runSchedule)
                    ChannelTasks(state, channel, onAccount = { account = it })
                }
            }
        }
    }
    if (showRuntime) ChannelRuntimeSheet(onDismiss = { showRuntime = false })
    if (showLogin && channel != null) {
        ChannelLoginSheet(
            channel = channel,
            methods = state.loginMethods,
            busy = state.busy,
            challenge = state.smsChallenge,
            error = state.error,
            onCredentials = { name, inputs, index -> waitingForLogin = true; viewModel.submitCredentials(name, inputs, index) },
            onSendSms = viewModel::sendSms,
            onVerifySms = { code, name -> waitingForLogin = true; viewModel.verifySms(code, name) },
            onOfficial = { waitingForLogin = true; viewModel.beginOfficialLogin() },
            onDismiss = { showLogin = false; waitingForLogin = false; viewModel.cancelOfficialLogin() },
        )
    }
    account?.let { held -> state.accounts.firstOrNull { it.id == held.id && it.channelId == channel?.id } }?.let { selected ->
        ChannelAccountSheet(
            account = selected,
            channel = channel!!,
            busy = state.busy,
            result = state.lastResult,
            tasks = if (state.tasksAccountId == selected.id) state.tasks else emptyList(),
            onAction = { viewModel.perform(selected.id, it) },
            onUpdate = { name, enabled -> viewModel.updateAccount(selected.id, name, enabled) },
            onDelete = { viewModel.deleteAccount(selected.id) },
            onTask = { viewModel.runTask(selected.id, it) },
            onDismiss = { account = null },
        )
    }
}

@Composable
private fun ChannelEmpty() {
    Text(stringResource(R.string.native_empty), Modifier.padding(24.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ChannelTasks(state: A2aChannelsState, channel: A2aChannel, onAccount: (A2aAccount) -> Unit) {
    state.lastResult?.let { result ->
        SettingsSection {
            // [T-a2a-chinese-messages] Same rule as the error banner: the store keeps the
            // repository's English sentence, the row shows its Chinese equivalent.
            SettingsRow(
                title = a2aMessageText(result.message) ?: result.message,
                showDivider = result.metrics.isNotEmpty(),
            )
            result.metrics.forEachIndexed { index, metric ->
                SettingsRow(title = metric.label, subtitle = metric.value, showDivider = index != result.metrics.lastIndex)
            }
        }
    }
    SettingsSection {
        state.accounts.forEachIndexed { index, account ->
            SettingsRow(title = account.name.ifBlank { account.id }, onClick = { onAccount(account) }, showDivider = index != state.accounts.lastIndex)
        }
    }
    if (state.accounts.isEmpty()) ChannelEmpty()
}
