package com.openminis.app.a2a.channels

import android.content.Context
import org.json.JSONObject
import com.openminis.app.a2a.A2aGateway
import java.io.File

object A2aBundledCatalog {
    fun load(context: Context): List<A2aChannel> {
        val installed = readInstalledPackMetadata(File(A2aGateway.dataDir(context), "plugins")).toMutableMap()
        val packs = context.assets.list("a2a/packs").orEmpty().sorted().map { pack ->
            val raw = context.assets.open("a2a/packs/$pack/pack.json").bufferedReader().use { it.readText() }
            val manifest = org.json.JSONObject(raw)
            val hooks = if (context.assets.list("a2a/packs/$pack").orEmpty().contains("native-login.json")) {
                context.assets.open("a2a/packs/$pack/native-login.json").bufferedReader().use { parseLoginAdapters(JSONObject(it.readText())) }
            } else emptyMap()
            val id = manifest.getString("id")
            val current = installed.remove(id)
            if (current == null) A2aPackMetadata(id, manifest.getString("version"), manifest, hooks, true)
            else current.copy(adapters = if (!current.hooksDeclared && current.version == manifest.optString("version")) hooks else current.adapters)
        } + installed.values
        return packs.flatMap { pack ->
            val manifest = pack.manifest
            val providers = manifest.optJSONArray("providers") ?: org.json.JSONArray()
            (0 until providers.length()).mapNotNull { index ->
                val row = providers.optJSONObject(index) ?: return@mapNotNull null
                val id = row.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                if (!row.optBoolean("default_enabled", true)) return@mapNotNull null
                A2aChannel(id, row.optString("label", id), manifest.optString("provider_category", "agent"), loginAdapter = pack.adapters[id])
            }
        }.distinctBy { it.id }
    }
}

internal fun parseLoginAdapters(root: JSONObject): Map<String, A2aLoginAdapter> {
    val sourceCommit = root.optString("sourceCommit")
    require(sourceCommit.matches(Regex("[0-9a-f]{40}"))) { "Channel hook source revision is missing" }
    val rows = root.optJSONObject("channels") ?: return emptyMap()
    return rows.keys().asSequence().associateWith { id ->
        val row = rows.getJSONObject(id)
        val official = row.optJSONObject("official")
        val capture = official?.optJSONObject("capture")
        val sms = row.optJSONObject("sms")
        val channelRevision = row.optString("sourceCommit", sourceCommit)
        require(channelRevision.matches(Regex("[0-9a-f]{40}"))) { "Invalid module hook source revision" }
        A2aLoginAdapter(channelRevision, row.getString("sourcePath"), sms?.let {
            val path = it.getString("path")
            require(path.startsWith("/api/session/login/") && !path.contains("..") && path.endsWith("sms")) { "Invalid module SMS hook" }
            A2aSmsAdapter(path, it.getString("ticketKey"), it.optJSONObject("fields").stringMap(), it.optString("phonePattern", ".{1,64}"),
                it.optString("codePattern", ".{1,32}"), it.strings("captchaUrlPath"), it.strings("captchaHosts").toSet())
        }, official?.let {
            A2aOfficialAdapter(it.optString("directImportUrl").takeIf { value -> value.isNotBlank() }, it.strings("allowedHosts").toSet(),
                it.optString("callbackScheme").takeIf { value -> value.isNotBlank() }, capture?.let { rule ->
                    A2aSessionCaptureRule(rule.strings("domains").toSet(), rule.strings("requiredAnyCookieNames").toSet(), rule.strings("cookieNames").toSet(),
                        rule.strings("excludedCookieNames").toSet(), rule.strings("excludedCookiePrefixes").toSet(),
                        A2aCaptureEncoding.valueOf(rule.optString("encoding", "COOKIE_HEADER")), rule.optJSONObject("cookieFields").stringMap(),
                        rule.objects("storageFields").map { field -> A2aStorageField(field.getString("origin"), field.getString("key"), field.getString("payloadField"), field.optString("jsonValueField").takeIf { value -> value.isNotBlank() }) },
                        rule.optString("importPayloadField").takeIf { value -> value.isNotBlank() }, rule.optBoolean("importObject"), rule.optLong("stableMillis", 4_000),
                        rule.objects("cookieClaims").map { claim -> A2aCookieClaim(claim.getString("cookieName"), claim.getString("claim"), claim.getString("expected")) })
                }, it.optString("userAgent").takeIf { value -> value.isNotBlank() }, it.optBoolean("allowLoopback"),
                if (it.has("methodIndex")) it.optLong("methodIndex") else null)
        }, row.optBoolean("credentialFallbackAllowed", false), row.optJSONObject("manual")?.let { manual ->
            A2aLoginMethod(-1, "manual", manual.getString("label"), manual.objects("prompts").map { prompt ->
                A2aLoginPrompt(prompt.getString("key"), prompt.getString("label"), prompt.optBoolean("secret", true), prompt.optBoolean("optional"), prompt.optString("placeholder"))
            })
        })
    }
}

private fun JSONObject?.stringMap(): Map<String, String> = this?.let { row -> row.keys().asSequence().associateWith { row.getString(it) } }.orEmpty()
