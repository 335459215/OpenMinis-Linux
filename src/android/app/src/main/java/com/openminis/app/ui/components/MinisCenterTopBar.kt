package com.openminis.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.res.stringResource
import com.openminis.app.R
import com.openminis.app.ui.theme.m3Icon

/**
 * Title is centered on the full bar width, not in the leftover gap between
 * the navigation icon and the actions. Side slots are measured and the title
 * is given equal gutters of max(start, end), so a wide action cluster cannot
 * shove the title off-center on a narrow screen, and the title still cannot
 * draw under the icons.
 *
 * Pass [titleAlignment] = [Alignment.Start] for navigation bars whose action
 * cluster is much wider than the navigation slot (e.g. four icons against a
 * single back arrow): symmetric gutters there leave the title almost no room.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinisCenterTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = { MinisDefaultBackIcon() },
    actions: @Composable RowScope.() -> Unit = {},
    colors: TopAppBarColors = TopAppBarDefaults.centerAlignedTopAppBarColors(),
    windowInsets: WindowInsets = TopAppBarDefaults.windowInsets,
    expandedHeight: Dp = 56.dp,
    // [T-topbar-title-starts-left] 居中标题要求左右两侧等宽，而会话页左边只有
    // 一个返回箭头、右边有四个图标 —— 对称算出来的可用宽度是负的，标题被压到
    // 48dp，「Minis Ultra」只好显示成「Mi...」。效果图（d2-07）里标题是紧贴
    // 返回箭头右边缘开始的：导航类顶栏用左对齐，标题吃满剩下的宽度，这才符合
    // 「该大的大」。需要对称的调用点保持默认 Center 不变。
    titleAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
) {
    com.openminis.app.ui.glass.GlassSurface(
        modifier = modifier,
        shape = androidx.compose.ui.graphics.RectangleShape,
    ) {
        // [T-topbar-hairline] 玻璃本身已经是真的了（滚动时内容会穿到后面被
        // 糊住，实测未滚动 247 白、滚动后 225~233 的浑浊），但**静止时**顶栏
        // 和页面底色是同一个值（247 对 244），于是整块看起来就是一张白纸板
        // ——用户说的「实心白板、没有 iOS 质感」指的就是这个。iOS 顶栏在不
        // 滚动时也靠底部一条 0.5pt 的分隔线把自己和内容分开，滚动后这条线才
        // 渐渐淡掉。这里给同样的线：0.5dp、onSurface 8% 透明度，静止时读作
        // 边界，滚动时被下面的内容盖过去也不抢眼。
        Column {
            CompositionLocalProvider(LocalContentColor provides colors.titleContentColor) {
                SubcomposeLayout(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(windowInsets)
                        .heightIn(min = expandedHeight),
                ) { constraints ->
                val loose = constraints.copy(minWidth = 0, minHeight = 0)
                val nav = subcompose("nav") {
                    Box(
                        Modifier.padding(start = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CompositionLocalProvider(LocalContentColor provides colors.navigationIconContentColor) {
                            navigationIcon()
                        }
                    }
                }.first().measure(loose)
                val acts = subcompose("actions") {
                    Row(
                        Modifier.padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompositionLocalProvider(LocalContentColor provides colors.actionIconContentColor) {
                            actions()
                        }
                    }
                }.first().measure(loose)
                val side = maxOf(nav.width, acts.width)
                val symmetricMax = (constraints.maxWidth - side * 2).coerceAtLeast(0)
                val gapMax = (constraints.maxWidth - nav.width - acts.width).coerceAtLeast(0)
                // [T-topbar-title-starts-left] 左对齐时不需要两侧等宽：标题直接从
                // 返回箭头右边缘开始，吃满动作图标之前的整段宽度。
                val startAligned = titleAlignment == Alignment.Start
                val probe = subcompose("titleProbe") {
                    Box { title() }
                }.first().measure(loose.copy(maxWidth = 10_000))
                val expand = startAligned || (probe.width > symmetricMax && gapMax > symmetricMax)
                val titleMax = if (expand) gapMax else symmetricMax
                val titlePlaceable = subcompose("title") {
                    Box(
                        Modifier.fillMaxWidth(),
                        contentAlignment = if (startAligned) Alignment.CenterStart else Alignment.Center,
                    ) {
                        ProvideTextStyle(
                            MaterialTheme.typography.titleMedium.copy(color = colors.titleContentColor),
                        ) {
                            title()
                        }
                    }
                }.first().measure(loose.copy(maxWidth = titleMax))
                val barHeight = maxOf(expandedHeight.roundToPx(), nav.height, acts.height, titlePlaceable.height)
                layout(constraints.maxWidth, barHeight) {
                    nav.placeRelative(0, (barHeight - nav.height) / 2)
                    acts.placeRelative(constraints.maxWidth - acts.width, (barHeight - acts.height) / 2)
                    val titleX = if (expand) nav.width else (constraints.maxWidth - titlePlaceable.width) / 2
                    titlePlaceable.placeRelative(
                        titleX,
                        (barHeight - titlePlaceable.height) / 2,
                    )
                }
            }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
            )
        }
    }
}

@Composable
private fun MinisDefaultBackIcon() {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    IconButton(
        onClick = { dispatcher?.onBackPressed() },
        enabled = dispatcher != null,
    ) {
        Icon(
            imageVector = m3Icon(Icons.AutoMirrored.Filled.ArrowBack),
            contentDescription = stringResource(R.string.common_back),
        )
    }
}
