package com.openminis.app.ui.chat
import com.openminis.app.ui.theme.m3Icon

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import com.openminis.app.R
import com.openminis.app.data.repository.MemoryRepository
import com.openminis.app.ui.settings.SettingsSection
import com.openminis.app.ui.settings.SettingsValueRow
import com.openminis.app.util.IsoTime
import com.openminis.app.ui.components.MinisTextButton
/**
 * Session memory sheet: auto-injected files + op-log, with AutoFile/Write/Get
 * detail modes under [StandardChatSheet]. The back-arrow leaves a detail mode;
 * the trailing X dismisses the whole sheet (mirrors iOS SessionMemoryView).
 */
@Composable
fun SessionMemorySheet(
    memoryRepository: MemoryRepository,
    toolRecords: List<MemoryToolRecord>,
    onDismiss: () -> Unit,
    onRevokeRecord: (MemoryToolRecord) -> MemoryRepository.EntryMutationResult,
    onSaveRecord: (MemoryToolRecord, String) -> MemoryRepository.EntryMutationResult,
    sources: InjectionSources? = null,
) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf<MemorySheetMode>(MemorySheetMode.List) }
    val autoItems by produceState(emptyList<AutoItem>(), memoryRepository, context, sources) {
        // File IO must not run inside remember{} on the main thread.
        value = withContext(Dispatchers.IO) {
            runCatching { buildAutoInjectedItems(context, memoryRepository, sources) }
                .getOrElse { emptyList() }
        }
    }

    // Editing state for the active detail screen. Lives at the sheet level so
    // a single Save button in the header can read the latest buffer without
    // threading callbacks through the body composable.
    var isEditing by remember(mode) { mutableStateOf(false) }
    var editedContent by remember(mode) { mutableStateOf("") }
    var savedToastVisible by remember { mutableStateOf(false) }
    // [T-persona-save-feedback] Surface save failures to the user.
    var saveFailedToastVisible by remember { mutableStateOf(false) }

    // Per-mode dialog state for revoke flow.
    var showRevokeConfirm by remember { mutableStateOf(false) }
    var mutationResult by remember { mutableStateOf<MemoryRepository.EntryMutationResult?>(null) }

    // Auto-dismiss toasts (matches iOS 1.5s saved, 2.5s failure).
    LaunchedEffect(savedToastVisible) { if (savedToastVisible) { delay(1500); savedToastVisible = false } }
    LaunchedEffect(saveFailedToastVisible) { if (saveFailedToastVisible) { delay(2500); saveFailedToastVisible = false } }

    // Reset editing buffer when entering a new detail view.
    LaunchedEffect(mode, isEditing) {
        if (isEditing) {
            editedContent = when (val m = mode) {
                is MemorySheetMode.AutoFile -> m.content
                is MemorySheetMode.Write -> m.record.writtenContent ?: ""
                else -> ""
            }
        }
    }

    val title = when (val m = mode) {
        MemorySheetMode.List -> stringResource(R.string.session_memory_title)
        is MemorySheetMode.AutoFile -> m.name
        is MemorySheetMode.Write -> m.record.title
        is MemorySheetMode.Get -> m.record.title
    }

    StandardChatSheet(
        title = title,
        onDismiss = onDismiss,
        leadingAction = if (mode != MemorySheetMode.List) {
            {
                IconButton(onClick = {
                    if (isEditing) {
                        // Cancel edit, stay on detail.
                        isEditing = false
                    } else {
                        mode = MemorySheetMode.List
                    }
                }) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.memory_action_back),
                    )
                }
            }
        } else null,
    ) {
        when (val m = mode) {
            MemorySheetMode.List -> ListBody(
                autoItems = autoItems,
                toolRecords = toolRecords,
                onAutoItemClick = { item ->
                    mode = MemorySheetMode.AutoFile(
                        name = item.name,
                        fileName = item.fileName,
                        content = item.content,
                        editable = item.editable,
                        saver = item.saver,
                    )
                },
                onWriteClick = { rec -> mode = MemorySheetMode.Write(rec) },
                onGetClick = { rec -> mode = MemorySheetMode.Get(rec) },
            )

            is MemorySheetMode.AutoFile -> Column(modifier = Modifier.fillMaxSize()) {
                DetailToolbar(
                    showEdit = m.editable && !isEditing,
                    showSave = m.editable && isEditing,
                    showRevoke = false,
                    onEdit = { isEditing = true; editedContent = m.content },
                    onSave = {
                        try {
                            val saver = m.saver
                            if (saver != null) {
                                saver(editedContent)
                            } else {
                                memoryRepository.saveFile(m.fileName, editedContent)
                            }
                            // SOUL.md drives [SoulStore.cachedMetadata] —
                            // refresh the cache after an in-sheet edit.
                            if (m.fileName == "SOUL.md") {
                                com.openminis.app.agent.SoulStore.refreshCache(context)
                            }
                            mode = MemorySheetMode.AutoFile(m.name, m.fileName, editedContent, m.editable, m.saver)
                            isEditing = false
                            savedToastVisible = true
                        } catch (e: Exception) {
                                                    saveFailedToastVisible = true
                        }
                    },
                    onRevoke = {},
                )
                MemoryFileViewerBody(
                    initialContent = m.content,
                    isEditing = isEditing,
                    editedContent = editedContent,
                    onEditedContentChange = { editedContent = it },
                    showSavedToast = savedToastVisible,
                    saveFailedToastVisible = saveFailedToastVisible,
                )
            }

            is MemorySheetMode.Write -> Column(modifier = Modifier.fillMaxSize()) {
                val canEditOrRevoke = m.record.writtenContent != null
                DetailToolbar(
                    showEdit = canEditOrRevoke && !isEditing,
                    showSave = canEditOrRevoke && isEditing,
                    showRevoke = canEditOrRevoke && !isEditing,
                    onEdit = {
                        isEditing = true
                        editedContent = m.record.writtenContent ?: ""
                    },
                    onSave = {
                        val result = onSaveRecord(m.record, editedContent)
                        if (result is MemoryRepository.EntryMutationResult.Success) {
                            // Update the record in-place so a follow-up revoke
                            // targets the new body.
                            mode = MemorySheetMode.Write(
                                m.record.copy(writtenContent = editedContent)
                            )
                            isEditing = false
                            savedToastVisible = true
                        } else {
                            mutationResult = result
                        }
                    },
                    onRevoke = { showRevokeConfirm = true },
                )
                MemoryWriteDetailBody(
                    record = m.record,
                    isEditing = isEditing,
                    editedContent = editedContent,
                    onEditedContentChange = { editedContent = it },
                    showSavedToast = savedToastVisible,
                )
            }

            is MemorySheetMode.Get -> MemoryGetDetailBody(record = m.record)
        }
    }

    if (showRevokeConfirm && mode is MemorySheetMode.Write) {
        val writeMode = mode as MemorySheetMode.Write
        RevokeConfirmDialog(
            onConfirm = {
                showRevokeConfirm = false
                val result = onRevokeRecord(writeMode.record)
                mutationResult = result
                // On success the row is removed from toolRecords by the
                // ViewModel; pop back to list so the user sees the list
                // re-render without the row.
                if (result is MemoryRepository.EntryMutationResult.Success) {
                    mode = MemorySheetMode.List
                }
            },
            onDismiss = { showRevokeConfirm = false },
        )
    }

    val resultSnapshot = mutationResult
    if (resultSnapshot != null) {
        MutationResultDialog(
            result = resultSnapshot,
            onDismiss = { mutationResult = null },
        )
    }
}

/**
 * Compact toolbar rendered inside the body (above the main content) for
 * detail screens. Sits inside the body slot so it doesn't compete with the
 * sheet's standard header — keeps the header visually identical across all
 * modes (back-arrow / title / close X).
 */
@Composable
private fun DetailToolbar(
    showEdit: Boolean,
    showSave: Boolean,
    showRevoke: Boolean,
    onEdit: () -> Unit,
    onSave: () -> Unit,
    onRevoke: () -> Unit,
) {
    if (!showEdit && !showSave && !showRevoke) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showEdit) {
            IconButton(onClick = onEdit) {
                Icon(
                    m3Icon(Icons.Default.Edit),
                    contentDescription = stringResource(R.string.memory_action_edit),
                )
            }
        }
        if (showSave) {
            MinisTextButton(onClick = onSave) {
                Text(stringResource(R.string.memory_action_save))
            }
        }
        if (showRevoke) {
            IconButton(onClick = onRevoke) {
                Icon(
                    Icons.AutoMirrored.Filled.Undo,
                    contentDescription = stringResource(R.string.memory_action_revoke),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ListBody(
    autoItems: List<AutoItem>,
    toolRecords: List<MemoryToolRecord>,
    onAutoItemClick: (AutoItem) -> Unit,
    onWriteClick: (MemoryToolRecord) -> Unit,
    onGetClick: (MemoryToolRecord) -> Unit,
) {
    val sections = remember(autoItems) { groupAutoItems(autoItems) }
    val lineCountTemplate = stringResource(R.string.memory_line_count)
    val emptyLabel = stringResource(R.string.memory_rules_none)
    // Collapsed summary for the rules row, derived from the children so it can
    // never disagree with what expanding reveals.
    val rulesSummaryText = rulesSummary(
        sections.rules,
        { n -> lineCountTemplate.format(n) },
        emptyLabel,
    )
    var rulesExpanded by remember { mutableStateOf(false) }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        // ── Section 1: Auto-injected — 人格 / 规则, two rows ──
        //
        // Everything the injector reads is still reachable from here; it is
        // grouped rather than flattened. The rules row expands to the same
        // app-wide + session GLOBAL.md entries the flat list used to show as
        // top-level siblings.
        if (sections.hasPrimary) {
            item {
                SettingsSection(
                    header = stringResource(R.string.memory_section_auto_injected),
                    footer = stringResource(R.string.memory_section_auto_injected_footer),
                ) {
                    sections.persona?.let { persona ->
                        SettingsValueRow(
                            title = persona.name,
                            value = persona.detail,
                            onClick = { onAutoItemClick(persona) },
                            showDivider = sections.rules.isNotEmpty(),
                        )
                    }
                    if (sections.rules.isNotEmpty()) {
                        SettingsValueRow(
                            title = stringResource(R.string.memory_row_rules),
                            value = if (rulesExpanded) {
                                stringResource(R.string.memory_rules_tap_to_expand)
                            } else {
                                rulesSummaryText
                            },
                            onClick = { rulesExpanded = !rulesExpanded },
                            showDivider = rulesExpanded,
                        )
                        if (rulesExpanded) {
                            sections.rules.forEachIndexed { index, child ->
                                SettingsValueRow(
                                    title = child.scopeLabel.ifBlank { child.name },
                                    value = if (child.lineCount <= 0) {
                                        emptyLabel
                                    } else {
                                        lineCountTemplate.format(child.lineCount)
                                    },
                                    onClick = { onAutoItemClick(child) },
                                    showDivider = index < sections.rules.size - 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── Section 2: Memory diary (not a setting — injected logs) ──
        if (sections.diary.isNotEmpty()) {
            item {
                SettingsSection(
                    header = stringResource(R.string.memory_section_diary),
                    footer = stringResource(R.string.memory_section_diary_footer),
                ) {
                    sections.diary.forEachIndexed { index, entry ->
                        SettingsValueRow(
                            title = entry.name,
                            value = entry.detail,
                            onClick = { onAutoItemClick(entry) },
                            showDivider = index < sections.diary.size - 1,
                        )
                    }
                }
            }
        }

        // ── Section 3: Diagnostics (ground truth, read-only) ──
        if (sections.diagnostic.isNotEmpty()) {
            item {
                SettingsSection(
                    header = stringResource(R.string.memory_section_diagnostic),
                    footer = stringResource(R.string.memory_section_diagnostic_footer),
                ) {
                    sections.diagnostic.forEachIndexed { index, entry ->
                        SettingsValueRow(
                            title = entry.name,
                            value = entry.detail,
                            onClick = { onAutoItemClick(entry) },
                            showDivider = index < sections.diagnostic.size - 1,
                        )
                    }
                }
            }
        }

        // ── Section 2: Tool Activity (only if non-empty) ──
        if (toolRecords.isNotEmpty()) {
            item {
                SettingsSection(
                    header = stringResource(R.string.memory_section_tool_activity),
                    footer = stringResource(R.string.memory_section_tool_activity_footer),
                ) {
                    toolRecords.forEachIndexed { index, record ->
                        MemoryToolRow(
                            record = record,
                            onClick = {
                                if (record.isWrite) onWriteClick(record) else onGetClick(record)
                            },
                            showDivider = index < toolRecords.size - 1,
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}

/**
 * Row for a single memory tool call. Distinct from [SettingsValueRow] because
 * the body needs three lines: title, op-type pill, and a monospace preview of
 * the keywords / content the tool wrote or read.
 */
@Composable
private fun MemoryToolRow(
    record: MemoryToolRecord,
    onClick: () -> Unit,
    showDivider: Boolean,
) {
    val opLabel = if (record.isWrite) "memory_write" else "memory_get"
    val opColor = MaterialTheme.colorScheme.primary

    Column(modifier = Modifier.clickable(onClick = onClick)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    record.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .background(
                            color = opColor.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(4.dp),
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        opLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily.Monospace,
                        color = opColor,
                    )
                }
                if (record.preview.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        record.preview,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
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


