package com.openminis.app.ui.navigation

import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.openminis.app.navigation.Routes
import com.openminis.app.ui.settings.AgentRuntimeSettingsScreen
import com.openminis.app.ui.settings.SettingsCategory
import com.openminis.app.ui.settings.SettingsCategoryScreen
import com.openminis.app.ui.settings.SettingsScreen

/**
 * [T-settings-nested] Three levels, one route each:
 * root (a bottom tab, two rows) → index (ten rows) → category / leaf page.
 *
 * `Routes.SETTINGS_CATEGORY` is unchanged, so a restored back stack from before
 * the index existed still resolves — it simply pops one level further than the
 * user expects, which is the safe direction.
 */
internal fun NavGraphBuilder.settingsHomeRoutes(navController: NavHostController) {
    // [T-settings-flat-root] 根页直接印七个模型/连接目的地加六个分类入口，
    // 原来那层 `settings/index` 中间页已删除 —— 它渲染的就是这份内容。
    composable(Routes.SETTINGS) {
        SettingsScreen(
            onBack = { navController.safePopBackStack() },
            onAppearanceClick = { navController.safeNavigate(Routes.APPEARANCE) },
            onCategoryClick = { navController.safeNavigate(Routes.settingsCategory(it.id)) },
            onNavigate = { navController.safeNavigate(it) },
        )
    }
    composable(
        route = Routes.SETTINGS_CATEGORY,
        arguments = listOf(navArgument("categoryId") { type = NavType.StringType }),
    ) { entry ->
        val category = SettingsCategory.fromId(entry.arguments?.getString("categoryId"))
        if (category == null) {
            // A retired category in a restored stack must not strand the user on a blank screen.
            LaunchedEffect(Unit) { navController.safePopBackStack() }
        } else {
            SettingsCategoryScreen(
                category = category,
                onBack = { navController.safePopBackStack() },
                onNavigate = { navController.safeNavigate(it) },
            )
        }
    }
    composable(Routes.AGENT_RUNTIME) {
        AgentRuntimeSettingsScreen(onBack = { navController.safePopBackStack() })
    }
}
