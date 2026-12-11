package com.openminis.app.ui.channels

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openminis.app.R
import com.openminis.app.a2a.*
import com.openminis.app.ui.chat.StandardChatSheet
import com.openminis.app.ui.settings.SettingsRow
import com.openminis.app.ui.settings.SettingsSection
import com.openminis.app.ui.settings.SettingsSwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Service lifecycle is separate from an individual account's keep-alive action. */
@Composable
internal fun ChannelRuntimeSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val state by A2aGateway.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var keepAlive by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(context) { keepAlive = withContext(Dispatchers.IO) { A2aPrefs.keepAlive(context) } }
    fun launch(restart: Boolean) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    if (restart) A2aGateway.restart(context) else A2aGateway.start(context)
                }
                error = result.exceptionOrNull()?.javaClass?.simpleName
                if (result.isSuccess && keepAlive) A2aKeepAliveService.start(context)
            } finally { busy = false }
        }
    }
    StandardChatSheet(title = stringResource(R.string.native_runtime), onDismiss = onDismiss, heightFraction = 0.6f) {
        Column {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            SettingsSection {
                SettingsRow(title = stringResource(runtimeLabel(state.phase)), subtitle = state.errorType ?: error, showDivider = false)
            }
            SettingsSection {
                SettingsRow(title = stringResource(R.string.a2a_action_start), icon = Icons.Outlined.PlayArrow,
                    helpText = stringResource(R.string.native_runtime_help),
                    onClick = if (busy) null else ({ launch(false) }))
                SettingsRow(title = stringResource(R.string.a2a_action_restart), icon = Icons.Outlined.RestartAlt,
                    onClick = if (busy) null else ({ launch(true) }))
                SettingsRow(title = stringResource(R.string.a2a_action_stop), icon = Icons.Outlined.Stop,
                    showDivider = false,
                    onClick = {
                        A2aPrefs.setGatewayWanted(context, false)
                        A2aGateway.stop()
                        A2aKeepAliveService.stop(context)
                    })
            }
            SettingsSection {
                SettingsSwitchRow(title = stringResource(R.string.native_service_keepalive), checked = keepAlive,
                    helpText = stringResource(R.string.native_service_keepalive_help), showDivider = false,
                    onCheckedChange = { enabled ->
                        keepAlive = enabled
                        A2aPrefs.setKeepAlive(context, enabled)
                        if (enabled) A2aKeepAliveService.start(context) else A2aKeepAliveService.stop(context)
                    })
            }
        }
    }
}

internal fun runtimeLabel(phase: A2aGatewayPhase): Int = when (phase) {
    A2aGatewayPhase.STOPPED -> R.string.native_runtime_stopped
    A2aGatewayPhase.STARTING -> R.string.native_runtime_starting
    A2aGatewayPhase.READY -> R.string.native_runtime_ready
    A2aGatewayPhase.DEGRADED -> R.string.native_runtime_degraded
    A2aGatewayPhase.STOPPING -> R.string.native_runtime_stopping
    A2aGatewayPhase.FAILED -> R.string.native_runtime_failed
}
