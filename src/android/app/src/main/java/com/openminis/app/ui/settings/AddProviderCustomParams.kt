package com.openminis.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.provider.ResponseIdleTimeoutSetting
import com.openminis.app.ui.components.RowLabel
import com.openminis.app.ui.components.SectionTextField
import com.openminis.app.ui.theme.m3Icon

/**
 * [T-add-provider-custom-params] The three per-instance knobs that already exist
 * on the provider DETAIL page — custom request headers, the response idle
 * timeout, and a custom User-Agent — carried into the add flow.
 *
 * Why they are here at all: all three are "the endpoint is a relay, not the
 * vendor" settings. Someone adding a compatible endpoint is exactly the person
 * who needs them, and until now they had to save the provider, reopen it, and
 * hunt three separate sections on the detail page. Making them part of the add
 * form is what lets a relay be configured once, correctly.
 *
 * Collapsed by default, and deliberately so: a plain vendor add is "paste key,
 * save", and three more fields above the save button would make the common case
 * look like the complex one. The collapsed row states that they are optional
 * (or how many were filled in) and the card only opens on request — the same
 * collapsed-section shape SettingsComponents' expandable rows already use.
 *
 * NOT a ProviderInstance field: header text lives in ProviderHeaderStore and
 * the timeout in its own prefs file (both per device, see their docs), so this
 * data class is a transient UI holder that the save path writes once the
 * instance id exists.
 */
internal data class AddProviderCustomParams(
    val headersText: String = "",
    val idleTimeoutSeconds: Int = ResponseIdleTimeoutSetting.DEFAULT_SECONDS,
    val userAgent: String = "",
) {
    /** Headers and UA are free text; the timeout only counts when raised off the default. */
    fun filledCount(): Int {
        var n = 0
        if (headersText.isNotBlank()) n++
        if (idleTimeoutSeconds != ResponseIdleTimeoutSetting.DEFAULT_SECONDS) n++
        if (userAgent.isNotBlank()) n++
        return n
    }
}

/**
 * @param showIdleTimeout Mirrors [com.openminis.app.data.model.ProviderInstance.supportsResponseIdleTimeout]:
 *   the value only reaches the Chat Completions stream loop. An instance that
 *   does not have it must not be offered the field on the way in either, or the
 *   user sets a number that is silently never read.
 * @param showUserAgent Mirrors the detail page's gate: only the OpenAI and
 *   Anthropic senders inject a custom UA.
 */
@Composable
internal fun ColumnScope.AddProviderCustomParamsSection(
    params: AddProviderCustomParams,
    onParamsChange: (AddProviderCustomParams) -> Unit,
    showIdleTimeout: Boolean,
    showUserAgent: Boolean,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val filled = params.filledCount()

    SettingsSection(
        footer = stringResource(R.string.add_provider_custom_params_footer),
    ) {
        // [T-compact-input-fields] The collapsed header text and the expanded
        // fields used to sit flush against the card edge (0dp inset) while every
        // sibling section indents 16dp. Wrap the whole block in SettingsCardBlock
        // so the header and both fields line up with the rest of the form.
        SettingsCardBlock {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.add_provider_custom_params),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (filled == 0) {
                    stringResource(R.string.add_provider_custom_params_optional)
                } else {
                    stringResource(R.string.add_provider_custom_params_set, filled)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(
                imageVector = m3Icon(Icons.Default.KeyboardArrowDown),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier
                    .size(20.dp)
                    .rotate(if (expanded) 180f else 0f),
            )
        }

        if (expanded) {
            Spacer(Modifier.height(12.dp))
            // ── Custom request headers ───────────────────────────────────
            RowLabel(text = stringResource(R.string.provider_detail_custom_headers))
            SectionTextField(
                value = params.headersText,
                onValueChange = { onParamsChange(params.copy(headersText = it)) },
                singleLine = false,
                maxLines = 6,
                placeholder = stringResource(R.string.provider_detail_custom_headers_placeholder),
            )

            // ── Response idle timeout ────────────────────────────────────
            if (showIdleTimeout) {
                Spacer(Modifier.height(12.dp))
                IdleTimeoutPicker(
                    seconds = params.idleTimeoutSeconds,
                    onPick = { onParamsChange(params.copy(idleTimeoutSeconds = it)) },
                )
            }

            // ── Custom User-Agent ────────────────────────────────────────
            if (showUserAgent) {
                Spacer(Modifier.height(12.dp))
                RowLabel(text = stringResource(R.string.provider_detail_custom_user_agent))
                SectionTextField(
                    value = params.userAgent,
                    onValueChange = { onParamsChange(params.copy(userAgent = it)) },
                    singleLine = true,
                    placeholder = stringResource(R.string.provider_detail_custom_user_agent_placeholder),
                )
            }
        }
        }
    }
}

/**
 * Presets only — the detail page additionally offers a free-form对话框, which is
 * worth it once a provider exists and its link is a known quantity; here the
 * point is to get the common relay case right in one pass, and five presets
 * cover it without another dialog on the way to Save.
 */
@Composable
private fun IdleTimeoutPicker(seconds: Int, onPick: (Int) -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val label = { value: Int ->
        when (value) {
            ResponseIdleTimeoutSetting.DEFAULT_SECONDS ->
                context.getString(R.string.response_idle_timeout_2min_default)
            300 -> context.getString(R.string.response_idle_timeout_5min)
            600 -> context.getString(R.string.response_idle_timeout_10min)
            1800 -> context.getString(R.string.response_idle_timeout_30min)
            3600 -> context.getString(R.string.response_idle_timeout_60min)
            else -> context.getString(R.string.response_idle_timeout_seconds, value)
        }
    }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { menuOpen = true }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.provider_detail_response_idle_timeout),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = label(seconds),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Icon(
                imageVector = m3Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(18.dp),
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            for (preset in ResponseIdleTimeoutSetting.PRESETS) {
                DropdownMenuItem(
                    text = { Text(label(preset)) },
                    onClick = {
                        menuOpen = false
                        onPick(preset)
                    },
                )
            }
        }
    }
}
