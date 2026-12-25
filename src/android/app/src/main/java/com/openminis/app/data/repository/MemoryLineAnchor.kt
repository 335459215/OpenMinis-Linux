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
 * Android's regex backend is ICU, which rejects Java's inline `(?U)`
 * UNICODE_CHARACTER_CLASS flag (PatternSyntaxException at class init →
 * ExceptionInInitializerError → crash loop). Spell Python's Unicode `\s` set
 * out explicitly instead: \t-\r, \x1c-\x20, \x85, \xa0, \u1680, \u2000-\u200a,
 * \u2028-\u2029, \u202f, \u205f, \u3000 (matches str.isspace()); \d is
 * written \p{Nd} to match Python's Unicode-aware \d. [trimUnicode] mirrors
 * Python's `str.strip()` (Kotlin's `trim()` skips NBSP).
 */
internal object MemoryLineAnchor {

    // Exact Unicode whitespace class from Python `re` / str.isspace().
    private const val WS_CLASS =
        "\u0009-\u000D\u001C-\u0020\u0085\u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000"

    private val LINE_PREFIX_REGEX = Regex("^[$WS_CLASS]*(?:[-*+]|\\p{Nd}+[.)])[$WS_CLASS]+")
    private val MIRROR_META_REGEX = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val TIME_PREFIX_REGEX =
        Regex("^[$WS_CLASS]*\\p{Nd}{1,2}:\\p{Nd}{2}[$WS_CLASS]*\\[[^\\]]*\\][$WS_CLASS]*")
    private val WHITESPACE_REGEX = Regex("[$WS_CLASS]+")
    private val TRIM_REGEX = Regex("^[$WS_CLASS]+|[$WS_CLASS]+$")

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
