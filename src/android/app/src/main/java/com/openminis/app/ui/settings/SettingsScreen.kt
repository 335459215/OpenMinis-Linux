package com.openminis.app.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R

/**
 * The root of 我的.
 *
 * [T-settings-flat-root] 这里原来只有两行：一个「模型与连接」入口加一个「外观」。
 * 点进「模型与连接」之后才看到真正的七个目的地（服务商 / 全部模型 / 模型组 /
 * Token 用量 / 网关 / 客户端伪装 / 网络），再点进去才是页面。一级只有两行，
 * 屏幕大半是空的；而那七个目的地本来就是平级页面，中间那层没有任何分类意义。
 *
 * 现在把那一层拿掉：七个目的地直接印在根上，后面接六个分类入口和外观。
 * 原来那份 index 页（`SettingsIndexScreen`）因此整个删掉了 —— 它渲染的就是
 * 这份内容，多留一层等于让人多点一次。
 *
 * 卡片之间的断行承担分组：模型与连接一组、分类入口两行一组、外观单独一组。
 * 不加分组标题，因为这几组的名字本身就是行标题，再加一层文字只是重复。
 */
@Composable
internal fun SettingsScreen(
    onBack: () -> Unit,
    onAppearanceClick: () -> Unit,
    onCategoryClick: (SettingsCategory) -> Unit,
    onNavigate: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val activate = settingsFeatureAction(onNavigate)
    // The root is a bottom-tab destination; its back affordance would duplicate
    // the tab bar and push the V9 large title down. System back still handles
    // deep-link callers; category/detail pages keep their explicit back arrow.
    SettingsScaffold(title = stringResource(R.string.settings_title), navigation = {}, largeTitle = true) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text(stringResource(R.string.sessionlist_search_action)) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = stringResource(R.string.sessionlist_search_action)) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.browser_settings_clear))
                }
            },
            shape = RoundedCornerShape(20.dp),
            singleLine = true,
        )
        if (query.isNotBlank()) {
            // Search reaches every leaf no matter how many levels the tree has.
            SettingsSearchResults(query = query, onActivate = activate, onAppearanceClick = onAppearanceClick)
            return@SettingsScaffold
        }
        // [T-index-models-four] Read from the catalogue instead of retyping the
        // rows: when the category gained 模型组 and Token 用量 a hand-written copy
        // kept printing the old four and those two became deep-link-only.
        val modelsRows = settingsIndexModelRows
        SettingsSection {
            modelsRows.forEachIndexed { index, destination ->
                SettingsRow(
                    title = stringResource(destination.titleRes),
                    icon = destination.icon,
                    onClick = { activate(destination) },
                    showDivider = index != modelsRows.lastIndex,
                )
            }
        }
        // [T-index-no-double-gap] Every SettingsSection already carries its own
        // top gap; a Spacer between two of them measured a second one end to end.
        settingsIndexCategories.chunked(3).forEach { card ->
            SettingsSection {
                card.forEachIndexed { index, category ->
                    SettingsRow(
                        title = stringResource(category.titleRes),
                        icon = category.icon,
                        onClick = { onCategoryClick(category) },
                        showDivider = index != card.lastIndex,
                    )
                }
            }
        }
        SettingsSection {
            SettingsRow(
                title = stringResource(R.string.settings_section_appearance),
                icon = Icons.Outlined.Palette,
                onClick = onAppearanceClick,
                showDivider = false,
            )
        }
    }
}