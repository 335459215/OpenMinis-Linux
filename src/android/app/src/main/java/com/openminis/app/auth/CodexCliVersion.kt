package com.openminis.app.auth

import android.content.Context
import android.content.SharedPreferences

/**
 * [T-codex-cli-version] Codex CLI 指纹版本号。
 *
 * 中转站（codex_cli_only / new-api / sub2api）按 `x-codex-app-version` 判定
 * 官方客户端，版本太旧会被拒。与 [ClaudeCliVersion] 同一套机制：启动时读
 * 缓存、24h 内最多从 npm dist-tags 拉一次；网络失败保持上次值/兜底值；
 * 只允许往上走，缓存里的旧值不会让指纹倒退。
 */
object CodexCliVersion {
    private const val PREFS = "codex_cli_version"
    private const val KEY_VERSION = "version"
    private const val KEY_FETCHED_AT = "fetched_at"
    private const val REFRESH_INTERVAL_MS = 24L * 60L * 60L * 1000L
    private const val REGISTRY_URL = "https://registry.npmjs.org/@openai%2Fcodex"
    private val VERSION_RE = Regex("""^\d+(\.\d+){1,3}$""")

    /** 本构建的兜底版本；npm 拉到更新值后会覆盖。 */
    const val FALLBACK = "0.179.0"

    @Volatile private var cached: String? = null
    @Volatile private var lastFetchAt: Long = 0L

    fun init(context: Context) {
        val p = prefs(context)
        val stored = p.getString(KEY_VERSION, null)
        lastFetchAt = p.getLong(KEY_FETCHED_AT, 0L)
        cached = if (stored != null && isValid(stored)) maxOf(stored, FALLBACK) else FALLBACK
    }

    /** 当前指纹版本（未 init 时返回兜底值）。 */
    fun version(): String = cached ?: FALLBACK

    /** 24h 内最多刷新一次；任何失败保持当前值。 */
    fun refreshIfStale(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastFetchAt < REFRESH_INTERVAL_MS) return
        val latest = runCatching { fetchLatest() }.getOrNull() ?: return
        if (!isValid(latest)) return
        val next = maxOf(latest, cached ?: FALLBACK)
        cached = next
        lastFetchAt = now
        prefs(context).edit().putString(KEY_VERSION, next).putLong(KEY_FETCHED_AT, now).apply()
    }

    private fun fetchLatest(): String? {
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val req = okhttp3.Request.Builder().url(REGISTRY_URL).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            return org.json.JSONObject(body).optJSONObject("dist-tags")?.optString("latest")
        }
    }

    private fun isValid(v: String) = VERSION_RE.matches(v)

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
