package com.openminis.app.ui.glass

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.test.filters.SdkSuppress
import dev.chrisbanes.haze.HazeState
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Real Compose sheet/popup windows with synthetic colors; no account or service required. */
@SdkSuppress(minSdkVersion = 31)
class GlassSheetBackdropUiTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalMaterial3Api::class)
    @Test fun popupSamplesItsSheetInsteadOfTheCoveredPage() {
        val sheetColor = mutableStateOf(Color.Blue)
        var pageSource: GlassBackdrop? = null
        var sheetSource: GlassBackdrop? = null
        var popupSource: GlassBackdrop? = null
        compose.setContent {
            MaterialTheme(lightColorScheme(background = Color.Black, surfaceContainerLow = Color.White)) {
                // Avoid preference timing and force the actual API31+ hardware blur path.
                val page = remember { GlassBackdrop(HazeState(initialBlurEnabled = true)) }
                pageSource = page
                CompositionLocalProvider(
                    LocalGlassEnvironment provides GlassEnvironment(page, dark = false, blurEnabled = true),
                    LocalGlassContentBackdrop provides page,
                ) {
                    Box(Modifier.fillMaxSize().glassSource(page).background(Color.Red))
                    GlassModalBottomSheet(
                        onDismissRequest = {},
                        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                        dragHandle = null,
                        scrimColor = Color.Transparent,
                        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
                    ) {
                        sheetSource = LocalGlassContentBackdrop.current
                        Box(
                            Modifier.fillMaxWidth().height(280.dp).background(sheetColor.value),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(140.dp)) {
                                Popup(alignment = Alignment.Center, properties = PopupProperties(focusable = false)) {
                                    popupSource = LocalGlassContentBackdrop.current
                                    GlassSurface(
                                        modifier = Modifier.size(140.dp).testTag("sheet-popup-material"),
                                        role = GlassRole.Clear,
                                        shape = RectangleShape,
                                        overlay = true,
                                        border = BorderStroke(0.dp, Color.Transparent),
                                    ) {
                                        Text("Sharp foreground", color = Color.Black)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.runOnIdle {
            assertNotSame("The sheet must own its popup source", pageSource, sheetSource)
            assertSame("A nested popup must inherit the sheet source", sheetSource, popupSource)
        }
        val blue = samplePopup()
        assertTrue("Popup sampled the covered red page instead of the blue sheet: $blue", blue.blue > blue.red + 0.20f)

        compose.runOnIdle { sheetColor.value = Color.Green }
        compose.waitForIdle()
        val green = samplePopup()
        assertTrue("Popup did not follow the visible sheet content: $green", green.green > green.red + 0.20f)
    }

    private fun samplePopup(): Color {
        // Sample clear of foreground text/border, using the real popup window pixels.
        val pixels = compose.onNodeWithTag("sheet-popup-material").captureToImage().toPixelMap()
        return pixels[(pixels.width * 0.75f).toInt(), (pixels.height * 0.75f).toInt()]
    }
}
