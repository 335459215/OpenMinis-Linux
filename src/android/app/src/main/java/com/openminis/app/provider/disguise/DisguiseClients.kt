package com.openminis.app.provider.disguise

import com.openminis.app.provider.openai.CodexFingerprint

/**
 * [T-client-disguise-app-level] 可伪装的客户端清单。
 *
 * 「客户端伪装」板块的多选项、每个渠道的伪装下拉、请求层的决议全部来自这里，
 * 是 UI 与请求层共用的唯一真相源。新增一个可伪装客户端 = 在 [ALL] 里加一项
 * + 在对应 provider 的出站头构造里读 [id]。
 *
 * 每个条目只描述「这个客户端长什么样」，不描述「怎么改请求」—— 后者属于
 * 各 provider 的实现（OpenAI 走 Codex 头，Anthropic 走 Claude Code 头，
 * Gemini / xAI / Kimi Code 走 [com.openminis.app.provider.cli.CliClientFingerprints]）。
 */
data class DisguiseClient(
    val id: String,
    val displayName: String,
    /** 一句说明，UI 里做副标题，讲清它冒充的是哪个官方客户端。 */
    val subtitle: String,
    /** 该客户端适用的 provider 家族，用来过滤渠道列表。 */
    val family: Family,
) {
    enum class Family {
        /** OpenAI 兼容（含所有 sub2api / new-api / one-api 中转；xAI 也兼容）。 */
        OPENAI,
        /** Anthropic 兼容（Claude Code 系中转）。 */
        ANTHROPIC,
        /** Google Gemini（Gemini CLI）。 */
        GEMINI,
        /** xAI Grok（Grok CLI）。 */
        XAI,
        /** Kimi Code（Kimi Code CLI）。 */
        KIMI,
        /** 任意 provider 都能套的通用身份。 */
        ANY,
    }
}

object DisguiseClients {

    val CODEX_CLI = DisguiseClient(
        id = "codex-cli",
        displayName = "Codex CLI",
        subtitle = "codex-tui · official CLI",
        family = DisguiseClient.Family.OPENAI,
    )

    /** [T-disguise-gpt-codex-cli-only] GPT 只保留 Codex CLI；旧 "codex-desktop" 绑定在 canonicalId 归并到 CLI。 */

    val CLAUDE_CODE = DisguiseClient(
        id = "claude-code",
        displayName = "Claude Code",
        subtitle = "claude-cli · Anthropic official CLI",
        family = DisguiseClient.Family.ANTHROPIC,
    )

    /** [T-cli-fingerprint-all-providers] 各常规提供商的官方 CLI 指纹。 */

    val GEMINI_CLI = DisguiseClient(
        id = "gemini-cli",
        displayName = "Gemini CLI",
        subtitle = "gemini-cli · Google official CLI",
        family = DisguiseClient.Family.GEMINI,
    )

    val GROK_CLI = DisguiseClient(
        id = "grok-cli",
        displayName = "Grok CLI",
        subtitle = "grok-cli · xAI official CLI",
        family = DisguiseClient.Family.XAI,
    )

    val KIMI_CODE_CLI = DisguiseClient(
        id = "kimi-code-cli",
        displayName = "Kimi Code CLI",
        subtitle = "kimi-code-cli · Moonshot official CLI",
        family = DisguiseClient.Family.KIMI,
    )

    /** 下拉 / 开关按这个顺序展示。 */
    val ALL: List<DisguiseClient> = listOf(
        CODEX_CLI,
        CLAUDE_CODE,
        GEMINI_CLI,
        GROK_CLI,
        KIMI_CODE_CLI,
    )

    /** 旧 CLI 配置归并到当前 CLI；移除或未知身份不再接受，也不能恢复绑定。 */
    fun canonicalId(id: String?): String? = when (id) {
        "codex-cli-rs", "codex-desktop" -> CODEX_CLI.id
        else -> ALL.firstOrNull { it.id == id }?.id
    }

    fun byId(id: String?): DisguiseClient? = ALL.firstOrNull { it.id == canonicalId(id) }

    /** 右抽屉 / 渠道下拉里能绑给该客户端的渠道家族。 */
    fun familyOf(id: String?): DisguiseClient.Family =
        byId(id)?.family ?: DisguiseClient.Family.ANY

    /**
     * 把 [DisguiseClient] 映射到 Codex 画像。非 Codex 客户端返回 null ——
     * OpenAI 路径只认 Codex 画像，别的一律不改头。
     */
    fun codexProfileFor(clientId: String?): CodexFingerprint.Profile? = when (canonicalId(clientId)) {
        CODEX_CLI.id -> CodexFingerprint.CLI_MACOS_ARM64
        else -> null
    }

    /** 客户端家族 ↔ provider 类型集合。用 `providerType.name` 字符串比较（新枚举值不会让这里编译失败）。 */
    fun familyAllowsProviderType(family: DisguiseClient.Family, providerTypeName: String?): Boolean = when (family) {
        DisguiseClient.Family.ANY -> true
        DisguiseClient.Family.OPENAI -> providerTypeName in OPENAI_FAMILY_PROVIDER_TYPES
        DisguiseClient.Family.ANTHROPIC -> providerTypeName == "anthropic"
        DisguiseClient.Family.GEMINI -> providerTypeName == "gemini"
        DisguiseClient.Family.XAI -> providerTypeName == "xAI"
        DisguiseClient.Family.KIMI -> providerTypeName == "kimiCode"
    }

    /**
     * 该 provider 类型自己的官方 CLI 客户端 —— 服务商详情 / 添加页里的「官方 CLI
     * 指纹」开关打开时套用的那一套。没有对应指纹实现的类型返回 null。
     */
    fun officialClientForProvider(providerTypeName: String?): DisguiseClient? = when (providerTypeName) {
        "openAI", "openAIResponses", "openRouter" -> CODEX_CLI
        "anthropic" -> CLAUDE_CODE
        "gemini" -> GEMINI_CLI
        "xAI" -> GROK_CLI
        "kimiCode" -> KIMI_CODE_CLI
        else -> null
    }

    /** 该渠道可选的伪装客户端（按 [ALL] 顺序；gateway 等无指纹家族返回空）。 */
    fun clientsForProvider(providerTypeName: String?): List<DisguiseClient> =
        ALL.filter { familyAllowsProviderType(it.family, providerTypeName) }

    /** 绑定是否适用于该 provider 类型（UI 过滤 + 请求层校验共用）。 */
    fun appliesToProvider(clientId: String?, providerTypeName: String?): Boolean {
        val client = byId(clientId) ?: return false
        return familyAllowsProviderType(client.family, providerTypeName)
    }

    /**
     * 客户端 id → [com.openminis.app.provider.cli.CliClientFingerprints] 的 kind
     * （gemini / xai / kimi）。Codex CLI 与 Claude Code 有各自实现路径，返回 null。
     */
    fun cliKindFor(clientId: String?): String? = when (canonicalId(clientId)) {
        GEMINI_CLI.id -> "gemini"
        GROK_CLI.id -> "xai"
        KIMI_CODE_CLI.id -> "kimi"
        else -> null
    }

    private val OPENAI_FAMILY_PROVIDER_TYPES = setOf(
        "openAI",
        "openAIResponses",
        "openRouter",
        "xAI",
    )
}
