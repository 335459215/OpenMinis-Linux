package com.openminis.app.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * [T-hook-dedupe] Pins the Kotlin anchor hash to the Python plugin's
 * `util.anchor_hash` vectors (computed on 2026-12-22 from the plugin).
 * If either side's normalization drifts, recall de-dupe silently stops
 * matching — these vectors fail loudly instead.
 */
class MemoryLineAnchorTest {

    @Test
    fun matchesPythonVectors() {
        assertEquals("708ba00c06c02ff9", MemoryLineAnchor.anchorHash("- 记住：用户偏好中文回复"))
        assertEquals("380171cbea747570", MemoryLineAnchor.anchorHash("12:34 [memory] 用户偏好中文回复"))
        assertEquals("320b98e32e53df61", MemoryLineAnchor.anchorHash("<!-- pin -->Remember this line"))
        assertEquals(
            "aad35b2fc03a5fb4",
            MemoryLineAnchor.anchorHash("  * **Bold**  and  \"spaced\"  text "),
        )
        assertEquals("e435abc17f839575", MemoryLineAnchor.anchorHash("ＡＢＣ１２３\u3000全角"))
        assertEquals("2f3efb8f2a0186dd", MemoryLineAnchor.anchorHash("3. numbered item"))
    }

    @Test
    fun blankLinesHaveNoAnchor() {
        assertEquals("", MemoryLineAnchor.anchorHash(""))
        assertEquals("", MemoryLineAnchor.anchorHash("   "))
        assertEquals(
            emptyList<String>(),
            MemoryLineAnchor.anchorsOfLines(listOf("", "  ")),
        )
        // A bare divider is not a memory line the app would ever anchor to the
        // plugin rows; it simply hashes like any other text (Python parity).
        assertEquals("cb3f91d54eee30e5", MemoryLineAnchor.anchorHash("---"))
    }

    @Test
    fun prefixFormatsHashToTheSameAnchor() {
        val plain = MemoryLineAnchor.anchorHash("用户偏好中文回复")
        assertEquals(plain, MemoryLineAnchor.anchorHash("- 用户偏好中文回复"))
        assertEquals(plain, MemoryLineAnchor.anchorHash("* 用户偏好中文回复"))
        assertEquals(plain, MemoryLineAnchor.anchorHash("1. 用户偏好中文回复"))
        assertEquals(plain, MemoryLineAnchor.anchorHash("12:34 [memory] 用户偏好中文回复"))
        // Order matters (same as Python): list prefix is stripped BEFORE the
        // comment, so a comment in front of "- " leaves the dash in place.
        assertEquals("1f478c975e2ee867", MemoryLineAnchor.anchorHash("<!-- c -->- 用户偏好中文回复"))
    }

    @Test
    fun unicodeWhitespaceIsStrippedBeforeNfkc() {
        // Android's ICU regex rejects (?U), so the explicit whitespace class
        // must still cover Python's \s (NBSP / ideographic space) at prefix
        // strip time — before NFKC would fold them to a plain space.
        val plain = MemoryLineAnchor.anchorHash("用户偏好中文回复")
        assertEquals(plain, MemoryLineAnchor.anchorHash("\u30001. 用户偏好中文回复"))
        assertEquals(plain, MemoryLineAnchor.anchorHash("\u00A0- 用户偏好中文回复"))
        assertEquals(plain, MemoryLineAnchor.anchorHash("12:34\u3000[memory]\u3000用户偏好中文回复"))
        assertEquals(MemoryLineAnchor.anchorHash("a b"), MemoryLineAnchor.anchorHash("a\u3000\u00A0b"))
    }

    @Test
    fun distinctLinesDistinctAnchors() {
        assertNotEquals(
            MemoryLineAnchor.anchorHash("第一条记忆"),
            MemoryLineAnchor.anchorHash("第二条记忆"),
        )
        // 16 lowercase hex chars
        val h = MemoryLineAnchor.anchorHash("第一条记忆")
        assertEquals(16, h.length)
        assertEquals(true, h.matches(Regex("[0-9a-f]{16}")))
    }

    @Test
    fun anchorsOfLinesDedupesInOrder() {
        val out = MemoryLineAnchor.anchorsOfLines(
            listOf("- a memory line", "a memory line", "", "another one"),
        )
        assertEquals(
            listOf(
                MemoryLineAnchor.anchorHash("a memory line"),
                MemoryLineAnchor.anchorHash("another one"),
            ),
            out,
        )
    }
}
