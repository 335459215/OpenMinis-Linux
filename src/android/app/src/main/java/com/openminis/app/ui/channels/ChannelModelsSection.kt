package com.openminis.app.ui.channels

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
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

/**
 * [T-channel-model-mapping-inline] The channel's model list, with mapping moved
 * onto the row itself.
 *
 * Mapping used to be its own section ("模型映射") listing alias→target pairs, with
 * the fetched models printed underneath as a second, read-only list. That split
 * the same model across two places: you saw `qwen3-max → Qwen/Qwen3-Max` in one
 * list and `Qwen/Qwen3-Max` again in the other, and had to work out that they
 * were the same thing. Renaming was also unreachable for a model that had no
 * mapping yet — the add dialog wanted both an alias and a target typed from
 * scratch.
 *
 * Now the fetched models ARE the list. A row shows the public name (the alias
 * when mapped, the provider's label otherwise) and a subtitle that says whether
 * it is mapped and what the provider calls it. Tapping it edits that one model's
 * mapping, prefilled. Unmapping is the same dialog with the alias cleared.
 */
@Composable
internal fun ChannelModelsSection(
    state: A2aChannelsState,
    onSave: (String, String) -> Unit,
    onDelete: (A2aModelMapping) -> Unit,
) {
    // Model id of the row being edited; null closes the dialog.
    var editingModel by remember { mutableStateOf<A2aChannelModel?>(null) }
    var deleting by remember { mutableStateOf<A2aModelMapping?>(null) }

    SettingsSection(
        header = stringResource(R.string.native_models),
        footer = stringResource(R.string.native_models_mapping_footer),
    ) {
        state.models.forEachIndexed { index, model ->
            val mapping = state.mappings.firstOrNull { it.target == model.id }
            SettingsRow(
                title = mapping?.alias ?: model.label,
                subtitle = modelSubtitle(model, mapping),
                showDivider = index != state.models.lastIndex,
                onClick = { editingModel = model },
            )
        }
    }
    if (state.models.isEmpty()) {
        Text(
            stringResource(R.string.native_empty),
            Modifier.padding(24.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }

    editingModel?.let { model ->
        val existing = state.mappings.firstOrNull { it.target == model.id }
        ModelMappingDialog(
            model = model,
            existing = existing,
            busy = state.busy,
            onDismiss = { editingModel = null },
            onSave = { alias ->
                onSave(alias, model.id)
                editingModel = null
            },
            onDelete = {
                existing?.let { deleting = it }
                editingModel = null
            },
        )
    }

    deleting?.let { mapping ->
        GlassAlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.common_delete)) },
            text = { Text(mapping.alias) },
            confirmButton = {
                TextButton(
                    onClick = { onDelete(mapping); deleting = null },
                    enabled = !state.busy,
                ) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/**
 * "已映射 · 原名 Qwen/Qwen3-Max" / "未映射 · 文本 · 输出图片".
 *
 * The capability part comes from what the channel reported, so a model that
 * declares nothing prints nothing rather than assuming abilities.
 */
@Composable
private fun modelSubtitle(model: A2aChannelModel, mapping: A2aModelMapping?): String {
    val parts = buildList {
        if (mapping != null) {
            add(stringResource(R.string.native_model_mapped))
            add(stringResource(R.string.native_model_original_name, model.label))
        } else {
            add(stringResource(R.string.native_model_unmapped))
        }
        if (model.supportsReasoning == true) add(stringResource(R.string.model_catalog_cap_reasoning))
        model.inputModalities.orEmpty().forEach { modality ->
            modalityLabel(modality)?.let { add(it) }
        }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun modalityLabel(modality: String): String? = when (modality.lowercase()) {
    "text" -> stringResource(R.string.model_catalog_cap_text)
    "image" -> stringResource(R.string.model_catalog_cap_image)
    "pdf" -> stringResource(R.string.model_catalog_cap_pdf)
    "audio" -> stringResource(R.string.model_catalog_cap_audio)
    "video" -> stringResource(R.string.model_catalog_cap_video)
    else -> null
}

/**
 * One model's mapping: the provider's name (fixed) and the public name
 * (editable, blank = keep the provider's name).
 */
@Composable
private fun ModelMappingDialog(
    model: A2aChannelModel,
    existing: A2aModelMapping?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (alias: String) -> Unit,
    onDelete: () -> Unit,
) {
    var alias by remember(model.id) { mutableStateOf(existing?.alias.orEmpty()) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.native_model_mapping_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.native_model_original_name, model.label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    label = { Text(stringResource(R.string.gw_alias)) },
                    // Blank means "call it what the provider calls it" — that is
                    // also how a mapping is removed, so the hint has to say so.
                    placeholder = { Text(model.label) },
                    singleLine = true,
                )
                Text(
                    text = stringResource(R.string.native_model_mapping_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(alias.trim()) },
                enabled = !busy,
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = {
            Row {
                if (existing != null) {
                    TextButton(onClick = onDelete, enabled = !busy) {
                        Text(
                            stringResource(R.string.native_model_unmap),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}
