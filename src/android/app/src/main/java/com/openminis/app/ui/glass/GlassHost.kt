package com.openminis.app.ui.glass

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.openminis.app.config.PREF_APPEARANCE
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

const val KEY_REDUCE_TRANSPARENCY = "appearance.reduceTransparency"

/** A retained source, never a bitmap readback or a per-row capture. */
@Stable
class GlassBackdrop internal constructor(internal val state: HazeState)

@Stable
internal class GlassEnvironment(
    val ambient: GlassBackdrop,
    val dark: Boolean,
    val blurEnabled: Boolean,
)

internal val LocalGlassEnvironment = staticCompositionLocalOf<GlassEnvironment?> { null }
internal val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }
internal val LocalGlassContentBackdrop = staticCompositionLocalOf<GlassBackdrop?> { null }

@Composable
fun rememberGlassBackdrop(): GlassBackdrop {
    val enabled = LocalGlassEnvironment.current?.blurEnabled ?: false
    val state = rememberHazeState(blurEnabled = enabled)
    return remember(state) { GlassBackdrop(state) }
}

fun Modifier.glassSource(backdrop: GlassBackdrop): Modifier = hazeSource(backdrop.state)

/** Standalone Activity pages need the same overlay source scope as the main NavHost. */
@Composable
fun GlassPage(content: @Composable () -> Unit) {
    val backdrop = rememberGlassBackdrop()
    CompositionLocalProvider(LocalGlassContentBackdrop provides backdrop) {
        Box(Modifier.fillMaxSize().glassSource(backdrop)) { content() }
    }
}

/**
 * One owner for the material renderer. Ambient -> page content -> chrome is
 * acyclic: a surface must never capture a source containing that same surface.
 * Haze releases its retained layers when the Activity stops or nodes detach.
 */
@Composable
fun GlassHost(content: @Composable () -> Unit) {
    if (LocalGlassEnvironment.current != null) {
        content()
        return
    }
    val context = LocalContext.current.applicationContext
    val reduceTransparency by produceState(initialValue = true, context) {
        val prefs = withContext(Dispatchers.IO) {
            context.getSharedPreferences(PREF_APPEARANCE, Context.MODE_PRIVATE).also {
                value = it.getBoolean(KEY_REDUCE_TRANSPARENCY, false)
            }
        }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { store, key ->
            if (key == KEY_REDUCE_TRANSPARENCY) {
                value = store.getBoolean(KEY_REDUCE_TRANSPARENCY, false)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        // Close the read/listener race without another disk read.
        value = prefs.getBoolean(KEY_REDUCE_TRANSPARENCY, false)
        awaitDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val blurEnabled = Build.VERSION.SDK_INT >= 31 && !reduceTransparency
    val state = rememberHazeState(blurEnabled = blurEnabled)
    val ambient = remember(state) { GlassBackdrop(state) }
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val environment = remember(ambient, dark, blurEnabled) {
        GlassEnvironment(ambient, dark, blurEnabled)
    }
    val ambientBrush = remember(scheme.background, scheme.primary, scheme.tertiary, dark) {
        Brush.linearGradient(
            listOf(
                scheme.background,
                scheme.primary.copy(alpha = if (dark) 0.12f else 0.07f),
                scheme.background,
                scheme.tertiary.copy(alpha = if (dark) 0.09f else 0.05f),
            ),
        )
    }
    CompositionLocalProvider(LocalGlassEnvironment provides environment) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize().glassSource(ambient)
                    .background(scheme.background).background(ambientBrush),
            )
            content()
        }
    }
}

@Composable
internal fun GlassBackdropProvider(backdrop: GlassBackdrop, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGlassBackdrop provides backdrop, content = content)
}

/** Used by content which must remain clear, such as WebView and terminal text. */
@Composable
fun glassPageColor(): Color = Color.Transparent
