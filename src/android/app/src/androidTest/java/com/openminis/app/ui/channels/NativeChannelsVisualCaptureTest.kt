package com.openminis.app.ui.channels

import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.openminis.app.R
import com.openminis.app.a2a.channels.A2aChannelsViewModel
import com.openminis.app.ui.theme.MinisTheme
import java.io.File
import java.util.Locale
import org.junit.Rule
import org.junit.Test

/** Real composables and device pixels with fixture account data; no real login is attempted. */
class NativeChannelsVisualCaptureTest {
    @get:Rule val compose = createComposeRule()

    @Test fun directoryAccountAndLoginFitBothThemesAndLargeType() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val dark = mutableStateOf(false)
        val scale = mutableStateOf(1f)
        val vm = A2aChannelsViewModel(FakeChannels())
        compose.setContent {
            val density = LocalDensity.current.density
            androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides Density(density, scale.value)) {
                MinisTheme(darkTheme = dark.value) {
                    com.openminis.app.ui.components.StandaloneSystemBars()
                    A2aChannelsScreen(vm, onBack = {})
                }
            }
        }
        compose.waitUntil { vm.state.value.channels.size == 2 }
        compose.onNodeWithText("Channel One").assertIsDisplayed()
        capture("native-channels-light")
        compose.runOnIdle { dark.value = true }
        capture("native-channels-dark")
        compose.onNodeWithText("Channel One").performClick()
        compose.waitUntil { vm.state.value.accounts.isNotEmpty() }
        compose.onNodeWithText("Alice").assertIsDisplayed()
        capture("native-accounts-dark")
        compose.onNodeWithContentDescription(instrumentation.targetContext.getString(R.string.native_account_add)).performClick()
        compose.waitUntil { vm.state.value.loginMethods.isNotEmpty() }
        capture("native-login-dark")
        compose.runOnIdle { scale.value = 2f }
        capture("native-login-dark-large-type")
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        Thread.sleep(350)
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "ui-captures")
        check(directory.isDirectory || directory.mkdirs())
        File(directory, "$name.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }
}
