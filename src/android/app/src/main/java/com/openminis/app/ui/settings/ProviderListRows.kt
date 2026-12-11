package com.openminis.app.ui.settings

import com.openminis.app.ui.theme.m3Icon
import com.openminis.app.ui.theme.IosGreen
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.key
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderRowSnapshot
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.data.repository.ModelRefreshResult
import com.openminis.app.a2a.channels.A2aAccount
import com.openminis.app.a2a.channels.A2aChannel
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import com.openminis.app.ui.components.MinisAlertDialog
import com.openminis.app.ui.components.SectionDesign
import com.openminis.app.ui.components.SwipeRowAction
import com.openminis.app.ui.components.SwipeRowActions
import com.openminis.app.R

/**
 * The rows the provider list is built from: an API provider (swipe to edit or
 * delete), a shadow Voice Service entry, and a module channel.
 *
 * Split out of ProviderListScreen.kt to stay under the architecture line
 * ceiling. Nothing here reads or writes list state — every row takes what it
 * shows and a callback for what it does, so the screen keeps owning the data
 * and these stay plain renderers.
 */

/**
 * [T-provider-list-divider-visible] The line between two rows of the provider
 * list.
 *
 * The list had three copies of the same inline Box, all 0.5dp tall with a
 * hand-picked `start = 38.dp` inset, and pixel scans of the rendered screen
 * found NO line at all between two rows — not a faint one, white 255 from the
 * bottom of one title to the top of the next. Two things were wrong and both
 * are fixed here rather than at each call site:
 *
 * 1. Thickness. 0.5dp is 1.5px at the 480dpi this device runs at; a sub-pixel
 *    row does not survive being rounded into the row stack. 1dp is 3px and
 *    always lands on whole pixels.
 * 2. Inset. The text column on every row of this screen starts at
 *    RowHorizontalPadding + SettingsIconTileSize + SettingsIconGap (56dp), so
 *    the line has to start there; 38dp cut through the leading status dot.
 *    The end inset matches SettingsRow so a card never shows a stub of line
 *    against its right edge.
 *
 * Callers place this INSIDE a Column together with its row: as a bare sibling
 * of the row inside a ReorderableColumn item the Box was measured away, which
 * is the other half of why nothing showed.
 */
@Composable
internal fun ProviderRowDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = SectionDesign.RowHorizontalPadding +
                    SectionDesign.SettingsIconTileSize +
                    SectionDesign.SettingsIconGap,
                end = SectionDesign.RowHorizontalPadding,
            )
            .height(1.dp)
            .background(SectionDesign.dividerColor()),
    )
}

/**
 * [T-android-swipe-row-actions] Same dialog copy and same repository call as
 * ProviderDetailScreen's "Delete Provider" button, so swipe-delete and
 * detail-delete cannot drift apart.
 */
@Composable
internal fun ProviderDeleteDialog(
    target: ProviderInstance,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    MinisAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.provider_detail_delete_provider),
        text = stringResource(
            R.string.provider_detail_delete_provider_confirm,
            target.label,
        ),
        confirmText = stringResource(R.string.common_delete),
        isDestructive = true,
        onConfirm = onConfirm,
    )
}

@Composable
internal fun ProviderSwipeableRow(
    instance: ProviderInstance,
    providerRepository: ProviderRepository,
    onProviderClick: (String) -> Unit,
    onRequestDelete: () -> Unit,
    syncResult: ModelRefreshResult? = null,
    snapshot: ProviderRowSnapshot = ProviderRowSnapshot(),
) {
    // Provider rows used to perform model-store, key-store and OAuth reads
    // synchronously during composition. With several instances that made
    // entering Settings block the main thread before the first frame. Keep a
    // small row snapshot and populate it off-main; the row can render its
    // neutral state while the snapshot is being prepared.
    SwipeRowActions(
        actions = listOf(
            SwipeRowAction(
                label = stringResource(R.string.common_edit),
                icon = Icons.Filled.Edit,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                onClick = { onProviderClick(instance.id) },
            ),
            SwipeRowAction(
                label = stringResource(R.string.common_delete),
                icon = Icons.Filled.Delete,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                onClick = onRequestDelete,
            ),
        ),
    ) {
        ProviderInstanceRow(
            instance = instance,
            modelCount = snapshot.modelCount,
            apiKey = snapshot.apiKey,
            isConfigured = snapshot.isConfigured,
            needsReauth = snapshot.needsReauth,
            isLoading = !snapshot.loaded,
            pinned = instance.pinned,
            onTogglePinned = {
                providerRepository.setInstancePinned(instance.id, !instance.pinned)
            },
            onClick = { onProviderClick(instance.id) },
            syncResult = syncResult,
        )
    }
}

/** One shadow Voice Service row: name + ASR/TTS model counts. */
@Composable
internal fun ShadowVoiceRow(
    shadow: ProviderRepository.ShadowVoiceProvider,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            // [T-provider-row-text-column] Same text column as the other two
            // rows on this screen — see ProviderInstanceRow. The waveform is
            // centered in a tile-sized box so the 20dp glyph and the 8dp dot
            // land their text at the same x.
            .padding(
                horizontal = SectionDesign.RowHorizontalPadding,
                vertical = 12.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(SectionDesign.SettingsIconTileSize),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = m3Icon(Icons.Outlined.GraphicEq),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.width(SectionDesign.SettingsIconGap))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = shadow.displayName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            val parts = buildList {
                if (shadow.inputModels.isNotEmpty()) {
                    add(stringResource(R.string.voice_services_stt_count, shadow.inputModels.size))
                }
                if (shadow.outputModels.isNotEmpty()) {
                    add(stringResource(R.string.voice_services_tts_count, shadow.outputModels.size))
                }
            }
            if (parts.isNotEmpty()) {
                Text(
                    text = parts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // [T-provider-row-text-column] One line: this row's job is
                    // "how many voices", and a wrapped "型" on its own line
                    // reads as a layout bug. The count strings are worded to
                    // fit one line in every locale we ship.
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = m3Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(20.dp),
        )
    }
}

// [T-provider-list-module-marker] A module channel, drawn in the same list as
// the API providers — because from the user's side there is one list of
// channels, not two.
//
// Three differences from ProviderInstanceRow, all of them deliberate:
//
//  1. The mark sits right after the NAME (user's wording: "在那个渠道的右上角
//     小图标表示这是模块渠道"), not in the trailing slot: the one thing that
//     tells a module channel apart at a glance is that it was signed into with
//     an SMS code / token / cookie rather than a key, and that is a property of
//     the channel's identity, so it belongs with the name.
//  2. No star and no drag. Pinning and ordering are persisted against
//     ProviderInstance.sortOrder; a module channel has no such field, so
//     offering the controls would write nothing.
//  3. The second line reports ACCOUNTS, not a key: a module channel's pool is
//     accounts (each with its own expiry and relogin state), which is exactly
//     the distinction the two kinds exist to keep apart. No "module channel"
//     prefix — the glyph already says that; repeating it costs the line.
@Composable
internal fun ModuleChannelRow(
    channel: A2aChannel,
    accounts: List<A2aAccount>,
    onClick: () -> Unit,
) {
    val usable = accounts.count { it.available && !it.needsRelogin }
    val status = when {
        accounts.isEmpty() -> stringResource(R.string.a2a_login_signed_out)
        usable == 0 -> stringResource(R.string.native_account_needs_login)
        else -> stringResource(R.string.a2a_login_signed_in)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            // [T-provider-row-text-column] Same text column as the other two
            // rows on this screen — see ProviderInstanceRow.
            .padding(
                horizontal = SectionDesign.RowHorizontalPadding,
                vertical = 12.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(SectionDesign.SettingsIconTileSize),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(
                        color = when {
                            !channel.available -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
                            usable > 0 -> IosGreen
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = channel.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(5.dp))
                Icon(
                    imageVector = m3Icon(Icons.AutoMirrored.Outlined.Login),
                    contentDescription = stringResource(R.string.add_provider_module_channels),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = buildString {
                    append(status)
                    if (accounts.isNotEmpty()) {
                        append(" · ")
                        append(stringResource(R.string.provider_list_accounts_count, accounts.size))
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = m3Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(20.dp),
        )
    }
}

