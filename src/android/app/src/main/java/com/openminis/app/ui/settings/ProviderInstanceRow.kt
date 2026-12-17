package com.openminis.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.openminis.app.R
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.repository.ModelRefreshResult
import com.openminis.app.ui.components.SectionDesign
import com.openminis.app.ui.theme.m3Icon
import com.openminis.app.ui.theme.IosGreen
import com.openminis.app.ui.theme.IosRed

@Composable
internal fun ProviderInstanceRow(
    instance: ProviderInstance,
    apiKey: String?,
    isConfigured: Boolean,
    needsReauth: Boolean = false,
    onToggleEnabled: () -> Unit,
    onClick: () -> Unit,
    syncResult: ModelRefreshResult? = null,
    isLoading: Boolean = false,
) {
    val isActive = isConfigured && instance.isEnabled

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            // [T-provider-row-text-column] Every row on this screen used to
            // pick its own leading inset (14 + an 8dp dot + 12 gap here, 14 +
            // a 20dp glyph + 12 in the voice row, 16 + a 28dp tile + 12 in
            // SettingsRow), so three cards stacked vertically started their
            // text at three different x positions. The text column now sits at
            // the one inset the design system already defines:
            // RowHorizontalPadding + SettingsIconTileSize + SettingsIconGap.
            // Leading glyphs are centered inside that tile-sized box, so the
            // dot, the waveform and the model row all line up.
            .padding(
                horizontal = SectionDesign.RowHorizontalPadding,
                vertical = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(SectionDesign.SettingsIconTileSize),
            contentAlignment = Alignment.Center,
        ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(
                    color = when {
                        needsReauth -> IosRed
                        isLoading -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f)
                        isActive -> IosGreen
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
                    },
                    shape = CircleShape,
                ),
        )
        }
        Spacer(Modifier.width(SectionDesign.SettingsIconGap))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = instance.label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.provider_list_api_key), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("·", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                Text(
                    text = when {
                        isLoading -> stringResource(R.string.loading)
                        !apiKey.isNullOrBlank() -> maskKey(apiKey)
                        instance.allowsEmptyAPIKey -> stringResource(R.string.provider_no_key_required)
                        else -> stringResource(R.string.provider_list_no_api_key)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (syncResult != null && syncResult != ModelRefreshResult.SUCCESS_API) {
                val mark = when (syncResult) {
                    ModelRefreshResult.NO_KEY -> stringResource(R.string.provider_sync_mark_nokey)
                    ModelRefreshResult.PRESERVED -> stringResource(R.string.provider_sync_mark_unchanged)
                    else -> stringResource(R.string.provider_sync_mark_failed)
                }
                Text(mark, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 2.dp))
            }
        }
        SettingsSwitch(
            checked = instance.isEnabled,
            onCheckedChange = { onToggleEnabled() },
            // No scale(): SettingsSwitch already opts out of the 48dp
            // minimum touch height, and scaling only shrank the drawn control
            // below the M3 32dp visual spec.
        )
        Spacer(Modifier.width(2.dp))
        Icon(m3Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight), contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(18.dp))
    }
}

private fun maskKey(key: String): String =
    if (key.length <= 8) "****" else key.take(6) + "..." + key.takeLast(4)
