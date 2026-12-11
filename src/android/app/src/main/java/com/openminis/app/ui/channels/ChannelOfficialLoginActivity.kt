package com.openminis.app.ui.channels

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.webkit.ProfileStore
import androidx.webkit.Profile
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.openminis.app.R
import com.openminis.app.a2a.channels.*
import com.openminis.app.ui.components.MinisCenterTopBar
import com.openminis.app.ui.glass.legacyGlassDark
import com.openminis.app.ui.theme.MinisTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

/** An official module login flow host. It never hosts the management panel. */
open class ChannelOfficialLoginActivity : ComponentActivity() {
    protected open val isolatedProcess = false
    private lateinit var spec: A2aOfficialLoginSpec
    private var web: WebView? = null
    private var profileName: String? = null
    private var loginProfile: Profile? = null
    private var cookies: CookieManager? = null
    private var ownsIsolatedFlow = false
    private var cleanup: LoginDataCleanupSession? = null
    private var error by mutableStateOf(false)
    private var loading by mutableStateOf(true)
    private var completing by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        spec = runCatching { OfficialLoginContract.decode(intent.getStringExtra(OfficialLoginContract.SPEC).orEmpty()) }.getOrElse { finish(); return }
        if (!OfficialLoginContract.allowed(spec.loginUrl, spec) || spec.allowedHosts.isEmpty()) { finish(); return }
        if (spec.externalBrowser) {
            if (spec.completionCondition == A2aLoginCompletion.COOKIE_IMPORT) { showUnavailable(); return }
            showChrome(external = true)
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(spec.loginUrl)))
            return
        }
        if (isolatedProcess) {
            if (Build.VERSION.SDK_INT < 28) { showUnavailable(); return }
            ownsIsolatedFlow = runCatching {
                isolatedLease.acquire(spec.id) { WebView.setDataDirectorySuffix("channel_login_isolated") }
            }.getOrDefault(false)
            if (!ownsIsolatedFlow) { showUnavailable(); return }
        } else if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            if (Build.VERSION.SDK_INT < 28) { showUnavailable(); return }
            startActivityForResult(Intent(intent).setClass(this, IsolatedChannelLoginActivity::class.java), FALLBACK_REQUEST)
            return
        }
        // The isolated suffix must be set before ANY WebKit feature query initializes WebView.
        if (!ChannelLoginDataCleaner.supported()) { showUnavailable(); return }
        runCatching { createWebView() }.onFailure { showUnavailable() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView() {
        val view = WebView(this)
        web = view
        // Profile assignment is the first WebView operation, before settings or navigation.
        if (!isolatedProcess) {
            val name = profileNameForChannel(spec.channelId)
            cleanupStaleProfiles(exceptName = name)
            check(activeProfiles.add(name)) { "A login flow is already active for this channel" }
            profileName = name
            WebViewCompat.setProfile(view, name)
            loginProfile = WebViewCompat.getProfile(view).also { loadedProfiles += name }
            cookies = loginProfile?.cookieManager
        } else cookies = CookieManager.getInstance() // Dedicated process + data suffix only.
        cleanup = LoginDataCleanupSession(::clearLoginData, ::releaseLoginLease) {
            Log.w(TAG, "Channel login storage cleanup failed; lease retained until process restart")
            loading = false
            completing = false
            error = true
        }
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            spec.userAgent?.let { userAgentString = it } // Exact module-supplied profile, never generated here.
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return false
                val url = request.url.toString()
                if (OfficialLoginContract.callback(url, spec)) { finishFlow(callback = url); return true }
                if (!OfficialLoginContract.allowed(url, spec)) { error = true; return true }
                return false
            }
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                loading = true
                if (url != null && !OfficialLoginContract.allowed(url, spec)) { view.stopLoading(); error = true }
            }
            override fun onPageFinished(view: WebView, url: String?) { loading = false }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, problem: WebResourceError) {
                if (request.isForMainFrame) { loading = false; error = true }
            }
        }
        showChrome(external = false)
        cleanup!!.prepare {
            if (!isFinishing && !isDestroyed && web === view) view.loadUrl(spec.loginUrl)
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    private fun showChrome(external: Boolean) {
        setContent {
            MinisTheme(darkTheme = legacyGlassDark(this)) {
                com.openminis.app.ui.components.StandaloneSystemBars()
                Column(Modifier.fillMaxSize()) {
                    MinisCenterTopBar(
                        title = { Text(stringResource(R.string.a2a_isolated_login_title), style = MaterialTheme.typography.titleSmall) },
                        navigationIcon = { IconButton(onClick = { finish() }) { Icon(Icons.Outlined.Close, stringResource(R.string.common_close), Modifier.size(19.dp)) } },
                        actions = { IconButton(onClick = { complete() }, enabled = !loading && !completing && !error) {
                            Icon(Icons.Outlined.Check, stringResource(R.string.model_picker_done), Modifier.size(19.dp))
                        } },
                    )
                    if (loading || completing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (error) Text(stringResource(R.string.native_login_unavailable), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if (error && web == null) Text(stringResource(R.string.browser_settings_engine_update), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
                    if (external) {
                        Text(stringResource(R.string.a2a_isolated_login_title), Modifier.padding(24.dp), style = MaterialTheme.typography.bodySmall)
                    } else web?.let { view -> AndroidView(factory = { view }, modifier = Modifier.fillMaxWidth().weight(1f)) }
                }
            }
        }
        if (external) loading = false
    }

    private fun complete() {
        if (completing) return
        if (spec.completionCondition != A2aLoginCompletion.COOKIE_IMPORT) { finishFlow(); return }
        val rule = spec.captureRule ?: run { error = true; return }
        val view = web ?: return
        completing = true
        lifecycleScope.launch {
            try {
                var captured = capture(view, rule)
                var stable = false
                for (attempt in 0 until 3) {
                    delay(rule.stableMillis.coerceIn(0, 10_000))
                    val next = capture(view, rule)
                    stable = captured.cookies == next.cookies && captured.storage == next.storage
                    captured = next
                    if (stable) break
                }
                if (!stable) { error = true; return@launch }
                if (!captureClaimsMatch(rule, captured.cookies)) { error = true; return@launch }
                if (rule.requiredAnyCookieNames.isNotEmpty() && captured.cookies.none { it.name in rule.requiredAnyCookieNames }) {
                    error = true
                    return@launch
                }
                finishFlow(captured = captured)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = true }
            finally { completing = false }
        }
    }

    private suspend fun capture(view: WebView, rule: A2aSessionCaptureRule): A2aCapturedSession {
        val selectedCookies = rule.domains.flatMap { domain ->
            val host = domain.removePrefix(".")
            check(OfficialLoginContract.captureSourceAllowed(domain, spec))
            cookies?.getCookie("https://$host").orEmpty().split(';').mapNotNull { pair ->
                val parts = pair.trim().split('=', limit = 2)
                if (parts.size != 2) return@mapNotNull null
                val name = parts[0]
                if (rule.cookieNames.isNotEmpty() && name !in rule.cookieNames) return@mapNotNull null
                if (name in rule.excludedCookieNames || rule.excludedCookiePrefixes.any { name.startsWith(it) }) return@mapNotNull null
                A2aCapturedCookie(domain, name, parts[1])
            }
        }.distinctBy { it.domain to it.name }
        val storage = linkedMapOf<String, String>()
        for (field in rule.storageFields) {
            val current = Uri.parse(view.url.orEmpty())
            val declared = Uri.parse(field.origin)
            if (current.scheme != declared.scheme || current.host != declared.host || current.port != declared.port) continue
            val raw = suspendCancellableCoroutine<String?> { continuation ->
                view.evaluateJavascript("localStorage.getItem(${JSONObject.quote(field.key)})") { result ->
                    if (continuation.isActive) continuation.resume(runCatching { JSONArray("[$result]").optString(0).takeIf { it != "null" } }.getOrNull())
                }
            }
            if (raw != null) storage[field.origin + "\n" + field.key] = raw
        }
        return A2aCapturedSession(selectedCookies, storage, view.settings.userAgentString)
    }

    private fun finishFlow(callback: String? = null, captured: A2aCapturedSession? = null) {
        val result = Intent().putExtra(OfficialLoginContract.FLOW_ID, spec.id).apply {
            callback?.let { putExtra(OfficialLoginContract.CALLBACK, it) }
            captured?.let { putExtra(OfficialLoginContract.CAPTURED, OfficialLoginContract.encodeCapture(it)) }
        }
        completing = true
        destroyWebView()
        val finishResult = {
            if (!isDestroyed) {
                setResult(RESULT_OK, result)
                finish()
            }
        }
        cleanup?.finish(finishResult) ?: finishResult()
    }

    private fun showUnavailable() {
        loading = false; error = true
        showChrome(external = false)
    }

    @Deprecated("Compatibility result forwarding for the isolated fallback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == FALLBACK_REQUEST) { setResult(resultCode, data); finish() }
    }

    override fun onDestroy() {
        destroyWebView()
        cleanup?.finish() ?: releaseLoginLease()
        super.onDestroy()
    }

    private fun releaseLoginLease() {
        profileName?.let(activeProfiles::remove)
        if (ownsIsolatedFlow) isolatedLease.release(spec.id)
    }

    private fun destroyWebView() {
        web?.let { view ->
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            view.stopLoading()
            if (isolatedProcess) view.clearCache(true)
            view.webChromeClient = null
            view.webViewClient = WebViewClient()
            view.destroy()
        }
        web = null
    }

    private fun clearLoginData(onComplete: () -> Unit) {
        val manager = cookies
        val storage = loginProfile?.webStorage ?: if (isolatedProcess) WebStorage.getInstance() else null
        if (manager == null || storage == null) {
            onComplete()
            return
        }
        ChannelLoginDataCleaner.clear(storage, manager, onComplete)
    }

    private fun cleanupStaleProfiles(exceptName: String) {
        val store = ProfileStore.getInstance()
        store.allProfileNames
            .filter { it.startsWith(PROFILE_PREFIX) && it != exceptName && it !in activeProfiles && it !in loadedProfiles }
            .forEach { name ->
                try {
                    store.deleteProfile(name)
                } catch (_: IllegalStateException) {
                    // A profile still held by WebView cannot be unloaded in this process; retry after restart.
                    Log.w(TAG, "Deferred cleanup of an inactive channel login profile")
                }
            }
    }

    companion object {
        private const val TAG = "ChannelLogin"
        private const val PROFILE_PREFIX = "minis-channel-login-"
        private const val FALLBACK_REQUEST = 317
        private val activeProfiles = mutableSetOf<String>()
        private val loadedProfiles = mutableSetOf<String>()
        private val isolatedLease = IsolatedLoginProcessLease()

        private fun profileNameForChannel(channelId: String): String =
            PROFILE_PREFIX + java.util.UUID.nameUUIDFromBytes(channelId.toByteArray(Charsets.UTF_8)).toString()
    }
}

/** Only used when the installed WebView lacks MULTI_PROFILE; never shares main WebView data. */
class IsolatedChannelLoginActivity : ChannelOfficialLoginActivity() { override val isolatedProcess = true }
