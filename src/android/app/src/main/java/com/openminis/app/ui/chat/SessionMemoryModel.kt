package com.openminis.app.ui.chat

import com.openminis.app.data.repository.MemoryRepository

/**
 * Data model of the session memory sheet: the record of memory tool calls, the
 * sheet's navigation mode, what the system-prompt injector reads, and the pure
 * grouping/summary helpers over them.
 *
 * [T-memory-sheet-model-split] Extracted verbatim from `SessionMemorySheet.kt`
 * after that file crossed the architecture ceiling. Everything here is data or
 * a pure function — no composables, no Android imports beyond none at all — so
 * tests that used to import the whole sheet UI now touch the model only.
 */

/**
 * Record of a memory tool call in the current session.
 */
data class MemoryToolRecord(
    val title: String,
    val isWrite: Boolean,
    val preview: String,
    val output: String,
    val writtenContent: String? = null,
    val keywords: String? = null,
)

/**
 * Sheet navigation state. Held by [SessionMemorySheet] so a back arrow in the
 * standard sheet header can pop without unmounting the bottom sheet host.
 */
internal sealed class MemorySheetMode {
    data object List : MemorySheetMode()
    data class AutoFile(
        val name: String,
        val fileName: String,
        val content: String,
        val editable: Boolean,
        val saver: ((String) -> Unit)? = null,
    ) : MemorySheetMode()
    data class Write(val record: MemoryToolRecord) : MemorySheetMode()
    data class Get(val record: MemoryToolRecord) : MemorySheetMode()
}

/**
 * What the system-prompt injector actually reads for this session, so the
 * sheet can show the same sources instead of a file guess.
 *
 * The previous sheet read "SOUL.md" out of the session memory directory — a
 * file the injector never looks at — and a single unnamed GLOBAL.md, while
 * injection concatenates the app-wide standing rules with the session-level
 * ones and resolves the persona per provider instance. A user who configured
 * a per-provider persona therefore saw the default here and had no way to
 * tell whether their selection was live.
 */
data class InjectionSources(
    val appRepo: MemoryRepository?,
    val sessionRepo: MemoryRepository?,
    val providerInstanceId: String?,
    val providerLabel: String?,
    val sessionId: String,
)

internal data class AutoItem(
    val name: String,
    val detail: String,
    /** On-disk filename (e.g. "GLOBAL.md" or "2026-04-26.md") used to load full content. */
    val fileName: String,
    /** Cached full content, snapshot at sheet open — keeps tap responsiveness fast. */
    val content: String,
    val editable: Boolean = true,
    /**
     * Custom save target for items whose file does not live in the sheet's
     * default repository (app-wide vs session GLOBAL.md, persona bodies).
     * Null keeps the legacy saveFile(fileName) path.
     */
    val saver: ((String) -> Unit)? = null,
    /**
     * [T-memory-sheet-simplify] Which top-level row this belongs to. The sheet
     * used to render one row per injected file, so "Auto-Injected" listed six
     * entries (persona, two GLOBAL.md, a snapshot, two daily logs) for what is
     * conceptually two settings. Grouping keeps every file reachable — the
     * injection-faithfulness that `0839a2c` established is the whole point of
     * this sheet — but the primary list reads as 人格 / 规则.
     */
    val group: AutoGroup = AutoGroup.DIAGNOSTIC,
    /**
     * Short scope tag for members of a group, e.g. "App-wide · read-only".
     * Used both as the child row's own label and to compose the collapsed
     * group summary.
     */
    val scopeLabel: String = "",
    /** Line count of [content], for summaries that must not re-split the body. */
    val lineCount: Int = 0,
)

/** Top-level grouping of injected sources. Order here is the display order. */
internal enum class AutoGroup { PERSONA, RULES, DIARY, DIAGNOSTIC }

/**
 * The sheet's primary list: one persona row, one (expandable) rules row, then
 * the diary and diagnostic sections that are not settings.
 */
internal data class MemorySheetSections(
    val persona: AutoItem?,
    val rules: List<AutoItem>,
    val diary: List<AutoItem>,
    val diagnostic: List<AutoItem>,
) {
    /** True when the primary "Auto-Injected" section has anything to show. */
    val hasPrimary: Boolean get() = persona != null || rules.isNotEmpty()
}

/**
 * Pure regrouping of a flat [AutoItem] list. Extracted so the sheet's
 * information architecture is assertable without composing UI: the bug this
 * replaced was structural (six sibling rows), not visual.
 *
 * Order within each group is preserved, so the app-wide GLOBAL.md keeps
 * rendering above the session one — the same order injection concatenates them.
 */
internal fun groupAutoItems(items: List<AutoItem>): MemorySheetSections = MemorySheetSections(
    persona = items.firstOrNull { it.group == AutoGroup.PERSONA },
    rules = items.filter { it.group == AutoGroup.RULES },
    diary = items.filter { it.group == AutoGroup.DIARY },
    diagnostic = items.filter { it.group == AutoGroup.DIAGNOSTIC },
)

/**
 * Collapsed summary for the rules row: "App-wide · read-only 12 lines · This
 * session 3 lines". Deliberately derived from [AutoItem.scopeLabel] and
 * [AutoItem.lineCount] rather than by re-parsing [AutoItem.detail], so the
 * summary cannot drift from the children it stands for.
 */
internal fun rulesSummary(
    rules: List<AutoItem>,
    lineCount: (Int) -> String,
    empty: String,
): String {
    val parts = rules.mapNotNull { item ->
        val label = item.scopeLabel.ifBlank { item.name }
        when {
            item.lineCount <= 0 && item.content.isBlank() -> null // nothing configured: omit
            else -> "$label ${lineCount(item.lineCount)}"
        }
    }
    return if (parts.isEmpty()) empty else parts.joinToString(" · ")
}