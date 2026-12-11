package com.openminis.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.BatteryFull
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.FrontHand
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import com.openminis.app.ui.glass.GlassModalBottomSheet as ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.ui.components.openExternalUrl
import com.openminis.app.ui.theme.IosIndigo
import kotlinx.coroutines.withContext

/** Category navigation preserves the existing leaf screens and their state/storage. */
@Composable
internal fun SettingsCategoryScreen(
    category: SettingsCategory,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    val activate = settingsFeatureAction(onNavigate)
    SettingsScaffold(title = stringResource(category.titleRes), onBack = onBack) {
        // [T-port-fold-tools] The fold switch surfaces on the Tools page itself:
        // "Fold Consecutive Tool Calls" is a tool-call setting, and its previous
        // only home was deep inside AppearanceScreen's Deep Thinking section
        // (title there: "AI 过程折叠"). Same store and key as that toggle, so
        // ChatScreen's OnSharedPreferenceChangeListener keeps recomposing live —
        // no second source of truth was introduced, and the old row stays where
        // it was (pure addition, no removal).
        if (category == SettingsCategory.TOOLS) ToolCallsFoldSection()
        category.groups.forEach { group ->
            SettingsSection {
                group.forEachIndexed { index, destination ->
                    SettingsRow(
                        title = stringResource(destination.titleRes),
                        icon = destination.icon,
                        showDivider = index < group.lastIndex,
                        onClick = { activate(destination) },
                    )
                }
            }
        }
    }
}

/** Both category pages and search results dispatch through this one action owner. */
@Composable
internal fun settingsFeatureAction(onNavigate: (String) -> Unit): (SettingsDestination) -> Unit {
    val context = LocalContext.current
    var showSshWorkspace by rememberSaveable { mutableStateOf(false) }
    var showFeedback by rememberSaveable { mutableStateOf(false) }
    if (showSshWorkspace) SshHostsManagerSheet(onDismiss = { showSshWorkspace = false })
    if (showFeedback) SettingsFeedbackSheet(onDismiss = { showFeedback = false })
    return { destination ->
        when (destination) {
            SettingsDestination.SSH_WORKSPACE -> showSshWorkspace = true
            SettingsDestination.PRIVACY_POLICY -> openExternalUrl(context, "https://openminis.github.io/privacy-policy.html")
            SettingsDestination.FEEDBACK -> showFeedback = true
            else -> destination.route?.let(onNavigate)
        }
    }
}

/**
 * [T-port-fold-tools] Fold Consecutive Tool Calls, surfaced on the Tools page.
 *
 * Read/write contract is IDENTICAL to AppearanceScreen's "AI Process Fold"
 * toggle (values-zh: AI 过程折叠): lazily-opened appearance_prefs handle,
 * first read on Dispatchers.IO so no first-frame XML parse blocks the main
 * thread, apply() write. [SettingsSection] with both header and footer hides
 * the footer behind the header's ? — the three strings already exist as
 * tool_fold_section / tool_fold_setting_title / tool_fold_setting_footer, so
 * no new resources were authored; the strings file ships both values/ and
 * values-zh/ variants.
 */
@Composable
private fun ToolCallsFoldSection() {
    val context = LocalContext.current
    // Mirrors AppearanceScreen's [T-android-sessionlist-prefs-io] pattern.
    val prefs = remember { lazy { getAppearancePrefs(context) } }
    var foldAiProcess by remember { mutableStateOf(DEFAULT_FOLD_AI_PROCESS) }
    LaunchedEffect(Unit) {
        withContext(kotlinx.coroutines.Dispatchers.IO) {
            foldAiProcess = prefs.value.getBoolean(KEY_FOLD_AI_PROCESS, DEFAULT_FOLD_AI_PROCESS)
        }
    }
    SettingsSection(
        header = stringResource(R.string.tool_fold_section),
        footer = stringResource(R.string.tool_fold_setting_footer),
    ) {
        SettingsSwitchRow(
            icon = Icons.Outlined.ViewAgenda,
            iconColor = IosIndigo,
            title = stringResource(R.string.tool_fold_setting_title),
            checked = foldAiProcess,
            onCheckedChange = {
                foldAiProcess = it
                prefs.value.edit().putBoolean(KEY_FOLD_AI_PROCESS, it).apply()
            },
            showDivider = false,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsFeedbackSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            SettingsRow(
                title = stringResource(R.string.settings_submit_github_issues),
                icon = Icons.Outlined.BugReport,
                onClick = { onDismiss(); openExternalUrl(context, buildBugReportUrl()) },
                showChevron = false,
                showDivider = false,
            )
            SettingsRow(
                title = stringResource(R.string.settings_feedback_telegram),
                icon = Icons.AutoMirrored.Outlined.Send,
                onClick = { onDismiss(); openExternalUrl(context, "https://t.me/+2NzhOJuzRyI1YmM1") },
                showChevron = false,
                showDivider = false,
            )
            SettingsRow(
                title = stringResource(R.string.settings_feedback_email),
                icon = Icons.Outlined.Email,
                onClick = { onDismiss(); openExternalUrl(context, buildFeedbackMailto()) },
                showChevron = false,
                showDivider = false,
            )
        }
    }
}

internal val SettingsCategory.icon: ImageVector
    get() = when (this) {
        SettingsCategory.MODELS -> Icons.Outlined.Dns
        SettingsCategory.AGENT -> Icons.Outlined.Tune
        SettingsCategory.TOOLS -> Icons.Outlined.Dashboard
        // [T-connections-distinct-icons] Link, not Wifi: the Network row above
        // already owns the wifi glyph, and two wifi icons in one list read as
        // the same destination twice. This category is about credentials
        // reaching a host, which is what Link draws.
        SettingsCategory.CONNECTIONS -> Icons.Outlined.Link
        SettingsCategory.SECURITY -> Icons.Outlined.Shield
        SettingsCategory.DATA -> Icons.Outlined.Inventory2
        SettingsCategory.SYSTEM -> Icons.Outlined.Settings
    }

internal val SettingsDestination.icon: ImageVector
    get() = when (this) {
        SettingsDestination.PROVIDERS -> Icons.Outlined.Lock
        SettingsDestination.MODEL_CATALOG -> Icons.Outlined.AutoAwesome
        SettingsDestination.CLIENT_DISGUISE, SettingsDestination.PERMISSIONS -> Icons.Outlined.Shield
        // [T-index-models-four] AccountTree, not Settings: BROWSER_SETTINGS
        // already owns the gear, and a group of models is a tree of members
        // rather than a page of switches.
        SettingsDestination.MODEL_GROUPS -> Icons.Outlined.AccountTree
        SettingsDestination.BROWSER_SETTINGS -> Icons.Outlined.Settings
        SettingsDestination.USAGE -> Icons.Outlined.BarChart
        SettingsDestination.GATEWAY, SettingsDestination.SSH_WORKSPACE -> Icons.Outlined.Dns
        SettingsDestination.RUNTIME -> Icons.Outlined.Tune
        SettingsDestination.MULTI_AGENT -> Icons.Outlined.Groups
        SettingsDestination.WEB_SEARCH -> Icons.Outlined.TravelExplore
        SettingsDestination.LIFECYCLE_HOOKS -> Icons.Outlined.Build
        SettingsDestination.TRANSLATION -> Icons.Outlined.Translate
        SettingsDestination.SOUL -> Icons.Outlined.AutoAwesome
        SettingsDestination.MEMORY -> Icons.Outlined.Psychology
        // [T-connections-distinct-icons] Terminal, ENV_VARS and SSH_HOSTS all
        // drew Icons.Outlined.Terminal, so the Connections page showed three
        // rows with two identical tiles. Only the terminal is a terminal: env
        // vars are name = value pairs and SSH hosts are another machine.
        SettingsDestination.TERMINAL -> Icons.Outlined.Terminal
        SettingsDestination.ENV_VARS -> Icons.Outlined.Code
        SettingsDestination.SSH_HOSTS -> Icons.Outlined.Lan
        SettingsDestination.BROWSER -> Icons.Outlined.Language
        SettingsDestination.SKILLS, SettingsDestination.PLUGINS -> Icons.Outlined.Extension
        SettingsDestination.MCP -> Icons.Outlined.Dashboard
        SettingsDestination.NETWORK -> Icons.Outlined.Wifi
        SettingsDestination.BACKGROUND -> Icons.Outlined.BatteryFull
        SettingsDestination.PRIVACY_POLICY -> Icons.Outlined.FrontHand
        SettingsDestination.STORAGE -> Icons.Outlined.Inventory2
        SettingsDestination.SHARED_FOLDERS -> Icons.Outlined.Folder
        SettingsDestination.MOUNTED_FOLDERS -> Icons.Outlined.FolderShared
        SettingsDestination.BACKUP -> Icons.Outlined.Backup
        SettingsDestination.LOGS -> Icons.Outlined.Description
        SettingsDestination.ABOUT -> Icons.Outlined.Info
        SettingsDestination.FEEDBACK -> Icons.Outlined.Feedback
    }
