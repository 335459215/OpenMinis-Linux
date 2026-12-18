package com.openminis.app.ui.navigation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openminis.app.scheduled.ScheduledTaskStore
import kotlinx.coroutines.flow.map
import androidx.navigation.compose.currentBackStackEntryAsState
import com.openminis.app.R
import com.openminis.app.navigation.Routes
import com.openminis.app.ui.glass.GlassRole
import com.openminis.app.ui.glass.GlassSurface
import com.openminis.app.ui.glass.glassSource
import com.openminis.app.ui.glass.rememberGlassBackdrop
import com.openminis.app.ui.glass.LocalGlassContentBackdrop

/** Exact roots only: chat, editors and details retain the full screen. */
internal enum class HomeTab(val route: String, val titleRes: Int) {
    CHATS(Routes.SESSION_LIST, R.string.home_tab_chats),
    TOOLS(Routes.TOOLBOX, R.string.settings_section_tools),
    TASKS(Routes.SCHEDULED_TASKS, R.string.home_tab_tasks),
    ME(Routes.SETTINGS, R.string.home_tab_me);

    companion object {
        fun fromRoute(route: String?, chatListVisible: Boolean? = null): HomeTab? = when {
            route == Routes.SESSION_LIST && chatListVisible == false -> null
            route == Routes.CHAT && chatListVisible == true -> CHATS
            else -> entries.firstOrNull { it.route == route }
        }
    }
}

/** Pane selection lives inside CHAT/SESSION_LIST, independently of the outer route. */
internal val LocalHomeChatPaneReporter = staticCompositionLocalOf<(String, Boolean) -> Unit> {
    { _, _ -> }
}

/**
 * [T-tasks-root-no-back] True when the destination filling the host IS a home
 * tab's own root — the Tasks tab's screen, as opposed to the same screen pushed
 * on top of Providers. A tab root has no destination behind it inside the app,
 * so its top bar must not offer a back arrow; a pushed copy is an ordinary
 * detail page and keeps it. Screens that are also reachable from a list read
 * this instead of re-deriving the tab table from a route string.
 */
internal val LocalHomeTabRoot = staticCompositionLocalOf { false }

/**
 * [T-tab-root-bottom-padding] Height the floating glass tab bar occupies,
 * reported so a tab-root page can end its scroll content above it. The bar is
 * drawn by this host in the Scaffold's `bottomBar` slot, so the content area
 * already stops at its top edge — but a page that scrolls a list of its own
 * (工具箱, 自动化) ends flush against that edge and its last row reads as
 * clipped. Pages inside the tab host read this and add the tail.
 *
 * Zero outside the tab host, and zero while the rail replaces the bar.
 */
internal val LocalHomeTabBarHeight = staticCompositionLocalOf { 0.dp }

internal fun homeChatListVisible(twoPane: Boolean, detailSelected: Boolean): Boolean =
    twoPane || !detailSelected

/** Observing route changes here keeps tab chrome independent of high-frequency app state. */
@Composable
internal fun HomeNavigationScaffold(
    navController: NavHostController,
    content: @Composable (Modifier) -> Unit,
) {
    val entry by navController.currentBackStackEntryAsState()
    val entryId = entry?.id
    val paneVisibility = remember { mutableStateMapOf<String, Boolean>() }
    val reportPane = remember {
        { sourceId: String, visible: Boolean ->
            // The first report can precede the outer back-stack flow emission.
            // Keep it by source entry instead of dropping it against a stale id.
            // Outgoing transition reports cannot change the current entry's state.
            paneVisibility[sourceId] = visible
        }
    }
    val activeTab = HomeTab.fromRoute(entry?.destination?.route, paneVisibility[entryId])
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp
        val backdrop = rememberGlassBackdrop()
        // [T-navbar-inset-explicit] Read the navigation-bar inset OUT HERE,
        // not inside the Scaffold's bottomBar slot. Inside that slot the
        // same expression measured 0dp: Material3's Scaffold supplies its
        // content window insets to the bar's subtree, so by the time the
        // slot composed, `WindowInsets.navigationBars` had already been
        // consumed and the bar drew at y=2192..2258 on a screen whose
        // system navigation bar occupies y>=2156 — a pale watermark under
        // the buttons. This scope sits above the Scaffold, where the value
        // is still the real 48dp.
        val navBarBottom = WindowInsets.navigationBars
            .asPaddingValues()
            .calculateBottomPadding()
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = Color.Transparent,
            bottomBar = {
                if (activeTab != null && !useRail) {
                    // [T-navbar-inset-explicit] The inset is applied by an
                    // OUTER Box, not by `Modifier.padding` on the GlassSurface.
                    // Chained onto that surface the padding drew nothing — the
                    // four icons stayed at y=2192..2258 on a screen whose
                    // system navigation bar covers y>=2156 (a pale watermark
                    // under the three system buttons), and a +40dp probe
                    // produced a byte-identical frame. Wrapping is the form the
                    // layout cannot optimise away: the Box owns the inset, the
                    // glass fills whatever is left.
                    Box(modifier = Modifier.padding(bottom = navBarBottom)) {
                    GlassSurface(
                        shape = RoundedCornerShape(24.dp),
                        role = GlassRole.Clear,
                        backdrop = backdrop,
                        // [T-nav-no-hairline] 默认的 0.5dp 白色描边在浅色底上
                        // 压缩成一条横线，正好落在四个图标下方（用户反馈的
                        // 「导航栏图标下面的横线」）。导航条只用投影浮起，
                        // 不要描边。
                        border = BorderStroke(0.dp, Color.Transparent),
                        // [T-nav-no-haze-seam] 不走 Haze 模糊：模糊层在图标下方
                        // 画出一条横贯的 1px 亮线（blurEnabled=false 时消失）。
                        blur = false,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                    NavigationBar(
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        // [T-nav-icons-only] 64dp was Material's two-line height:
                        // a 24dp icon plus the label line under it. With the
                        // label gone the extra 14dp was pure padding above and
                        // below the icon, so the bar hugged neither edge.
                        modifier = Modifier.height(50.dp),
                    ) {
                        // [T-nav-icons-only] Four words under four icons made the
                        // bar the widest thing on every screen for information the
                        // icon already carries, and it cost a whole text line of
                        // height. The name now lives in contentDescription, so
                        // TalkBack still says "会话" / "工具" (it said nothing for
                        // the icon before — the label next to it did the talking).
                        HomeTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = tab == activeTab,
                                onClick = { navController.selectHomeTab(tab, activeTab) },
                                icon = { HomeTabIcon(tab) },
                            )
                        }
                    }
                    }
                    }
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                if (activeTab != null && useRail) {
                    // [T-nav-no-hairline] 与底栏一致：rail 也不画 0.5dp 白色描边。
                    GlassSurface(
                        role = GlassRole.Clear,
                        backdrop = backdrop,
                        border = BorderStroke(0.dp, Color.Transparent),
                        blur = false,
                    ) {
                    NavigationRail(containerColor = Color.Transparent) {
                        HomeTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = tab == activeTab,
                                onClick = { navController.selectHomeTab(tab, activeTab) },
                                icon = { HomeTabIcon(tab) },
                            )
                        }
                    }
                    }
                }
                // Keep the host at the same composition position when root chrome changes.
                Box(Modifier.weight(1f).fillMaxSize().glassSource(backdrop)) {
                    // [T-tasks-root-no-back] A tab root is either the bottom of the
                    // stack or sits directly on the Chats anchor that selectHomeTab
                    // pops up to; anything else behind it means this screen was
                    // pushed as a detail page. Comparing routes is what makes that
                    // distinction — the entry count alone cannot, because the
                    // anchor is always there.
                    val tabRoot = activeTab != null &&
                        (navController.previousBackStackEntry == null ||
                            navController.previousBackStackEntry?.destination?.route == Routes.SESSION_LIST)
                    CompositionLocalProvider(
                        LocalHomeChatPaneReporter provides reportPane,
                        LocalHomeTabRoot provides tabRoot,
                        LocalGlassContentBackdrop provides backdrop,
                        // [T-tab-root-bottom-padding] 50dp bar + 6dp vertical
                        // padding either side + the navigation-bar inset the
                        // bar itself is lifted by. Pages add this as scroll
                        // tail so their last row never sits flush against the
                        // glass edge (工具箱's 翻译 row was clipped by 3px).
                        LocalHomeTabBarHeight provides (
                            if (activeTab != null && !useRail) navBarBottom + 50.dp + 12.dp else 0.dp
                            ),
                    ) {
                        content(Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

private fun NavHostController.selectHomeTab(tab: HomeTab, activeTab: HomeTab) {
    if (tab == activeTab) return
    if (currentBackStackEntry?.lifecycle?.currentState != Lifecycle.State.RESUMED) return
    val hasSessionsRoot = runCatching { getBackStackEntry(Routes.SESSION_LIST) }.isSuccess
    if (!hasSessionsRoot) {
        // A quick-action graph can start at CHAT. Establish a real Chats anchor
        // before another tab, so Back never pops the only content destination.
        // This is one owned transition guarded once above; a second safeNavigate
        // would be dropped because the intermediate Sessions entry is STARTED.
        navigate(Routes.SESSION_LIST) {
            popUpTo(graph.id) { saveState = true }
            launchSingleTop = true
        }
        if (tab == HomeTab.CHATS) return
    }
    navigate(tab.route) {
        popUpTo(Routes.SESSION_LIST) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun HomeTabIcon(tab: HomeTab) {
    val icon: ImageVector = when (tab) {
        HomeTab.CHATS -> Icons.AutoMirrored.Outlined.Chat
        HomeTab.TOOLS -> Icons.Outlined.Dashboard
        HomeTab.TASKS -> Icons.Outlined.TaskAlt
        HomeTab.ME -> Icons.Outlined.PersonOutline
    }
    // [T-nav-icons-only] No label sits beside the icon any more, so the name
    // must be spoken here rather than left to a sibling Text.
    val name = stringResource(tab.titleRes)
    if (tab == HomeTab.TASKS) {
        val context = LocalContext.current.applicationContext
        val taskCount by remember(context) {
            ScheduledTaskStore(context).observe().map { tasks -> tasks.count { it.enabled } }
        }.collectAsStateWithLifecycle(initialValue = 0)
        BadgedBox(badge = {
            if (taskCount > 0) Badge { Text(taskCount.toString(), fontSize = 9.sp) }
        }) {
            Icon(icon, contentDescription = name, modifier = Modifier.size(22.dp))
        }
    } else {
        Icon(icon, contentDescription = name, modifier = Modifier.size(22.dp))
    }
}

