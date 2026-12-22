package com.openminis.app.tools

/**
 * [T-tool-sets-unified] Single source of truth for the sub-agent tool sets.
 *
 * Three copies used to drift apart: [SubAgentKind]'s read-only allow-list,
 * [DispatchAgentsTool]'s read-only default + write list, and [CollabRoles]'s
 * T_READONLY / T_WRITER / T_BUILDER. `read_image` lived only in the kind
 * allow-lists, `execute_code` only there too, and `env_exec` was a shell alias
 * with no schema entry. Everything now derives from the sets below so a
 * whitelist intersection (kind ∩ role ∩ preset) has one meaning.
 */
object SubagentToolSets {
    /** Shell entry points that exist in the dispatcher (schema only shows shell_execute). */
    val SHELL: Set<String> = linkedSetOf("shell_execute", "shell_exec", "env_exec")

    /** Read / search / inspect tools with no side effects. */
    val READ_ONLY: Set<String> = linkedSetOf(
        "file_read",
        ListDirTool.NAME,
        GrepTool.NAME,
        GrepSourceTool.NAME,
        GlobTool.NAME,
        "web_search",
        WebFetchTool.NAME,
        "search_sessions",
        "read_session",
        "memory_get",
        ReadImageTool.NAME,
        "browser_use",
        CodeGraphTool.NAME,
        ExecuteCodeTool.NAME,
    )

    /** Tools that mutate workspace state; a read-only scope must never see these. */
    val WRITE: Set<String> = linkedSetOf(
        "file_write",
        "file_edit",
        "multi_edit",
        "file_checkpoint",
        "memory_write",
        "image_generate",
        "video_generate",
    )

    /** explore / plan allow-list: read-only tools plus inspected-only shell. */
    val READ_ONLY_WITH_SHELL: Set<String> = READ_ONLY + SHELL

    /** Default whitelist for read-only presets and custom roles (one shell entry). */
    val DEFAULT_READ_ONLY: Set<String> = READ_ONLY + "shell_execute"

    /** Role whitelist for 侦察兵-like recon cards: read-only plus shell_execute. */
    val RECON: Set<String> = READ_ONLY + "shell_execute"

    /** Role whitelist for writer roles (no shell). */
    val WRITER: Set<String> = READ_ONLY + WRITE

    /** Role whitelist for builder roles (writer tools plus shell). */
    val BUILDER: Set<String> = WRITER + SHELL
}
