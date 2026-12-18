package com.openminis.app.sandbox.offload

/**
 * [T-shizuku-launch-alias] `android-shizuku-cli launch <pkg>` is emitted by
 * UiActionTool's `open_app`, the MCP `ui_action(open_app)` builder and
 * SkillReplayEngine's openApp step — but the handler has no `launch` group
 * (only package/permission/activity/…/exec). Normalize it here to the raw
 * `exec` passthrough so the command the app already sends actually launches
 * the app (`monkey -p <pkg> -c android.intent.category.LAUNCHER 1`).
 */
internal object ShizukuCmdCompat {
    private val PKG = Regex("^[A-Za-z0-9_.]+$")

    fun normalize(argv: List<String>): List<String> {
        if (argv.firstOrNull() != "launch") return argv
        val pkg = argv.getOrNull(1) ?: return listOf("launch", "--help")
        if (!PKG.matches(pkg)) return argv
        val cmd = "monkey -p $pkg -c android.intent.category.LAUNCHER 1"
        return listOf("exec", cmd) + argv.drop(2)
    }
}
