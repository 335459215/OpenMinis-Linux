package com.openminis.app.ui.scheduled

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openminis.app.R
import com.openminis.app.scheduled.ScheduledRepeatMode
import com.openminis.app.ui.chat.ModelPickerSheet
import com.openminis.app.ui.components.MinisTextButton
import com.openminis.app.ui.components.SectionDesign
import com.openminis.app.ui.settings.SettingsHelpButton
import com.openminis.app.ui.settings.SettingsSection
import com.openminis.app.ui.settings.SettingsValueRow
import java.util.Calendar

// [T-scheduled-form-is-its-own-file] Extracted from ScheduledTaskEditScreen so
// that file stays under the 800-line cap. This is the scrolling form; the screen
// keeps the top bar, the save/run actions and the view-model wiring.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduledTaskEditForm(
    padding: PaddingValues,
    promptAnchor: BringIntoViewRequester,
    scrollState: ScrollState,
    label: String, onLabelChange: (String) -> Unit,
    prompt: String, onPromptChange: (String) -> Unit,
    needsPrompt: Boolean,
    hour: Int, minute: Int, onTimeChange: (Int, Int) -> Unit,
    repeatMode: ScheduledRepeatMode, onRepeatModeChange: (ScheduledRepeatMode) -> Unit,
    customDays: Set<Int>, onCustomDaysChange: (Set<Int>) -> Unit,
    targetKind: TargetKind, onTargetKindChange: (TargetKind) -> Unit,
    targetSessionTitle: String?, onPickSession: (String, String) -> Unit,
    targetMessagePreview: String?, onPickMessage: (String, String) -> Unit,
    targetSessionId: String?,
    modelBindingForPreselect: String?,
    modelDisplay: String?, onPickModel: (binding: String?, display: String?) -> Unit,
    startDateMs: Long?, onStartDateChange: (Long?) -> Unit,
    endDateMs: Long?, onEndDateChange: (Long?) -> Unit,
    newSessionPermYoyo: Boolean, onNewSessionPermChange: (Boolean) -> Unit,
    newSessionFolderId: String?, newSessionFolderName: String?,
    onPickFolder: (id: String?, name: String?) -> Unit,
    vm: ScheduledTasksViewModel,
    isNew: Boolean,
    canRunNow: Boolean,
    canSave: Boolean,
    highlightTarget: Boolean,
    highlightPrompt: Boolean,
    onRunNow: () -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    // [T-android-scheduled-tasks-full] Compact time entry (TimeInput keyboard,
    // not the full clock dial — the user asked for the compact mode).
    // [T-time-picker-normal-size] The inline TimeInput is gone: it sized itself
    // to the widest content it could hold and rendered "09" at 336px tall on a
    // 1080-wide phone. A dialog picker keeps the row at one line and shows the
    // result as "09:00".
    val timeState = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)
    LaunchedEffect(timeState.hour, timeState.minute) { onTimeChange(timeState.hour, timeState.minute) }

    var showSessionPicker by remember { mutableStateOf(false) }
    var showMessagePicker by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }
    var showStartPicker by remember { mutableStateOf(false) }
    var showEndPicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    // [T-scheduled-form-settings-rhythm] The form used to be a bare Column of
    // OutlinedTextFields and SectionLabels spaced 20dp apart, which read as a
    // different product from every settings screen. It now uses the same
    // SettingsSection cards, SettingsRow value rows and SectionDesign rhythm, so
    // an edit screen and a settings screen share one visual language.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(padding)
            .verticalScroll(scrollState)
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
    ) {
        // ── Name ──
        // [T-scheduled-name-is-a-plain-row] A borderless field: the label sits on
        // the left like every other settings row and the value is typed in place,
        // instead of a floating-label box that adds a second line of chrome.
        SettingsSection {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 40.dp)
                    .padding(horizontal = SectionDesign.RowHorizontalPadding, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.scheduled_task_field_label),
                    fontSize = 15.sp,
                    modifier = Modifier.padding(end = 16.dp),
                )
                BasicTextField(
                    value = label,
                    onValueChange = onLabelChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.End,
                        fontSize = 15.sp,
                    ),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterEnd) {
                            if (label.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.scheduled_task_new),
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            inner()
                        }
                    },
                )
            }
        }

        // ── What this task acts on ──
        // [T-scheduled-section-header-is-a-row-label] The bare "触发时，应当"
        // caption above the card was a second title for the same card; the
        // pills read as an answer without it.
        SettingsSection(
            highlight = highlightTarget,
        ) {
            val targetOpts = listOf(
                TargetKind.NEW to R.string.scheduled_task_target_new,
                TargetKind.FOLLOW_UP to R.string.scheduled_task_target_followup,
                TargetKind.RERUN to R.string.scheduled_task_target_rerun,
            )
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                targetOpts.forEachIndexed { idx, (kind, resId) ->
                    ChoicePill(
                        text = stringResource(resId),
                        selected = targetKind == kind,
                        onClick = { onTargetKindChange(kind) },
                        modifier = Modifier.weight(1f),
                        showStartGap = idx > 0,
                    )
                }
            }
            if (targetKind != TargetKind.NEW) {
                SettingsValueRow(
                    title = stringResource(R.string.scheduled_task_field_session),
                    value = targetSessionTitle ?: stringResource(R.string.scheduled_task_pick_session),
                    onClick = { showSessionPicker = true },
                )
            }
            if (targetKind == TargetKind.RERUN) {
                SettingsValueRow(
                    title = stringResource(R.string.scheduled_task_field_message),
                    value = targetMessagePreview ?: stringResource(R.string.scheduled_task_pick_message),
                    onClick = if (targetSessionId != null) ({ showMessagePicker = true }) else null,
                )
            }
            // [T-scheduled-folder-is-a-group] This field decides which session
            // group the task's new chat lands in; it only exists when the task
            // actually creates a chat.
            if (targetKind == TargetKind.NEW) {
                SettingsValueRow(
                    title = stringResource(R.string.scheduled_task_field_permission),
                    value = if (newSessionPermYoyo) {
                        stringResource(R.string.chat_menu_perm_yoyo)
                    } else {
                        stringResource(R.string.chat_menu_perm_ask)
                    },
                    onClick = { onNewSessionPermChange(!newSessionPermYoyo) },
                )
                SettingsValueRow(
                    title = stringResource(R.string.scheduled_task_field_session_group),
                    value = newSessionFolderName ?: stringResource(R.string.group_none),
                    onClick = { showFolderPicker = true },
                )
            }
        }

        // ── When ──
        // [T-time-picker-normal-size] The inline TimeInput clock rendered "09" at
        // 336px tall on a 1080-wide phone. The row shows the result; the picker
        // only takes the screen while it is open.
        SettingsSection {
            SettingsValueRow(
                title = stringResource(R.string.scheduled_task_field_time),
                value = "%02d:%02d".format(hour, minute),
                onClick = { showTimePicker = true },
            )
            val options = listOf(
                ScheduledRepeatMode.ONCE to R.string.scheduled_task_repeat_once,
                ScheduledRepeatMode.DAILY to R.string.scheduled_task_repeat_daily,
                ScheduledRepeatMode.WEEKDAYS to R.string.scheduled_task_repeat_weekdays,
                ScheduledRepeatMode.CUSTOM to R.string.scheduled_task_repeat_custom,
            )
            SettingsValueRow(
                title = stringResource(R.string.scheduled_task_field_repeat),
                value = stringResource(
                    options.firstOrNull { it.first == repeatMode }?.second
                        ?: R.string.scheduled_task_repeat_daily,
                ),
                onClick = {
                    val modes = options.map { it.first }
                    onRepeatModeChange(modes[(modes.indexOf(repeatMode) + 1).mod(modes.size)])
                },
            )
            if (repeatMode == ScheduledRepeatMode.CUSTOM) {
                // [T-weekday-chips-fit] Seven "Mon"…"Sun" chips wrapped onto two
                // lines and were hardcoded English. One equal-width row of the
                // same 一…日 glyphs the rules screen uses.
                val days = listOf(
                    Calendar.MONDAY to R.string.automation_day_mon,
                    Calendar.TUESDAY to R.string.automation_day_tue,
                    Calendar.WEDNESDAY to R.string.automation_day_wed,
                    Calendar.THURSDAY to R.string.automation_day_thu,
                    Calendar.FRIDAY to R.string.automation_day_fri,
                    Calendar.SATURDAY to R.string.automation_day_sat,
                    Calendar.SUNDAY to R.string.automation_day_sun,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    days.forEach { (dow, resId) ->
                        DayChip(
                            text = stringResource(resId),
                            selected = dow in customDays,
                            onClick = {
                                val next = customDays.toMutableSet().apply {
                                    if (dow in this) remove(dow) else add(dow)
                                }
                                onCustomDaysChange(next)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // ── Active window (optional) ──
        // [T-tail-sections-are-one-card] The two date rows and the model row are
        // three single-line settings rows; three cards for three rows read as
        // three things to decide, when they are one "fine tuning" area.
        SettingsSection {
            SettingsValueRow(
                title = stringResource(R.string.scheduled_task_field_start_date),
                value = startDateMs?.let { dateLabel(it) }
                    ?: stringResource(R.string.scheduled_task_date_any),
                onClick = { showStartPicker = true },
            )
            SettingsValueRow(
                title = stringResource(R.string.scheduled_task_field_end_date),
                value = endDateMs?.let { dateLabel(it) }
                    ?: stringResource(R.string.scheduled_task_date_any),
                onClick = { showEndPicker = true },
            )
            SettingsValueRow(
                title = stringResource(R.string.scheduled_task_field_model),
                value = modelDisplay ?: stringResource(R.string.scheduled_task_model_default),
                onClick = { showModelPicker = true },
            )
        }

        // ── Prompt ──
        if (needsPrompt) {
            Box(modifier = Modifier.bringIntoViewRequester(promptAnchor)) {
            SettingsSection(
                highlight = highlightPrompt,
            ) {
                // [T-prompt-hint-behind-help] The prompt question keeps its own
                // line; the variable table hides behind a ? drawn right after
                // it. No extra section title — the question IS the title.
                val promptHelpLines = listOf(
                    R.string.scheduled_task_prompt_help,
                    R.string.scheduled_task_prompt_help_date,
                    R.string.scheduled_task_prompt_help_time,
                    R.string.scheduled_task_prompt_help_datetime,
                    R.string.scheduled_task_prompt_help_weekday,
                    R.string.scheduled_task_prompt_help_last_fired,
                    R.string.scheduled_task_prompt_help_last_fired_ago,
                    R.string.scheduled_task_prompt_help_task_label,
                    R.string.scheduled_task_prompt_help_footer,
                ).map { stringResource(it) }
                BasicTextField(
                    value = prompt,
                    onValueChange = onPromptChange,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = SectionDesign.RowHorizontalPadding, vertical = 10.dp)
                        .heightIn(min = 72.dp),
                    decorationBox = { inner ->
                        Column {
                            if (prompt.isEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(R.string.scheduled_task_field_prompt_hint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    SettingsHelpButton(
                                        title = stringResource(R.string.scheduled_task_field_prompt),
                                        helpText = promptHelpLines.joinToString("\n\n"),
                                    )
                                }
                            }
                            inner()
                        }
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = SectionDesign.RowHorizontalPadding),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
            }
            }
        } else {
            SettingsSection {
                Text(
                    text = stringResource(R.string.scheduled_task_rerun_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(
                        horizontal = SectionDesign.RowHorizontalPadding,
                        vertical = 10.dp,
                    ),
                )
            }
        }

        // [T-run-now-lives-on-the-row] 「立即运行」belongs to an existing task, so
        // it sits on the list row; 「保存」is a done-doing-this action, so it sits
        // in the top bar. Only 删除 stays here, and only for a saved task.
        if (!isNew) {
            SettingsSection {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = SectionDesign.SettingsRowMinHeight)
                        .clickable(onClick = onDelete)
                        .padding(horizontal = SectionDesign.RowHorizontalPadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.scheduled_task_delete),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (showSessionPicker) {
        SessionPickerDialog(vm = vm, onDismiss = { showSessionPicker = false }) { id, title ->
            onPickSession(id, title); showSessionPicker = false
        }
    }
    if (showMessagePicker && targetSessionId != null) {
        MessagePickerDialog(vm = vm, sessionId = targetSessionId, onDismiss = { showMessagePicker = false }) { id, preview ->
            onPickMessage(id, preview); showMessagePicker = false
        }
    }
    if (showFolderPicker) {
        WorkspacePickerDialog(
            vm = vm,
            currentId = newSessionFolderId,
            onDismiss = { showFolderPicker = false },
        ) { id, name ->
            onPickFolder(id, name); showFolderPicker = false
        }
    }
    // [T-android-scheduled-lateinit-crash-156] `vm.providerRepository` is null
    // when the Application is half-built (safe-mode / aborted onCreate); the
    // editor is reachable in exactly that state via a scheduled-task
    // notification tap. Gating the whole block here keeps the picker from
    // reading an unassigned lateinit — the row's label and the "use default
    // model" behaviour are unaffected.
    val providerRepo = vm.providerRepository
    if (showModelPicker && providerRepo != null) {
        // [T-android-scheduled-task-model-binding] Reuse the chat-screen's
        // ModelPickerSheet so groups and individual entries are both
        // selectable; the editor only needs the JSON shape that
        // ChatSessionEntity.modelBinding uses, so we synthesize it from the
        // picker's three callback shapes (group / group+entry / standalone
        // entry). The picker doesn't surface a "default model" option — we
        // model that as null binding via the row's onClear action above.
        val cfg by providerRepo.config.collectAsStateWithLifecycle()
        val entryById: (String) -> com.openminis.app.data.model.ModelEntry? = { id ->
            cfg.modelEntries.firstOrNull { it.id == id }
        }
        val groupById: (String) -> com.openminis.app.data.model.ModelGroup? = { id ->
            cfg.modelGroups.firstOrNull { it.id == id }
        }
        // Pre-highlight the user's prior pick when re-opening the sheet:
        //   - binding pinned to a group → highlight that group
        //   - binding pinned to an entry → highlight that entry (no group)
        //   - binding == null ("use default") → fall through to the app's
        //     default primary group so the user sees it as the implicit
        //     current selection (instead of an empty radio everywhere).
        val preselectGroupId: String?
        val preselectEntryId: String?
        run {
            val b = modelBindingForPreselect
            val parsed = b?.let { json ->
                runCatching { org.json.JSONObject(json) }.getOrNull()
            }
            val ptype = parsed?.optString("type")
            preselectGroupId = when {
                ptype == "group" -> parsed.optString("groupId").takeIf { it.isNotEmpty() }
                b == null -> cfg.defaultPrimaryGroupId
                else -> null
            }
            preselectEntryId = if (ptype == "entry") {
                parsed.optString("entryId").takeIf { it.isNotEmpty() }
            } else null
        }
        com.openminis.app.ui.chat.ModelPickerSheet(
            groups = cfg.modelGroups,
            selectedGroupId = preselectGroupId,
            activeEntryId = preselectEntryId,
            defaultPrimaryGroupId = cfg.defaultPrimaryGroupId,
            config = cfg,
            providerRepository = providerRepo,
            onSelectGroup = { groupId ->
                val name = groupById(groupId)?.name ?: "Group"
                val json = """{"type":"group","groupId":"$groupId"}"""
                onPickModel(json, name); showModelPicker = false
            },
            onSelectGroupEntry = { _, entryId ->
                // User explicitly picked a single entry inside a group → pin
                // to that entry; matches the chat screen's per-group entry
                // override semantics.
                val entry = entryById(entryId)
                val name = entry?.model?.displayName ?: "Model"
                val json = """{"type":"entry","entryId":"$entryId"}"""
                onPickModel(json, name); showModelPicker = false
            },
            onSelectEntry = { entryId ->
                val entry = entryById(entryId)
                val name = entry?.model?.displayName ?: "Model"
                val json = """{"type":"entry","entryId":"$entryId"}"""
                onPickModel(json, name); showModelPicker = false
            },
            onDismiss = { showModelPicker = false },
        )
    }
    if (showTimePicker) {
        // [T-time-picker-normal-size] A plain dialog around the same TimeInput:
        // the row stays one line ("09:00") and the picker only takes the screen
        // while it is open. Material3 1.3 ships no TimePickerDialog, so this is
        // the dialog shell — same shape as the date picker above.
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text(stringResource(R.string.scheduled_task_field_time)) },
            text = { TimeInput(state = timeState) },
            confirmButton = {
                MinisTextButton(onClick = {
                    onTimeChange(timeState.hour, timeState.minute)
                    showTimePicker = false
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                MinisTextButton(onClick = { showTimePicker = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
    if (showStartPicker) {
        DateDialog(initialMs = startDateMs, onDismiss = { showStartPicker = false }) {
            onStartDateChange(it); showStartPicker = false
        }
    }
    if (showEndPicker) {
        DateDialog(initialMs = endDateMs, onDismiss = { showEndPicker = false }) {
            onEndDateChange(it); showEndPicker = false
        }
    }
}


// [T-scheduled-form-settings-rhythm] Two small pill/segment controls that match
// the settings-language selection style instead of Material's FilterChip, whose
// 32dp horizontal padding cannot fit seven equal-width day cells.
@Composable
internal fun ChoicePill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showStartGap: Boolean = false,
) {
    if (showStartGap) Spacer(Modifier.width(8.dp))
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = text, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@Composable
internal fun DayChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = text, fontSize = 13.sp, maxLines = 1)
        }
    }
}











