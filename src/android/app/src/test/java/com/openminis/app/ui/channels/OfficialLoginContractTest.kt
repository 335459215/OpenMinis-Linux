package com.openminis.app.ui.channels

import android.app.Application
import com.openminis.app.a2a.channels.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OfficialLoginContractTest {
    private val spec = A2aOfficialLoginSpec("channel", "opaque-fixture", "https://login.example.test/signin", setOf("login.example.test"), A2aLoginCompletion.CALLBACK_URL, "fixture-login")

    @Test fun navigationAcceptsOnlyHttpsAndExactDeclaredHosts() {
        assertTrue(OfficialLoginContract.allowed("https://login.example.test/code", spec))
        assertFalse(OfficialLoginContract.allowed("http://login.example.test/code", spec))
        assertFalse(OfficialLoginContract.allowed("https://login.example.test.evil.test", spec))
        assertFalse(OfficialLoginContract.allowed("https://evil@login.example.test", spec))
        assertFalse(OfficialLoginContract.allowed("file:///private", spec))
    }

    @Test fun callbackRequiresDeclaredSchemeAndDoesNotEnableExecutableSchemes() {
        assertTrue(OfficialLoginContract.callback("fixture-login://done?state=fixture", spec))
        assertFalse(OfficialLoginContract.callback("another-login://done", spec))
        assertFalse(OfficialLoginContract.callback("javascript:alert(1)", spec.copy(callbackScheme = "javascript")))
        assertFalse(OfficialLoginContract.callback("https://evil.test/callback", spec.copy(callbackScheme = "https", allowLoopback = true)))
    }

    @Test fun loopbackIsAnExplicitCapabilityNotAnHttpFallback() {
        val local = "http://127.0.0.1:18901/login"
        assertFalse(OfficialLoginContract.allowed(local, spec))
        assertTrue(OfficialLoginContract.allowed(local, spec.copy(allowLoopback = true)))
        assertFalse(OfficialLoginContract.allowed("http://evil.test/login", spec.copy(allowLoopback = true)))
    }

    @Test fun captureSourceMustBeDeclaredAndBelongToTheOfficialHosts() {
        val capture = spec.copy(captureRule = A2aSessionCaptureRule(setOf(".example.test")))
        assertTrue(OfficialLoginContract.captureSourceAllowed(".example.test", capture))
        assertFalse(OfficialLoginContract.captureSourceAllowed("evil.test", capture))
        assertFalse(OfficialLoginContract.captureSourceAllowed(".unrelated.test", capture.copy(captureRule = A2aSessionCaptureRule(setOf(".unrelated.test")))))
    }

    @Test fun privateTransportPreservesReadinessClaimsAndExactStorageRules() {
        val rule = A2aSessionCaptureRule(setOf(".example.test"), cookieNames = setOf("session"),
            storageFields = listOf(A2aStorageField("https://login.example.test", "module-session", "access")),
            cookieClaims = listOf(A2aCookieClaim("session", "is_guest", "false")))
        val value = spec.copy(captureRule = rule, completionCondition = A2aLoginCompletion.COOKIE_IMPORT)
        assertEquals(value, OfficialLoginContract.decode(OfficialLoginContract.encode(value).toString()))
        assertFalse(value.toString().contains("https://"))
    }
}
