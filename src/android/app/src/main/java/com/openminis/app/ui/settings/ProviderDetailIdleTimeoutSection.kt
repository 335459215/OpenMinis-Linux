package com.openminis.app.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.openminis.app.R
import com.openminis.app.provider.ResponseIdleTimeoutSetting
import com.openminis.app.logging.AppLogger

/**
 * [T-sse-idle-timeout] The "response idle timeout" row: five presets plus a
 * custom value in seconds (30–3600). Ported from upstream 1.15.
 *
 * Lives beside [ProviderDetailScreen] rather than inside it because that file
 * sits at its architecture line ceiling and the ratchet never rises — the same
 * reason [AccountPoolSection] and the credential blocks have their own files.
 *
 * The value is per provider instance and stored on this device only
 * ([ResponseIdleTimeoutSetting]), so it is deliberately not part of the synced
 * config and not in backups: it describes how patient this phone's connection
 * should be, which is not a property of the account.
 */
@Composable
internal fun ResponseIdleTimeoutSection(instanceId: String) {
    val context = LocalContext.current
    var seconds by remember(instanceId) { mutableStateOf(ResponseIdleTimeoutSetting.seconds(context, instanceId)) }
    var menuOpen by remember { mutableStateOf(false) }
    var customOpen by remember { mutableStateOf(false) }

    fun label(value: Int): String = when (value) {
        120 -> context.getString(R.string.response_idle_timeout_2min_default)
        300 -> context.getString(R.string.response_idle_timeout_5min)
        600 -> context.getString(R.string.response_idle_timeout_10min)
        1800 -> context.getString(R.string.response_idle_timeout_30min)
        3600 -> context.getString(R.string.response_idle_timeout_60min)
        else -> context.getString(R.string.response_idle_timeout_seconds, value)
    }

    fun apply(value: Int) {
        ResponseIdleTimeoutSetting.set(context, instanceId, value)
        seconds = ResponseIdleTimeoutSetting.seconds(context, instanceId)
        AppLogger.info(TAG_IDLE_TIMEOUT, "Set responseIdleTimeout=${seconds}s for $instanceId")
    }

    // [T-no-echo-header] The header and the row title were the same string, and
    // this section is one row. The footer rides on the row's ?.
    SettingsSection {
        Box {
            SettingsRow(
                title = stringResource(R.string.provider_detail_response_idle_timeout),
                helpText = stringResource(R.string.provider_detail_response_idle_timeout_footer),
                onClick = { menuOpen = true },
                showChevron = false,
                showDivider = false,
                trailing = {
                    Text(label(seconds), color = MaterialTheme.colorScheme.onSurfaceVariant)
                },
            )
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                for (preset in ResponseIdleTimeoutSetting.PRESETS) {
                    DropdownMenuItem(
                        text = { Text(label(preset)) },
                        onClick = {
                            menuOpen = false
                            apply(preset)
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.response_idle_timeout_custom)) },
                    onClick = {
                        menuOpen = false
                        customOpen = true
                    },
                )
            }
        }
    }

    if (customOpen) {
        var text by remember { mutableStateOf(seconds.toString()) }
        val parsed = text.trim().toIntOrNull()
        val valid = parsed != null && parsed in ResponseIdleTimeoutSetting.MIN_SECONDS..ResponseIdleTimeoutSetting.MAX_SECONDS
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { customOpen = false },
            title = { Text(stringResource(R.string.provider_detail_response_idle_timeout)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { input -> text = input.filter { it.isDigit() }.take(4) },
                    singleLine = true,
                    isError = !valid,
                    label = { Text(stringResource(R.string.response_idle_timeout_seconds_field)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = valid,
                    onClick = {
                        customOpen = false
                        parsed?.let { apply(it) }
                    },
                ) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(onClick = { customOpen = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

private const val TAG_IDLE_TIMEOUT = "ProviderDetail"

