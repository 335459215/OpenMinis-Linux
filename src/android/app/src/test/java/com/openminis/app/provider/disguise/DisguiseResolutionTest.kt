package com.openminis.app.provider.disguise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 请求层契约：App 级渠道绑定 > 服务商实例开关；绑定为空回落实例开关；
 * module hop 不读 App 级伪装。
 */
class DisguiseResolutionTest {

    @Test
    fun `module hop does not consult app disguise or the instance switch`() {
        assertNull(
            DisguiseResolution.resolveClientId(
                channelId = "module",
                providerTypeName = "openAI",
                instanceSwitchOn = true,
                appIdentityEnabled = false,
                configured = { error("module hops must not consult app disguise") },
            ),
        )
    }

    @Test
    fun `empty binding falls back to the instance switch`() {
        assertNull(DisguiseResolution.resolveClientId("api", "openAI", false, configured = { null }))
        assertEquals("codex-cli", DisguiseResolution.resolveClientId("api", "openAI", true, configured = { null }))
        assertEquals("claude-code", DisguiseResolution.resolveClientId("api", "anthropic", true, configured = { null }))
        assertEquals("gemini-cli", DisguiseResolution.resolveClientId("api", "gemini", true, configured = { null }))
        assertEquals("grok-cli", DisguiseResolution.resolveClientId("api", "xAI", true, configured = { null }))
        assertEquals("kimi-code-cli", DisguiseResolution.resolveClientId("api", "kimiCode", true, configured = { null }))
        assertNull(DisguiseResolution.resolveClientId("api", "gateway", true, configured = { null }))
    }

    @Test
    fun `app binding wins over the instance switch`() {
        assertEquals(
            "gemini-cli",
            DisguiseResolution.resolveClientId("api", "gemini", false, configured = { "gemini-cli" }),
        )
        // 显式绑定压过开关：xAI 渠道绑了 Codex CLI 就走 Codex，不再用实例开关里的 Grok。
        assertEquals(
            "codex-cli",
            DisguiseResolution.resolveClientId("api", "xAI", true, configured = { "codex-cli" }),
        )
    }

    @Test
    fun `incompatible binding is ignored and does not fall back to the switch`() {
        assertNull(DisguiseResolution.resolveClientId("api", "anthropic", true, configured = { "codex-cli" }))
    }

    @Test
    fun `blank channel never reads a binding`() {
        assertNull(
            DisguiseResolution.resolveClientId("", "openAI", false, configured = { error("blank channel must not be looked up") }),
        )
    }
}
