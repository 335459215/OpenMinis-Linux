package com.openminis.app.ui.channels

import android.webkit.WebView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.openminis.app.a2a.channels.A2aOfficialLoginSpec
import com.openminis.app.a2a.channels.A2aLoginCompletion
import java.net.ServerSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Real WebKit isolation with fixture-only cookies, without network or existing browser storage. */
class OfficialLoginProfileTest {
    @Test fun isolatedFallbackCanOpenTwiceInTheSameProcess() {
        assumeTrue(Build.VERSION.SDK_INT >= 28)
        assumeTrue("Requires an engine with complete browsing-data cleanup", ChannelLoginDataCleaner.supported())
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val running = AtomicBoolean(true)
        val loginRequests = AtomicInteger()
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val html = "<html><body>Fixture login ready</body></html>".toByteArray()
        val worker = Thread {
            while (running.get()) {
                try {
                    server.accept().use { socket ->
                        socket.soTimeout = 3000
                        val input = socket.getInputStream().bufferedReader()
                        val requestLine = input.readLine().orEmpty()
                        while (!input.readLine().isNullOrEmpty()) { }
                        if (requestLine.startsWith("GET /login ")) loginRequests.incrementAndGet()
                        socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${html.size}\r\nConnection: close\r\n\r\n").toByteArray() + html)
                    }
                } catch (_: Exception) { if (!running.get()) break }
            }
        }.apply { isDaemon = true; start() }
        try {
            repeat(2) {
                val spec = A2aOfficialLoginSpec("fixture", UUID.randomUUID().toString(), "http://127.0.0.1:${server.localPort}/login", setOf("127.0.0.1"), A2aLoginCompletion.SERVER_SESSION, allowLoopback = true)
                val intent = OfficialLoginContract.intent(instrumentation.targetContext, spec)
                    .setClass(instrumentation.targetContext, IsolatedChannelLoginActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                instrumentation.targetContext.startActivity(intent)
                assertTrue("Isolated login activity must become the foreground app task", waitForLoginActivity(instrumentation, active = true, 10_000))
                val expectedRequests = it + 1
                val deadline = SystemClock.uptimeMillis() + 10_000
                while (SystemClock.uptimeMillis() < deadline && loginRequests.get() < expectedRequests) Thread.sleep(100)
                assertTrue("Each reopened login activity should load its declared fixture URL", loginRequests.get() >= expectedRequests)
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                assertTrue("Login activity must finish before reopening", waitForLoginActivity(instrumentation, active = false, 10_000))
            }
        } finally {
            running.set(false); server.close(); worker.join(1000)
        }
    }

    @Test fun twoChannelLoginProfilesNeverShareCookiesAndLoginDataCanBeCleared() {
        assumeTrue(WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
        assumeTrue("Requires an engine with complete browsing-data cleanup", ChannelLoginDataCleaner.supported())
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val firstName = "minis-channel-login-test-${UUID.randomUUID()}"
        val secondName = "minis-channel-login-test-${UUID.randomUUID()}"
        assertTrue(verifyProfileIsolationAndCleanup(instrumentation, firstName, secondName))
    }

    private fun verifyProfileIsolationAndCleanup(
        instrumentation: android.app.Instrumentation,
        firstName: String,
        secondName: String,
    ): Boolean {
        val views = arrayOfNulls<WebView>(2)
        val ready = CountDownLatch(1)
        val cleanupComplete = CountDownLatch(1)
        var firstProfile: androidx.webkit.Profile? = null
        var secondProfile: androidx.webkit.Profile? = null
        instrumentation.runOnMainSync {
            views[0] = WebView(instrumentation.targetContext)
            WebViewCompat.setProfile(checkNotNull(views[0]), firstName)
            views[1] = WebView(instrumentation.targetContext)
            WebViewCompat.setProfile(checkNotNull(views[1]), secondName)
            firstProfile = WebViewCompat.getProfile(checkNotNull(views[0]))
            secondProfile = WebViewCompat.getProfile(checkNotNull(views[1]))
            firstProfile!!.cookieManager.setCookie("https://login.example.test", "fixture=one; Secure; Path=/") { ready.countDown() }
        }
        try {
            assertTrue(ready.await(5, TimeUnit.SECONDS))
            var isolated = false
            instrumentation.runOnMainSync {
                isolated = firstProfile!!.cookieManager.getCookie("https://login.example.test").orEmpty().contains("fixture=one") &&
                    secondProfile!!.cookieManager.getCookie("https://login.example.test").isNullOrBlank()
            }
            return isolated
        } finally {
            instrumentation.runOnMainSync {
                views.forEach { view -> view?.let {
                    it.stopLoading()
                    it.destroy()
                } }
                views.fill(null)
                ChannelLoginDataCleaner.clear(firstProfile!!.webStorage, firstProfile!!.cookieManager) {
                    cleanupComplete.countDown()
                }
            }
            assertTrue("Owned profile data should finish clearing", cleanupComplete.await(10, TimeUnit.SECONDS))
            assertTrue("Authentication cookies should be absent after cleanup", firstProfile!!.cookieManager.getCookie("https://login.example.test").isNullOrBlank())
            instrumentation.waitForIdleSync()
        }
    }

    private fun waitForLoginActivity(instrumentation: android.app.Instrumentation, active: Boolean, timeoutMs: Long): Boolean {
        val context = instrumentation.targetContext
        val activityManager = context.getSystemService(android.app.ActivityManager::class.java)
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            val isActive = activityManager.appTasks.any {
                it.taskInfo.topActivity?.className == IsolatedChannelLoginActivity::class.java.name
            }
            if (isActive == active) return true
            SystemClock.sleep(100)
        }
        return false
    }
}
