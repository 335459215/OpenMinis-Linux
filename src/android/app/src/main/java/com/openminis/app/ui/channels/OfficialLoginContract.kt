package com.openminis.app.ui.channels

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.openminis.app.a2a.channels.*
import org.json.JSONArray
import org.json.JSONObject

/** Private component transport. Never log its JSON, URLs, callbacks or captured values. */
internal object OfficialLoginContract {
    const val SPEC = "channel_login_spec"
    const val CALLBACK = "channel_login_callback"
    const val CAPTURED = "channel_login_captured"
    const val FLOW_ID = "channel_login_id"
    fun intent(context: Context, spec: A2aOfficialLoginSpec) = Intent(context, ChannelOfficialLoginActivity::class.java)
        .putExtra(SPEC, encode(spec).toString())

    fun allowed(url: String, spec: A2aOfficialLoginSpec): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (uri.userInfo != null) return false
        if (scheme == "http" && spec.allowLoopback && host in setOf("127.0.0.1", "localhost", "[::1]", "::1")) return true
        return scheme == "https" && spec.allowedHosts.any { it.equals(host, true) }
    }

    fun callback(url: String, spec: A2aOfficialLoginSpec): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val scheme = spec.callbackScheme?.takeIf { it.isNotBlank() } ?: return false
        if (scheme.lowercase() in setOf("javascript", "file", "content", "data", "intent", "about", "blob")) return false
        if (!uri.scheme.equals(scheme, true)) return false
        return if (scheme.equals("http", true) || scheme.equals("https", true)) {
            spec.allowLoopback && uri.host in setOf("127.0.0.1", "localhost", "::1", "[::1]")
        } else true
    }

    fun captureSourceAllowed(domain: String, spec: A2aOfficialLoginSpec): Boolean {
        val rule = spec.captureRule ?: return false
        if (domain !in rule.domains) return false
        val host = domain.removePrefix(".").lowercase()
        if (!Regex("^[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?$").matches(host)) return false
        return spec.allowedHosts.any { allowed -> host == allowed || host.endsWith(".$allowed") || allowed.endsWith(".$host") }
    }

    fun encode(spec: A2aOfficialLoginSpec): JSONObject = JSONObject().apply {
        put("channelId", spec.channelId); put("id", spec.id); put("url", spec.loginUrl)
        put("hosts", JSONArray(spec.allowedHosts.toList())); put("completion", spec.completionCondition.name)
        put("callback", spec.callbackScheme); put("ua", spec.userAgent)
        put("loopback", spec.allowLoopback); put("external", spec.externalBrowser)
        spec.captureRule?.let { rule -> put("capture", JSONObject().apply {
            put("domains", JSONArray(rule.domains.toList())); put("required", JSONArray(rule.requiredAnyCookieNames.toList()))
            put("names", JSONArray(rule.cookieNames.toList())); put("excluded", JSONArray(rule.excludedCookieNames.toList()))
            put("prefixes", JSONArray(rule.excludedCookiePrefixes.toList())); put("encoding", rule.encoding.name)
            put("cookieFields", JSONObject(rule.cookieFields)); put("stable", rule.stableMillis)
            put("claims", JSONArray().apply { rule.cookieClaims.forEach { item -> put(JSONObject().apply {
                put("cookie", item.cookieName); put("claim", item.claim); put("expected", item.expected)
            }) } })
            put("payload", rule.importPayloadField); put("object", rule.importObject)
            put("storage", JSONArray().apply { rule.storageFields.forEach { item -> put(JSONObject().apply {
                put("origin", item.origin); put("key", item.key); put("payload", item.payloadField); put("jsonField", item.jsonValueField)
            }) } })
        }) }
    }

    fun decode(raw: String): A2aOfficialLoginSpec {
        val data = JSONObject(raw)
        val capture = data.optJSONObject("capture")?.let { rule -> A2aSessionCaptureRule(
            domains = rule.strings("domains"), requiredAnyCookieNames = rule.strings("required"), cookieNames = rule.strings("names"),
            excludedCookieNames = rule.strings("excluded"), excludedCookiePrefixes = rule.strings("prefixes"),
            encoding = A2aCaptureEncoding.valueOf(rule.getString("encoding")), cookieFields = rule.optJSONObject("cookieFields").stringMap(),
            storageFields = rule.optJSONArray("storage").objects().map { A2aStorageField(it.getString("origin"), it.getString("key"), it.getString("payload"), it.nullable("jsonField")) },
            importPayloadField = rule.nullable("payload"), importObject = rule.optBoolean("object"), stableMillis = rule.optLong("stable", 4000),
            cookieClaims = rule.optJSONArray("claims").objects().map { A2aCookieClaim(it.getString("cookie"), it.getString("claim"), it.getString("expected")) },
        ) }
        return A2aOfficialLoginSpec(data.getString("channelId"), data.getString("id"), data.getString("url"), data.strings("hosts"),
            A2aLoginCompletion.valueOf(data.getString("completion")), data.nullable("callback"), capture, data.nullable("ua"), data.optBoolean("loopback"), data.optBoolean("external"))
    }

    fun encodeCapture(session: A2aCapturedSession) = JSONObject().apply {
        put("cookies", JSONArray().apply { session.cookies.forEach { item -> put(JSONObject().apply {
            put("domain", item.domain); put("name", item.name); put("value", item.value)
        }) } }); put("storage", JSONObject(session.storage)); put("ua", session.userAgent)
    }.toString()

    fun decodeCapture(raw: String): A2aCapturedSession {
        val data = JSONObject(raw)
        return A2aCapturedSession(data.optJSONArray("cookies").objects().map { A2aCapturedCookie(it.getString("domain"), it.getString("name"), it.getString("value")) }, data.optJSONObject("storage").stringMap(), data.nullable("ua"))
    }

    private fun JSONObject.nullable(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
    private fun JSONObject.strings(key: String): Set<String> = optJSONArray(key)?.let { array -> (0 until array.length()).map { array.getString(it) }.toSet() }.orEmpty()
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject?.stringMap(): Map<String, String> = if (this == null) emptyMap() else keys().asSequence().associateWith { getString(it) }
}
