package com.openminis.app.ui.channels

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.openminis.app.R
import com.openminis.app.a2a.channels.*
import com.openminis.app.ui.theme.MinisTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Interaction evidence only: the fake backend cannot prove real provider authentication. */
class NativeChannelsUiTest {
    @get:Rule val compose = createComposeRule()
    private val repository = FakeChannels()

    private fun show(): A2aChannelsViewModel {
        val vm = A2aChannelsViewModel(repository)
        compose.setContent { MinisTheme { A2aChannelsScreen(vm, onBack = {}) } }
        compose.waitUntil { vm.state.value.channels.size == 2 }
        return vm
    }

    @Test fun switchingChannelsDoesNotExposeAnotherChannelsAccounts() {
        val vm = show()
        compose.onNodeWithText("Channel One").performClick()
        compose.waitUntil { vm.state.value.selectedChannelId == "one" && vm.state.value.accounts.size == 1 }
        compose.onNodeWithText("Alice").assertIsDisplayed()
        compose.onAllNodesWithText("Bob").assertCountEquals(0)
        compose.onNodeWithContentDescription(label(R.string.cd_back)).performClick()
        compose.onNodeWithText("Channel Two").performClick()
        compose.waitUntil { vm.state.value.selectedChannelId == "two" && vm.state.value.accounts.size == 1 }
        compose.onNodeWithText("Bob").assertIsDisplayed()
        compose.onAllNodesWithText("Alice").assertCountEquals(0)
    }

    @Test fun credentialFieldsAndSubmissionFollowTheSelectedModulesSchema() {
        val vm = show()
        compose.onNodeWithText("Channel One").performClick()
        compose.waitUntil { vm.state.value.loginMethods.isNotEmpty() }
        compose.onNodeWithContentDescription(label(R.string.native_account_add)).performClick()
        compose.onNodeWithTag("login-field-cookie").assertExists()
        compose.onAllNodesWithTag("login-field-token").assertCountEquals(0)
        compose.onNodeWithTag("login-submit").assertIsNotEnabled()
        compose.onNodeWithTag("login-field-cookie").performTextInput("fixture-cookie")
        compose.onNodeWithTag("login-submit").assertIsEnabled().performClick()
        compose.waitUntil { repository.imported != null }
        assertEquals(4L, repository.imported?.third)
        assertEquals(mapOf("cookie" to "fixture-cookie"), repository.imported?.second)
    }

    @Test fun smsCannotSubmitBeforeTheCodeAndDoesNotSendForAnEmptyPhone() {
        val vm = show()
        compose.onNodeWithText("Channel Two").performClick()
        compose.waitUntil { vm.state.value.selectedChannelId == "two" && vm.state.value.loginMethods.firstOrNull()?.label == "Token method" }
        compose.onNodeWithContentDescription(label(R.string.native_account_add)).performClick()
        compose.onNodeWithTag("login-send-sms").assertIsNotEnabled()
        compose.onNodeWithTag("login-phone").performTextInput("13800000000")
        compose.onNodeWithTag("login-send-sms").assertIsEnabled().performClick()
        compose.waitUntil { vm.state.value.smsChallenge != null }
        compose.onNodeWithTag("login-submit").assertIsNotEnabled()
        compose.onNodeWithTag("login-code").performTextInput("123456")
        compose.onNodeWithTag("login-submit").assertIsEnabled().performClick()
        compose.waitUntil { repository.verified != null }
        assertEquals("two", repository.verified?.first)
        assertEquals("123456", repository.verified?.second)
    }

    @Test fun actionErrorsRemainVisibleAndHelpClosesWhenTappedOutside() {
        val vm = show()
        compose.onNodeWithText("Channel One").performClick()
        compose.waitUntil { vm.state.value.accounts.isNotEmpty() }
        compose.onNodeWithText("Alice").performClick()
        val title = label(R.string.native_action_refresh)
        val help = label(R.string.native_account_action_help)
        compose.onNodeWithContentDescription(
            InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.settings_help_for, title),
        ).performClick()
        compose.onNodeWithText(help).assertIsDisplayed()
        tapOutside()
        compose.onAllNodesWithText(help).assertCountEquals(0)
        // The merged row spans the separate help button. Click the visible
        // label's own bounds so its center cannot reopen that nested button.
        compose.onNodeWithText(title, useUnmergedTree = true).performClick()
        compose.waitUntil(timeoutMillis = 5_000) { vm.state.value.lastResult != null || vm.state.value.error != null }
        compose.onAllNodesWithText("Action denied").onFirst().assertIsDisplayed()
    }

    private fun label(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)
    private fun tapOutside() {
        // Inject through the window manager so the focused Popup receives its
        // outside-touch event. Keep the point inside app content, below the
        // popup; the screen's top-left corner belongs to the system status bar.
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val metrics = instrumentation.targetContext.resources.displayMetrics
        val downTime = android.os.SystemClock.uptimeMillis()
        for (action in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val event = android.view.MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(),
                action, metrics.widthPixels / 2f, metrics.heightPixels * 0.8f, 0)
            instrumentation.sendPointerSync(event)
            event.recycle()
        }
        compose.waitForIdle()
    }
}

internal class FakeChannels : A2aChannelRepository {
    @Volatile var imported: Triple<String, Map<String, String>, Long?>? = null
    @Volatile var verified: Pair<String, String>? = null
    override suspend fun snapshot() = A2aChannelSnapshot(
        channels = listOf(
            A2aChannel("one", "Channel One", supportedActions = setOf(A2aAccountAction.CHECK_IN), credentialFallbackAllowed = true),
            A2aChannel("two", "Channel Two", smsSupported = true),
        ),
        accounts = listOf(A2aAccount("a", "one", "Alice", canRefresh = true), A2aAccount("b", "two", "Bob")),
        models = listOf(A2aChannelModel("one", "model-one", "Model One"), A2aChannelModel("two", "model-two", "Model Two")),
    )
    override suspend fun loginMethods(channelId: String) = listOf(
        A2aLoginMethod(4, "prompt", if (channelId == "one") "Cookie method" else "Token method", listOf(
            A2aLoginPrompt(if (channelId == "one") "cookie" else "token", if (channelId == "one") "Cookie" else "Token"),
        )),
    )
    override suspend fun importAccount(channelId: String, name: String, inputs: Map<String, String>, methodIndex: Long?): A2aActionResult {
        imported = Triple(channelId, inputs, methodIndex)
        return A2aActionResult(true, "Fixture accepted")
    }
    override suspend fun sendSms(channelId: String, phone: String) = A2aSmsChallenge(channelId, phone, "sent", retryAfterSeconds = 0)
    override suspend fun verifySms(channelId: String, challenge: A2aSmsChallenge, code: String, name: String): A2aActionResult {
        verified = channelId to code
        return A2aActionResult(true, "Fixture accepted")
    }
    override suspend fun accountAction(channelId: String, accountId: String, action: A2aAccountAction) = A2aActionResult(false, "Action denied")
}
