package com.openminis.app.routing

import com.openminis.app.a2a.channels.*
import org.junit.Assert.*
import org.junit.Test

class ModuleTargetCatalogTest {
    private fun snapshot() = A2aChannelSnapshot(
        channels = listOf(A2aChannel("A", "A"), A2aChannel("B", "B")),
        accounts = listOf(A2aAccount("a-on", "A", "A"), A2aAccount("a-off", "A", "disabled", enabled = false),
            A2aAccount("b-on", "B", "B")),
        models = listOf(A2aChannelModel("A", "wire", "A", supportsTools = true),
            A2aChannelModel("B", "wire", "B", supportsTools = false)))

    @Test fun `channel aliases reference wire targets and disabled accounts are excluded`() {
        val mappings = listOf(A2aModelMapping("A", "public", "wire"), A2aModelMapping("B", "public", "wire"))
        val targets = ModuleTargetCatalog.targets(snapshot(), mappings)
        assertEquals(listOf("public", "public"), targets.map { it.publicName })
        assertEquals(listOf("A", "B"), targets.map { it.ref.channelId })
        assertEquals(listOf("wire", "wire"), targets.map { it.ref.remoteModel })
        assertEquals(listOf("a-on"), targets.first().candidateSnapshot!!.map { it.accountId })
        assertEquals(listOf(true, false), targets.map { it.supportsTools })
    }

    @Test fun `disabled mapping cannot be bypassed using its raw model name`() {
        val targets = ModuleTargetCatalog.targets(snapshot(), listOf(A2aModelMapping("A", "public", "wire", enabled = false)))
        assertEquals(listOf("B"), targets.map { it.ref.channelId })
    }

    @Test fun `same channel public name conflicts are rejected while cross channel reuse is valid`() {
        val current = snapshot().copy(models = snapshot().models + A2aChannelModel("A", "other-wire", "other"))
        val mappings = listOf(A2aModelMapping("A", "same", "wire"), A2aModelMapping("A", "same", "other-wire"))
        try { ModuleTargetCatalog.targets(current, mappings); fail("expected channel-local name conflict") }
        catch (_: IllegalArgumentException) {}
    }
}
