package com.openminis.app.ui.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.model.ModelEntry
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.repository.ModelRefreshResult
import com.openminis.app.data.repository.ProviderRefreshMarks
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.data.repository.previewModels
import com.openminis.app.logging.AppLogger
import com.openminis.app.ui.chat.ModelBrandIcon
import com.openminis.app.ui.chat.ModelBrandResolver
import com.openminis.app.ui.components.MinisAlertDialog
import com.openminis.app.ui.components.MinisOutlinedButton
import com.openminis.app.ui.components.MinisSmallButton
import com.openminis.app.ui.components.MinisSmallTextButton
import com.openminis.app.ui.theme.m3Icon
import kotlinx.coroutines.launch

private const val TAG = "ProviderDetailModels"

/**
 * [T-model-pick-after-refresh] Models section extracted from
 * [ProviderDetailScreen] (at its architecture line ceiling) and reworked:
 *  - Refresh now PREVIEWS the vendor list and lets the user tick which models
 *    to add (instead of replaceEntries adding every model at once).
 *  - Long-press enters multi-select mode; batch hide / show / delete.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ProviderDetailModelsSection(
    instance: ProviderInstance,
    entries: List<ModelEntry>,
    providerRepository: ProviderRepository,
    onModelEntryClick: (String) -> Unit,
    onAddCustomModel: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val exportContext = LocalContext.current
    val context = exportContext
    var isRefreshing by remember { mutableStateOf(false) }
    var refreshNote by remember { mutableStateOf(ProviderRefreshMarks.get(exportContext, instance.id)) }
    var entryToDelete by remember { mutableStateOf<ModelEntry?>(null) }
    // [T-model-multi-select] long-press selection mode (batch ops).
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Candidates from the last Refresh preview; non-null shows the picker dialog.
    var candidates by remember { mutableStateOf<List<LLMModel>?>(null) }
    var pickerSelection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pickerMessage by remember { mutableStateOf<String?>(null) }

    fun toggleSelect(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    fun exitSelection() {
        selectionMode = false
        selectedIds = emptySet()
    }

    SettingsSection(
        header = stringResource(R.string.provider_detail_models_count_header, entries.size),
    ) {
        SettingsRow(
            title = stringResource(if (isRefreshing) R.string.provider_detail_refreshing else R.string.provider_detail_refresh_models),
            subtitle = refreshNote?.let { note ->
                stringResource(when (note) {
                    ModelRefreshResult.NO_KEY -> R.string.provider_sync_mark_nokey
                    ModelRefreshResult.PRESERVED -> R.string.provider_sync_mark_unchanged
                    ModelRefreshResult.FAILURE -> R.string.provider_sync_mark_failed
                    ModelRefreshResult.NOT_FOUND -> R.string.provider_sync_mark_not_found
                    ModelRefreshResult.CONNECTION_FAILED -> R.string.provider_sync_mark_connection
                    ModelRefreshResult.INVALID_RESPONSE -> R.string.provider_sync_mark_invalid
                    ModelRefreshResult.SUCCESS_API -> R.string.provider_sync_mark_synced
                    ModelRefreshResult.SUCCESS_BUILTIN -> R.string.provider_sync_mark_builtin
                })
            },
            onClick = if (isRefreshing) {
                {}
            } else {
                {
                    isRefreshing = true
                    pickerMessage = null
                    scope.launch {
                        try {
                            val models = providerRepository.previewModels(instance, forceRefresh = true)
                            val existingIds = entries.map { it.baseModel.id }.toSet()
                            val fresh = models.filter { it.id !in existingIds }
                            if (fresh.isEmpty()) {
                                val mark = if (models.isEmpty()) ModelRefreshResult.FAILURE else ModelRefreshResult.PRESERVED
                                refreshNote = mark
                                ProviderRefreshMarks.record(exportContext, instance.id, mark)
                                pickerMessage = context.getString(R.string.provider_models_no_new)
                            } else {
                                pickerSelection = emptySet()
                                candidates = fresh
                            }
                        } catch (e: Exception) {
                            AppLogger.warning(TAG, "preview models failed for ${instance.id}: ${e.message}")
                            refreshNote = ModelRefreshResult.FAILURE
                        } finally {
                            isRefreshing = false
                        }
                    }
                }
            },
            showChevron = false,
            trailing = {
                Icon(
                    m3Icon(Icons.Default.Refresh),
                    contentDescription = stringResource(R.string.provider_detail_refresh_models),
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            showDivider = true,
        )

        if (pickerMessage != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = pickerMessage!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // [T-model-multi-select] Selection action bar (long-press to enter).
        if (selectionMode) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.provider_models_selected_count, selectedIds.size),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    MinisSmallTextButton(onClick = { exitSelection() }) { Text(stringResource(R.string.common_cancel)) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MinisSmallButton(onClick = {
                        entries.filter { it.id in selectedIds }.forEach {
                            providerRepository.updateEntry(it.copy(isHidden = true))
                        }
                        exitSelection()
                    }, enabled = selectedIds.isNotEmpty(), modifier = Modifier.weight(1f)) { Text(stringResource(R.string.provider_detail_hide_model)) }
                    MinisSmallButton(onClick = {
                        entries.filter { it.id in selectedIds }.forEach {
                            providerRepository.updateEntry(it.copy(isHidden = false))
                        }
                        exitSelection()
                    }, enabled = selectedIds.isNotEmpty(), modifier = Modifier.weight(1f)) { Text(stringResource(R.string.provider_detail_show_model)) }
                    MinisSmallButton(onClick = {
                        entries.filter { it.id in selectedIds }.forEach { providerRepository.removeEntry(it.id) }
                        exitSelection()
                    }, enabled = selectedIds.isNotEmpty(), modifier = Modifier.weight(1f)) { Text(stringResource(R.string.common_delete)) }
                }
            }
        }

        entries.forEachIndexed { idx, entry ->
            val selected = entry.id in selectedIds
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (entry.isHidden) Modifier.alpha(0.45f) else Modifier)
                    .then(
                        if (selected) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                        else Modifier,
                    )
                    .combinedClickable(
                        onClick = {
                            if (selectionMode) toggleSelect(entry.id) else onModelEntryClick(entry.id)
                        },
                        onLongClick = {
                            if (!selectionMode) selectionMode = true
                            toggleSelect(entry.id)
                        },
                    ),
            ) {
                val inputModalities = entry.model.inputModalities.orEmpty()
                val outputModalities = entry.model.outputModalities.orEmpty()
                val hasBadge = inputModalities.any { it in modalityIconKeys } ||
                    outputModalities.any { it in modalityOutputIconKeys }
                val brandSlug = remember(entry.model.id, entry.model.displayName) {
                    ModelBrandResolver.resolve(entry.model.id, entry.model.displayName)
                }
                SettingsRow(
                    title = entry.model.displayName,
                    subtitle = buildString {
                        append(entry.model.id)
                        if (entry.isHidden) append(" • Hidden")
                    },
                    leading = if (selectionMode) {
                        {
                            Checkbox(checked = selected, onCheckedChange = null)
                        }
                    } else if (brandSlug != null) {
                        {
                            ModelBrandIcon(slug = brandSlug, sizeDp = 24.dp)
                        }
                    } else null,
                    onClick = null,
                    showChevron = true,
                    showDivider = idx != entries.lastIndex,
                    minHeight = 72.dp,
                    trailing = {
                        Box(
                            modifier = Modifier.width(72.dp),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            if (hasBadge) {
                                ModalityIconsRow(inputModalities, outputModalities)
                            }
                        }
                    },
                )
            }
        }
    }

    MinisOutlinedButton(
        onClick = onAddCustomModel,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 20.dp),
    ) {
        Text(stringResource(R.string.provider_detail_add_custom_model))
    }

    // [T-model-pick-after-refresh] tick which refreshed models to add.
    candidates?.let { models ->
        AlertDialog(
            onDismissRequest = { candidates = null },
            title = { Text(stringResource(R.string.provider_models_pick_title)) },
            text = {
                if (models.isEmpty()) {
                    Text(stringResource(R.string.provider_models_pick_empty))
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                        items(models, key = { it.id }) { m ->
                            val checked = m.id in pickerSelection
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            pickerSelection = if (checked) pickerSelection - m.id else pickerSelection + m.id
                                        },
                                        onLongClick = {},
                                    )
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(m.displayName, style = MaterialTheme.typography.bodyMedium)
                                    if (m.id != m.displayName) {
                                        Text(
                                            m.id,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val chosen = models.filter { it.id in pickerSelection }
                        if (chosen.isNotEmpty()) {
                            chosen.forEach { m ->
                                providerRepository.addEntry(
                                    ModelEntry(providerInstanceId = instance.id, baseModel = m),
                                )
                            }
                            refreshNote = ModelRefreshResult.SUCCESS_API
                            ProviderRefreshMarks.record(exportContext, instance.id, ModelRefreshResult.SUCCESS_API)
                            pickerMessage = context.getString(R.string.provider_models_added_count, chosen.size)
                        } else {
                            pickerMessage = context.getString(R.string.provider_models_none_selected)
                        }
                        candidates = null
                    },
                    enabled = pickerSelection.isNotEmpty(),
                ) {
                    Text("${stringResource(R.string.add_models_to_group_add_count, pickerSelection.size)}")
                }
            },
            dismissButton = {
                TextButton(onClick = { candidates = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    entryToDelete?.let { e ->
        MinisAlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = stringResource(R.string.provider_detail_delete_model),
            text = stringResource(R.string.provider_detail_delete_model_confirm, e.model.displayName),
            confirmText = stringResource(R.string.common_delete),
            isDestructive = true,
            onConfirm = {
                providerRepository.removeEntry(e.id)
                AppLogger.info(TAG, "Deleted model entry ${e.id} (${e.model.displayName})")
                entryToDelete = null
            },
        )
    }
}
