package com.openminis.app.mcp.server

import com.openminis.app.mcp.server.tools.McpToolDeps
import com.openminis.app.mcp.server.tools.McpToolSpec
import com.openminis.app.mcp.server.tools.UiArgs
import com.openminis.app.mcp.server.tools.buildUiWaitCommand
import com.openminis.app.mcp.server.tools.uiTools
import com.openminis.app.security.AuditEntry
import com.openminis.app.security.AuditChainVerification
import com.openminis.app.security.Capability
import com.openminis.app.security.Decision
import com.openminis.app.security.GateCommand
import com.openminis.app.security.PermissionMode
import com.openminis.app.security.PermissionProfile
import com.openminis.app.security.Reversibility
import com.openminis.app.security.RiskLevel
import com.openminis.app.security.SecurityGate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM contract of the built-in MCP `ui_*` tools: argument validation,
 * wait-command shaping and the `ui_wait` / `ui_dialog` / `ui_extract` surface.
 *
 * Nothing here runs `executeInGuest`: every handler test either fails
 * validation before the gate, or stops at a denying fake gate so the assembled
 * guest command can be inspected through [FakeGate.lastCommand] without
 * touching the PRoot sandbox.
 */
class McpServerToolsUiTest {

    /**
     * Gate that records the assembled guest script and then always denies, so
     * the handler can never reach `executeInGuest` from this test.
     */
    private class FakeGate : SecurityGate {
        var classifyCalls = 0
        var lastToolName: String? = null
        var lastCommand: String? = null
        override fun setPermissionMode(mode: PermissionMode) {}
        override fun getPermissionMode(): PermissionMode = PermissionMode.ALLOW_ALL
        override fun classify(toolName: String, toolArgs: String): GateCommand {
            classifyCalls++
            lastToolName = toolName
            lastCommand = JSONObject(toolArgs).optString("command")
            return GateCommand(toolName, toolArgs, Capability.PROCESS, Reversibility.REVERSIBLE, "fake")
        }
        override fun classifyRisk(command: String): RiskLevel = RiskLevel.NORMAL
        override fun decide(cmd: GateCommand, mode: PermissionMode): Decision =
            Decision.Denied("denied in test")
        override fun preview(cmd: GateCommand): String = "fake preview"
        override fun audit(cmd: GateCommand, decision: Decision, result: String?) {}
        override fun getAuditTrail(): List<AuditEntry> = emptyList()
        override fun setAuthorityProfile(profile: PermissionProfile?) {}
        override fun verifyAuditChain(): AuditChainVerification = AuditChainVerification(ok = true)
    }

    private fun deps(gate: SecurityGate): McpToolDeps =
        McpToolDeps(null, gate) { PermissionMode.ALLOW_ALL }

    private fun specs(gate: SecurityGate): List<McpToolSpec> = uiTools(deps(gate))

    private fun spec(name: String, gate: SecurityGate): McpToolSpec =
        specs(gate).firstOrNull { it.name == name } ?: error("missing tool '$name'")

    private fun call(name: String, args: JSONObject, gate: SecurityGate): McpServerCore.CallResult =
        spec(name, gate).handler(args)

    private fun textOf(result: McpServerCore.CallResult): String =
        result.content.optJSONObject(0)?.optString("text").orEmpty()

    // -- registry ------------------------------------------------------------

    @Test
    fun `uiTools exposes the five ui tools in order`() {
        assertEquals(
            listOf("ui_read", "ui_action", "ui_wait", "ui_dialog", "ui_extract"),
            specs(FakeGate()).map { it.name },
        )
    }

    @Test
    fun `uiTools all ship an object schema and a description`() {
        specs(FakeGate()).forEach { s ->
            assertEquals("object", s.schema.optString("type"))
            assertTrue("${s.name} has no description", s.description.isNotBlank())
        }
    }

    @Test
    fun `dispatcher exposes seventeen tools including ui_wait ui_dialog ui_extract`() {
        val context: android.content.Context? = null
        val dispatcher = McpToolDispatcher(context, FakeGate(), { PermissionMode.ALLOW_ALL })
        val listed = dispatcher.listTools()
        assertEquals(17, listed.length())
        val names = (0 until listed.length()).map { listed.getJSONObject(it).optString("name") }
        listOf("ui_read", "ui_action", "ui_wait", "ui_dialog", "ui_extract").forEach { name ->
            assertTrue("$name missing from listTools", name in names)
        }
    }

    // -- node_id validation --------------------------------------------------

    @Test
    fun `validateNodeId accepts hex and generic ids`() {
        assertNull(UiArgs.validateNodeId("a1b2c3"))
        assertNull(UiArgs.validateNodeId("12AB"))
        assertNull(UiArgs.validateNodeId("node_1-ok"))
        assertNull(UiArgs.validateNodeId("0"))
    }

    @Test
    fun `validateNodeId rejects traversal spaces and shell metacharacters`() {
        assertNotNull(UiArgs.validateNodeId("../../etc"))
        assertNotNull(UiArgs.validateNodeId("12 34"))
        assertNotNull(UiArgs.validateNodeId("node;rm -rf"))
        assertNotNull(UiArgs.validateNodeId("node.1"))
        assertNotNull(UiArgs.validateNodeId("'"))
        assertNotNull(UiArgs.validateNodeId(""))
        assertNotNull(UiArgs.validateNodeId("a".repeat(33)))
    }

    @Test
    fun `ui_action tap with invalid node_id is rejected before the gate`() {
        val gate = FakeGate()
        val r = call(
            "ui_action",
            JSONObject().put("action", "tap").put("node_id", "../../etc"),
            gate,
        )
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("invalid 'node_id'"))
        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_action tap with a space in node_id is rejected before the gate`() {
        val gate = FakeGate()
        val r = call(
            "ui_action",
            JSONObject().put("action", "tap").put("node_id", "12 34"),
            gate,
        )
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("invalid 'node_id'"))
        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_action long_press with invalid node_id is rejected before the gate`() {
        val gate = FakeGate()
        val r = call(
            "ui_action",
            JSONObject().put("action", "long_press").put("node_id", "../x"),
            gate,
        )
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("invalid 'node_id'"))
        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_action tap accepts a valid node_id from ui_read`() {
        val gate = FakeGate()
        val r = call(
            "ui_action",
            JSONObject().put("action", "tap").put("node_id", "a1b2c3"),
            gate,
        )
        // Stopped at the denying gate: the command is recorded, never executed.
        assertEquals(McpServerCore.ErrorCode.GATE_DENIED, r.errorCode)
        assertEquals("ui_action", gate.lastToolName)
        val cmd = gate.lastCommand.orEmpty()
        assertTrue(cmd, cmd.contains("android-a11y-cli tap node 'a1b2c3'"))
        assertTrue(cmd, cmd.contains("--strict-observation"))
        // Shell-escaped node id is single-quoted and there is no stray --long.
        assertFalse(cmd, cmd.contains("--long"))
    }

    @Test
    fun `ui_action long_press with node_id appends the long flag`() {
        val gate = FakeGate()
        call(
            "ui_action",
            JSONObject().put("action", "long_press").put("node_id", "a1b2c3"),
            gate,
        )
        val cmd = gate.lastCommand.orEmpty()
        assertTrue(cmd, cmd.contains("android-a11y-cli tap node 'a1b2c3'"))
        assertTrue(cmd, cmd.contains("--long"))
    }

    // -- observation_id validation -------------------------------------------

    @Test
    fun `validateObservationId accepts obs prefixed ids`() {
        assertNull(UiArgs.validateObservationId("obs-1"))
        assertNull(UiArgs.validateObservationId("obs-aBc-123"))
    }

    @Test
    fun `validateObservationId rejects empty bad prefix and metacharacters`() {
        assertNotNull(UiArgs.validateObservationId(""))
        assertNotNull(UiArgs.validateObservationId("obs-"))
        assertNotNull(UiArgs.validateObservationId("observation-1"))
        assertNotNull(UiArgs.validateObservationId("obs-1 2"))
        assertNotNull(UiArgs.validateObservationId("obs-../../etc"))
        assertNotNull(UiArgs.validateObservationId("obs-1;rm"))
        assertNotNull(UiArgs.validateObservationId("obs-1'"))
    }

    @Test
    fun `ui_action tap with invalid observation_id is rejected before the gate`() {
        val gate = FakeGate()
        val r = call(
            "ui_action",
            JSONObject()
                .put("action", "tap")
                .put("node_id", "a1b2c3")
                .put("observation_id", "../../etc"),
            gate,
        )
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("invalid 'observation_id'"))
        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_action tap builds the node command with a valid observation_id`() {
        val gate = FakeGate()
        call(
            "ui_action",
            JSONObject()
                .put("action", "tap")
                .put("node_id", "a1b2c3")
                .put("observation_id", "obs-1"),
            gate,
        )
        val cmd = gate.lastCommand.orEmpty()
        assertTrue(cmd, cmd.contains("android-a11y-cli tap node 'a1b2c3'"))
        assertTrue(cmd, cmd.contains("--observation 'obs-1'"))
        assertTrue(cmd, cmd.contains("--strict-observation"))
    }

    // -- package name / open_app ---------------------------------------------

    @Test
    fun `validatePackageName accepts dotted android package names`() {
        assertNull(UiArgs.validatePackageName("com.example.app"))
        assertNull(UiArgs.validatePackageName("com.openminis.app"))
        assertNull(UiArgs.validatePackageName("com.example.app2"))
    }

    @Test
    fun `validatePackageName rejects empty single segment and shell metacharacters`() {
        assertNotNull(UiArgs.validatePackageName(""))
        assertNotNull(UiArgs.validatePackageName("singleword"))
        assertNotNull(UiArgs.validatePackageName("com..app"))
        assertNotNull(UiArgs.validatePackageName("com.example.app;rm -rf /"))
        assertNotNull(UiArgs.validatePackageName("com.example app"))
        assertNotNull(UiArgs.validatePackageName("1com.example.app"))
        assertNotNull(UiArgs.validatePackageName("../../etc"))
    }

    @Test
    fun `ui_action open_app rejects an invalid package name before the gate`() {
        val gate = FakeGate()
        val r = call(
            "ui_action",
            JSONObject().put("action", "open_app").put("package_name", "com.example.app;rm -rf"),
            gate,
        )
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("invalid 'package_name'"))
        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_action open_app rejects a missing package name before the gate`() {
        val gate = FakeGate()
        val r = call("ui_action", JSONObject().put("action", "open_app"), gate)
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("invalid 'package_name'"))
        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_action open_app builds the shizuku to su fallback script`() {
        val gate = FakeGate()
        call(
            "ui_action",
            JSONObject().put("action", "open_app").put("package_name", "com.example.app"),
            gate,
        )
        val cmd = gate.lastCommand.orEmpty()
        assertTrue(cmd, cmd.contains("PKG='com.example.app'"))
        assertTrue(cmd, cmd.contains("android-shizuku-cli launch"))
        assertTrue(cmd, cmd.contains("android-su exec monkey -p"))
    }

    @Test
    fun `ui_action open_url builds a shell-escaped open command`() {
        val gate = FakeGate()
        call(
            "ui_action",
            JSONObject().put("action", "open_url").put("url", "https://example.com/a b"),
            gate,
        )
        val cmd = gate.lastCommand.orEmpty()
        assertTrue(cmd, cmd.contains("android-open 'https://example.com/a b'"))
    }

    // -- ui_wait timeout clamping --------------------------------------------

    @Test
    fun `wait timeout defaults and caps are 10000 and 30000`() {
        assertEquals(10_000, UiArgs.DEFAULT_WAIT_TIMEOUT_MS)
        assertEquals(30_000, UiArgs.MAX_WAIT_TIMEOUT_MS)
    }

    @Test
    fun `clampWaitTimeoutMs keeps in-range values and caps at 30000`() {
        assertEquals(10_000, UiArgs.clampWaitTimeoutMs(10_000))
        assertEquals(1, UiArgs.clampWaitTimeoutMs(1))
        assertEquals(30_000, UiArgs.clampWaitTimeoutMs(30_000))
        assertEquals(30_000, UiArgs.clampWaitTimeoutMs(30_001))
        assertEquals(30_000, UiArgs.clampWaitTimeoutMs(Int.MAX_VALUE))
    }

    @Test
    fun `clampWaitTimeoutMs floors zero and negative values at 1`() {
        assertEquals(1, UiArgs.clampWaitTimeoutMs(0))
        assertEquals(1, UiArgs.clampWaitTimeoutMs(-1))
        assertEquals(1, UiArgs.clampWaitTimeoutMs(-99_999))
    }

    // -- buildUiWaitCommand --------------------------------------------------

    @Test
    fun `buildUiWaitCommand defaults appear mode and timeout 10000`() {
        val (cmd, err) = buildUiWaitCommand(JSONObject().put("text", "OK"))
        assertNull(err)
        assertNotNull(cmd)
        val c = cmd.orEmpty()
        assertTrue(c, c.startsWith("android-a11y-cli wait appear"))
        assertTrue(c, c.contains("--text 'OK'"))
        assertTrue(c, c.contains("--timeout 10000"))
        assertTrue(c, c.contains("--compact"))
    }

    @Test
    fun `buildUiWaitCommand caps an oversized timeout at 30000`() {
        val (cmd, err) = buildUiWaitCommand(
            JSONObject().put("mode", "appear").put("text", "OK").put("timeout_ms", 999_999),
        )
        assertNull(err)
        assertNotNull(cmd)
        assertTrue(cmd.orEmpty(), cmd.orEmpty().contains("--timeout 30000"))
    }

    @Test
    fun `buildUiWaitCommand floors zero and negative timeouts at 1`() {
        val (zero, errZero) = buildUiWaitCommand(
            JSONObject().put("text", "OK").put("timeout_ms", 0),
        )
        assertNull(errZero)
        assertNotNull(zero)
        assertTrue(zero.orEmpty(), zero.orEmpty().contains("--timeout 1"))

        val (neg, errNeg) = buildUiWaitCommand(
            JSONObject().put("text", "OK").put("timeout_ms", -5),
        )
        assertNull(errNeg)
        assertNotNull(neg)
        assertTrue(neg.orEmpty(), neg.orEmpty().contains("--timeout 1"))
    }

    @Test
    fun `buildUiWaitCommand accepts a numeric string timeout`() {
        val (cmd, err) = buildUiWaitCommand(
            JSONObject().put("text", "OK").put("timeout_ms", "2500"),
        )
        assertNull(err)
        assertNotNull(cmd)
        assertTrue(cmd.orEmpty(), cmd.orEmpty().contains("--timeout 2500"))
    }

    @Test
    fun `buildUiWaitCommand rejects a non-integer timeout`() {
        val (cmd, err) = buildUiWaitCommand(
            JSONObject().put("text", "OK").put("timeout_ms", "soon"),
        )
        assertNull(cmd)
        assertNotNull(err)
    }

    @Test
    fun `buildUiWaitCommand rejects an unknown mode`() {
        val (cmd, err) = buildUiWaitCommand(JSONObject().put("mode", "bogus").put("text", "OK"))
        assertNull(cmd)
        assertNotNull(err)
        assertTrue(err.orEmpty(), err.orEmpty().contains("invalid mode 'bogus'"))
    }

    @Test
    fun `buildUiWaitCommand rejects appear mode without any selector`() {
        val (cmd, err) = buildUiWaitCommand(JSONObject())
        assertNull(cmd)
        assertNotNull(err)
        val e = err.orEmpty()
        assertTrue(
            e,
            e.contains("requires at least one of text, text_contains, resource_id, class_name"),
        )
    }

    @Test
    fun `buildUiWaitCommand rejects disappear mode without any selector`() {
        val (cmd, err) = buildUiWaitCommand(JSONObject().put("mode", "disappear"))
        assertNull(cmd)
        assertNotNull(err)
        assertTrue(err.orEmpty(), err.orEmpty().contains("ui_wait disappear requires at least one of"))
    }

    @Test
    fun `buildUiWaitCommand treats whitespace selectors as absent`() {
        val (cmd, err) = buildUiWaitCommand(JSONObject().put("text", "   "))
        assertNull(cmd)
        assertNotNull(err)
    }

    @Test
    fun `buildUiWaitCommand allows stable mode without a selector`() {
        val (cmd, err) = buildUiWaitCommand(JSONObject().put("mode", "stable"))
        assertNull(err)
        assertEquals("android-a11y-cli wait stable --timeout 10000 --compact", cmd)
    }

    @Test
    fun `buildUiWaitCommand emits every selector flag`() {
        val (cmd, err) = buildUiWaitCommand(
            JSONObject()
                .put("mode", "appear")
                .put("text", "Login")
                .put("text_contains", "Log")
                .put("resource_id", "com.example:id/btn")
                .put("class_name", "android.widget.Button")
                .put("timeout_ms", 5000),
        )
        assertNull(err)
        assertNotNull(cmd)
        val c = cmd.orEmpty()
        assertTrue(c, c.contains("--text 'Login'"))
        assertTrue(c, c.contains("--text-contains 'Log'"))
        assertTrue(c, c.contains("--id 'com.example:id/btn'"))
        assertTrue(c, c.contains("--class 'android.widget.Button'"))
        assertTrue(c, c.contains("--timeout 5000"))
        assertTrue(c, c.contains("--compact"))
    }

    @Test
    fun `ui_wait handler rejects appear mode with no selector before the gate`() {
        val gate = FakeGate()
        val r = call("ui_wait", JSONObject().put("mode", "appear"), gate)
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("Error: "))
        assertTrue(textOf(r), textOf(r).contains("requires at least one of"))
        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_wait handler reaches the gate with a valid selector`() {
        val gate = FakeGate()
        val r = call(
            "ui_wait",
            JSONObject().put("mode", "appear").put("text_contains", "Done").put("timeout_ms", 5000),
            gate,
        )
        assertEquals(McpServerCore.ErrorCode.GATE_DENIED, r.errorCode)
        assertEquals("ui_wait", gate.lastToolName)
        val cmd = gate.lastCommand.orEmpty()
        assertTrue(cmd, cmd.contains("android-a11y-cli wait appear --text-contains 'Done' --timeout 5000"))
    }

    // -- ui_dialog / ui_extract validation ----------------------------------

    @Test
    fun `ui_dialog rejects an unknown mode before the gate`() {
        val gate = FakeGate()
        val r = call("ui_dialog", JSONObject().put("mode", "bogus"), gate)
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("invalid mode 'bogus'"))
        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_dialog defaults to detect mode`() {
        val gate = FakeGate()
        val r = call("ui_dialog", JSONObject(), gate)
        assertEquals(McpServerCore.ErrorCode.GATE_DENIED, r.errorCode)
        assertEquals("ui_dialog", gate.lastToolName)
        assertTrue(gate.lastCommand.orEmpty(), gate.lastCommand.orEmpty().contains("android-a11y-cli dialog detect --compact"))
    }

    @Test
    fun `ui_dialog dismiss builds the dismiss command`() {
        val gate = FakeGate()
        call("ui_dialog", JSONObject().put("mode", "dismiss"), gate)
        val cmd = gate.lastCommand.orEmpty()
        assertTrue(cmd, cmd.contains("android-a11y-cli dialog dismiss --compact"))
    }

    @Test
    fun `ui_extract rejects an unknown mode before the gate`() {
        val gate = FakeGate()
        val r = call("ui_extract", JSONObject().put("mode", "bogus"), gate)
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("invalid mode 'bogus'"))
        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_extract rejects an invalid node_id before the gate`() {
        val gate = FakeGate()
        val r = call("ui_extract", JSONObject().put("node_id", "../../etc"), gate)
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("invalid 'node_id'"))
        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_extract defaults to text mode and passes node for a valid node_id`() {
        val gate = FakeGate()
        val r = call("ui_extract", JSONObject().put("node_id", "a1b2c3"), gate)
        assertEquals(McpServerCore.ErrorCode.GATE_DENIED, r.errorCode)
        assertEquals("ui_extract", gate.lastToolName)
        val cmd = gate.lastCommand.orEmpty()
        assertTrue(cmd, cmd.contains("android-a11y-cli extract text"))
        assertTrue(cmd, cmd.contains("--node 'a1b2c3'"))
        assertTrue(cmd, cmd.contains("--compact"))
    }

    // -- ui_action baseline validation ---------------------------------------

    @Test
    fun `ui_action rejects a missing or unknown action before the gate`() {
        val gate = FakeGate()
        val missing = call("ui_action", JSONObject(), gate)
        assertTrue(missing.isError)
        assertTrue(textOf(missing), textOf(missing).contains("'action' is required"))

        val unknown = call("ui_action", JSONObject().put("action", "fly"), gate)
        assertTrue(unknown.isError)
        assertTrue(textOf(unknown), textOf(unknown).contains("unknown action 'fly'"))

        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_action tap with coordinates still builds the xy command`() {
        val gate = FakeGate()
        call(
            "ui_action",
            JSONObject().put("action", "tap").put("x", 100).put("y", 200),
            gate,
        )
        val cmd = gate.lastCommand.orEmpty()
        assertTrue(cmd, cmd.contains("android-a11y-cli tap xy '100' '200'"))
    }

    @Test
    fun `ui_action swipe rejects a missing coordinate before the gate`() {
        val gate = FakeGate()
        val r = call(
            "ui_action",
            JSONObject().put("action", "swipe").put("x", 1).put("y", 2).put("x2", 3),
            gate,
        )
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("missing 'y2'"))
        assertEquals(0, gate.classifyCalls)
    }

    @Test
    fun `ui_action scroll rejects an unknown direction before the gate`() {
        val gate = FakeGate()
        val r = call("ui_action", JSONObject().put("action", "scroll").put("direction", "sideways"), gate)
        assertTrue(r.isError)
        assertTrue(textOf(r), textOf(r).contains("invalid direction 'sideways'"))
        assertEquals(0, gate.classifyCalls)
    }
}
