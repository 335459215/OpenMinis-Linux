package com.openminis.app.mcp.server.tools

import com.openminis.app.mcp.server.McpServerCore
import org.json.JSONArray
import org.json.JSONObject

/**
 * [T-mcp-refactor] ui_read / ui_action / ui_wait / ui_dialog / ui_extract —
 * accessibility-driven device control. Commands are assembled with
 * validateCoord + shellEscape and executed in the guest (android-a11y-cli
 * lives in the rootfs, not on the host), gated exactly like shell_exec.
 */
internal fun uiTools(deps: McpToolDeps): List<McpToolSpec> = listOf(
    McpToolSpec(
        name = "ui_read",
        description = McpToolSchemas.uiRead,
        schema = JSONObject().apply {
            put("type", "object")
            put("properties", JSONObject())
        },
        handler = { uiRead(deps) },
    ),
    McpToolSpec(
        name = "ui_action",
        description = McpToolSchemas.uiAction,
        schema = JSONObject().apply {
            put("type", "object")
            put("properties", JSONObject().apply {
                put("action", JSONObject().apply {
                    put("type", "string")
                    put("description", "tap|long_press|type|swipe|scroll|back|open_app|open_url")
                })
                put("x", JSONObject().put("type", "integer"))
                put("y", JSONObject().put("type", "integer"))
                put("x2", JSONObject().put("type", "integer"))
                put("y2", JSONObject().put("type", "integer"))
                put("text", JSONObject().put("type", "string"))
                put("direction", JSONObject().put("type", "string"))
                put("package_name", JSONObject().put("type", "string"))
                put("url", JSONObject().put("type", "string"))
                put("node_id", JSONObject().apply {
                    put("type", "string")
                    put("description", "Node id from ui_read; with tap/long_press it targets that node instead of x/y.")
                })
                put("observation_id", JSONObject().apply {
                    put("type", "string")
                    put("description", "Observation id from the ui_read that produced node_id (obs-...).")
                })
            })
            put("required", JSONArray().put("action"))
        },
        handler = { uiAction(deps, it) },
    ),
    McpToolSpec(
        name = "ui_wait",
        description = McpToolSchemas.uiWait,
        schema = McpToolSchemas.uiWaitSchema,
        handler = { uiWait(deps, it) },
    ),
    McpToolSpec(
        name = "ui_dialog",
        description = McpToolSchemas.uiDialog,
        schema = McpToolSchemas.uiDialogSchema,
        handler = { uiDialog(deps, it) },
    ),
    McpToolSpec(
        name = "ui_extract",
        description = McpToolSchemas.uiExtract,
        schema = McpToolSchemas.uiExtractSchema,
        handler = { uiExtract(deps, it) },
    ),
)

/** Pure argument validation / command shaping for the ui_* tools. */
internal object UiArgs {
    const val DEFAULT_WAIT_TIMEOUT_MS = 10_000
    const val MAX_WAIT_TIMEOUT_MS = 30_000

    private val NODE_ID_HEX = Regex("^[0-9a-fA-F]{1,16}$")
    private val NODE_ID_GENERIC = Regex("^[A-Za-z0-9_-]{1,32}$")
    private val OBSERVATION_ID = Regex("^obs-[A-Za-z0-9-]+$")
    private val PACKAGE_NAME = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

    val WAIT_MODES = setOf("appear", "disappear", "stable")
    val DIALOG_MODES = setOf("detect", "dismiss")
    val EXTRACT_MODES = setOf("text", "list", "table", "form")

    /** Returns null when [raw] is an acceptable node id, else the reason. */
    fun validateNodeId(raw: String): String? {
        if (raw.isEmpty()) return "node id is empty"
        if (NODE_ID_HEX.matches(raw) || NODE_ID_GENERIC.matches(raw)) return null
        return "must match ^[0-9a-fA-F]{1,16}\$ or ^[A-Za-z0-9_-]{1,32}\$"
    }

    /** Returns null when [raw] is an acceptable observation id, else the reason. */
    fun validateObservationId(raw: String): String? {
        if (raw.isEmpty()) return "observation id is empty"
        if (OBSERVATION_ID.matches(raw)) return null
        return "must match ^obs-[A-Za-z0-9-]+\$"
    }

    /** Returns null when [raw] is an acceptable Android package name, else the reason. */
    fun validatePackageName(raw: String): String? {
        if (raw.isEmpty()) return "package name is empty"
        if (PACKAGE_NAME.matches(raw)) return null
        return "must match ^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+\$"
    }

    /** Clamp a wait timeout into [1, MAX_WAIT_TIMEOUT_MS]. */
    fun clampWaitTimeoutMs(raw: Int): Int = raw.coerceIn(1, MAX_WAIT_TIMEOUT_MS)
}

private const val A11Y_CLI_MISSING_MARKER = "__A11Y_CLI_MISSING__"

/**
 * Build the guest script that runs [cmd] only when android-a11y-cli is
 * installed. [swallowExit] preserves the historical ui_action contract of
 * always returning exit 0; the newer tools propagate the CLI exit status.
 */
private fun a11yScript(cmd: String, swallowExit: Boolean): String {
    val missing = "android-a11y-cli not available in sandbox"
    return if (swallowExit) {
        """
            if [ -x /usr/local/bin/android-a11y-cli ]; then
              $cmd 2>&1 || true
            else
              echo "$missing"
            fi
        """.trimIndent()
    } else {
        """
            if [ -x /usr/local/bin/android-a11y-cli ]; then
              $cmd 2>&1
            else
              echo "$missing"
              exit 127
            fi
        """.trimIndent()
    }
}

private fun parseEnvelope(raw: String): JSONObject? {
    val start = raw.indexOf('{')
    if (start < 0) return null
    val end = raw.lastIndexOf('}')
    if (end <= start) return null
    return runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull()
}

private fun uiRead(deps: McpToolDeps): McpServerCore.CallResult {
    val script = """
        if [ -x /usr/local/bin/android-a11y-cli ]; then
          android-a11y-cli ui dump --compact 2>&1 || true
        else
          echo "$A11Y_CLI_MISSING_MARKER"
        fi
    """.trimIndent()
    return McpToolShared.gateAndRun(deps, "ui_read", script) {
        val result = McpToolShared.runInGuest(script, 30)
        val output = result.output.trim()
        if (output.contains(A11Y_CLI_MISSING_MARKER)) {
            return@gateAndRun McpToolShared.error(
                "Error: android-a11y-cli not available in sandbox",
            )
        }
        val envelope = parseEnvelope(output)
            ?: return@gateAndRun McpToolShared.error(
                "Error: ui dump returned invalid JSON: ${output.take(400).ifBlank { "(no output)" }}",
            )
        if (!envelope.optBoolean("ok", false)) {
            val err = envelope.optJSONObject("error")
            val code = err?.optString("code", "").orEmpty()
            val message = err?.optString("message", "").orEmpty()
            return@gateAndRun McpToolShared.error(
                "Error: ui dump failed ($code): $message",
            )
        }
        val data = envelope.optJSONObject("data")
            ?: return@gateAndRun McpToolShared.error("Error: ui dump returned no data")
        val obsId = data.optString("observation_id", "")
        val windowToken = data.optString("window_token", "")
        val count = data.optInt("count", 0)
        val nodes = data.optJSONArray("nodes") ?: JSONArray()
        val sb = StringBuilder()
        sb.append("observation_id=").append(obsId)
            .append(" window_token=").append(windowToken)
            .append(" count=").append(count)
        for (i in 0 until nodes.length()) {
            val n = nodes.optJSONObject(i) ?: continue
            val nodeId = n.optString("nodeId", "")
            val text = n.optString("text", "").replace('\n', ' ')
            val desc = n.optString("contentDesc", "").replace('\n', ' ')
            val clickable = n.optBoolean("clickable", false)
            val center = n.optJSONObject("center")
            val x = center?.optInt("x", 0) ?: 0
            val y = center?.optInt("y", 0) ?: 0
            sb.append('\n').append(nodeId)
            if (text.isNotEmpty()) sb.append(" text=").append(text)
            if (desc.isNotEmpty()) sb.append(" desc=").append(desc)
            if (clickable) sb.append(" click")
            sb.append(" (").append(x).append(',').append(y).append(')')
        }
        McpServerCore.CallResult(
            JSONArray().put(McpToolShared.text(sb.toString())),
            isError = false,
        )
    }
}

private fun uiAction(
    deps: McpToolDeps,
    arguments: JSONObject,
): McpServerCore.CallResult {
    val action = arguments.optString("action", "").lowercase()
    if (action.isEmpty()) {
        return McpToolShared.error(
            "Error: 'action' is required (${McpToolShared.UI_ACTIONS.joinToString("/")})",
        )
    }
    if (action !in McpToolShared.UI_ACTIONS) {
        return McpToolShared.error(
            "Error: unknown action '$action'. Allowed: ${McpToolShared.UI_ACTIONS.joinToString(", ")}",
        )
    }
    // open_app / open_url do not depend on android-a11y-cli, so they run
    // without the guest-side `-x /usr/local/bin/android-a11y-cli` guard.
    val script: String = when (action) {
        "open_app" -> {
            val pkg = arguments.optString("package_name", "").trim()
            UiArgs.validatePackageName(pkg)?.let { reason ->
                return McpToolShared.error("Error: invalid 'package_name': $reason")
            }
            openAppScript(pkg)
        }
        "open_url" -> {
            val url = arguments.optString("url", "")
            "android-open ${McpToolShared.shellEscape(url)} 2>&1 || true"
        }
        else -> {
            val (cmd, err) = a11yActionCommand(action, arguments)
            if (err != null) return McpToolShared.error("Error: $err")
            a11yScript(cmd!!, swallowExit = true)
        }
    }

    return McpToolShared.gateAndRun(deps, "ui_action", script) {
        McpToolShared.executeInGuest(script, 30)
    }
}

/**
 * Build the android-a11y-cli command for one of the a11y-backed ui_action
 * verbs. Returns (command, null) or (null, firstErrorMessage).
 */
private fun a11yActionCommand(
    action: String,
    arguments: JSONObject,
): Pair<String?, String?> {
    return when (action) {
        "tap", "long_press" -> {
            val nodeId = arguments.optString("node_id", "").trim()
            if (nodeId.isNotEmpty()) nodeActionCommand(action, arguments, nodeId)
            else {
                val (v, err) = coordArgs(arguments, "x", "y")
                if (err != null) return null to err
                val suffix = if (action == "long_press") " --long" else ""
                "android-a11y-cli tap xy ${McpToolShared.shellEscape(v[0])} " +
                    "${McpToolShared.shellEscape(v[1])}$suffix" to null
            }
        }
        "type" -> {
            val textVal = arguments.optString("text", "")
            "android-a11y-cli input text ${McpToolShared.shellEscape(textVal)}" to null
        }
        "swipe" -> {
            val (v, err) = coordArgs(arguments, "x", "y", "x2", "y2")
            if (err != null) return null to err
            "android-a11y-cli gesture swipe ${McpToolShared.shellEscape(v[0])} ${McpToolShared.shellEscape(v[1])} " +
                "${McpToolShared.shellEscape(v[2])} ${McpToolShared.shellEscape(v[3])}" to null
        }
        "scroll" -> {
            val direction = arguments.optString("direction", "down").lowercase()
            if (direction !in McpToolShared.SCROLL_DIRECTIONS) {
                return null to "invalid direction '$direction'. Allowed: " +
                    McpToolShared.SCROLL_DIRECTIONS.joinToString(", ")
            }
            val cmd = when (direction) {
                "down" -> "android-a11y-cli gesture swipe 540 1700 540 700"
                "up" -> "android-a11y-cli gesture swipe 540 700 540 1700"
                "left" -> "android-a11y-cli gesture swipe 900 1200 200 1200"
                else -> "android-a11y-cli gesture swipe 200 1200 900 1200"
            }
            cmd to null
        }
        "back" -> "android-a11y-cli input key BACK" to null
        else -> error("unreachable: action validated above")
    }
}

/** Build `tap node <id> [--observation <obs>] --strict-observation [--long]`. */
private fun nodeActionCommand(
    action: String,
    arguments: JSONObject,
    nodeId: String,
): Pair<String?, String?> {
    UiArgs.validateNodeId(nodeId)?.let { return null to "invalid 'node_id': $it" }
    val obsRaw = arguments.optString("observation_id", "").trim()
    val obsPart = if (obsRaw.isEmpty()) "" else {
        UiArgs.validateObservationId(obsRaw)?.let { return null to "invalid 'observation_id': $it" }
        " --observation ${McpToolShared.shellEscape(obsRaw)}"
    }
    val longPart = if (action == "long_press") " --long" else ""
    val cmd = "android-a11y-cli tap node ${McpToolShared.shellEscape(nodeId)}$obsPart --strict-observation$longPart"
    return cmd to null
}

/**
 * open_app fallback chain (no Shizuku hard dependency):
 *   a) android-shizuku-cli launch <pkg>
 *   b) android-su exec monkey -p <pkg> -c android.intent.category.LAUNCHER 1
 *   c) both failed -> print one explicit error line per attempt, exit 1.
 */
private fun openAppScript(pkg: String): String {
    val d = "$"
    val esc = McpToolShared.shellEscape(pkg)
    return """
        PKG=$esc
        if command -v android-shizuku-cli >/dev/null 2>&1; then
          shizuku_out=${d}(android-shizuku-cli launch "${d}PKG" 2>&1)
          shizuku_rc=${d}?
        else
          shizuku_out="android-shizuku-cli not found in PATH"
          shizuku_rc=127
        fi
        if printf '%s' "${d}shizuku_out" | grep -Eq '"ok"[[:space:]]*:[[:space:]]*false'; then
          shizuku_rc=1
        fi
        if [ "${d}shizuku_rc" -eq 0 ]; then
          printf '%s\n' "${d}shizuku_out"
          exit 0
        fi
        if command -v android-su >/dev/null 2>&1; then
          su_out=${d}(android-su exec monkey -p "${d}PKG" -c android.intent.category.LAUNCHER 1 2>&1)
          su_rc=${d}?
        else
          su_out="android-su not found in PATH"
          su_rc=127
        fi
        if [ "${d}su_rc" -eq 0 ]; then
          printf '%s\n' "${d}su_out"
          exit 0
        fi
        printf 'open_app failed for %s\n' "${d}PKG"
        printf '  [1] android-shizuku-cli launch: exit=%s: %s\n' "${d}shizuku_rc" "${d}shizuku_out"
        printf '  [2] android-su exec monkey: exit=%s: %s\n' "${d}su_rc" "${d}su_out"
        exit 1
    """.trimIndent()
}

private fun uiWait(
    deps: McpToolDeps,
    arguments: JSONObject,
): McpServerCore.CallResult {
    val (cmd, err) = buildUiWaitCommand(arguments)
    if (err != null) return McpToolShared.error("Error: $err")
    val script = a11yScript(cmd!!, swallowExit = false)
    return McpToolShared.gateAndRun(deps, "ui_wait", script) {
        McpToolShared.executeInGuest(script, 30)
    }
}

/** Build the `android-a11y-cli wait ...` command; returns (command, null) or (null, reason). */
internal fun buildUiWaitCommand(arguments: JSONObject): Pair<String?, String?> {
    val mode = arguments.optString("mode", "appear").trim().lowercase()
    if (mode !in UiArgs.WAIT_MODES) {
        return null to "invalid mode '$mode'. Allowed: ${UiArgs.WAIT_MODES.joinToString(", ")}"
    }
    val rawTimeout = arguments.opt("timeout_ms")
    val timeoutMs = when (rawTimeout) {
        null, JSONObject.NULL -> UiArgs.DEFAULT_WAIT_TIMEOUT_MS
        is Number -> rawTimeout.toInt()
        is String -> rawTimeout.trim().toIntOrNull()
            ?: return null to "'timeout_ms' is not an integer: '$rawTimeout'"
        else -> return null to "'timeout_ms' has unexpected type"
    }
    val clamped = UiArgs.clampWaitTimeoutMs(timeoutMs)
    val text = arguments.optString("text", "")
    val textContains = arguments.optString("text_contains", "")
    val resourceId = arguments.optString("resource_id", "")
    val className = arguments.optString("class_name", "")
    val hasSelector = text.isNotBlank() || textContains.isNotBlank() ||
        resourceId.isNotBlank() || className.isNotBlank()
    if (mode != "stable" && !hasSelector) {
        return null to "ui_wait $mode requires at least one of text, text_contains, resource_id, class_name"
    }
    val parts = mutableListOf("android-a11y-cli", "wait", mode)
    if (text.isNotBlank()) parts += listOf("--text", McpToolShared.shellEscape(text))
    if (textContains.isNotBlank()) parts += listOf("--text-contains", McpToolShared.shellEscape(textContains))
    if (resourceId.isNotBlank()) parts += listOf("--id", McpToolShared.shellEscape(resourceId))
    if (className.isNotBlank()) parts += listOf("--class", McpToolShared.shellEscape(className))
    parts += listOf("--timeout", clamped.toString())
    parts += "--compact"
    return parts.joinToString(" ") to null
}

private fun uiDialog(
    deps: McpToolDeps,
    arguments: JSONObject,
): McpServerCore.CallResult {
    val mode = arguments.optString("mode", "detect").trim().lowercase()
    if (mode !in UiArgs.DIALOG_MODES) {
        return McpToolShared.error(
            "Error: invalid mode '$mode'. Allowed: ${UiArgs.DIALOG_MODES.joinToString(", ")}",
        )
    }
    val cmd = "android-a11y-cli dialog $mode --compact"
    val script = a11yScript(cmd, swallowExit = false)
    return McpToolShared.gateAndRun(deps, "ui_dialog", script) {
        McpToolShared.executeInGuest(script, 30)
    }
}

private fun uiExtract(
    deps: McpToolDeps,
    arguments: JSONObject,
): McpServerCore.CallResult {
    val mode = arguments.optString("mode", "text").trim().lowercase()
    if (mode !in UiArgs.EXTRACT_MODES) {
        return McpToolShared.error(
            "Error: invalid mode '$mode'. Allowed: ${UiArgs.EXTRACT_MODES.joinToString(", ")}",
        )
    }
    val nodeId = arguments.optString("node_id", "").trim()
    val parts = mutableListOf("android-a11y-cli", "extract", mode)
    if (nodeId.isNotEmpty()) {
        UiArgs.validateNodeId(nodeId)?.let { reason ->
            return McpToolShared.error("Error: invalid 'node_id': $reason")
        }
        parts += listOf("--node", McpToolShared.shellEscape(nodeId))
    }
    parts += "--compact"
    val cmd = parts.joinToString(" ")
    val script = a11yScript(cmd, swallowExit = false)
    return McpToolShared.gateAndRun(deps, "ui_extract", script) {
        McpToolShared.executeInGuest(script, 30)
    }
}

/**
 * Validate the named integer coordinates. Returns (values, null) or
 * (null, firstErrorMessage).
 */
private fun coordArgs(
    arguments: JSONObject,
    vararg names: String,
): Pair<List<String>, String?> {
    val values = mutableListOf<String>()
    for (n in names) {
        val pair = McpToolShared.validateCoord(arguments.opt(n), n)
        val err: String? = pair.second
        val v: Int? = pair.first
        if (err != null) return emptyList<String>() to err
        values.add(v!!.toString())
    }
    return values to null
}
