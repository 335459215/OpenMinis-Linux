package com.openminis.app.ui.channels

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.a2a.channels.*
import com.openminis.app.ui.glass.GlassAlertDialog
import com.openminis.app.ui.settings.SettingsSection
import com.openminis.app.ui.settings.SettingsRow
import com.openminis.app.ui.settings.SettingsSwitchRow

@Composable
internal fun ChannelSchedulesSection(state: A2aChannelsState, onSave: (A2aSchedule) -> Unit, onDelete: (String) -> Unit, onRun: (String) -> Unit) {
    if (!state.schedulesReady) return
    var editing by remember { mutableStateOf<A2aSchedule?>(null) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
        IconButton(onClick = { editing = A2aSchedule("", state.selectedChannelId.orEmpty(), "", "") }, enabled = !state.busy) {
            Icon(Icons.Outlined.Add, stringResource(R.string.scheduled_task_new), Modifier.size(20.dp))
        }
    }
    SettingsSection(header = stringResource(R.string.native_action_checkin)) {
        state.schedules.forEachIndexed { index, schedule ->
            SettingsRow(title = schedule.label, subtitle = schedule.time,
                showDivider = index != state.schedules.lastIndex,
                trailing = {
                    IconButton(onClick = { onRun(schedule.id) }, enabled = !state.busy) {
                        Icon(Icons.Outlined.PlayArrow, stringResource(R.string.scheduled_task_run_now), Modifier.size(18.dp))
                    }
                    IconButton(onClick = { editing = schedule }, enabled = !state.busy) {
                        Icon(Icons.Outlined.Edit, stringResource(R.string.common_edit), Modifier.size(18.dp))
                    }
                })
        }
    }
    editing?.let { original ->
        var label by remember(original) { mutableStateOf(original.label) }
        var time by remember(original) { mutableStateOf(original.time) }
        var enabled by remember(original) { mutableStateOf(original.enabled) }
        GlassAlertDialog(
            onDismissRequest = { editing = null }, title = { Text(stringResource(R.string.scheduled_task_edit)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(label, { label = it }, label = { Text(stringResource(R.string.scheduled_task_field_label)) }, singleLine = true)
                OutlinedTextField(time, { time = it }, label = { Text(stringResource(R.string.scheduled_task_field_time)) }, placeholder = { Text("HH:mm") }, singleLine = true)
                SettingsSwitchRow(title = stringResource(R.string.provider_detail_enabled), checked = enabled, onCheckedChange = { enabled = it }, showDivider = false)
                if (original.id.isNotBlank()) TextButton(onClick = { onDelete(original.id); editing = null }, enabled = !state.busy) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                }
            } },
            confirmButton = { TextButton(onClick = { onSave(original.copy(label = label, time = time, enabled = enabled)); editing = null },
                enabled = label.isNotBlank() && Regex("^(?:[01][0-9]|2[0-3]):[0-5][0-9]$").matches(time) && !state.busy) { Text(stringResource(R.string.common_save)) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
