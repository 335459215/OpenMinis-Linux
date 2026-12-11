package com.openminis.app.a2a.channels

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal class A2aOfficialLoginController(
    private val client: A2aChannelClient,
    private val channel: suspend (String) -> A2aChannel,
    private val changed: () -> Unit,
) {
    private class Pending(val spec: A2aOfficialLoginSpec, val state: String?, val adapter: A2aOfficialAdapter) {
        val deadline = System.nanoTime() + 300_000_000_000L
        val operation = Mutex()
        val completion = CompletableDeferred<A2aActionResult>()
        @Volatile var submitted = false
    }
    private val pending = ConcurrentHashMap<String, Pending>()
    private val startLock = Mutex()

    suspend fun begin(channelId: String, methodIndex: Long?): A2aOfficialLoginSpec = withTimeout(60_000) {
        startLock.withLock {
            val adapter = channel(channelId).loginAdapter?.official
                ?: throw UnsupportedOperationException("Module has no verified native login adapter")
            for ((id, flow) in pending.entries.toList()) {
                if (flow.spec.channelId == channelId || System.nanoTime() >= flow.deadline) cancel(flow.spec.channelId, id)
            }
            check(pending.size < 8) { "Too many active login flows" }
            val direct = adapter.directImportUrl
            val started = if (direct != null) JSONObject() else client.send("POST", "/api/session/login/start",
                JSONObject().put("provider", channelId).apply {
                    (methodIndex ?: adapter.defaultMethodIndex)?.let { require(it >= 0); put("methodIndex", it); put("inputs", JSONObject()) }
                })
            val state = if (direct != null) null else started.optString("state", started.optString("flow")).takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Module returned no login flow")
            try {
                val url = direct ?: started.optString("authUrl", started.optString("url"))
                val hosts = (started.strings("allowedHosts").toSet() + adapter.allowedHosts).map { it.lowercase() }.toSet()
                val initial = URI(url)
                val allowLoopback = adapter.allowLoopback || hosts.any { it == "127.0.0.1" || it == "localhost" }
                val allowed = hosts + setOfNotNull(initial.host?.lowercase())
                require(validNavigation(initial, allowed, allowLoopback)) { "Module login URL is outside its declared official hosts" }
                require(adapter.capture == null || adapter.capture.domains.isNotEmpty()) { "Missing module capture scope" }
                val completion = when {
                    adapter.capture != null -> A2aLoginCompletion.COOKIE_IMPORT
                    started.optLong("pollIntervalMs", 0) > 0 -> A2aLoginCompletion.SERVER_SESSION
                    else -> A2aLoginCompletion.CALLBACK_URL
                }
                val spec = A2aOfficialLoginSpec(channelId, UUID.randomUUID().toString(), url, allowed, completion,
                    adapter.callbackScheme, adapter.capture, adapter.userAgent, allowLoopback, started.optBoolean("externalBrowser"))
                pending[spec.id] = Pending(spec, state, adapter)
                spec
            } catch (error: Exception) {
                if (state != null) cleanup(state)
                throw error
            }
        }
    }

    suspend fun await(channelId: String, id: String): A2aActionResult {
        val flow = owned(channelId, id)
        var complete = false
        try {
            val result = withTimeout(300_000) {
                if (flow.state == null) flow.completion.await() else {
                    while (true) {
                        owned(channelId, id)
                        val response = client.get("/api/session/login/wait?state=${encoded(flow.state)}")
                        if (response.optBoolean("done")) {
                            check(!response.hasNonemptyError()) { "Module login failed" }
                            return@withTimeout A2aActionResult(true, "Account connected")
                        }
                        delay(1_000)
                    }
                    @Suppress("UNREACHABLE_CODE") A2aActionResult(false, "Login pending")
                }
            }
            // A canceled/replaced flow cannot publish a late successful completion.
            check(pending.remove(id, flow)) { "Login flow was canceled" }
            complete = true
            if (flow.state != null) changed()
            return result
        } finally { if (!complete) cancel(channelId, id) }
    }

    suspend fun callback(channelId: String, id: String, url: String): A2aActionResult {
        val flow = owned(channelId, id)
        require(flow.spec.completionCondition != A2aLoginCompletion.COOKIE_IMPORT) { "This module requires a typed captured session" }
        val uri = try { URI(url) } catch (_: Exception) { throw IllegalArgumentException("Invalid login callback") }
        val scheme = flow.spec.callbackScheme
        require((scheme != null && uri.scheme?.equals(scheme, true) == true) || validNavigation(uri, flow.spec.allowedHosts, flow.spec.allowLoopback)) { "Callback is outside this module login scope" }
        return submit(flow, url)
    }

    suspend fun captured(channelId: String, id: String, session: A2aCapturedSession): A2aActionResult {
        val flow = owned(channelId, id)
        val rule = flow.spec.captureRule ?: throw IllegalArgumentException("This module did not request session capture")
        val payload = encode(rule, session)
        if (flow.state != null) return submit(flow, payload)
        return flow.operation.withLock {
            owned(channelId, id)
            check(!flow.submitted) { "Captured session was already submitted" }
            flow.submitted = true
            val body = if (rule.importObject) JSONObject(payload) else JSONObject().put(rule.importPayloadField ?: "credential", payload)
            client.send("POST", "/api/accounts", body.put("provider", channelId))
            val result = A2aActionResult(true, "Account connected")
            flow.completion.complete(result)
            changed()
            result
        }
    }

    suspend fun cancel(channelId: String, id: String) {
        val flow = pending[id] ?: return
        require(flow.spec.channelId == channelId) { "Login flow belongs to another channel" }
        if (!pending.remove(id, flow)) return
        flow.completion.cancel()
        flow.state?.let { cleanup(it) }
    }

    private fun owned(channelId: String, id: String): Pending {
        val flow = pending[id] ?: throw IllegalArgumentException("Login flow is expired or canceled")
        require(flow.spec.channelId == channelId) { "Login flow belongs to another channel" }
        check(System.nanoTime() < flow.deadline) { "Login flow expired" }
        return flow
    }
    private suspend fun submit(flow: Pending, value: String): A2aActionResult = flow.operation.withLock {
        owned(flow.spec.channelId, flow.spec.id)
        val state = flow.state ?: throw IllegalArgumentException("No module callback flow")
        check(!flow.submitted) { "Login callback was already submitted" }
        require(value.length <= 65_536) { "Captured session is too large" }
        flow.submitted = true
        client.send("POST", "/api/session/login/callback", JSONObject().put("state", state).put("callbackUrl", value))
        A2aActionResult(true, "Login verification submitted")
    }
    private suspend fun cleanup(state: String) = withContext(NonCancellable) {
        withTimeoutOrNull(2_000) { runCatching { client.send("POST", "/api/session/login/cancel", JSONObject().put("state", state)) } }
        Unit
    }

    private fun encode(rule: A2aSessionCaptureRule, session: A2aCapturedSession): String {
        require(session.cookies.size <= 256 && session.storage.size <= 16) { "Captured session is too large" }
        require(session.cookies.all { cookie -> rule.domains.any { domain -> belongs(cookie.domain.trimStart('.').lowercase(), domain.lowercase()) } }) { "Captured cookie is outside the module scope" }
        val cookies = session.cookies.filter { cookie ->
            (rule.cookieNames.isEmpty() || cookie.name in rule.cookieNames) && cookie.name !in rule.excludedCookieNames &&
                rule.excludedCookiePrefixes.none { cookie.name.startsWith(it) }
        }.distinctBy { it.name }
        require(cookies.all { it.name.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && it.value.length <= 32_768 && it.value.none { char -> char == '\r' || char == '\n' || char == ';' } }) { "Invalid captured cookie" }
        require(rule.requiredAnyCookieNames.isEmpty() || cookies.any { it.name in rule.requiredAnyCookieNames && it.value.isNotBlank() }) { "Official login is not complete" }
        require(captureClaimsMatch(rule, cookies)) { "Official account login is not complete" }
        val header = cookies.joinToString("; ") { "${it.name}=${it.value}" }
        val result = when (rule.encoding) {
            A2aCaptureEncoding.COOKIE_HEADER -> header
            A2aCaptureEncoding.COOKIE_JAR_JSON -> JSONObject().put("cookies", JSONArray(cookies.map {
                JSONObject().put("name", it.name).put("value", it.value).put("domain", it.domain).put("path", "/")
            })).toString()
            A2aCaptureEncoding.FIELDS_JSON -> JSONObject().apply {
                for ((field, name) in rule.cookieFields) cookies.firstOrNull { it.name == name }?.let { put(field, it.value) }
                for (field in rule.storageFields) {
                    val raw = session.storage[field.origin + "\n" + field.key] ?: throw IllegalArgumentException("Official login token is missing")
                    require(raw.length <= 32_768) { "Captured login token is too large" }
                    val value = if (field.jsonValueField != null) runCatching { JSONObject(raw).getString(field.jsonValueField) }.getOrElse {
                        runCatching { org.json.JSONTokener(raw).nextValue() as? String }.getOrNull() ?: raw
                    } else raw
                    require(value.isNotBlank() && value.none { it == '\r' || it == '\n' }) { "Invalid captured login token" }
                    put(field.payloadField, value)
                }
                if (rule.storageFields.isNotEmpty()) {
                    put("cookie", header)
                    session.userAgent?.let { require(it.length <= 512 && it.none { char -> char == '\r' || char == '\n' }); put("userAgent", it) }
                }
            }.toString()
        }
        require(result.length <= 65_536) { "Captured session is too large" }
        return result
    }

    private fun validNavigation(uri: URI, hosts: Set<String>, allowLoopback: Boolean): Boolean {
        val host = uri.host?.lowercase() ?: return false
        if (!uri.userInfo.isNullOrEmpty()) return false
        if (uri.scheme == "http") return allowLoopback && host in setOf("127.0.0.1", "localhost")
        return uri.scheme == "https" && (uri.port == -1 || uri.port == 443) && hosts.any { belongs(host, it) }
    }
    private fun belongs(host: String, domain: String): Boolean = host == domain || host.endsWith(".$domain")
}
