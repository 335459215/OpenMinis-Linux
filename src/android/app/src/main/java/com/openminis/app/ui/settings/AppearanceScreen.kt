package com.openminis.app.ui.settings

import com.openminis.app.config.KEY_LANGUAGE
import com.openminis.app.config.PREF_APPEARANCE
import com.openminis.app.i18n.normalizeAppLanguage
import com.openminis.app.R
import com.openminis.app.ui.theme.*
import com.openminis.app.ui.theme.IosBlue
import com.openminis.app.ui.theme.IosGreen
import com.openminis.app.ui.theme.IosIndigo
import com.openminis.app.ui.theme.IosOrange
import com.openminis.app.data.repository.AppIconRepository
import com.openminis.app.ui.components.MinisTextButton

import android.content.Context
import android.content.SharedPreferences
import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardReturn
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.ScreenLockPortrait
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import kotlin.math.roundToInt
const val KEY_THEME_MODE = "theme_mode"            // 0=System, 1=Light, 2=Dark
const val KEY_LAUNCH_SESSION = "launch_session"    // 0=Auto, 1=LastSession, 2=NewChat, 3=Home
// iOS-aligned key names (match ContentView.swift @AppStorage keys).
const val KEY_RETURN_KEY_BEHAVIOR = "returnKeyBehavior"  // Int 0=Newline (default), 1=Send
const val KEY_KEEP_SCREEN_AWAKE = "keepScreenAwakeDuringTasks"  // Boolean, default false
const val KEY_TOOL_PREVIEW = "tool_preview"        // Boolean, default true
const val KEY_SHOW_FLOATING_TOOL_BAR = "chat.showFloatingToolBar"  // Boolean, default true
const val KEY_SHOW_COMPLETED_TOOL_CARDS = "chat.showCompletedToolCards"  // Boolean, default false
const val KEY_SHOW_SUBAGENT_BAR = "chat.showSubAgentBar"
// [T-composer-mic-toggle] Single source for the sub-agent bar default.
const val DEFAULT_SHOW_SUB_AGENT_BAR = true
const val KEY_AUTO_FOCUS_AFTER_REPLY = "chat.autoFocusAfterReply"  // Boolean, default true
// T-chat-title-pill: sticky session-title pill above the chat list while scrolling back through history.
const val KEY_SHOW_CHAT_TITLE = "appearance.show_chat_title"  // Boolean, default true
// [T-thinking-auto-expand-toggle] A new streaming thinking block auto-expands while the model reasons (default); read at block-mount time.
const val KEY_AUTO_EXPAND_THINKING = "chat.autoExpandThinking"  // Boolean, default true

const val KEY_FOLD_AI_PROCESS = "chat.foldAiProcess"
const val DEFAULT_FOLD_AI_PROCESS = true
// [T-composer-mic-toggle] Show the composer's mic button. Default OFF; voice mode re-shows it so hiding never strands the user.
const val KEY_SHOW_MIC_BUTTON = "chat.showMicButton"
const val DEFAULT_SHOW_MIC_BUTTON = false
const val KEY_SHOW_MESSAGE_TOKEN_USAGE = "chat.showMessageTokenUsage"  // Boolean, default true
// [T-android-composer-context-glow] Rotating composer-edge glow near the model window. Default ON.
const val KEY_COMPOSER_CONTEXT_GLOW = "chat.composerContextGlow"  // Boolean, default true
const val KEY_DYNAMIC_COLOR = "chat.dynamicColor"  // Boolean, default false
// [T-android-auto-grouping] File a chat into a matching EXISTING group on first title generation (no extra round-trip). Default ON; only files into user-created groups, once per chat.
const val KEY_AUTO_GROUPING = "autoGroupingEnabled"  // Boolean, default true
const val KEY_FONT_CHAT_INPUT = "font_chat_input"  // Int scale level -2..3
const val KEY_FONT_MESSAGE = "font_message"        // Int scale level -2..3
const val KEY_FONT_APP_BASE = "font_app_base"      // Int scale level -2..3
/** True when Enter (without Shift) sends the message (iOS returnKeyBehavior == 1); default 0 = newline. */
fun returnKeySendsMessage(context: Context): Boolean = getAppearancePrefs(context).getInt(KEY_RETURN_KEY_BEHAVIOR, 0) == 1

fun keepScreenAwakeEnabled(context: Context): Boolean = getAppearancePrefs(context).getBoolean(KEY_KEEP_SCREEN_AWAKE, false)

/** [T-android-auto-grouping] Default ON — see [KEY_AUTO_GROUPING]. */
fun autoGroupingEnabled(context: Context): Boolean = getAppearancePrefs(context).getBoolean(KEY_AUTO_GROUPING, true)

/** Default ON — pill shows up on scroll for everyone unless explicitly disabled. */
fun showChatTitleEnabled(context: Context): Boolean = getAppearancePrefs(context).getBoolean(KEY_SHOW_CHAT_TITLE, true)

/** [T-thinking-auto-expand-toggle] Default ON: a new streaming thinking block opens expanded. */
fun autoExpandThinkingEnabled(context: Context): Boolean = getAppearancePrefs(context).getBoolean(KEY_AUTO_EXPAND_THINKING, false)

/** Font scale levels matching iOS: XS(-2) Small(-1) Default(0) Medium(1) Large(2) XL(3) */
// [T-android-app-icon-tile-max-width] Upper bound for one icon tile (matches the 192px rasterization; uncapped tiles blurred at ~380dp on tablets).
private val APP_ICON_TILE_MAX_WIDTH = 192.dp

private val fontScaleLabels = listOf("XS", "Small", "Default", "Medium", "Large", "XL")
private val fontScaleValues = listOf(-2, -1, 0, 1, 2, 3)
private val fontScaleMultipliers = listOf(0.88f, 0.94f, 1.0f, 1.06f, 1.12f, 1.21f)

private data class LanguageOption(val code: String, val flag: String, val label: String)
/**
 * [T-two-locales-only] English and Simplified Chinese are the only locales the
 * app ships. The other sixteen directories were machine-authored, never read by
 * anyone who speaks the language, and every new string multiplied them by
 * eighteen — a picker offering "日本語" over a res/values-ja that no longer
 * exists would silently fall back to English, so the list and the directories
 * have to shrink together. "System" is resolved via stringResource; the two
 * real options are self-name literals.
 */
private val languageOptions = listOf(
    LanguageOption("", "\uD83C\uDF10", ""),
    LanguageOption("en", "\uD83C\uDDFA\uD83C\uDDF8", "English"),
    LanguageOption("zh", "\uD83C\uDDE8\uD83C\uDDF3", "简体中文"),
)

fun getAppearancePrefs(context: Context): SharedPreferences =
    context.getSharedPreferences(PREF_APPEARANCE, Context.MODE_PRIVATE)

fun getThemeMode(context: Context): Int =
    getAppearancePrefs(context).getInt(KEY_THEME_MODE, 0)

fun getFontScale(context: Context, key: String): Float =
    fontScaleForLevel(getAppearancePrefs(context).getInt(key, 0))

fun fontScaleForLevel(level: Int): Float {
    val idx = fontScaleValues.indexOf(level).coerceIn(0, fontScaleMultipliers.lastIndex)
    return fontScaleMultipliers[idx]
}

@Composable
fun AppearanceScreen(
    onBack: () -> Unit,
    onThemeChanged: (Int) -> Unit = {},
) {
    val context = LocalContext.current
    // [T-android-sessionlist-prefs-io] Lazy prefs handle; first touch runs on IO so the first frame shows defaults (no main-thread XML parse).
    val prefs = remember { lazy { getAppearancePrefs(context) } }

    var themeMode by remember { mutableIntStateOf(0) }
    var launchSession by remember { mutableIntStateOf(0) }
    var returnKeyBehavior by remember { mutableIntStateOf(0) }
    var keepScreenAwake by remember { mutableStateOf(false) }
    var highRefresh by remember { mutableStateOf(true) }
    var showFloatingToolBar by remember { mutableStateOf(true) }
    var showCompletedToolCards by remember { mutableStateOf(false) }
    var showSubAgentBar by remember { mutableStateOf(DEFAULT_SHOW_SUB_AGENT_BAR) }
    var showMicButton by remember { mutableStateOf(DEFAULT_SHOW_MIC_BUTTON) }
    var showMessageUsage by remember { mutableStateOf(true) }
    var composerContextGlow by remember { mutableStateOf(true) }
    var autoFocusAfterReply by remember { mutableStateOf(true) }
    var autoExpandThinking by remember { mutableStateOf(true) }
    var showFullThinking by remember { mutableStateOf(false) }
    var foldAiProcess by remember { mutableStateOf(DEFAULT_FOLD_AI_PROCESS) }
    // Material You is Android 12+; the row renders disabled below S.
    val monetSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var dynamicColor by remember { mutableStateOf(false) }
    var showChatTitle by remember { mutableStateOf(true) }
    var autoGrouping by remember { mutableStateOf(true) }
    var chatInputLevel by remember { mutableIntStateOf(0) }
    var messageLevel by remember { mutableIntStateOf(0) }
    var appBaseLevel by remember { mutableIntStateOf(0) }
    var selectedLanguage by remember { mutableStateOf("") }
    var selectedAppIcon by remember { mutableStateOf(AppIconRepository.Variant.Auto) }

    LaunchedEffect(Unit) {
        withContext(kotlinx.coroutines.Dispatchers.IO) {
            val p = prefs.value
            themeMode = p.getInt(KEY_THEME_MODE, 0)
            launchSession = p.getInt(KEY_LAUNCH_SESSION, 0)
            returnKeyBehavior = p.getInt(KEY_RETURN_KEY_BEHAVIOR, 0)
            keepScreenAwake = p.getBoolean(KEY_KEEP_SCREEN_AWAKE, false)
            highRefresh = com.openminis.app.ui.HighRefreshRate.enabled(context)
            showFloatingToolBar = p.getBoolean(KEY_SHOW_FLOATING_TOOL_BAR, true)
            showCompletedToolCards = p.getBoolean(KEY_SHOW_COMPLETED_TOOL_CARDS, false)
            showSubAgentBar = p.getBoolean(KEY_SHOW_SUBAGENT_BAR, DEFAULT_SHOW_SUB_AGENT_BAR)
            showMicButton = p.getBoolean(KEY_SHOW_MIC_BUTTON, DEFAULT_SHOW_MIC_BUTTON)
            showMessageUsage = p.getBoolean(KEY_SHOW_MESSAGE_TOKEN_USAGE, true)
            composerContextGlow = p.getBoolean(KEY_COMPOSER_CONTEXT_GLOW, true)
            autoFocusAfterReply = p.getBoolean(KEY_AUTO_FOCUS_AFTER_REPLY, true)
            autoExpandThinking = p.getBoolean(KEY_AUTO_EXPAND_THINKING, true)
            showFullThinking = p.getBoolean(KEY_SHOW_FULL_THINKING, false)
            foldAiProcess = p.getBoolean(KEY_FOLD_AI_PROCESS, DEFAULT_FOLD_AI_PROCESS)
            dynamicColor = p.getBoolean(KEY_DYNAMIC_COLOR, false)
            showChatTitle = p.getBoolean(KEY_SHOW_CHAT_TITLE, true)
            autoGrouping = p.getBoolean(KEY_AUTO_GROUPING, true)
            chatInputLevel = p.getInt(KEY_FONT_CHAT_INPUT, 0)
            messageLevel = p.getInt(KEY_FONT_MESSAGE, 0)
            appBaseLevel = p.getInt(KEY_FONT_APP_BASE, 0)
            // [T-two-locales-only] A value saved while sixteen locales shipped
            // (ja, zh-Hant, pt-BR …) no longer names any resources; showing it
            // would leave every row unselected and the app stuck on English.
            selectedLanguage = normalizeAppLanguage(p.getString(KEY_LANGUAGE, ""))
            selectedAppIcon = AppIconRepository.current(context)
        }
    }

    val fontsModified = chatInputLevel != 0 || messageLevel != 0 || appBaseLevel != 0

    val tilePurple = IosIndigo
    val tileBlue = IosBlue
    val tileOrange = IosOrange
    val tileGreen = IosGreen
    val tileTeal = Color(0xFF5AC8FA)

    SettingsScaffold(title = stringResource(R.string.appearance_title), onBack = null) {

        // -- Theme --
        SettingsSection(
            header = stringResource(R.string.appearance_section_theme),
            footer = stringResource(R.string.appearance_theme_footer),
        ) {
            data class ThemeRow(val label: String, val icon: ImageVector, val tint: Color)
            val themeRows = listOf(
                ThemeRow(stringResource(R.string.appearance_theme_system), Icons.Outlined.BrightnessAuto, tilePurple),
                ThemeRow(stringResource(R.string.appearance_theme_light), Icons.Outlined.LightMode, tileOrange),
                ThemeRow(stringResource(R.string.appearance_theme_dark), Icons.Outlined.DarkMode, tilePurple),
            )
            themeRows.forEachIndexed { idx, row ->
                SettingsChoiceRow(
                    title = row.label,
                    selected = themeMode == idx,
                    onSelect = {
                        themeMode = idx
                        prefs.value.edit().putInt(KEY_THEME_MODE, idx).apply()
                        onThemeChanged(idx)
                    },
                    // [T-choice-row-icon-tile] `icon` + `iconColor`, not a bare
                    // glyph: the switch rows below draw 28dp tinted tiles, and
                    // two icon rhythms in one card read as a bug.
                    icon = row.icon,
                    iconColor = row.tint,
                    showDivider = true,
                )
            }
            // [T-android-monet-dynamic-color] Fourth theme option (after system/light/dark); last row so showDivider is false.
            SettingsSwitchRow(
                icon = Icons.Outlined.Palette,
                iconColor = tileTeal,
                title = stringResource(R.string.appearance_monet_title),
                checked = dynamicColor && monetSupported,
                onCheckedChange = {
                    dynamicColor = it
                    prefs.value.edit().putBoolean(KEY_DYNAMIC_COLOR, it).apply()
                },
                enabled = monetSupported,
                showDivider = true,
            )
            ReduceTransparencyRow()
        }

        // -- Launch Session --
        // Bolt=Auto, History=Last Session, ChatBubble=New Chat, Home=Home.
        SettingsSection(
            header = stringResource(R.string.appearance_section_launch),
            footer = stringResource(R.string.appearance_launch_footer),
        ) {
            data class LaunchRow(val label: String, val icon: ImageVector, val tint: Color)
            val launchRows = listOf(
                LaunchRow(stringResource(R.string.appearance_launch_auto), Icons.Outlined.Bolt, tileBlue),
                LaunchRow(stringResource(R.string.appearance_launch_last), Icons.Outlined.History, tileTeal),
                LaunchRow(stringResource(R.string.appearance_launch_new), Icons.Outlined.ChatBubbleOutline, tileGreen),
                LaunchRow(stringResource(R.string.appearance_launch_home), Icons.Outlined.Home, tileBlue),
            )
            launchRows.forEachIndexed { idx, row ->
                SettingsChoiceRow(
                    title = row.label,
                    selected = launchSession == idx,
                    onSelect = {
                        launchSession = idx
                        prefs.value.edit().putInt(KEY_LAUNCH_SESSION, idx).apply()
                    },
                    icon = row.icon,
                    iconColor = row.tint,
                    showDivider = idx < launchRows.size - 1,
                )
            }
        }

        // -- Return Key --
        // 0=Newline (default), 1=Send; Shift+Enter always inserts a newline.
        SettingsSection(
            header = stringResource(R.string.appearance_section_return_key),
            footer = stringResource(R.string.appearance_return_key_footer),
        ) {
            data class ReturnRow(val label: String, val value: Int)
            val returnRows = listOf(
                ReturnRow(stringResource(R.string.appearance_return_key_newline), 0),
                ReturnRow(stringResource(R.string.appearance_return_key_send), 1),
            )
            returnRows.forEachIndexed { idx, row ->
                SettingsChoiceRow(
                    title = row.label,
                    selected = returnKeyBehavior == row.value,
                    onSelect = {
                        returnKeyBehavior = row.value
                        prefs.value.edit().putInt(KEY_RETURN_KEY_BEHAVIOR, row.value).apply()
                    },
                    icon = if (idx == 0) Icons.AutoMirrored.Outlined.KeyboardReturn else Icons.AutoMirrored.Outlined.Send,
                    iconColor = if (idx == 0) tilePurple else tileGreen, // [T-android-dynamic-accent-icons]
                    showDivider = idx < returnRows.size - 1,
                )
            }
        }

        CotTranslationSection()
        SettingsSection(
            header = stringResource(R.string.appearance_section_keep_awake),
            footer = stringResource(R.string.appearance_keep_awake_footer),
        ) {
            SettingsSwitchRow(
                icon = Icons.Outlined.ScreenLockPortrait,
                iconColor = tileGreen,
                title = stringResource(R.string.appearance_keep_awake_title),
                checked = keepScreenAwake,
                onCheckedChange = {
                    keepScreenAwake = it
                    prefs.value.edit().putBoolean(KEY_KEEP_SCREEN_AWAKE, it).apply()
                },
                showDivider = false,
            )
        }

        // [T-no-echo-header] One switch does not need a titled section whose
        // title is the switch. The footer rides on the switch's own ?.
        SettingsSection {
            SettingsSwitchRow(
                icon = Icons.Outlined.Bolt,
                iconColor = tileGreen,
                title = stringResource(R.string.high_refresh_title),
                helpText = stringResource(R.string.high_refresh_footer),
                checked = highRefresh,
                onCheckedChange = {
                    highRefresh = it
                    com.openminis.app.ui.HighRefreshRate.setEnabled(context, it)
                    (context as? android.app.Activity)?.let { a -> com.openminis.app.ui.HighRefreshRate.apply(a) }
                },
                showDivider = false,
            )
        }

        // -- Tool Status Bar --
        SettingsSection(
            header = stringResource(R.string.appearance_section_chat_chrome),
            footer = stringResource(R.string.appearance_chat_chrome_footer),
        ) {
            SettingsSwitchRow(
                icon = Icons.Outlined.Visibility,
                iconColor = tileTeal,
                title = stringResource(R.string.appearance_show_floating_tool_bar),
                checked = showFloatingToolBar,
                onCheckedChange = {
                    showFloatingToolBar = it
                    prefs.value.edit().putBoolean(KEY_SHOW_FLOATING_TOOL_BAR, it).apply()
                },
            )
            // [P0-4] "Tool Preview Window" switch removed (ToolActivityPill has no preview); KEY_TOOL_PREVIEW stays for compat.
            SettingsSwitchRow(
                icon = Icons.Outlined.ViewAgenda,
                iconColor = tileTeal,
                title = stringResource(R.string.appearance_show_completed_tool_cards),
                checked = showCompletedToolCards,
                onCheckedChange = {
                    showCompletedToolCards = it
                    prefs.value.edit().putBoolean(KEY_SHOW_COMPLETED_TOOL_CARDS, it).apply()
                },
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.Groups,
                iconColor = tileTeal,
                title = stringResource(R.string.appearance_show_subagent_bar),
                checked = showSubAgentBar,
                onCheckedChange = {
                    showSubAgentBar = it
                    prefs.value.edit().putBoolean(KEY_SHOW_SUBAGENT_BAR, it).apply()
                },
            )
            SettingsSwitchRow(
                icon = Icons.Outlined.Mic,
                iconColor = tileTeal,
                title = stringResource(R.string.appearance_show_mic_button_title),
                checked = showMicButton,
                onCheckedChange = {
                    showMicButton = it
                    prefs.value.edit().putBoolean(KEY_SHOW_MIC_BUTTON, it).apply()
                },
                showDivider = true,
            )
            // [T-android-message-usage-footer] Per-reply token usage line.
            SettingsSwitchRow(
                icon = Icons.Outlined.Bolt,
                iconColor = tileTeal,
                title = stringResource(R.string.appearance_message_usage_title),
                checked = showMessageUsage,
                onCheckedChange = {
                    showMessageUsage = it
                    prefs.value.edit().putBoolean(KEY_SHOW_MESSAGE_TOKEN_USAGE, it).apply()
                },
            )
            // [T-android-composer-context-glow] Composer edge glow near the context cap.
            SettingsSwitchRow(
                icon = Icons.Outlined.LightMode,
                iconColor = tileTeal,
                title = stringResource(R.string.appearance_context_glow_title),
                checked = composerContextGlow,
                onCheckedChange = {
                    composerContextGlow = it
                    prefs.value.edit().putBoolean(KEY_COMPOSER_CONTEXT_GLOW, it).apply()
                },
                showDivider = false,
            )
        }

        // [T-thinking-auto-expand-toggle] -- Deep Thinking --
        // New streaming thinking block opens expanded (default ON); manual taps always work.
        SettingsSection(
            header = stringResource(R.string.appearance_section_deep_thinking),
            footer = stringResource(R.string.appearance_auto_expand_thinking_footer),
        ) {
            SettingsSwitchRow(
                icon = Icons.Outlined.Psychology,
                iconColor = tilePurple,
                title = stringResource(R.string.appearance_auto_expand_thinking_title),
                checked = autoExpandThinking,
                onCheckedChange = {
                    autoExpandThinking = it
                    prefs.value.edit().putBoolean(KEY_AUTO_EXPAND_THINKING, it).apply()
                },
                showDivider = true,
            )
            ShowFullThinkingRow(showFullThinking) { showFullThinking = it; prefs.value.edit().putBoolean(KEY_SHOW_FULL_THINKING, it).apply() }
            SettingsSwitchRow(
                icon = Icons.Outlined.ViewAgenda,
                iconColor = tilePurple,
                title = stringResource(R.string.appearance_fold_ai_process_title),
                checked = foldAiProcess,
                onCheckedChange = {
                    foldAiProcess = it
                    prefs.value.edit().putBoolean(KEY_FOLD_AI_PROCESS, it).apply()
                },
                showDivider = false,
            )
        }

        // -- Auto-Focus After Reply --
        // Applies only on the streaming→idle edge; session entry leaves the keyboard hidden.
        // [T-single-row-section-has-no-header] 段里只有一行，段标题「回复后自动聚焦
        // 输入框」和行标题一字不差，连打印两遍。去掉段标题，说明挂到行上。
        SettingsSection {
            SettingsSwitchRow(
                icon = Icons.Outlined.Keyboard,
                iconColor = tileBlue,
                title = stringResource(R.string.appearance_auto_focus_after_reply_title),
                checked = autoFocusAfterReply,
                onCheckedChange = {
                    autoFocusAfterReply = it
                    prefs.value.edit().putBoolean(KEY_AUTO_FOCUS_AFTER_REPLY, it).apply()
                },
                helpText = stringResource(R.string.appearance_auto_focus_after_reply_footer),
                showDivider = false,
            )
        }

        // -- Chat Title (T-chat-title-pill) --
        // Sticky session-title pill when scrolling back through history. Default ON.
        // [T-single-row-section-has-no-header] 段里只有一行时，段标题和那一行的
        // 标题是同一句话；原来连打印两遍（「会话标题」+「显示会话标题」），说明
        // 文字还挂在段上被收进 `?`。改成无标题段 + 行自带 help，同一件事只说一遍。
        SettingsSection {
            SettingsSwitchRow(
                icon = Icons.Outlined.ChatBubbleOutline,
                iconColor = tileBlue,
                title = stringResource(R.string.appearance_show_chat_title),
                checked = showChatTitle,
                onCheckedChange = {
                    showChatTitle = it
                    prefs.value.edit().putBoolean(KEY_SHOW_CHAT_TITLE, it).apply()
                },
                helpText = stringResource(R.string.appearance_show_chat_title_footer),
                showDivider = false,
            )
        }

        // -- Auto-Grouping (T-android-auto-grouping) --
        // Rides the title-generation call (no extra request). Port of iOS "Grouping".
        // [T-single-row-section-has-no-header] 同上：「分组」段里只有「自动归类」。
        SettingsSection {
            SettingsSwitchRow(
                icon = Icons.Outlined.Folder,
                iconColor = tileBlue,
                title = stringResource(R.string.appearance_auto_grouping),
                checked = autoGrouping,
                onCheckedChange = {
                    autoGrouping = it
                    prefs.value.edit().putBoolean(KEY_AUTO_GROUPING, it).apply()
                },
                helpText = stringResource(R.string.appearance_auto_grouping_footer),
                showDivider = false,
            )
        }

        // -- Font Size --
        SettingsSection(
            header = stringResource(R.string.appearance_section_font_size),
            footer = stringResource(R.string.appearance_font_size_footer),
        ) {
            // [T-font-scale-no-title-row] 原来第一行是一个不可点击、没有副标题的
            // 「字体缩放」标题行，紧跟在本段标题「字体大小」下面 —— 同一件事
            // 连说两遍，还占掉一整行高度。三个滑杆自己就说明了要调什么。
            FontScaleSliderRow(
                label = stringResource(R.string.appearance_font_chat_input),
                level = chatInputLevel,
                onLevelChange = {
                    chatInputLevel = it
                    prefs.value.edit().putInt(KEY_FONT_CHAT_INPUT, it).apply()
                },
                showDivider = true,
            )
            FontScaleSliderRow(
                label = stringResource(R.string.appearance_font_message),
                level = messageLevel,
                onLevelChange = {
                    messageLevel = it
                    prefs.value.edit().putInt(KEY_FONT_MESSAGE, it).apply()
                },
                showDivider = true,
            )
            FontScaleSliderRow(
                label = stringResource(R.string.appearance_font_app_base),
                level = appBaseLevel,
                onLevelChange = {
                    appBaseLevel = it
                    prefs.value.edit().putInt(KEY_FONT_APP_BASE, it).apply()
                },
                showDivider = fontsModified,
            )
            if (fontsModified) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    MinisTextButton(onClick = {
                        chatInputLevel = 0; messageLevel = 0; appBaseLevel = 0
                        prefs.value.edit()
                            .putInt(KEY_FONT_CHAT_INPUT, 0)
                            .putInt(KEY_FONT_MESSAGE, 0)
                            .putInt(KEY_FONT_APP_BASE, 0)
                            .apply()
                    }) {
                        Text(stringResource(R.string.appearance_font_reset), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // -- App Icon (T-android-dynamic-app-icon) --
        // 3-column adaptive-icon grid; selected tile gets a checkmark badge; tap flips the activity-alias enabled state.
        SettingsSection(
            header = stringResource(R.string.appearance_section_app_icon),
            footer = stringResource(R.string.appearance_app_icon_footer),
        ) {
            data class IconOption(val variant: AppIconRepository.Variant, val titleRes: Int, val mipmapRes: Int)
            val iconOptions = listOf(
                IconOption(AppIconRepository.Variant.Auto, R.string.appearance_app_icon_auto, R.mipmap.ic_launcher),
                IconOption(AppIconRepository.Variant.ClassicLight, R.string.appearance_app_icon_light, R.mipmap.ic_launcher_classic_light),
                IconOption(AppIconRepository.Variant.ClassicDark, R.string.appearance_app_icon_dark, R.mipmap.ic_launcher_classic_dark),
            )
            // [T-android-app-icon-tile-max-width] Cap each tile (192px source upscaled ~4.6x at ~380dp and blurred) and centre the row; phones are unaffected.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            ) {
                for (option in iconOptions) {
                    val isSelected = selectedAppIcon == option.variant
                    val iconPainter: Painter = remember(option.mipmapRes) {
                        // painterResource() can't decode adaptive-icon XML; rasterize to a Bitmap first.
                        val drawable = ResourcesCompat.getDrawable(context.resources, option.mipmapRes, context.theme)
                        if (drawable != null) {
                            BitmapPainter(drawable.toBitmap(width = 192, height = 192).asImageBitmap())
                        } else {
                            BitmapPainter(
                                android.graphics.Bitmap
                                    .createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
                                    .asImageBitmap(),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            // 192dp = the bitmap's 192px; fill=false lets the tile stop at the cap.
                            .widthIn(max = APP_ICON_TILE_MAX_WIDTH)
                            .clickable {
                                if (selectedAppIcon != option.variant) {
                                    selectedAppIcon = option.variant
                                    AppIconRepository.apply(context, option.variant)
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(18.dp))
                                .border(
                                    width = if (isSelected) 2.dp else 0.5.dp,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                ),
                        ) {
                            Image(
                                painter = iconPainter,
                                contentDescription = null,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(18.dp)),
                            )
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(22.dp)
                                        .background(
                                            color = Color.White,
                                            shape = CircleShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        m3Icon(Icons.Filled.CheckCircle),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            stringResource(option.titleRes),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
            }
        }

        // -- Language --
        SettingsSection(
            header = stringResource(R.string.appearance_section_language),
            footer = stringResource(R.string.appearance_language_footer),
        ) {
            languageOptions.forEachIndexed { idx, lang ->
                SettingsChoiceRow(
                    title = if (lang.code.isEmpty()) stringResource(R.string.appearance_theme_system) else lang.label,
                    selected = selectedLanguage == lang.code,
                    onSelect = {
                        selectedLanguage = lang.code
                        prefs.value.edit().putString(KEY_LANGUAGE, lang.code).apply()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val lm = context.getSystemService(LocaleManager::class.java)
                            lm?.applicationLocales = if (lang.code.isEmpty()) {
                                LocaleList.getEmptyLocaleList()
                            } else {
                                LocaleList.forLanguageTags(lang.code)
                            }
                        } else {
                            // T-n01-andmenu-l10n: pre-Tiramisu has no LocaleManager; recreate so attachBaseContext picks up the new language.
                            (context as? android.app.Activity)?.recreate()
                        }
                    },
                    leading = {
                        Text(lang.flag, fontSize = 22.sp, modifier = Modifier.width(30.dp))
                    },
                    showDivider = idx < languageOptions.size - 1,
                )
            }
        }

    }
}

@Composable
private fun FontScaleSliderRow(
    label: String,
    level: Int,
    onLevelChange: (Int) -> Unit,
    showDivider: Boolean,
) {
    val idx = fontScaleValues.indexOf(level).coerceIn(0, fontScaleValues.lastIndex)
    var sliderPos by remember(level) { mutableFloatStateOf(idx.toFloat()) }
    val currentLabel = fontScaleLabels.getOrElse(sliderPos.roundToInt()) { "Default" }

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                currentLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("A", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(
                value = sliderPos,
                onValueChange = { sliderPos = it },
                onValueChangeFinished = {
                    val newIdx = sliderPos.roundToInt().coerceIn(0, fontScaleValues.lastIndex)
                    sliderPos = newIdx.toFloat()
                    onLevelChange(fontScaleValues[newIdx])
                },
                valueRange = 0f..5f,
                steps = 4,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            )
            Text("A", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (showDivider) {
        val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 14.dp)
                .height(0.5.dp)
                .background(dividerColor),
        )
    }
}
