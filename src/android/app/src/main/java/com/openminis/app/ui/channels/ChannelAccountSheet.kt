package com.openminis.app.ui.channels

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.a2a.channels.*
import com.openminis.app.ui.chat.StandardChatSheet
import com.openminis.app.ui.settings.SettingsRow
import com.openminis.app.ui.settings.SettingsSection
import com.openminis.app.ui.settings.SettingsSwitchRow
import com.openminis.app.ui.glass.GlassAlertDialog

@Composable
internal fun ChannelAccountSheet(
    account: A2aAccount,
    channel: A2aChannel,
    busy: Boolean,
    result: A2aActionResult?,
    tasks: List<A2aTask> = emptyList(),
    onAction: (A2aAccountAction) -> Unit,
    onUpdate: (String?, Boolean?) -> Unit,
    onDelete: () -> Unit,
    onTask: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var rename by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var name by remember(account.id, account.name) { mutableStateOf(account.name) }
    StandardChatSheet(title = account.name.ifBlank { account.id }, onDismiss = onDismiss, heightFraction = 0.65f) {
        Column {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            SettingsSection {
                SettingsRow(title = channel.label, subtitle = account.id, showDivider = false)
                SettingsSwitchRow(title = stringResource(R.string.provider_detail_enabled), checked = account.enabled,
                    enabled = !busy, onCheckedChange = { onUpdate(null, it) })
                SettingsRow(title = stringResource(R.string.common_edit), onClick = if (busy) null else ({ rename = true }))
                SettingsRow(title = stringResource(R.string.common_delete), titleColor = MaterialTheme.colorScheme.error,
                    onClick = if (busy) null else ({ deleting = true }), showDivider = false)
            }
            val supported = channel.supportedActions + if (account.canRefresh) setOf(A2aAccountAction.REFRESH) else emptySet()
            SettingsSection {
                supported.forEachIndexed { index, action ->
                    val label = stringResource(when (action) {
                        A2aAccountAction.REFRESH -> R.string.native_action_refresh
                        A2aAccountAction.CHECK_IN -> R.string.native_action_checkin
                        A2aAccountAction.KEEP_ALIVE -> R.string.native_action_keepalive
                        A2aAccountAction.USAGE -> R.string.native_action_usage
                    })
                    SettingsRow(
                        title = label,
                        icon = when (action) {
                            A2aAccountAction.REFRESH -> Icons.Outlined.Refresh
                            A2aAccountAction.CHECK_IN -> Icons.Outlined.CheckCircle
                            A2aAccountAction.KEEP_ALIVE -> Icons.Outlined.FavoriteBorder
                            A2aAccountAction.USAGE -> Icons.Outlined.Insights
                        },
                        onClick = if (busy) null else ({ onAction(action) }),
                        showDivider = index != supported.size - 1,
                    )
                }
            }
            result?.let { response ->
                // [T-a2a-chinese-messages] `response.message` comes from the repository, which is
                // English by contract; classify it here.
                Text(a2aMessageText(response.message) ?: response.message, Modifier.padding(20.dp), style = MaterialTheme.typography.bodySmall, color = if (response.success) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                response.metrics.forEach { metric ->
                    SettingsRow(title = metric.label, subtitle = metric.value, showDivider = false)
                }
            }
            if (tasks.isNotEmpty()) SettingsSection {
                tasks.forEachIndexed { index, task ->
                    // [T-a2a-chinese-messages] Title and status: the title is usually the server's,
                    // the status is always a wire value.
                    SettingsRow(title = a2aTaskTitle(task.id, task.title), subtitle = listOfNotNull(a2aTaskStatus(task.status), task.points).joinToString(" · "),
                        onClick = if (task.canRun && !busy) ({ onTask(task.id) }) else null,
                        showDivider = index != tasks.lastIndex)
                }
            }
        }
    }
    if (rename) GlassAlertDialog(
        onDismissRequest = { rename = false },
        title = { Text(stringResource(R.string.common_edit)) },
        text = { OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.native_account_name)) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onUpdate(name, null); rename = false }, enabled = name.isNotBlank() && !busy) { Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onClick = { rename = false }) { Text(stringResource(R.string.cancel)) } },
    )
    if (deleting) GlassAlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.common_delete)) },
        text = { Text(account.name.ifBlank { account.id }) },
        confirmButton = { TextButton(onClick = { onDelete(); deleting = false }, enabled = !busy) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
