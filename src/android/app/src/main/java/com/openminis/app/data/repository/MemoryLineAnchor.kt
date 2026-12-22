package com.openminis.app.data.repository

import com.openminis.app.util.Digest
import java.text.Normalizer
import java.util.Locale

/**
 * [T-hook-dedupe] Kotlin mirror of the memory plugin's `util.anchor_hash`.
 *
 * The app hashes every native memory line it already pasted into the prompt
 * (admitted daily logs, app/session GLOBAL.md, project rules) and sends the
 * 16-hex anchors with `POST /hook/before_prompt` under `injected.line_hashes`.
 * The plugin's recall skips rows whose anchor matches, so the same memory is
 * never injected twice (raw in the daily block, summarized again in
 * `<external_hook>`).
 *
 * The normalization MUST stay byte-identical to Python:
 *   strip markdown list prefix (`- `, `* `, `1. `) → drop `<!-- … -->`
 *   comments → strip a leading `HH:MM [tag] ` time prefix → NFKC →
 *   collapse whitespace → trim → lowercase → sha256 hex → first 16 chars.
 * Blank lines have no anchor ("").
 *
 * `(?U)` makes `\s` Unicode-aware like Python's `re` (NBSP, U+3000, …) and
 * [trimUnicode] mirrors Python's `str.strip()` (Kotlin's `trim()` skips NBSP).
 */
internal object MemoryLineAnchor {

    private val LINE_PREFIX_REGEX = Regex("(?U)^\\s*(?:[-*+]|\\d+[.)])\\s+")
    private val MIRROR_META_REGEX = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val TIME_PREFIX_REGEX = Regex("(?U)^\\s*\\d{1,2}:\\d{2}\\s*\\[[^\\]]*\\]\\s*")
    private val WHITESPACE_REGEX = Regex("(?U)\\s+")
    private val TRIM_REGEX = Regex("(?U)^\\s+|\\s+$")

    private fun trimUnicode(value: String): String = TRIM_REGEX.replace(value, "")

    /** Mirrors Python `util.strip_native_prefix`. */
    internal fun stripNativePrefix(line: String): String {
        var value = trimUnicode(LINE_PREFIX_REGEX.replaceFirst(line, ""))
        value = trimUnicode(MIRROR_META_REGEX.replace(value, ""))
        value = trimUnicode(TIME_PREFIX_REGEX.replaceFirst(value, ""))
        return value
    }

    /** 16-hex anchor for one memory line, or "" for a blank line. */
    fun anchorHash(line: String): String {
        var value = stripNativePrefix(line ?: "")
        value = Normalizer.normalize(value, Normalizer.Form.NFKC)
        value = trimUnicode(WHITESPACE_REGEX.replace(value, " ")).lowercase(Locale.ROOT)
        if (value.isEmpty()) return ""
        return Digest.sha256Hex(value).take(16)
    }

    /** Anchors for a block of text (prompt fragment lines), de-duplicated in order. */
    fun anchorsOfLines(lines: Iterable<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (line in lines) {
            val hash = anchorHash(line)
            if (hash.isNotEmpty()) out += hash
        }
        return out.toList()
    }
}
