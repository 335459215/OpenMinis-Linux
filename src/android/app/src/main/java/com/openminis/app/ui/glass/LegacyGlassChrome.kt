package com.openminis.app.ui.glass

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.openminis.app.config.PREF_APPEARANCE
import com.openminis.app.ui.theme.MinisTheme

/** Shared Compose material behind legacy business Views; no second blur engine. */
fun ComponentActivity.installGlassContent(content: View) {
    val host = FrameLayout(this)
    host.addView(
        ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                MinisTheme(darkTheme = legacyGlassDark(this@installGlassContent)) {
                    GlassSurface(
                        modifier = Modifier.fillMaxSize(),
                        shape = RectangleShape,
                        role = GlassRole.Clear,
                    ) {}
                }
            }
        },
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
    )
    host.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    setContentView(host)
}

fun legacyGlassDark(context: Context): Boolean {
    val themeMode = context.getSharedPreferences(PREF_APPEARANCE, Context.MODE_PRIVATE).getInt("theme_mode", 0)
    return when (themeMode) {
        1 -> false
        2 -> true
        else -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
}

fun legacyGlassPanelColor(context: Context): Int =
    if (legacyGlassDark(context)) 0xB51C1C1E.toInt() else 0xC4FFFFFF.toInt()

fun legacyGlassTextColor(context: Context): Int =
    if (legacyGlassDark(context)) 0xFFE2E2E6.toInt() else 0xFF1C1C1E.toInt()

fun legacyGlassReduced(context: Context): Boolean = android.os.Build.VERSION.SDK_INT < 31 ||
    context.getSharedPreferences(PREF_APPEARANCE, Context.MODE_PRIVATE).getBoolean(KEY_REDUCE_TRANSPARENCY, false)
