package com.openminis.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.agent.PersonaPromptEntry
import com.openminis.app.agent.PersonaPromptLogic
import com.openminis.app.ui.theme.m3Icon

/**
 * The two rows of the Personality section: the file row (open / import / current
 * name) and the prompt picker.
 *
 * Split out of [SoulSettingsScreen] by [T-soul-prompt-rows-split]: that file had
 * crossed the architecture ceiling, and these two composables are self-contained
 * — they take plain callbacks and read nothing from the screen's state, so
 * moving them changes no behaviour and shrinks the screen by ~170 lines.
 */

@Composable
internal fun SoulPromptFileRow(
    fileName: String,
    onOpen: () -> Unit,
    onImport: () -> Unit,
) {
    val tint = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // [T-soul-prompt-one-row] The name printed three times (row title, "tap to
    // view or edit", dropdown value) and the row and dropdown both picked and
    // opened a file. The row keeps only what the dropdown cannot: import + name.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SoulFileGlyph(tint = tint, sizeDp = 22.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.soul_prompt_open),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                fileName,
                style = MaterialTheme.typography.bodySmall, color = muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        val importCd = stringResource(R.string.soul_prompt_import)
        IconButton(
            onClick = onImport,
            modifier = Modifier.semantics { contentDescription = importCd },
        ) {
            SoulPlusGlyph(tint = MaterialTheme.colorScheme.primary, sizeDp = 22.dp)
        }
        SoulChevronGlyph(tint = muted.copy(alpha = 0.7f), sizeDp = 16.dp)
        Spacer(Modifier.width(8.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SoulPromptDropdown(
    label: String,
    prompts: List<PersonaPromptEntry>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onDelete: ((PersonaPromptEntry) -> Unit)? = null,
    followDefaultLabel: String? = null,
    leadingGlyph: Boolean = false,
    showDivider: Boolean = false,
    // [T-persona-can-be-empty] Only the global dropdown offers "no persona":
    // a per-provider row already means "follow whatever the global choice is",
    // and nesting an empty state inside it would make two different blanks.
    offerNoPersona: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    val noPersonaLabel = stringResource(R.string.soul_prompt_none)
    val selectedName = when {
        selectedId == PersonaPromptLogic.NONE_ID -> noPersonaLabel
        selectedId.isBlank() || selectedId == PersonaPromptLogic.FOLLOW_DEFAULT ->
            followDefaultLabel ?: prompts.firstOrNull()?.fileName.orEmpty()
        else -> prompts.find { it.id == selectedId }?.fileName
            ?: followDefaultLabel
            ?: prompts.firstOrNull()?.fileName.orEmpty()
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingGlyph) {
                SoulProviderGlyph(
                    tint = MaterialTheme.colorScheme.onSurface,
                    sizeDp = 20.dp,
                )
                Spacer(Modifier.width(10.dp))
            }
            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = it },
                modifier = Modifier.weight(1f),
            ) {
                OutlinedTextField(
                    value = selectedName,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(label) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    modifier = Modifier
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                    singleLine = true,
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                ) {
                    if (followDefaultLabel != null) {
                        DropdownMenuItem(
                            text = { Text(followDefaultLabel) },
                            onClick = {
                                onSelect(PersonaPromptLogic.FOLLOW_DEFAULT)
                                expanded = false
                            },
                        )
                    }
                    prompts.forEach { prompt ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    prompt.fileName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            onClick = {
                                onSelect(prompt.id)
                                expanded = false
                            },
                            trailingIcon = if (!prompt.builtin && onDelete != null) {
                                {
                                    IconButton(
                                        onClick = {
                                            expanded = false
                                            onDelete(prompt)
                                        },
                                    ) {
                                        Icon(
                                            m3Icon(Icons.Default.Delete),
                                            contentDescription = stringResource(R.string.soul_prompt_delete),
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                        )
                    }
                    // [T-persona-can-be-empty] Last row on purpose: it is the
                    // exit, not a fourth file to pick. Picking a file above it
                    // restores a persona without touching anything else.
                    if (offerNoPersona) {
                        DropdownMenuItem(
                            text = { Text(noPersonaLabel) },
                            onClick = {
                                onSelect(PersonaPromptLogic.NONE_ID)
                                expanded = false
                            },
                        )
                    }
                }
            }
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp)
                    .height(0.5.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            )
        }
    }
}