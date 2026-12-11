package com.openminis.app.ui.chat

import android.content.Context
import com.openminis.app.R
import com.openminis.app.data.repository.MemoryRepository
import com.openminis.app.util.IsoTime

/**
 * The item builder of the session memory sheet: turns the injection sources
 * into the flat [AutoItem] list the sheet renders (then [groupAutoItems]
 * regroups it).
 *
 * [T-memory-sheet-model-split] Moved verbatim from `SessionMemorySheet.kt`
 * after that file crossed the architecture ceiling. It is a pure function of
 * its arguments plus the repositories — no state, no composables — so it
 * belongs with the rest of the sheet's data model.
 */

internal fun buildAutoInjectedItems(
    context: Context,
    memoryRepository: MemoryRepository,
    sources: InjectionSources?,
): List<AutoItem> {
    val items = mutableListOf<AutoItem>()

    // Blank content reports as 0 lines, not 1: `"".lines().size == 1`, which
    // would make an unset file look configured in the collapsed summary.
    fun lineCountOf(body: String): Int = if (body.isBlank()) 0 else body.lines().size
    fun linesOrEmpty(body: String): String =
        if (body.isBlank()) context.getString(R.string.memory_rules_none)
        else context.getString(R.string.memory_line_count, lineCountOf(body))

    // Persona: what the injector RESOLVED for this session, including the
    // per-provider selection. Reading a "SOUL.md" out of the memory directory
    // (the old behaviour) showed a file the injector never looks at, so a
    // per-provider persona never appeared and the sheet looked stuck on the
    // default. Editing writes back through the same library the injector
    // reads, so what you see is what the next turn gets.
    val resolved = com.openminis.app.agent.PersonaPromptLibrary.resolve(
        context,
        sources?.providerInstanceId,
        sources?.sessionId,
    )
    val scopeLabel = when (resolved.scope) {
        com.openminis.app.agent.ResolvedPersonaPrompt.SCOPE_SESSION ->
            context.getString(R.string.memory_persona_scope_session)
        com.openminis.app.agent.ResolvedPersonaPrompt.SCOPE_PROVIDER ->
            context.getString(R.string.memory_persona_scope_provider, sources?.providerLabel ?: resolved.id)
        com.openminis.app.agent.ResolvedPersonaPrompt.SCOPE_BUILTIN ->
            context.getString(R.string.memory_persona_scope_builtin)
        // [T-persona-can-be-empty] "No persona" is a scope, not a missing file:
        // without this branch the sheet fell into the global label and implied
        // a file was being injected when the body is empty on purpose.
        com.openminis.app.agent.ResolvedPersonaPrompt.SCOPE_NONE ->
            context.getString(R.string.memory_persona_scope_none)
        else -> context.getString(R.string.memory_persona_scope_global)
    }
    val personaSessionId = sources?.sessionId
    items.add(
        AutoItem(
            name = context.getString(R.string.memory_row_persona),
            // Scope first, not the filename: "which level won" is the question
            // this row exists to answer. The resolved filename is still what
            // the editor loads.
            detail = "$scopeLabel · ${linesOrEmpty(resolved.body)}",
            // [T-persona-can-be-empty] With "no persona" there is no file, so
            // the sheet must not print SOUL.md as if one were in use.
            fileName = when {
                resolved.scope == com.openminis.app.agent.ResolvedPersonaPrompt.SCOPE_NONE ->
                    context.getString(R.string.memory_persona_scope_none)
                else -> resolved.fileName.ifBlank { "SOUL.md" }
            },
            content = resolved.body,
            group = AutoGroup.PERSONA,
            scopeLabel = scopeLabel,
            lineCount = lineCountOf(resolved.body),
            // Editing here is session-scoped BY DESIGN: it writes the session
            // override (PERSONA.md in this session's memory dir), never the
            // provider-selected or global persona file. Priority is
            // session menu > provider/custom > default, exactly as resolved.
            editable = !personaSessionId.isNullOrBlank(),
            saver = if (personaSessionId.isNullOrBlank()) {
                null
            } else {
                { text ->
                    com.openminis.app.agent.PersonaSessionOverride.write(
                        context,
                        personaSessionId,
                        text,
                    )
                }
            },
        ),
    )

    // GLOBAL.md: injection concatenates the app-wide standing rules with the
    // session-level ones. Show both, labelled, so "which GLOBAL.md did the
    // model see?" has an answer.
    val appRepo = sources?.appRepo
    val sessionRepo = sources?.sessionRepo
    if (appRepo != null) {
        val appGlobal = appRepo.loadGlobalMd()
        // [T-memory-sheet-i18n] Scope labels come from resources: they were
        // hardcoded Chinese, which 17 of the 18 shipped locales cannot read.
        val appScope = context.getString(R.string.memory_rules_scope_app) +
            " · " + context.getString(R.string.memory_scope_readonly)
        items.add(
            AutoItem(
                name = "GLOBAL.md",
                detail = "$appScope · ${linesOrEmpty(appGlobal)}",
                fileName = "GLOBAL.md",
                content = appGlobal,
                // Read-only here on purpose: an edit from the session menu must
                // not change other sessions. The session-level item below is
                // the editable one.
                editable = false,
                group = AutoGroup.RULES,
                scopeLabel = appScope,
                lineCount = lineCountOf(appGlobal),
            ),
        )
    }
    if (sessionRepo != null && sessionRepo !== appRepo) {
        val sessionGlobal = sessionRepo.loadGlobalMd()
        val sessionScope = context.getString(R.string.memory_rules_scope_session) +
            " · " + context.getString(R.string.memory_scope_editable)
        items.add(
            AutoItem(
                name = "GLOBAL.md",
                detail = "$sessionScope · ${linesOrEmpty(sessionGlobal)}",
                fileName = "GLOBAL.md",
                content = sessionGlobal,
                saver = { text -> sessionRepo.saveGlobalMd(text) },
                group = AutoGroup.RULES,
                scopeLabel = sessionScope,
                lineCount = lineCountOf(sessionGlobal),
            ),
        )
    }
    if (appRepo == null && sessionRepo == null) {
        val globalContent = memoryRepository.loadGlobalMd()
        val loneScope = context.getString(R.string.memory_rules_scope_app)

        items.add(
            AutoItem(
                name = "GLOBAL.md",
                detail = "$loneScope · ${linesOrEmpty(globalContent)}",
                fileName = "GLOBAL.md",
                content = globalContent,
                group = AutoGroup.RULES,
                scopeLabel = loneScope,
                lineCount = lineCountOf(globalContent),
            ),
        )
    }

    // Ground truth: the exact system prompt this session last sent, captured
    // at assembly time with secrets masked. This is the item that answers
    // "did the injection take effect" without re-deriving anything.
    //
    // [T-memory-sheet-simplify] Diagnostic, not a setting: it moves out of the
    // primary list into its own section so "Auto-Injected" stays two rows.
    if (sources != null) {
        val snapshotFile = java.io.File(
            com.openminis.app.agent.ContextAssemblySnapshot.dir(context, sources.sessionId),
            "latest.md",
        )
        val snapshot = runCatching { snapshotFile.readText() }.getOrNull()
        if (!snapshot.isNullOrBlank()) {
            val stamp = snapshotFile.lastModified().let {
                java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(it))
            }
            items.add(
                AutoItem(
                    name = context.getString(R.string.memory_row_snapshot),
                    detail = context.getString(R.string.memory_line_count, lineCountOf(snapshot)) + " · $stamp",
                    fileName = "context-assembly-latest.md",
                    content = snapshot,
                    editable = false,
                    group = AutoGroup.DIAGNOSTIC,
                    lineCount = lineCountOf(snapshot),
                ),
            )
        }
    }

    // Today + yesterday — from the SESSION repository, because that is the
    // one injection reads daily logs from.
    val dailyRepo = sessionRepo ?: memoryRepository
    val today = IsoTime.formatLocalDate()
    val yesterday = IsoTime.formatLocalDate(System.currentTimeMillis() - 86400_000L)

    for (dateStr in listOf(today, yesterday)) {
        val fileName = "$dateStr.md"
        val label = if (dateStr == today) context.getString(R.string.time_today) else context.getString(R.string.time_yesterday)
        val content = dailyRepo.readFile(fileName)
        if (content.isNotBlank()) {
            val lines = content.lines().size
            val injected = minOf(lines, DIARY_INJECTED_LINE_CAP)
            val detail = if (lines > DIARY_INJECTED_LINE_CAP) {
                context.getString(R.string.memory_diary_lines_capped, injected, lines)
            } else {
                context.getString(R.string.memory_diary_lines_full, lines)
            }
            items.add(
                AutoItem(
                    name = context.getString(R.string.memory_diary_row, label, fileName),
                    detail = detail,
                    fileName = fileName,
                    content = content,
                    saver = { text -> dailyRepo.saveFile(fileName, text) },
                    group = AutoGroup.DIARY,
                    scopeLabel = label,
                    lineCount = lines,
                ),
            )
        }
    }

    return items
}

/**
 * Injection reads at most this many lines of a daily log. Kept next to the row
 * that displays it so the "N/M lines injected" summary cannot disagree with
 * what the injector actually takes.
 */
internal const val DIARY_INJECTED_LINE_CAP = 200