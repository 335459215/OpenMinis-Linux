package com.openminis.app.data.repository

/**
 * [T-memory-cjk-tokenizer] Shared keyword tokenizer for the recall engine and
 * the daily gate.
 *
 * Both used to carry their own copy of the CJK 2-gram window and Latin word
 * rules, and every query recompiled its split regex. One object owns the rules
 * now:
 *  - Latin/digit words: `[a-z0-9]+`, length 2..MAX_TOKEN_CHARS, minus the
 *    English function words;
 *  - CJK: overlapping 2-grams over contiguous CJK runs (never across a
 *    Latin/punctuation boundary), dropping grams made of two function chars;
 *  - term frequency: Latin tokens count whole words only (so a query term
 *    like "cat" no longer counts inside "category"); CJK tokens count with a
 *    sliding window (overlapping occurrences).
 */
internal object CjkTokenizer {

    /** A single token longer than this is prose, not a keyword. */
    const val MAX_TOKEN_CHARS = 24

    /** Precompiled Latin/digit word scanner (was compiled per call). */
    private val LATIN_WORD = Regex("[a-z0-9]+")

    private fun isLatinToken(token: String): Boolean = LATIN_WORD.matches(token)

    fun isCjk(c: Char): Boolean = c.code in 0x4E00..0x9FFF

    /** Lowercase Latin/digit words of [text], in order. */
    fun latinWords(text: String): List<String> =
        LATIN_WORD.findAll(text.lowercase()).map { it.value }.toList()

    /**
     * The query vocabulary used by recall / the daily gate:
     * Latin words plus CJK 2-grams over CJK runs. Stops early once [maxTokens]
     * tokens are collected, so a pasted document cannot blow up the scan.
     */
    fun keywords(query: String, charCap: Int = Int.MAX_VALUE, maxTokens: Int = Int.MAX_VALUE): LinkedHashSet<String> {
        val out = LinkedHashSet<String>()
        if (query.isBlank()) return out
        val capped = query.take(charCap)
        val lower = capped.lowercase()
        for (m in LATIN_WORD.findAll(lower)) {
            val w = m.value
            if (w.length < 2 || w.length > MAX_TOKEN_CHARS) continue
            if (w in MemoryRecallEngine.EN_STOPWORDS) continue
            out.add(w)
            if (out.size >= maxTokens) return out
        }
        var i = 0
        while (i < lower.length) {
            if (!isCjk(lower[i])) {
                i++
                continue
            }
            var j = i
            while (j < lower.length && isCjk(lower[j])) j++
            var k = i
            while (k + 1 < j) {
                val a = lower[k]
                val b = lower[k + 1]
                if (!(a in MemoryRecallEngine.CJK_STOP_CHARS && b in MemoryRecallEngine.CJK_STOP_CHARS)) {
                    out.add(lower.substring(k, k + 2))
                    if (out.size >= maxTokens) return out
                }
                k++
            }
            i = j
        }
        return out
    }

    /**
     * Term frequency of [token] in [line]:
     *  - pure Latin/digit token: whole-word occurrences only;
     *  - anything else (CJK gram / mixed token): overlapping sliding-window
     *    occurrences, i.e. every index where the token starts.
     */
    fun termFrequency(line: String, token: String): Int {
        if (token.isEmpty()) return 0
        val latin = isLatinToken(token)
        if (!latin) {
            var count = 0
            var idx = 0
            while (true) {
                idx = line.indexOf(token, idx, ignoreCase = true)
                if (idx < 0) break
                count++
                idx += 1
            }
            return count
        }
        var count = 0
        for (m in LATIN_WORD.findAll(line.lowercase())) {
            if (m.value == token) count++
        }
        return count
    }

    /**
     * The vocabulary tokens that occur in [line]: CJK 2-grams from a single
     * sliding window pass plus whole Latin/digit words, both looked up in
     * [vocabulary]. Replaces `vocabulary.filter { line.contains(it) }`, which
     * walked the whole line once per token.
     */
    fun matchedTokens(line: String, vocabulary: Set<String>): List<String> {
        if (line.isEmpty() || vocabulary.isEmpty()) return emptyList()
        val lower = line.lowercase()
        val out = LinkedHashSet<String>()
        val n = lower.length
        var i = 0
        while (i + 1 < n) {
            if (isCjk(lower[i]) && isCjk(lower[i + 1])) {
                val gram = lower.substring(i, i + 2)
                if (gram in vocabulary) out.add(gram)
            }
            i++
        }
        for (m in LATIN_WORD.findAll(lower)) {
            if (m.value in vocabulary) out.add(m.value)
        }
        return out.toList()
    }

    /**
     * True when [token] is a shape [keywords] can emit: a Latin/digit word of
     * 2..[MAX_TOKEN_CHARS] chars, or a CJK 2-gram. Multi-char CJK words and
     * mixed tokens (e.g. DIAG vocabulary entries) are not tokenizer output
     * and must still be substring-matched by the daily gate.
     */
    fun isTokenizable(token: String): Boolean {
        if (token.length == 2 && isCjk(token[0]) && isCjk(token[1])) return true
        if (token.length < 2 || token.length > MAX_TOKEN_CHARS) return false
        return isLatinToken(token)
    }
}
