package com.openminis.app.provider.cli

import android.content.Context
import android.content.SharedPreferences
import com.openminis.app.auth.GeminiCliHeaders
import com.openminis.app.auth.KimiCodeCliHeaders
import com.openminis.app.auth.XaiGrokCliHeaders
import okhttp3.Request

/**
 * [T-cli-fingerprint-all-providers] 常规提供商各自的「官方 CLI 客户端指纹」。
 *
 * 每个常规提供商在出站请求上带自己官方命令行的 User-Agent / 厂商头，
 * 让只放行官方 CLI 的中转站按普通订阅流量处理：
 *   - OpenAI      → Codex CLI（既有 CodexFingerprint 路径，不在此处改）
 *   - Anthropic   → Claude Code（既有 ClaudeCliMimicryHeaders，由 AnthropicProvider 应用）
 *   - Google      → Gemini CLI（本文件：User-Agent + x-goog-api-client）
 *   - xAI         → Grok CLI（本文件：User-Agent + x-grok-client-* 头）
 *   - Kimi Code   → Kimi Code CLI（本文件：User-Agent + X-Msh-* 设备头）
 *
 * 每个实例的开关复用 [com.openminis.app.data.model.ProviderInstance.codexClientFingerprint]
 * 这一列（不改库结构）。只有开关打开、且调用方把 [applyKind] 作为
 * 最后一步头写入时才生效；未开启的实例出站字节不变。
 */
object CliClientFingerprints {

    /** providerType.name（[ProviderType]）→ 该提供商对应的官方 CLI 指纹种类。 */
    fun kindFor(providerTypeName: String?): String? = when (providerTypeName) {
        "gemini" -> "gemini"
        "xAI" -> "xai"
        "kimiCode" -> "kimi"
        else -> null
    }

    /** 该 providerType 是否有「本对象负责」的 CLI 指纹（OpenAI / Anthropic 走各自既有路径）。 */
    fun handles(providerTypeName: String?): Boolean = kindFor(providerTypeName) != null

    /**
     * [T-cli-fingerprint-all-providers] 给「走 OpenAIProvider 的 xAI / Kimi Code 实例」
     * 写入对应官方 CLI 指纹：靠 [SamplingIdentity.providerTypeOf] 拿家族标签
     * （ProviderFactory 构造时已 bind），所以不用改 OpenAIProvider 的字段。
     */
    fun applyForProvider(
        builder: Request.Builder,
        provider: com.openminis.app.provider.LLMProvider,
        modelId: String,
        customUserAgent: String?,
    ): Boolean {
        val kind = kindFor(com.openminis.app.provider.SamplingIdentity.providerTypeOf(provider)) ?: return false
        return applyKind(builder, kind, modelId, customUserAgent)
    }

    /**
     * 给 builder 写入该 provider 家族的官方 CLI 指纹。
     *
     * - gemini：User-Agent `GeminiCLI/<ver>/<model> (android; arm64; terminal)` +
     *   `x-goog-api-client: gl-node/<nodeVersion>`。
     * - xai：User-Agent `grok-cli/<ver>` + `x-grok-client-version` / `-mode` / `-identifier`。
     * - kimi：User-Agent `kimi-code-cli/<ver>` + `X-Msh-Platform` / `X-Msh-Version` 等设备头。
     *
     * 用户显式配置的自定义 User-Agent 优先级最高：传了 customUserAgent 就不覆盖 UA。
     */
    fun applyKind(
        builder: Request.Builder,
        kind: String,
        modelId: String,
        customUserAgent: String? = null,
    ): Boolean = when (kind) {
        "gemini" -> {
            for ((name, value) in GeminiCliHeaders.headers(
                version = CliFingerprintVersions.version("gemini"),
                model = modelId,
                customUserAgent = customUserAgent,
            )) builder.header(name, value)
            true
        }
        "xai" -> {
            for ((name, value) in XaiGrokCliHeaders.headers(
                version = CliFingerprintVersions.version("xai"),
                customUserAgent = customUserAgent,
            )) builder.header(name, value)
            true
        }
        "kimi" -> {
            for ((name, value) in KimiCodeCliHeaders.headers(
                version = CliFingerprintVersions.version("kimi"),
                customUserAgent = customUserAgent,
            )) builder.header(name, value)
            true
        }
        else -> false
    }
}

/**
 * [T-cli-fingerprint-all-providers] Gemini / Grok / Kimi Code CLI 的指纹版本号。
 *
 * 与 [com.openminis.app.auth.CodexCliVersion] / [com.openminis.app.auth.ClaudeCliVersion]
 * 同一套策略：启动时读缓存、24h 内最多从 npm dist-tags 拉一次、失败保留旧值、
 * 版本只升不降。版本号是官方 CLI 指纹头里的一部分（UA / X-Msh-Version 等），
 * 中转站按它判新旧。
 */
object CliFingerprintVersions {

    private const val PREFS = "cli_fingerprint_versions"
    private const val REFRESH_INTERVAL_MS = 24L * 60L * 60L * 1000L
    private val VERSION_RE = Regex("""^\d+(\.\d+){1,3}$""")

    private data class Spec(val packagePath: String, val fallback: String)

    private val SPECS: Map<String, Spec> = mapOf(
        // @google/gemini-cli — 官方 Gemini CLI
        "gemini" to Spec("@google%2Fgemini-cli", "0.74.1"),
        // @xai-official/grok — 官方 Grok CLI（原生二进制包）
        "xai" to Spec("@xai-official%2Fgrok", "1.0.116"),
        // @moonshot-ai/kimi-code — 官方 Kimi Code CLI
        "kimi" to Spec("@moonshot-ai%2Fkimi-code", "2.10.1"),
    )

    @Volatile private var cached: Map<String, String> = emptyMap()
    @Volatile private var lastFetchAt: Long = 0L

    fun init(context: Context) {
        val p = prefs(context)
        lastFetchAt = p.getLong("fetched_at", 0L)
        cached = SPECS.mapValues { (key, spec) ->
            val stored = p.getString(key, null)
            if (stored != null && isValid(stored)) maxOf(stored, spec.fallback) else spec.fallback
        }
    }

    /** 当前指纹版本（未 init 时返回兜底值）。 */
    fun version(kind: String): String =
        cached[kind] ?: SPECS[kind]?.fallback ?: "0"

    /** 24h 内最多刷新一次；任何失败保持当前值。 */
    fun refreshIfStale(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastFetchAt < REFRESH_INTERVAL_MS) return
        val latest = runCatching { fetchLatest() }.getOrNull() ?: return
        if (latest.isEmpty()) return
        val next = SPECS.mapValues { (key, spec) ->
            val remote = latest[key]
            val prev = cached[key] ?: spec.fallback
            if (remote != null && isValid(remote)) maxOf(remote, prev) else prev
        }
        cached = next
        lastFetchAt = now
        val edit = prefs(context).edit().putLong("fetched_at", now)
        for ((key, value) in next) edit.putString(key, value)
        edit.apply()
    }

    private fun fetchLatest(): Map<String, String>? {
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val out = HashMap<String, String>()
        for ((key, spec) in SPECS) {
            runCatching {
                val url = "https://registry.npmjs.org/${spec.packagePath}"
                val req = okhttp3.Request.Builder().url(url).build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val v = org.json.JSONObject(resp.body?.string() ?: return@use)
                            .optJSONObject("dist-tags")?.optString("latest")
                        if (!v.isNullOrEmpty()) out[key] = v
                    }
                }
            }
        }
        return out.ifEmpty { null }
    }

    private fun isValid(v: String) = VERSION_RE.matches(v)

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
