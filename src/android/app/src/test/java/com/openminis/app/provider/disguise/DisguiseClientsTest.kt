package com.openminis.app.provider.disguise

import com.openminis.app.provider.openai.CodexFingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class DisguiseClientsTest {
    @Test
    fun `available clients are the five official CLIs in display order`() {
        assertEquals(
            listOf("codex-cli", "claude-code", "gemini-cli", "grok-cli", "kimi-code-cli"),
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
    fun `legacy desktop collapses onto CLI while Claude never becomes Codex`() {
        assertSame(CodexFingerprint.CLI_MACOS_ARM64, DisguiseClients.codexProfileFor("codex-cli"))
        assertSame(CodexFingerprint.CLI_MACOS_ARM64, DisguiseClients.codexProfileFor("codex-desktop"))
        assertSame(DisguiseClients.CODEX_CLI, DisguiseClients.byId("codex-desktop"))
        assertSame(DisguiseClients.CLAUDE_CODE, DisguiseClients.byId("claude-code"))
        assertEquals(DisguiseClient.Family.ANTHROPIC, DisguiseClients.familyOf("claude-code"))
        assertNull(DisguiseClients.codexProfileFor("claude-code"))
    }

    @Test
    fun `each provider family maps to its own official CLI`() {
        assertSame(DisguiseClients.CODEX_CLI, DisguiseClients.officialClientForProvider("openAI"))
        assertSame(DisguiseClients.CODEX_CLI, DisguiseClients.officialClientForProvider("openAIResponses"))
        assertSame(DisguiseClients.CODEX_CLI, DisguiseClients.officialClientForProvider("openRouter"))
        assertSame(DisguiseClients.CLAUDE_CODE, DisguiseClients.officialClientForProvider("anthropic"))
        assertSame(DisguiseClients.GEMINI_CLI, DisguiseClients.officialClientForProvider("gemini"))
        assertSame(DisguiseClients.GROK_CLI, DisguiseClients.officialClientForProvider("xAI"))
        assertSame(DisguiseClients.KIMI_CODE_CLI, DisguiseClients.officialClientForProvider("kimiCode"))
        assertNull(DisguiseClients.officialClientForProvider("gateway"))
        assertNull(DisguiseClients.officialClientForProvider(null))
    }

    @Test
    fun `channel dropdown candidates follow the provider family`() {
        assertEquals(listOf("codex-cli"), DisguiseClients.clientsForProvider("openAI").map { it.id })
        assertEquals(listOf("claude-code"), DisguiseClients.clientsForProvider("anthropic").map { it.id })
        assertEquals(listOf("gemini-cli"), DisguiseClients.clientsForProvider("gemini").map { it.id })
        assertEquals(listOf("codex-cli", "grok-cli"), DisguiseClients.clientsForProvider("xAI").map { it.id })
        assertEquals(listOf("kimi-code-cli"), DisguiseClients.clientsForProvider("kimiCode").map { it.id })
        assertEquals(emptyList<String>(), DisguiseClients.clientsForProvider("gateway").map { it.id })
    }

    @Test
    fun `CLI kind mapping covers the CliClientFingerprints-backed clients only`() {
        assertEquals("gemini", DisguiseClients.cliKindFor("gemini-cli"))
        assertEquals("xai", DisguiseClients.cliKindFor("grok-cli"))
        assertEquals("kimi", DisguiseClients.cliKindFor("kimi-code-cli"))
        assertNull(DisguiseClients.cliKindFor("codex-cli"))
        assertNull(DisguiseClients.cliKindFor("claude-code"))
        assertNull(DisguiseClients.cliKindFor(null))
    }
}
