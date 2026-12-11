package com.openminis.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.openminis.app.R
import com.openminis.app.navigation.Routes
import com.openminis.app.ui.settings.SettingsRow
import com.openminis.app.ui.settings.SettingsScaffold
import com.openminis.app.ui.settings.SettingsSection

/** Global tools use the same real destinations as settings and chat shortcuts. */
@Composable
fun HomeToolboxScreen(onNavigate: (String) -> Unit) {
    SettingsScaffold(
        title = stringResource(R.string.settings_section_tools),
        navigation = {},
        largeTitle = true,
    ) {
        // [T-toolbox-sections] Section headers used to repeat the first row's own
        // title ("技能" over a row also called "技能"), and the web-search group
        // also held Translate and Scheduled tasks — three unrelated destinations
        // under one heading, so the word "网络搜索" appeared twice on screen.
        // Each group is now named for what its rows have in common, and every
        // row that ends a group says so with showDivider = false, which is what
        // draws nothing after it (the old code set it on rows that were not last,
        // which silently dropped the divider between them and the row below).
        // [T-toolbox-no-echo-title] The first group keeps no header: its header
        // was the very string the page title uses, so the top of the screen said
        // "工具" twice. The rows are self-evident (Shell / Browser / Files / SSH).
        SettingsSection {
            SettingsRow(
                title = stringResource(R.string.sessionlist_shell_terminal),
                icon = Icons.Outlined.Terminal,
                onClick = { onNavigate(Routes.terminal()) },
            )
            SettingsRow(
                title = stringResource(R.string.browser_title),
                icon = Icons.Outlined.Language,
                onClick = { onNavigate(Routes.HOME_BROWSER) },
            )
            SettingsRow(
                title = stringResource(R.string.filebrowser_title),
                icon = Icons.Outlined.FolderOpen,
                onClick = { onNavigate(Routes.TOOLBOX_FILES) },
            )
            SettingsRow(
                title = stringResource(R.string.ssh_hosts_title),
                icon = Icons.Outlined.Dns,
                onClick = { onNavigate(Routes.SSH_HOSTS) },
                showDivider = false,
            )
        }
        SettingsSection(header = stringResource(R.string.settings_group_skills_and_extensions)) {
            SettingsRow(
                title = stringResource(R.string.settings_skills),
                icon = Icons.Outlined.Extension,
                onClick = { onNavigate(Routes.SKILLS) },
            )
            SettingsRow(
                title = stringResource(R.string.settings_mcp),
                icon = Icons.Outlined.Dashboard,
                onClick = { onNavigate(Routes.MCP) },
            )
            SettingsRow(
                title = stringResource(R.string.plugin_market_title),
                icon = Icons.Outlined.Storefront,
                onClick = { onNavigate(Routes.PLUGIN_MARKET) },
                showDivider = false,
            )
        }
        SettingsSection(header = stringResource(R.string.settings_group_search_and_text)) {
            SettingsRow(
                title = stringResource(R.string.settings_web_search),
                icon = Icons.Outlined.Search,
                onClick = { onNavigate(Routes.WEB_SEARCH) },
            )
            SettingsRow(
                title = stringResource(R.string.settings_translate),
                icon = Icons.Outlined.Translate,
                onClick = { onNavigate(Routes.TRANSLATE_PAD) },
                showDivider = false,
            )
        }
        SettingsSection {
            SettingsRow(
                title = stringResource(R.string.home_tab_tasks),
                icon = Icons.Outlined.Schedule,
                onClick = { onNavigate(Routes.SCHEDULED_TASKS) },
                showDivider = false,
            )
        }
    }
}
