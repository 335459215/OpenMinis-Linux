package com.openminis.app.ui.settings

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import com.openminis.app.ui.navigation.LocalHomeTabBarHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import com.openminis.app.ui.glass.GlassAlertDialog as AlertDialog
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.openminis.app.ui.glass.GlassScaffold as Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.openminis.app.ui.components.MinisCenterTopBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.openminis.app.R
import com.openminis.app.ui.components.SectionDesign
import com.openminis.app.ui.theme.monetIconTileColor
import com.openminis.app.ui.theme.monetIconTileContentColor
import com.openminis.app.ui.theme.m3Icon
import com.openminis.app.i18n.uppercaseForDisplay

/**
 * Shared primitives for settings pages. Grouped-card layout (iOS/ChatGPT style).
 *
 * Structure:
 *   SettingsScaffold(title, actions?) {
 *     SettingsSection(header?, footer?) { SettingsRow/SwitchRow/ValueRow(...) ... }
 *     SettingsSection(...) { ... }
 *   }
 */

// ─── Scaffold ──────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScaffold(
    title: String,
    // Without a callback use the host's back dispatcher. Edit screens can
    // replace it with Cancel/Save through the explicit navigation slot.
    onBack: (() -> Unit)? = null,
    actions: @Composable (() -> Unit)? = null,
    // An explicit empty navigation slot suppresses the default back button.
    navigation: @Composable (() -> Unit)? = null,
    floatingActionButton: @Composable (() -> Unit)? = null,
    scrollable: Boolean = true,
    largeTitle: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    Scaffold(
        topBar = {
            if (!largeTitle || onBack != null || actions != null) {
            val titleSlot: @Composable () -> Unit = {
                if (!largeTitle) {
                    Text(title, fontWeight = FontWeight.SemiBold)
                }
            }
            val navigationSlot: @Composable () -> Unit = {
                when {
                    navigation != null -> navigation()
                    else -> IconButton(
                        onClick = { if (onBack != null) onBack() else backDispatcher?.onBackPressed() },
                        enabled = onBack != null || backDispatcher != null,
                    ) {
                        Icon(m3Icon(Icons.AutoMirrored.Filled.ArrowBack), contentDescription = stringResource(R.string.cd_back))
                    }
                }
            }
            MinisCenterTopBar(
                title = titleSlot,
                navigationIcon = navigationSlot,
                actions = { actions?.invoke() },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
            }
        },
        floatingActionButton = { floatingActionButton?.invoke() },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        // T183: imePadding() shrinks the scroll container by the IME's
        // height while the keyboard is up, giving Modifier.bringIntoView()
        // (used by `bringIntoViewOnFocus`) a meaningful "above the
        // keyboard" rect to scroll a focused TextField into. Without it,
        // adjustResize + edge-to-edge leaves the scrollable column at
        // full height behind the IME and bringIntoView is a no-op.
        // [T-glass-content-under-topbar] 这里只吃底栏的 inset，顶栏那一段不再
        // 把整个内容层往下推。原因是玻璃：Haze 模糊的是「内容层」，而内容层
        // 被 .padding(top) 挡在顶栏下沿之外，顶栏背后永远只有一层纯 background
        // —— 无论把透明度调到多低、模糊半径调到多大，屏幕上都还是一块浅灰
        // 色块，用户说「完全没有做到他们那种轻巧、灵动」就是这个。
        // 会话页（SessionListScreen.kt:808-824）已经这么做了：内容层铺满整个
        // 窗口，顶栏高度改由内容自己用 Spacer 承担，于是滚动时上方内容会穿到
        // 顶栏玻璃后面被糊住，玻璃才「看得见」。
        //
        // [T-large-title-keeps-status-inset] 但这条只对有顶栏的页面成立。大标题
        // 根页（largeTitle 且没有 back/actions）根本不画顶栏，内容穿到状态栏
        // 后面就是「设置」根页滚动时「网关」那一行被 11:22 压掉 —— 没有任何
        // 玻璃去糊它。这种页面保留原来的 padding，让内容停在状态栏下沿。
        val hasTopBar = !largeTitle || onBack != null || actions != null
        val topInset = padding.calculateTopPadding()
        val baseMod = Modifier
            .fillMaxSize()
            .padding(top = if (hasTopBar) 0.dp else topInset)
            .padding(bottom = padding.calculateBottomPadding())
            .imePadding()
        Column(
            modifier = if (scrollable) baseMod.verticalScroll(rememberScrollState()) else baseMod,
        ) {
            // 顶栏高度从 Scaffold inset 改成内容自己的首部留白：不滚动时第一
            // 张卡仍然正好落在顶栏下沿，滚动时它会滑到玻璃后面。
            if (hasTopBar) Spacer(Modifier.height(topInset))
            if (largeTitle) {
                Text(
                    title,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = SectionDesign.ScreenHorizontalPadding, vertical = 8.dp),
                )
            }
            content()
            // [T-scaffold-bottom-breathing-room] Without this the last row of a
            // scrolled page ends exactly at the window edge, and on the four tab
            // roots the floating glass tab bar sits on top of it — the index
            // page's last row ("系统") was clipped by 3px. A fixed tail is the
            // honest fix: this scaffold cannot know whether it is inside the tab
            // host (it is reused by pushed detail pages too), but a screen whose
            // content stops flush against the glass edge reads as cut off either
            // way, so every page gets the same small tail.
            //
            // [T-tab-root-bottom-padding] 28dp is enough for a pushed page (its
            // window ends where the content ends), but a TAB ROOT has the 50dp
            // floating bar drawn over the same edge — 工具箱's 翻译 row came out
            // clipped. Inside the tab host the host now reports the bar's real
            // height and the tail becomes that, so the last row clears the glass
            // instead of hiding behind it.
            Spacer(Modifier.height(maxOf(28.dp, LocalHomeTabBarHeight.current)))
        }
    }
}

// ─── Switch ────────────────────────────────────────────────────────────────────

/**
 * [T-android-switch-row-height] A [Switch] that does not inflate the row it
 * sits in. Use this instead of Material's `Switch` inside any settings row.
 *
 * ## The problem it solves
 *
 * Compose applies `LocalMinimumInteractiveComponentSize` (48dp) to Switch, so
 * although the control DRAWS at 32dp it MEASURES at 48. Inside a row whose
 * height is `heightIn(min = 56.dp)` + 12dp vertical padding, that produced:
 *
 *     with a switch:  48 + 12 + 12  = 72dp   (heightIn never applies)
 *     without one:    30 + 12 + 12  = 54dp   -> clamped to 56dp
 *
 * Measured on a Pixel 6: switch rows rendered 190px and plain rows 147px, a
 * visible 16dp step between neighbouring rows of the same card. It read as
 * "the Encryption section has odd spacing" when in fact every switch row in
 * the app was taller than every non-switch row.
 *
 * iOS has no equivalent problem — SwiftUI's List sizes all its rows alike and
 * a Toggle does not stretch one — so this was an Android-only artefact rather
 * than an intentional difference.
 *
 * ## Why waiving the minimum is safe here
 *
 * The 48dp floor exists so a small control is still easy to hit. In these rows
 * the WHOLE ROW is clickable and at least 56dp tall, and tapping anywhere on it
 * toggles the same state, so the effective touch target grows rather than
 * shrinks. Material's own guidance allows waiving the minimum exactly when a
 * control is embedded in a larger interactive surface.
 *
 * Do NOT use this for a standalone switch that is the only touch target.
 */
@Composable
fun SettingsSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: androidx.compose.material3.SwitchColors = SwitchDefaults.colors(),
) {
    CompositionLocalProvider(
        LocalMinimumInteractiveComponentSize provides Dp.Unspecified,
    ) {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled,
            colors = colors,
        )
    }
}

// ─── Section ───────────────────────────────────────────────────────────────────

/**
 * A grouped section — optional small-caps header + rounded card + optional footer caption.
 * Children (SettingsRow / SettingsSwitchRow / …) appear inside the card; dividers auto-inset.
 *
 * [T-section-footer-behind-help] A footer used to be printed under the card as a
 * paragraph, and 140 sections had one — several of them over 100 characters, the
 * longest 289. On a settings screen the reader is looking for a control, not a
 * paragraph, so a long footer pushed every section below it out of view while
 * saying something the user needs once. When the section has a header, the text
 * now lives behind a ? on that header: same words, none of the height, and the
 * reader who wants them knows where they are. A section with no header has
 * nowhere to hang a ?, so its footer still prints — those are the short ones
 * (the "no models yet" style notes) that read as part of the card.
 */
@Composable
fun SettingsSection(
    header: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    // [T-save-problem-points-at-the-field] A form whose save action sits in the
    // top bar cannot answer "why not?" with words any more: the answer is to
    // take the reader to the empty field. One pulse of a warning-toned border
    // says "this one" without a toast, a dialog or a paragraph, and it needs no
    // dismissal.
    highlight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val highlightAlpha by animateFloatAsState(
        targetValue = if (highlight) 1f else 0f,
        animationSpec = tween(durationMillis = 900),
        label = "sectionHighlight",
    )
    // [T-android-settings-ui-md3] Section vertical rhythm normalized to the 4dp
    // grid (fix_android_settings_ui.md #13): 24dp between sections instead of the
    // off-grid 20dp. Applied as top padding so the first section under a TopAppBar
    // keeps a consistent gap too.
    val footerBehindHelp = header != null && footer != null
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = SectionDesign.SectionTopGap),
    ) {
        if (header != null) {
            Row(
                // [T-android-settings-ui-md3] #5 header→card gap = 8dp (was 6dp,
                // off-grid). Horizontal stays 32dp to align the header text with
                // the inset card's content.
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 32.dp, end = 32.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = header.uppercaseForDisplay(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.5.sp,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (footerBehindHelp) SettingsHelpButton(title = header, helpText = footer.orEmpty())
            }
        }
        // [T-android-settings-section-symmetry] The card carries NO vertical
        // padding of its own: rows already supply 12dp top AND bottom, so any
        // tail here makes the gap below the content read larger than the gap
        // above it. An unconditional 8dp bottom pad used to live on this
        // Column to stop a trailing divider sitting flush against the rounded
        // edge — but every section either suppresses its last divider
        // (showDivider = false, or an `index < size - 1` guard) or follows it
        // with more content, so nothing actually needed the clearance. The
        // asymmetry it cost was invisible in a tall multi-row card and glaring
        // in a single-row one ("Status / Enabled", "Voice Services", the
        // thinking-rules note).
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SectionDesign.ScreenHorizontalPadding)
                .then(
                    if (highlightAlpha > 0f) {
                        Modifier.border(
                            width = 1.5.dp,
                            color = MaterialTheme.colorScheme.error.copy(alpha = highlightAlpha),
                            shape = SectionDesign.CardShape,
                        )
                    } else {
                        Modifier
                    },
                ),
        ) {
            com.openminis.app.ui.glass.GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = SectionDesign.CardShape,
            ) { Column(content = content) }
        }
        // [T-section-footer-behind-help] A section whose header carries the ?
        // must NOT also print the same text: two copies of one paragraph, and
        // the printed one keeps pushing the next section down, which is the
        // exact cost the ? was introduced to remove. Only a headerless section
        // (nowhere to hang a ?) falls through to the printed footer.
        if (footer != null && !footerBehindHelp) {
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // [T-android-settings-ui-md3] #6 explanatory footer: 8dp below the
                // card, 4dp before the next section (the parent's 24dp top padding
                // already provides separation, so keep the footer's own bottom
                // tight at 4dp).
                modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp, bottom = 4.dp),
                lineHeight = 16.sp,
            )
        }
    }
}

// ─── Row primitives ────────────────────────────────────────────────────────────

/**
 * Generic row: left icon (optional colored circle) + title/subtitle + trailing slot + optional chevron.
 * Pass `showDivider = false` on the last row of a section. Descriptions belong
 * in [helpText]; [subtitle] stays visible for model IDs, status and errors.
 */
@Composable
fun SettingsRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconColor: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = onClick != null,
    showDivider: Boolean = true,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    trailing: (@Composable () -> Unit)? = null,
    // [T-usage-topbar-brand-icon] Async leading slot (e.g. a vendor logo
    // rendered by Coil) for callers whose artwork is not an ImageVector.
    // Renders after the icon chip at the same rhythm; null = unchanged.
    leading: (@Composable () -> Unit)? = null,
    // [T-android-settings-ui-md3] #8 single-line List Item is 56dp; a caller with
    // two-line content (e.g. the model list: name + id) passes 72dp for the MD3
    // double-line height. Default keeps every other row at the single-line 56dp.
    minHeight: Dp = SectionDesign.SettingsRowMinHeight,
    helpText: String? = null,
) {
    val hasHelp = !helpText.isNullOrBlank()
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // [T-android-settings-ui-md3] #1/#8 fixed List Item height so every
                // toggle/value/nav row in a section is uniform (was content-driven
                // → 24/54/72dp mix). heightIn(min) not height() so an unexpectedly
                // tall row can still grow; the symmetric 12dp vertical padding (was
                // effectively asymmetric once the 0.5dp divider was added/removed)
                // is what made a no-subtitle last row read ~50px shorter.
                .heightIn(min = minHeight)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                // [T-android-settings-row-inset] 原来是硬编码 14.dp —— 全仓唯一
                // 不在 16 网格上的行内边距：SectionDesign.RowHorizontalPadding 是
                // 16，SettingsChoiceRow 是 16，SettingsCardBlock 是 16，卡片自身的
                // 外边距也是 16。只有这里和它派生出的分隔线 inset 一起停在 14，
                // 于是 SettingsRow 的文字和相邻的 choice/card 行差 2dp，卡片
                // 圆角内缘也少这一截。改成消费 SectionDesign 的单一真相源。
                .padding(
                    horizontal = SectionDesign.RowHorizontalPadding,
                    vertical = if (hasHelp) SectionDesign.SettingsHelpRowVerticalPadding else SectionDesign.RowVerticalPadding,
                ),
            // #10 keep the trailing control (Switch/value) vertically centered
            // against the title — already centered, kept explicit.
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                // [T-android-dynamic-accent-icons] Accent tiles follow the
                // wallpaper as a primaryContainer chip with its tuned icon
                // color — the hardcoded White glyph would wash out on a
                // dark-mode pastel. Resolution lives in AccentTokens.kt;
                // destructive red / neutral gray tiles stay static (they are
                // not in monetAccentTiles).
                val chipBg = monetIconTileColor(iconColor)
                val chipFg = monetIconTileContentColor(iconColor)
                Box(
                    modifier = Modifier
                        .size(SectionDesign.SettingsIconTileSize)
                        .background(chipBg, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        // [T-two-styles] 设置行图标走 m3Icon：动态取色时切 Outlined
                        // (Material Symbols)，非动态保持 Filled (SF Symbols)。
                        imageVector = m3Icon(icon),
                        contentDescription = null,
                        tint = chipFg,
                        modifier = Modifier.size(SectionDesign.SettingsIconSize),
                    )
                }
                Spacer(Modifier.width(SectionDesign.SettingsIconGap))
            }
            if (leading != null) {
                leading()
                Spacer(Modifier.width(SectionDesign.SettingsIconGap))
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = SectionDesign.SettingsRowTitleSize,
                        color = titleColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hasHelp) SettingsHelpButton(title = title, helpText = helpText.orEmpty())
                }
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (trailing != null) {
                Spacer(Modifier.width(8.dp))
                trailing()
            }

            if (showChevron) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = m3Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (showDivider) {
            // [T-android-settings-divider-inset] insetStart 必须跟着行内边距走：
            // 有图标时是「行内边距 + 30dp 图标块 + 14dp 间隙」，即
            // 16 + 30 + 14 = 60。它原先是 58（= 旧的 14 + 30 + 14），行内边距
            // 统一到 16 后如果不跟着改，分隔线会比图标块左移 2dp、不再对齐
            // 标题文字的左缘。end 用同一个 RowHorizontalPadding，之前是写死的
            // 14，导致卡片右缘露出一截不该有的缝。
            val insetStart = SectionDesign.RowHorizontalPadding +
                if (icon != null) SectionDesign.SettingsIconTileSize + SectionDesign.SettingsIconGap else 0.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = insetStart, end = SectionDesign.RowHorizontalPadding)
                    .height(0.5.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            )
        }
    }
}

/** Title + Switch row. */
@Composable
fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
    iconColor: Color = MaterialTheme.colorScheme.primary,
    enabled: Boolean = true,
    showDivider: Boolean = true,
    helpText: String? = null,
) {
    SettingsRow(
        title = title,
        subtitle = subtitle,
        helpText = helpText,
        icon = icon,
        iconColor = iconColor,
        onClick = if (enabled) ({ onCheckedChange(!checked) }) else null,
        showChevron = false,
        showDivider = showDivider,
        trailing = {
            SettingsSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                colors = SwitchDefaults.colors(),
            )
        },
    )
}

/** Title + right-aligned value text (tap opens picker/detail). */
@Composable
fun SettingsValueRow(
    title: String,
    value: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconColor: Color = MaterialTheme.colorScheme.primary,
    valueColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null,
    showDivider: Boolean = true,
    helpText: String? = null,
) {
    SettingsRow(
        title = title,
        subtitle = subtitle,
        helpText = helpText,
        icon = icon,
        iconColor = iconColor,
        onClick = onClick,
        showChevron = onClick != null,
        showDivider = showDivider,
        trailing = {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

/** Single-choice row (tap to select; shows check on selected). Used for radio-style lists. */
@Composable
fun SettingsChoiceRow(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    // [T-choice-row-icon-tile] A first-class `icon` like SettingsRow's, not a
    // bare `leading` slot. AppearanceScreen passed a naked Icon while the
    // switch row right below it used `icon =`, so one card showed three
    // floating glyphs above two 28dp tinted tiles — two rhythms in one list.
    // Callers that genuinely need custom artwork keep `leading`.
    icon: ImageVector? = null,
    iconColor: Color = MaterialTheme.colorScheme.primary,
    leading: (@Composable () -> Unit)? = null,
    showDivider: Boolean = true,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // [T-android-settings-ui-md3] #1 match SettingsRow's 56dp min so
                // choice/radio rows line up with toggle/value rows in mixed lists.
                .heightIn(min = SectionDesign.SettingsRowMinHeight)
                .clickable(onClick = onSelect)
                .padding(horizontal = SectionDesign.RowHorizontalPadding, vertical = SectionDesign.RowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(SectionDesign.SettingsIconTileSize)
                        .background(monetIconTileColor(iconColor), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = m3Icon(icon),
                        contentDescription = null,
                        tint = monetIconTileContentColor(iconColor),
                        modifier = Modifier.size(SectionDesign.SettingsIconSize),
                    )
                }
                Spacer(Modifier.width(SectionDesign.SettingsIconGap))
            }
            if (leading != null) {
                leading()
                Spacer(Modifier.width(12.dp))
            }
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontSize = SectionDesign.SettingsRowTitleSize,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Icon(
                    m3Icon(Icons.Default.Check),
                    contentDescription = stringResource(R.string.cd_selected),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (showDivider) {
            // [T-android-settings-divider-inset] 分隔线的 start/end 跟行内边距
            // 同源（原来 start 16 / end 14 两头不对称，卡片右缘会露出一截
            // 不该有的缝）。end 跟 SettingsRow 保持一致，都用 16dp。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = SectionDesign.RowHorizontalPadding, end = SectionDesign.RowHorizontalPadding)
                    .height(0.5.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            )
        }
    }
}

/**
 * Container for non-row content (sliders, segmented pickers, custom composables)
 * that still wants the grouped-card background.
 */
@Composable
fun SettingsCardBlock(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .fillMaxWidth(),
        content = content,
    )
}

/**
 * − / value / + cluster. The number is a real tap target (not stolen by the
 * 48dp IconButton minimum); confirming a typed value clamps to [min]..[max].
 */
@Composable
fun PlusMinusStepper(
    value: Int,
    min: Int,
    max: Int,
    onValueChange: (Int) -> Unit,
    decreaseContentDescription: String,
    increaseContentDescription: String,
    modifier: Modifier = Modifier,
    step: Int = 1,
    enabled: Boolean = true,
) {
    CompositionLocalProvider(
        LocalMinimumInteractiveComponentSize provides 36.dp,
    ) {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { onValueChange((value - step).coerceAtLeast(min)) },
                enabled = enabled && value > min,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(m3Icon(Icons.Outlined.Remove), contentDescription = decreaseContentDescription)
            }
            EditableStepperValue(
                value = value,
                min = min,
                max = max,
                enabled = enabled,
                onValueChange = onValueChange,
            )
            IconButton(
                onClick = { onValueChange((value + step).coerceAtMost(max)) },
                enabled = enabled && value < max,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(m3Icon(Icons.Outlined.Add), contentDescription = increaseContentDescription)
            }
        }
    }
}

/**
 * Numeric value between a − / + stepper. Tapping the number opens a dialog
 * so the user can type; Confirm clamps to [min]..[max] instead of rejecting.
 */
@Composable
fun EditableStepperValue(
    value: Int,
    min: Int,
    max: Int,
    enabled: Boolean = true,
    onValueChange: (Int) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    val maxLen = maxOf(min.toString().length, max.toString().length, 1) + 3
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .zIndex(1f)
            .heightIn(min = 40.dp)
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .clickable(enabled = enabled) { editing = true }
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            value.toString(),
            style = MaterialTheme.typography.titleMedium,
            color = if (enabled) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
    if (editing) {
        var text by remember { mutableStateOf(value.toString()) }
        val clamped = parseClampedStepperValue(text, min, max)
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(stringResource(R.string.settings_multi_agent_enter_value)) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { input ->
                        text = input.filter { it.isDigit() }.take(maxLen)
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.settings_multi_agent_value_range, min, max)) },
                    isError = text.isNotEmpty() && clamped == null,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clamped?.let(onValueChange)
                        editing = false
                    },
                    enabled = clamped != null,
                ) { Text(stringResource(R.string.settings_multi_agent_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) {
                    Text(stringResource(R.string.settings_multi_agent_cancel))
                }
            },
        )
    }
}

