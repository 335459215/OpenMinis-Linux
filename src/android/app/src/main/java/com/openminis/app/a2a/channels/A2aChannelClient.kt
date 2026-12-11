package com.openminis.app.a2a.channels

import android.content.Context
import com.openminis.app.a2a.A2aGateway
import com.openminis.app.a2a.A2aPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

fun interface A2aChannelTransport {
    suspend fun request(method: String, path: String, body: JSONObject?): JSONObject
}

class A2aChannelException(val status: Int, message: String) : Exception(message)

class A2aChannelClient(private val transport: A2aChannelTransport) {
    suspend fun snapshotData(): List<JSONObject> = coroutineScope {
        listOf("/api/session", "/api/models/manage", "/api/plugins", "/api/checkin-center")
            .map { path -> async { get(path) } }.map { it.await() }
    }
    internal suspend fun get(path: String): JSONObject = transport.request("GET", path, null)
    internal suspend fun send(method: String, path: String, body: JSONObject = JSONObject()): JSONObject = transport.request(method, path, body)

    companion object {
        fun create(context: Context): A2aChannelClient = A2aChannelClient(LocalA2aTransport(context.applicationContext))
    }
}

/** A private in-memory localhost session; no WebView, exported key, or remote credential service. */
private class LocalA2aTransport(private val context: Context) : A2aChannelTransport {
    private val auth = Mutex()
    private val base = "http://127.0.0.1:${A2aGateway.PORT}"
    @Volatile private var authenticated = false
    private val jar = object : CookieJar {
        private var cookies: List<Cookie> = emptyList()
        @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) { this.cookies = cookies.toList() }
        @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> =
            cookies.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) }
    }
    private val http = OkHttpClient.Builder().cookieJar(jar).retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false).connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS).build()

    override suspend fun request(method: String, path: String, body: JSONObject?): JSONObject {
        require(path.startsWith("/api/") && !path.contains("..") && !path.contains('#')) { "Invalid local API path" }
        withContext(Dispatchers.IO) {
            check(A2aPrefs.gatewayWanted(context)) { "Local channel service is stopped" }
            if (!A2aGateway.isRunningFast()) A2aGateway.ensureStarted(context).getOrThrow()
        }
        login()
        try { return execute(method, path, body) }
        catch (error: A2aChannelException) {
            if (error.status != 401) throw error
            // An auth rejection occurs before mutation dispatch. Only this rejection is replayable.
            login(force = true)
            return execute(method, path, body)
        }
    }

    private suspend fun login(force: Boolean = false) = auth.withLock {
        if (authenticated && !force) return@withLock
        authenticated = false
        execute("POST", "/api/panel/login", JSONObject().put("username", A2aPrefs.PANEL_ADMIN_USER)
            .put("password", A2aPrefs.panelAdminPassword(context)))
        authenticated = true
    }

    private suspend fun execute(method: String, path: String, body: JSONObject?): JSONObject {
        val request = Request.Builder().url(base + path).header("Accept", "application/json")
            .method(method, if (method == "GET" || method == "HEAD") null else (body ?: JSONObject()).toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        return http.newCall(request).awaitA2aJson()
    }
}

/** Keep cancellation registered through the entire bounded body read, not only the headers. */
internal suspend fun Call.awaitA2aJson(): JSONObject = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(IOException("Local channel connection failed"))
        }
        override fun onResponse(call: Call, response: Response) {
            try {
                val parsed = response.use {
                    if (!it.isSuccessful) throw A2aChannelException(it.code, "Local channel request failed (HTTP ${it.code})")
                    val source = it.body?.source() ?: throw A2aChannelException(it.code, "Missing local response")
                    val limit = 4L * 1024 * 1024
                    if (source.request(limit + 1) && source.buffer.size > limit) throw A2aChannelException(413, "Local response is too large")
                    val objectValue = try { JSONObject(source.readUtf8()) } catch (_: Exception) {
                        throw A2aChannelException(502, "Invalid local channel response")
                    }
                    if (!objectValue.optBoolean("success", true) || objectValue.hasNonemptyError())
                        throw A2aChannelException(400, "Local channel rejected the operation")
                    objectValue.optJSONObject("data") ?: objectValue
                }
                if (continuation.isActive) continuation.resume(parsed)
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resumeWithException(
                    if (error is A2aChannelException) error else IOException("Local channel response failed"))
            }
        }
    })
}
