package com.openminis.app.automation.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.openminis.app.ui.glass.GlassScaffold as Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openminis.app.R
import com.openminis.app.automation.AutomationRuleTools
import com.openminis.app.automation.Condition
import com.openminis.app.automation.RuleAction
import com.openminis.app.automation.RuleSpec
import com.openminis.app.automation.Trigger
import com.openminis.app.ui.components.MinisCenterTopBar
import com.openminis.app.ui.settings.SettingsChoiceRow
import com.openminis.app.ui.settings.SettingsHelpButton
import com.openminis.app.ui.settings.SettingsRow
import com.openminis.app.ui.settings.SettingsSection
import com.openminis.app.ui.settings.SettingsValueRow
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * [T-android-automation-rules] Rule editor. Trigger-type selection with the
 * per-type parameters, optional conditions (all must hold), the agent prompt,
 * and the optional tool whitelist. The existing cron edit flow lives in
 * ScheduledTaskEditScreen and is untouched.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutomationRuleEditScreen(
    ruleId: String?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val vm: AutomationRulesViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        factory = AutomationRulesViewModel.factory(context),
    )
    val scope = rememberCoroutineScope()

    var loaded by remember { mutableStateOf(ruleId == null) }
    var problems by remember { mutableStateOf<List<String>?>(null) }

    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(TriggerKind.DAILY) }
    var at by remember { mutableStateOf("09:00") }
var showTimeField by remember { mutableStateOf(false) }
    var everyMinutes by remember { mutableStateOf("30") }
    var onceAt by remember { mutableStateOf("") }
    var ssid by remember { mutableStateOf("") }
    var btName by remember { mutableStateOf("") }
    var batteryPercent by remember { mutableStateOf("20") }
    var packageName by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    var days by remember { mutableStateOf<List<Int>>(emptyList()) }

    var useTimeRange by remember { mutableStateOf(false) }
    var rangeFrom by remember { mutableStateOf("08:00") }
    var rangeTo by remember { mutableStateOf("22:00") }
    var useDays by remember { mutableStateOf(false) }
    var condDays by remember { mutableStateOf<List<Int>>(emptyList()) }
    var useBattery by remember { mutableStateOf(false) }
    var batteryAtLeast by remember { mutableStateOf("50") }
    var useCharging by remember { mutableStateOf(false) }
    var charging by remember { mutableStateOf(true) }

    var prompt by remember { mutableStateOf("") }
    var allowedTools by remember { mutableStateOf("") }

    // [T-save-problem-points-at-the-field] 和定时任务编辑页同一套：保存时缺哪
    // 一项就滚到哪一项并闪一下描边，不弹任何对话框。规则页原来弹「无法保存
    // 规则」的模态框——那等于让人读一段字、再按取消、再自己找是哪个字段空。
    val formScroll = rememberScrollState()
    val promptAnchor = remember { BringIntoViewRequester() }
    var flashName by remember { mutableStateOf(false) }
    var flashPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(flashName) { if (flashName) { delay(1400); flashName = false } }
    LaunchedEffect(flashPrompt) { if (flashPrompt) { delay(1400); flashPrompt = false } }

    LaunchedEffect(ruleId) {
        val id = ruleId ?: return@LaunchedEffect
        val entity = vm.get(id) ?: run { loaded = true; return@LaunchedEffect }
        val spec = entity.spec()
        name = entity.name
        spec?.let { s ->
            prompt = (s.action as? RuleAction.Agent)?.prompt ?: ""
            allowedTools = s.allowedTools.joinToString(", ")
            when (val t = s.trigger) {
                is Trigger.Time -> when {
                    t.everyMinutes > 0 -> {
                        kind = TriggerKind.INTERVAL
                        everyMinutes = t.everyMinutes.toString()
                    }
                    t.onceAtEpochMs != null -> {
                        kind = TriggerKind.ONCE
                        onceAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
                            .format(java.util.Date(t.onceAtEpochMs))
                    }
                    else -> {
                        kind = TriggerKind.DAILY
                        t.at?.let { at = it }
                        days = t.days
                    }
                }
                is Trigger.WifiConnect -> { kind = TriggerKind.WIFI; ssid = t.ssid ?: "" }
                is Trigger.BluetoothConnect -> { kind = TriggerKind.BLUETOOTH; btName = t.deviceName ?: "" }
                is Trigger.PowerConnected -> kind = TriggerKind.POWER
                is Trigger.BatteryLow -> { kind = TriggerKind.BATTERY_LOW; batteryPercent = t.percent.toString() }
                is Trigger.ScreenOn -> kind = TriggerKind.SCREEN_ON
                is Trigger.ScreenOff -> kind = TriggerKind.SCREEN_OFF
                is Trigger.ScreenUnlock -> kind = TriggerKind.UNLOCK
                is Trigger.NotificationReceived -> {
                    kind = TriggerKind.NOTIFICATION
                    packageName = t.packageName ?: ""
                    keyword = t.keyword ?: ""
                }
                is Trigger.AppOpened -> { kind = TriggerKind.APP_OPENED; packageName = t.packageName }
                else -> {}
            }
            s.conditions.forEach { c ->
                when (c) {
                    is Condition.TimeRange -> {
                        useTimeRange = true
                        rangeFrom = c.from
                        rangeTo = c.to
                    }
                    is Condition.DaysOfWeek -> {
                        useDays = true
                        condDays = c.days
                    }
                    is Condition.BatteryAtLeast -> {
                        useBattery = true
                        batteryAtLeast = c.percent.toString()
                    }
                    is Condition.Charging -> {
                        useCharging = true
                        charging = c.charging
                    }
                }
            }
        }
        loaded = true
    }

    // [T-rule-save-lives-in-the-top-bar] The save path moved out of the bottom
    // button so the top-bar action and the form share one implementation.
    fun save() {
        // [T-save-problem-points-at-the-field] 缺项不再走弹窗：先看名字，再看
        // 提示词，滚过去闪一下。buildSpec 返回 null 的其它原因（时间格式等）
        // 仍然落到 problems，但那些是「填错了」而不是「没填」。
        if (name.isBlank()) {
            flashName = true
            scope.launch { formScroll.animateScrollTo(0) }
            return
        }
        if (prompt.isBlank()) {
            flashPrompt = true
            scope.launch { promptAnchor.bringIntoView() }
            return
        }
        scope.launch {
            val spec = buildSpec(
                name = name, kind = kind, at = at, everyMinutes = everyMinutes,
                onceAt = onceAt, ssid = ssid, btName = btName,
                batteryPercent = batteryPercent, packageName = packageName,
                keyword = keyword, days = days, useTimeRange = useTimeRange,
                rangeFrom = rangeFrom, rangeTo = rangeTo, useDays = useDays,
                condDays = condDays, useBattery = useBattery,
                batteryAtLeast = batteryAtLeast, useCharging = useCharging,
                charging = charging, prompt = prompt, allowedTools = allowedTools,
            )
            if (spec == null) {
                // 走到这里只剩一种可能：单次执行的时间没能解析成日期。名称和
                // 提示词在上面已经拦过了，所以这里不再说「名称和提示词为必填」。
                problems = listOf(context.getString(R.string.automation_rule_bad_time))
                return@launch
            }
            val result = vm.save(ruleId, spec, AutomationRuleTools.knownToolNames(context))
            if (result.isEmpty()) onBack() else problems = result
        }
    }

    Scaffold(
        topBar = {
            MinisCenterTopBar(
                title = {
                    Text(
                        stringResource(R.string.automation_rule_edit_title),
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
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
                // [T-rule-save-lives-in-the-top-bar] 与定时任务编辑页同一处改动：
                // 保存是「改完就走」的动作，应该在顶栏右侧，而不是让人滚过
                // 十几个字段去找底部那个满宽按钮。
                actions = {
                    TextButton(onClick = { save() }, enabled = true) {
                        Text(
                            stringResource(R.string.automation_rule_save),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
            )
        },
    ) { padding ->
        if (!loaded) return@Scaffold
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(formScroll)
                .padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // [T-rule-edit-settings-rhythm] 整页从「一堆裸 OutlinedTextField 竖着
            // 排」改成设置页同款：卡片分组、行高 56dp、行间 hairline 分隔线。
            // 原来每个输入框自带 label 边框，一屏里五六个描边矩形互相抢眼；
            // 分组之后「这条规则叫什么 / 什么时候触发 / 满足什么条件 / 做什么」
            // 四个问题各占一张卡，扫一眼就知道结构。
            SettingsSection(
                highlight = flashName,
            ) {
                // [T-rule-name-is-a-plain-row] 「名称」不需要独立一张卡：一张卡只
                // 装一个描边输入框，和下面三张卡不是一个密度，也浪费了整个首屏
                // 的高度。改成无边框的 BasicTextField 行：左标签、右可输入区，
                // 与「时间」行同高同起点。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.automation_rule_field_name),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.End,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 16.dp),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterEnd) {
                                if (name.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.automation_rule_new),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                }
            }

            SettingsSection {
                TriggerKindPicker(kind) { kind = it }

                when (kind) {
                TriggerKind.DAILY -> {
                    // [T-rule-time-is-a-value-row] 原来是带浮动 label 的描边输入框，
                    // 独占半屏高度、和卡片里所有其它行都不是一个节奏。改成设置页
                    // 的值行：左标题右值，点开数字键盘。
                    SettingsValueRow(
                        title = stringResource(R.string.automation_rule_field_time),
                        value = at,
                        onClick = { showTimeField = true },
                    )
                    DayChips(days) { days = it }
                }
                TriggerKind.INTERVAL -> OutlinedTextField(
                    value = everyMinutes,
                    onValueChange = { everyMinutes = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.automation_rule_field_every_minutes)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                )
                TriggerKind.ONCE -> OutlinedTextField(
                    value = onceAt,
                    onValueChange = { onceAt = it },
                    label = { Text(stringResource(R.string.automation_rule_field_once_at)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                )
                TriggerKind.WIFI -> OutlinedTextField(
                    value = ssid,
                    onValueChange = { ssid = it },
                    label = { Text(stringResource(R.string.automation_rule_field_ssid)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                )
                TriggerKind.BLUETOOTH -> OutlinedTextField(
                    value = btName,
                    onValueChange = { btName = it },
                    label = { Text(stringResource(R.string.automation_rule_field_bt_device)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                )
                TriggerKind.BATTERY_LOW -> OutlinedTextField(
                    value = batteryPercent,
                    onValueChange = { batteryPercent = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.automation_rule_field_battery_percent)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                )
                TriggerKind.NOTIFICATION -> {
                    OutlinedTextField(
                        value = packageName,
                        onValueChange = { packageName = it },
                        label = { Text(stringResource(R.string.automation_rule_field_package)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 5.dp),
                    )
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        label = { Text(stringResource(R.string.automation_rule_field_keyword)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 5.dp),
                    )
                }
                TriggerKind.APP_OPENED -> OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it },
                    label = { Text(stringResource(R.string.automation_rule_field_package)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 5.dp),
                )
                TriggerKind.POWER, TriggerKind.SCREEN_ON, TriggerKind.SCREEN_OFF, TriggerKind.UNLOCK -> {}
                }
            }

            // [T-conditions-header-on-the-card] The header used to sit in the gap
            // between two cards, indented 32dp — further in than the card's own
            // 16dp content, so it read as belonging to neither. As the section's
            // own header it is printed on the card and lines up with every row.
            SettingsSection(
                header = stringResource(R.string.automation_rule_field_conditions),
            ) {
                ConditionRow(
                    label = stringResource(R.string.automation_rule_field_time_range),
                    checked = useTimeRange,
                    onChecked = { useTimeRange = it },
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                    ) {
                        OutlinedTextField(
                            value = rangeFrom,
                            onValueChange = { rangeFrom = it },
                            label = { Text(stringResource(R.string.automation_rule_condition_from)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = rangeTo,
                            onValueChange = { rangeTo = it },
                            label = { Text(stringResource(R.string.automation_rule_condition_to)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                ConditionRow(
                    label = stringResource(R.string.automation_rule_field_days),
                    checked = useDays,
                    onChecked = { useDays = it },
                ) {
                    // [T-weekday-chips-fit] 七个 chip 加间距比卡片内宽还宽，
                    // 最后一个「日」被切在右边缘外面。All row content goes
                    // through the same 16dp inset; chips need to fit between it.
                    DayChips(condDays) { condDays = it }
                }
                ConditionRow(
                    label = stringResource(R.string.automation_rule_field_battery_at_least),
                    checked = useBattery,
                    onChecked = { useBattery = it },
                ) {
                    OutlinedTextField(
                        value = batteryAtLeast,
                        onValueChange = { batteryAtLeast = it.filter { ch -> ch.isDigit() } },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp),
                    )
                }
                // [T-rule-edit-settings-rhythm] 充电条件原来是两行裸 Switch，
                // 现在走同一个 ConditionRow，四个开关的下边线、左内边距一致。
                ConditionRow(
                    label = stringResource(R.string.automation_rule_field_charging),
                    checked = useCharging,
                    onChecked = { useCharging = it },
                    showDivider = false,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(
                                if (charging) R.string.automation_rule_condition_charging
                                else R.string.automation_rule_condition_not_charging,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = charging, onCheckedChange = { charging = it })
                    }
                }
            }

            SettingsSection(
                header = stringResource(R.string.automation_rule_section_action),
                modifier = Modifier.bringIntoViewRequester(promptAnchor),
                highlight = flashPrompt,
            ) {
                // [T-rule-prompt-is-the-card] 提示词是这张卡唯一的主体，原来它被
                // 塞进一个 3 行的描边小框，右边还留着 16dp 内边距，看起来像
                // 「一个字段」而不是「这条规则要干的事」。改成贴边无边框的多行
                // 输入区，整张卡就是提示词。
                BasicTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    decorationBox = { inner ->
                        // [T-rule-prompt-inline-help] 和定时任务页一样：问号贴在
                        // 占位句后面同一行，不留第二行标题，也不把说明摊在
                        // 页面上。
                        Column {
                            if (prompt.isEmpty()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(R.string.automation_rule_field_prompt_hint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    SettingsHelpButton(
                                        title = stringResource(R.string.automation_rule_field_prompt),
                                        helpText = stringResource(R.string.automation_rule_prompt_help),
                                    )
                                }
                            }
                            inner()
                        }
                    },
                )
                HorizontalDivider(
                    modifier = Modifier.padding(start = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )
                // [T-rule-tools-is-a-plain-row] 「允许的工具」原来是带 label 的描边
                // 输入框 + supportingText 两行；同一张卡里其它行都是无框行，它单
                // 独一个框最刺眼。改成无边框行：左标签、右输入区，说明只在为空
                // 时当提示文字。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.automation_rule_field_allowed_tools),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    BasicTextField(
                        value = allowedTools,
                        onValueChange = { allowedTools = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.End,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 16.dp),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterEnd) {
                                if (allowedTools.isEmpty()) {
                                    // [T-rule-tools-hint-is-a-sample] 原来的提示
                                    // 是一整句「无人值守运行可使用的工具名，逗号
                                    // 分隔」，在右侧折成两行、比标签还高。这里只
                                    // 留一个示例，格式一看就懂。
                                    Text(
                                        text = "shell, browser",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                }
                // [T-toggle-lives-on-the-list-row] 启用/停用是「一眼扫过去就能改」
                // 的动作，只留在一级列表那一行。编辑页里再放一个开关等于同一
                // 个状态有两个入口，且容易让人以为「改完保存才生效」。
            }
            Text(
                stringResource(R.string.automation_rule_action_agent_note),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showTimeField) {
        // [T-rule-time-is-a-value-row] The value row opens this instead of the
        // row carrying an outlined box of its own: one 56dp row, and the field
        // only takes the screen while it is actually being typed into.
        com.openminis.app.ui.glass.GlassAlertDialog(
            onDismissRequest = { showTimeField = false },
            title = { Text(stringResource(R.string.automation_rule_field_time)) },
            text = {
                OutlinedTextField(
                    value = at,
                    onValueChange = { at = it },
                    singleLine = true,
                    placeholder = { Text("09:00") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = { showTimeField = false }) {
                    Text(stringResource(R.string.ok))
                }
            },
        )
    }

    problems?.let { list ->
        com.openminis.app.ui.glass.GlassAlertDialog(
            onDismissRequest = { problems = null },
            title = { Text(stringResource(R.string.automation_rule_invalid_title)) },
            text = { Text(list.joinToString("\n")) },
            confirmButton = {
                TextButton(onClick = { problems = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

private val DAY_LABEL_KEYS = listOf(
    R.string.automation_day_mon,
    R.string.automation_day_tue,
    R.string.automation_day_wed,
    R.string.automation_day_thu,
    R.string.automation_day_fri,
    R.string.automation_day_sat,
    R.string.automation_day_sun,
)

/** ISO 1..7 (Mon..Sun) chips. */
@Composable
private fun DayChips(selected: List<Int>, onChange: (List<Int>) -> Unit) {
    // [T-weekday-chips-fit] Seven chips never fit one row at FilterChip's
    // default 32dp horizontal padding, so each chip now takes an equal share of
    // the row via weight(1f) — no width arithmetic to get wrong, and the row
    // stays one line at every font scale this app allows.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        DAY_LABEL_KEYS.forEachIndexed { idx, key ->
            val isoDay = idx + 1
            val on = isoDay in selected
            Surface(
                onClick = {
                    onChange(if (on) selected - isoDay else selected + isoDay)
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(9.dp),
                color = if (on) MaterialTheme.colorScheme.primary
                else Color.Transparent,
                contentColor = if (on) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                border = if (on) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = stringResource(key), fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun ConditionRow(
    label: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
    // [T-rule-edit-settings-rhythm] Inside a SettingsSection every row draws
    // its own hairline; the last one in the card must opt out or the card gets
    // a stray line right above its bottom edge.
    showDivider: Boolean = true,
    content: @Composable () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, modifier = Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onChecked)
        }
        if (checked) content()
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
        }
    }
}

/** Build the RuleSpec from the editor state; null = required fields missing. */
private fun buildSpec(
    name: String,
    kind: TriggerKind,
    at: String,
    everyMinutes: String,
    onceAt: String,
    ssid: String,
    btName: String,
    batteryPercent: String,
    packageName: String,
    keyword: String,
    days: List<Int>,
    useTimeRange: Boolean,
    rangeFrom: String,
    rangeTo: String,
    useDays: Boolean,
    condDays: List<Int>,
    useBattery: Boolean,
    batteryAtLeast: String,
    useCharging: Boolean,
    charging: Boolean,
    prompt: String,
    allowedTools: String,
): RuleSpec? {
    if (name.isBlank() || prompt.isBlank()) return null
    val trigger: Trigger = when (kind) {
        TriggerKind.DAILY -> Trigger.Time(at = at.trim(), days = days)
        TriggerKind.INTERVAL -> Trigger.Time(everyMinutes = everyMinutes.toLongOrNull() ?: 0)
        TriggerKind.ONCE -> {
            val parsed = runCatching {
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse(onceAt.trim())
            }.getOrNull() ?: return null
            Trigger.Time(onceAtEpochMs = parsed.time)
        }
        TriggerKind.WIFI -> Trigger.WifiConnect(ssid = ssid.trim().takeIf { it.isNotEmpty() })
        TriggerKind.BLUETOOTH -> Trigger.BluetoothConnect(deviceName = btName.trim().takeIf { it.isNotEmpty() })
        TriggerKind.POWER -> Trigger.PowerConnected
        TriggerKind.BATTERY_LOW -> Trigger.BatteryLow(percent = batteryPercent.toIntOrNull() ?: 20)
        TriggerKind.SCREEN_ON -> Trigger.ScreenOn
        TriggerKind.SCREEN_OFF -> Trigger.ScreenOff
        TriggerKind.UNLOCK -> Trigger.ScreenUnlock
        TriggerKind.NOTIFICATION -> Trigger.NotificationReceived(
            packageName = packageName.trim().takeIf { it.isNotEmpty() },
            keyword = keyword.trim().takeIf { it.isNotEmpty() },
        )
        TriggerKind.APP_OPENED -> Trigger.AppOpened(packageName.trim())
    }
    val conditions = buildList {
        if (useTimeRange) add(Condition.TimeRange(rangeFrom.trim(), rangeTo.trim()))
        if (useDays) add(Condition.DaysOfWeek(condDays))
        if (useBattery) add(Condition.BatteryAtLeast(batteryAtLeast.toIntOrNull() ?: 0))
        if (useCharging) add(Condition.Charging(charging))
    }
    val tools = allowedTools.split(',', ';', '\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    return RuleSpec(
        name = name.trim(),
        trigger = trigger,
        conditions = conditions,
        action = RuleAction.Agent(prompt.trim()),
        allowedTools = tools,
        permissionMode = null,
    )
}

