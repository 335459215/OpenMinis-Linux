package com.openminis.app.automation.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.openminis.app.R
import com.openminis.app.ui.settings.SettingsChoiceRow
import com.openminis.app.ui.settings.SettingsRow

/**
 * [T-rule-edit-settings-rhythm] Extracted from AutomationRuleEditScreen so that
 * file stays under the 800-line cap. The trigger kinds and their picker are a
 * self-contained unit: the screen only needs the enum's value, never its rows.
 */
enum class TriggerKind {
    DAILY, INTERVAL, ONCE, WIFI, BLUETOOTH, POWER, BATTERY_LOW,
    SCREEN_ON, SCREEN_OFF, UNLOCK, NOTIFICATION, APP_OPENED,
}

@Composable
fun TriggerKindPicker(current: TriggerKind, onSelect: (TriggerKind) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // [T-rule-edit-settings-rhythm] 原来是行内一个蓝色 TextButton（只有文字，
    // 看起来像链接而不像字段）。改成设置页同款的值行：左边标题、右边当前
    // 取值，一眼看得出「这一项现在是『指定时间』，可以点」。
    SettingsRow(
        title = stringResource(R.string.automation_rule_field_trigger),
        subtitle = triggerKindLabel(current),
        showChevron = false,
        onClick = { open = true },
    )
    if (open) {
        com.openminis.app.ui.glass.GlassAlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.automation_rule_field_trigger)) },
            text = {
                Column {
                    TriggerKind.entries.forEachIndexed { index, kind ->
                        SettingsChoiceRow(
                            title = triggerKindLabel(kind),
                            selected = kind == current,
                            onSelect = { onSelect(kind); open = false },
                            showDivider = index < TriggerKind.entries.size - 1,
                        )
                    }
                }
            },
            confirmButton = {},
        )
    }
}

@Composable
fun triggerKindLabel(kind: TriggerKind): String = stringResource(
    when (kind) {
        TriggerKind.DAILY -> R.string.automation_rule_trigger_daily
        TriggerKind.INTERVAL -> R.string.automation_rule_trigger_interval
        TriggerKind.ONCE -> R.string.automation_rule_trigger_once
        TriggerKind.WIFI -> R.string.automation_rule_trigger_wifi
        TriggerKind.BLUETOOTH -> R.string.automation_rule_trigger_bluetooth
        TriggerKind.POWER -> R.string.automation_rule_trigger_power
        TriggerKind.BATTERY_LOW -> R.string.automation_rule_trigger_battery_low
        TriggerKind.SCREEN_ON -> R.string.automation_rule_trigger_screen_on
        TriggerKind.SCREEN_OFF -> R.string.automation_rule_trigger_screen_off
        TriggerKind.UNLOCK -> R.string.automation_rule_trigger_unlock
        TriggerKind.NOTIFICATION -> R.string.automation_rule_trigger_notification
        TriggerKind.APP_OPENED -> R.string.automation_rule_trigger_app_opened
    },
)
