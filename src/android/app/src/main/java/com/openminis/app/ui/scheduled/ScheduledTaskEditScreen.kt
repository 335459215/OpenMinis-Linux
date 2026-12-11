package com.openminis.app.ui.scheduled

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import com.openminis.app.ui.components.MinisCenterTopBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.R
import com.openminis.app.ui.components.MinisButton
import com.openminis.app.ui.components.MinisOutlinedButton
import com.openminis.app.ui.components.MinisTextButton
import com.openminis.app.ui.settings.SettingsSection
import com.openminis.app.scheduled.ScheduledRepeatMode
import com.openminis.app.scheduled.ScheduledRun
import com.openminis.app.scheduled.ScheduledTargetMode
import com.openminis.app.scheduled.ScheduledTask
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * [T-android-scheduled-tasks-design / T-android-scheduled-tasks-full]
 * Create or edit a single scheduled task. taskId=null means create-new.
 *
 * Mirrors the iOS Shortcuts option set: target mode (new session / follow-up
 * an existing chat / re-run a chat from a chosen message), optional model
 * override, time (compact input), repeat, and an optional start/end date
 * window. NEW tasks additionally pick the created chat's tool-gate
 * permission mode ([T-scheduled-new-session-permission]) and the workspace
 * group it is filed into ([T-scheduled-new-session-folder]); the pickers and
 * the task assembler live in [ScheduledTaskEditorParts].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduledTaskEditScreen(
    taskId: String?,
    onBack: () -> Unit,
    onOpenSession: (sessionId: String) -> Unit,
) {
    val context = LocalContext.current
    val vm: ScheduledTasksViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        factory = ScheduledTasksViewModel.factory(context),
    )
    val scope = rememberCoroutineScope()
    val isNew = taskId == null

    var label by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var repeatMode by remember { mutableStateOf(ScheduledRepeatMode.DAILY) }
    var customDays by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var hour by remember { mutableStateOf(9) }
    var minute by remember { mutableStateOf(0) }
    var enabled by remember { mutableStateOf(true) }
    var loaded by remember { mutableStateOf(isNew) }
    var createdAt by remember { mutableStateOf(System.currentTimeMillis()) }
    var lastFiredAt by remember { mutableStateOf<Long?>(null) }
    var lastResultPreview by remember { mutableStateOf<String?>(null) }
    var lastResultSessionId by remember { mutableStateOf<String?>(null) }

    // [T-android-scheduled-tasks-full] target mode + model + date window
    var targetKind by remember { mutableStateOf(TargetKind.NEW) }
    var targetSessionId by remember { mutableStateOf<String?>(null) }
    var targetSessionTitle by remember { mutableStateOf<String?>(null) }
    var targetMessageId by remember { mutableStateOf<String?>(null) }
    var targetMessagePreview by remember { mutableStateOf<String?>(null) }
    // Three-way model selection mirroring ChatSessionEntity.modelBinding:
    //   - modelBinding == null  → "use app default" (resolved at run time)
    //   - {"type":"entry","entryId":"…"} → pinned to that entry
    //   - {"type":"group","groupId":"…"} → bound to that group (load-balance / fallback)
    var modelBinding by remember { mutableStateOf<String?>(null) }
    var modelDisplay by remember { mutableStateOf<String?>(null) }
    var startDateMs by remember { mutableStateOf<Long?>(null) }
    var endDateMs by remember { mutableStateOf<Long?>(null) }
    // [T-scheduled-new-session-permission] true = YOYO (ALLOW_ALL) on the
    // created chat; false = ASK (the app default).
    var newSessionPermYoyo by remember { mutableStateOf(false) }
    // [T-scheduled-new-session-folder] Workspace the created chat is filed
    // into. null = unfiled (main list).
    var newSessionFolderId by remember { mutableStateOf<String?>(null) }
    var folderDisplay by remember { mutableStateOf<String?>(null) }
    // [T-scheduled-edit-echo] Fields that must survive an edit round-trip.
    var runHistory by remember { mutableStateOf<List<ScheduledRun>>(emptyList()) }
    var intervalMinutes by remember { mutableStateOf(0L) }
    var fireAtMs by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(taskId) {
        if (taskId == null) {
            // [T-scheduled-new-session-folder] Default a brand-new task to
            // the shared default workspace (else the first group); editing an
            // existing task keeps its stored choice so a saved null stays
            // unfiled instead of being silently re-filed.
            vm.defaultNewTaskFolder()?.let {
                newSessionFolderId = it.id; folderDisplay = it.name
            }
            loaded = true
            return@LaunchedEffect
        }
        val existing = vm.get(taskId) ?: run { onBack(); return@LaunchedEffect }
        label = existing.label
        prompt = existing.prompt
        repeatMode = existing.repeatMode
        customDays = existing.customDays
        hour = existing.timeOfDayHour
        minute = existing.timeOfDayMinute
        enabled = existing.enabled
        createdAt = existing.createdAt
        lastFiredAt = existing.lastFiredAt
        lastResultPreview = existing.lastResultPreview
        lastResultSessionId = existing.lastResultSessionId
        startDateMs = existing.startDateMs
        endDateMs = existing.endDateMs
        runHistory = existing.runHistory
        intervalMinutes = existing.intervalMinutes
        fireAtMs = existing.fireAtMs
        newSessionPermYoyo = existing.newSessionPermissionToken() == "YOYO"
        newSessionFolderId = existing.newSessionFolderId
        when (val m = existing.targetMode) {
            ScheduledTargetMode.NewSession -> targetKind = TargetKind.NEW
            is ScheduledTargetMode.AppendToSession -> {
                targetKind = TargetKind.FOLLOW_UP
                targetSessionId = m.sessionId
            }
            is ScheduledTargetMode.RerunMessage -> {
                targetKind = TargetKind.RERUN
                targetSessionId = m.sessionId
                targetMessageId = m.messageId
            }
        }
        // Resolve display names for any pre-selected session / model. The
        // binding takes priority (it carries both group and entry shapes); we
        // only fall back to the legacy modelId-only path when no binding is
        // present on the row (tasks created before T-android-scheduled-task-
        // model-binding).
        when {
            existing.modelBinding != null -> {
                modelBinding = existing.modelBinding
                modelDisplay = vm.describeBinding(existing.modelBinding)
            }
            existing.modelId != null -> {
                val entry = vm.listModels().firstOrNull { it.modelId == existing.modelId }
                if (entry != null) {
                    modelBinding = """{"type":"entry","entryId":"${entry.entryId}"}"""
                    modelDisplay = entry.displayName
                }
            }
        }
        targetSessionId?.let { sid ->
            targetSessionTitle = vm.listSessions().firstOrNull { it.id == sid }?.title
        }
        // [T-scheduled-edit-echo] The RERUN picker row used to fall back to
        // the "Choose a message…" placeholder on reopen even though a
        // message was saved — resolve the preview so the row shows it.
        // (Locals: delegated state can't smart-cast to non-null.)
        val sid = targetSessionId
        val mid = targetMessageId
        if (targetKind == TargetKind.RERUN && sid != null && mid != null) {
            targetMessagePreview = vm.listUserMessages(sid).firstOrNull { it.id == mid }?.preview
        }
        // Workspace display name; a dissolved group leaves null → the row
        // shows the unfiled placeholder and the runner degrades to unfiled.
        newSessionFolderId?.let { fid ->
            folderDisplay = vm.listFolders().firstOrNull { it.id == fid }?.name
        }
        loaded = true
    }

    val runNowState by vm.runNowState.collectAsStateWithLifecycle()

    fun currentTask(): ScheduledTask = buildTask(
        id = taskId, label = label, prompt = prompt, hour = hour, minute = minute,
        repeatMode = repeatMode, customDays = customDays, enabled = enabled,
        createdAt = createdAt, lastFiredAt = lastFiredAt,
        lastResultPreview = lastResultPreview, lastResultSessionId = lastResultSessionId,
        runHistory = runHistory, intervalMinutes = intervalMinutes, fireAtMs = fireAtMs,
        targetKind = targetKind, targetSessionId = targetSessionId,
        targetMessageId = targetMessageId,
        modelBinding = modelBinding,
        modelEntryIdLookup = { eid ->
            vm.listModels().firstOrNull { it.entryId == eid }?.modelId
        },
        startDateMs = startDateMs, endDateMs = endDateMs,
        // [#31] Non-YOLO emits SAFE_AUTO — the tier that reproduces the old
        // "ASK" gate behaviour (read-only auto, the rest asks).
        newSessionPermissionMode = if (newSessionPermYoyo) "YOLO" else "SAFE_AUTO",
        newSessionFolderId = newSessionFolderId,
    )

    // re-run replays the chosen message, so prompt isn't required there.
    val needsPrompt = targetKind != TargetKind.RERUN
    val targetOk = when (targetKind) {
        TargetKind.NEW -> true
        TargetKind.FOLLOW_UP -> targetSessionId != null
        TargetKind.RERUN -> targetSessionId != null && targetMessageId != null
    }
    val canSave = targetOk && (!needsPrompt || prompt.isNotBlank())
    val canRunNow = canSave && runNowState?.status != ScheduledTasksViewModel.RunStatus.RUNNING

    // [T-save-problem-points-at-the-field] 保存曾经靠「按钮变灰」表达缺项，
    // 用户看不出为什么按不动；中间版本弹过对话框、又改成一行 snackbar，两种
    // 都是在旁边说话。现在不留任何文字：缺哪一项就把页面滚到那一项，让它
    // 闪一下边框，1.4 秒后自己消失。
    val formScroll = rememberScrollState()
    val promptAnchor = remember { BringIntoViewRequester() }
    var flashTarget by remember { mutableStateOf(false) }
    var flashPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(flashTarget) { if (flashTarget) { delay(1400); flashTarget = false } }
    LaunchedEffect(flashPrompt) { if (flashPrompt) { delay(1400); flashPrompt = false } }

    Scaffold(
        topBar = {
            MinisCenterTopBar(
                title = {
                    Text(
                        stringResource(
                            if (isNew) R.string.scheduled_task_new
                            else R.string.scheduled_task_edit,
                        ),
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                // [T-save-lives-in-the-top-bar] 保存原来在表单最底部，是一个满宽
                // 按钮，用户要先滚过九个字段才按得到；而这是「改完就走」的动作，
                // 顶栏右侧才是它该在的地方。
                // [T-save-problem-points-at-the-field] 按钮不再变灰：按下后缺哪
                // 一项就滚到哪一项并闪一下，不出现任何文字浮层。
                actions = {
                    TextButton(onClick = {
                        if (!targetOk) {
                            flashTarget = true
                            scope.launch { formScroll.animateScrollTo(0) }
                        } else if (needsPrompt && prompt.isBlank()) {
                            flashPrompt = true
                            scope.launch { promptAnchor.bringIntoView() }
                        } else {
                            scope.launch { vm.upsert(currentTask(), isNew = isNew); onBack() }
                        }
                    }) {
                        Text(
                            stringResource(R.string.scheduled_task_save),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
            )
        },
    ) { padding ->
        if (!loaded) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        // [T-scheduled-form-is-its-own-file] The form lives in
        // ScheduledTaskEditForm.kt now; this file only owns the scaffold, the
        // top-bar Save action and the dialogs that need the ViewModel.
        ScheduledTaskEditForm(
            padding = padding,
            promptAnchor = promptAnchor,
            scrollState = formScroll,
            highlightTarget = flashTarget,
            highlightPrompt = flashPrompt,
            label = label, onLabelChange = { label = it },
            prompt = prompt, onPromptChange = { prompt = it },
            needsPrompt = needsPrompt,
            hour = hour, minute = minute, onTimeChange = { h, m -> hour = h; minute = m },
            repeatMode = repeatMode, onRepeatModeChange = { repeatMode = it },
            customDays = customDays, onCustomDaysChange = { customDays = it },
            targetKind = targetKind, onTargetKindChange = {
                targetKind = it
                if (it == TargetKind.NEW) { targetSessionId = null; targetSessionTitle = null }
                if (it != TargetKind.RERUN) { targetMessageId = null; targetMessagePreview = null }
            },
            targetSessionTitle = targetSessionTitle,
            onPickSession = { id, title ->
                targetSessionId = id; targetSessionTitle = title
                targetMessageId = null; targetMessagePreview = null
            },
            targetMessagePreview = targetMessagePreview,
            onPickMessage = { id, preview -> targetMessageId = id; targetMessagePreview = preview },
            targetSessionId = targetSessionId,
            modelBindingForPreselect = modelBinding,
            modelDisplay = modelDisplay,
            onPickModel = { binding, display -> modelBinding = binding; modelDisplay = display },
            startDateMs = startDateMs, onStartDateChange = { startDateMs = it },
            endDateMs = endDateMs, onEndDateChange = { endDateMs = it },
            newSessionPermYoyo = newSessionPermYoyo,
            onNewSessionPermChange = { newSessionPermYoyo = it },
            newSessionFolderId = newSessionFolderId,
            newSessionFolderName = folderDisplay,
            onPickFolder = { id, name -> newSessionFolderId = id; folderDisplay = name },
            vm = vm,
            isNew = isNew,
            canRunNow = canRunNow,
            canSave = canSave,
            onRunNow = { vm.runNow(currentTask()) },
            onSave = { scope.launch { vm.upsert(currentTask(), isNew = isNew); onBack() } },
            onDelete = {
                if (taskId != null) scope.launch { vm.delete(taskId); onBack() }
            },
        )
    }

    // [T-android-scheduled-tasks-full] Run-now feedback. RUNNING shows a
    // dismissable loading dialog; the runner returns quickly (async — it does
    // NOT wait for the agent loop), flipping to STARTED ("task started, open
    // the chat") or FAILED. Dismissing during RUNNING just hides the dialog;
    // the background run continues and posts its completion notification.
    val state = runNowState
    if (state != null) {
        when (state.status) {
            ScheduledTasksViewModel.RunStatus.RUNNING -> {
                AlertDialog(
                    onDismissRequest = { vm.clearRunNowState() },
                    title = { Text(stringResource(R.string.scheduled_task_run_now_starting)) },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.scheduled_task_run_now_starting_body))
                        }
                    },
                    confirmButton = {
                        MinisTextButton(onClick = { vm.clearRunNowState() }) {
                            Text(stringResource(R.string.scheduled_task_run_now_dismiss))
                        }
                    },
                )
            }
            ScheduledTasksViewModel.RunStatus.STARTED -> {
                AlertDialog(
                    onDismissRequest = { vm.clearRunNowState() },
                    title = { Text(stringResource(R.string.scheduled_task_run_now_started)) },
                    text = { Text(stringResource(R.string.scheduled_task_run_now_started_body)) },
                    confirmButton = {
                        val sid = state.sessionId
                        if (sid != null) {
                            MinisTextButton(onClick = { vm.clearRunNowState(); onOpenSession(sid) }) {
                                Text(stringResource(R.string.scheduled_task_run_now_open_session))
                            }
                        } else {
                            MinisTextButton(onClick = { vm.clearRunNowState() }) {
                                Text(stringResource(R.string.ok))
                            }
                        }
                    },
                    dismissButton = if (state.sessionId != null) {
                        { MinisTextButton(onClick = { vm.clearRunNowState() }) {
                            Text(stringResource(R.string.scheduled_task_run_now_dismiss))
                        } }
                    } else null,
                )
            }
            ScheduledTasksViewModel.RunStatus.FAILED -> {
                AlertDialog(
                    onDismissRequest = { vm.clearRunNowState() },
                    title = { Text(stringResource(R.string.scheduled_task_run_now_failed)) },
                    text = { Text(stringResource(R.string.scheduled_task_run_now_failed_body)) },
                    confirmButton = {
                        MinisTextButton(onClick = { vm.clearRunNowState() }) {
                            Text(stringResource(R.string.ok))
                        }
                    },
                )
            }
        }
    }
}

