package com.openminis.app.auth

/**
 * [T-cli-fingerprint-all-providers] Gemini CLI 的官方客户端请求头。
 *
 * 指纹来源：@google/gemini-cli 的 User-Agent 模板
 *   `GeminiCLI/<version>/<model> (<platform>; <arch>; <surface>)`
 * 与 google-genai SDK 的 `x-goog-api-client: gl-node/<nodeVersion>`。
 * 平台用 android，surface 用 terminal（CLI 非 IDE 时 SDK 的默认值）。
 */
object GeminiCliHeaders {

    /** Android 上模拟 linux-arm64 运行环境：node 24 是 Gemini CLI engines>=20 的现代运行时。 */
    private const val GL_NODE_VERSION = "24.0.0"

    /** x-goog-api-client 里 SDK 版本固定值与 google-genai 1.30.0 对齐。 */
    fun headers(version: String, model: String, customUserAgent: String?): List<Pair<String, String>> {
        val modelPart = model.ifBlank { "gemini-2.5-pro" }
        val ua = "GeminiCLI/$version/$modelPart (android; arm64; terminal)"
        val out = ArrayList<Pair<String, String>>(2)
        out += "User-Agent" to (customUserAgent?.trim()?.ifEmpty { null } ?: ua)
        out += "x-goog-api-client" to "gl-node/$GL_NODE_VERSION"
        return out
    }
}

/**
 * [T-cli-fingerprint-all-providers] xAI Grok CLI 的官方客户端请求头。
 *
 * 指纹来源：@xai-official/grok 原生 CLI 的
 *   User-Agent: `grok-cli/<version>`
 *   X-XAI-Token-Auth: `xai-grok-cli`
 *   x-grok-client-version: `<version>`
 *   x-grok-client-mode: `cli`
 *   x-grok-client-identifier: `xai-grok-cli`
 */
object XaiGrokCliHeaders {

    fun headers(version: String, customUserAgent: String?): List<Pair<String, String>> = listOf(
        "User-Agent" to (customUserAgent?.trim()?.ifEmpty { null } ?: "grok-cli/$version"),
        "X-XAI-Token-Auth" to "xai-grok-cli",
        "x-grok-client-version" to version,
        "x-grok-client-mode" to "cli",
        "x-grok-client-identifier" to "xai-grok-cli",
    )
}

/**
 * [T-cli-fingerprint-all-providers] Kimi Code CLI 的官方客户端请求头。
 *
 * 指纹来源：@moonshot-ai/kimi-code 的 createKimiDefaultHeaders：
 *   User-Agent: `kimi-code-cli/<version>`
 *   X-Msh-Platform: `kimi_code_cli`
 *   X-Msh-Version: `<version>`
 *   X-Msh-Os-Version / X-Msh-Device-Model / X-Msh-Device-Name / X-Msh-Device-Id：
 *   Kimi CLI 从宿主环境读取的设备标识。Android 上用可复现常量（设备机型不随本机变化，
 *   避免把本机指纹带给中转站；中转站只认「有没有这一组头 + 版本」）。
 */
object KimiCodeCliHeaders {

    private const val PLATFORM = "kimi_code_cli"
    private const val DEVICE_ID = "00000000-0000-4000-8000-000000000001"
    private const val OS_VERSION = "Android 14"

    fun headers(version: String, customUserAgent: String?): List<Pair<String, String>> = listOf(
        "User-Agent" to (customUserAgent?.trim()?.ifEmpty { null } ?: "kimi-code-cli/$version"),
        "X-Msh-Platform" to PLATFORM,
        "X-Msh-Version" to version,
        "X-Msh-Device-Name" to "kimi-code",
        "X-Msh-Device-Model" to "android",
        "X-Msh-Os-Version" to OS_VERSION,
        "X-Msh-Device-Id" to DEVICE_ID,
    )
}
