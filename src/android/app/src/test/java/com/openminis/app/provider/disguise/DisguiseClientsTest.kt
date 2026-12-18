package com.openminis.app.provider.disguise

import com.openminis.app.provider.openai.CodexFingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class DisguiseClientsTest {
    @Test
    fun `available clients are Codex CLI and Claude Code in display order`() {
        assertEquals(
            listOf("codex-cli", "claude-code"),
            DisguiseClients.ALL.map { it.id },
        )
    }

    @Test
    fun `legacy CLI resolves to the canonical CLI without a separate option`() {
        assertEquals("codex-cli", DisguiseClients.canonicalId("codex-cli-rs"))
        assertSame(DisguiseClients.CODEX_CLI, DisguiseClients.byId("codex-cli-rs"))
        assertEquals(DisguiseClient.Family.OPENAI, DisguiseClients.familyOf("codex-cli-rs"))
        assertSame(CodexFingerprint.CLI_MACOS_ARM64, DisguiseClients.codexProfileFor("codex-cli-rs"))
    }

    @Test
    fun `removed and unknown clients cannot resolve or acquire a Codex profile`() {
        for (id in listOf("opencode", "unknown", "", null)) {
            assertNull(DisguiseClients.canonicalId(id))
            assertNull(DisguiseClients.byId(id))
            assertNull(DisguiseClients.codexProfileFor(id))
        }
    }

    @Test
    fun `CLI and Desktop retain distinct profiles while Claude never becomes Codex`() {
        assertSame(CodexFingerprint.CLI_MACOS_ARM64, DisguiseClients.codexProfileFor("codex-cli"))
        assertNull(DisguiseClients.codexProfileFor("codex-desktop"))
        assertSame(DisguiseClients.CODEX_CLI, DisguiseClients.byId("codex-desktop"))
        assertSame(DisguiseClients.CLAUDE_CODE, DisguiseClients.byId("claude-code"))
        assertEquals(DisguiseClient.Family.ANTHROPIC, DisguiseClients.familyOf("claude-code"))
        assertNull(DisguiseClients.codexProfileFor("claude-code"))
    }
}
