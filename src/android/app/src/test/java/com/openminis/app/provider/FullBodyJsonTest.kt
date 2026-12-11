package com.openminis.app.provider

import com.openminis.app.data.model.LLMError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [T-fullbodyjson-bom-and-empty] The relay body shapes that used to render as
 * "…but got: " with nothing after it.
 *
 * The messages are asserted by SUBSTRING, not equality: the point of the fix is
 * that the text states the real fact (a BOM, an empty body, an excerpt), not
 * that the surrounding sentence never changes.
 */
class FullBodyJsonTest {

    @Test
    fun `a leading UTF-8 BOM is stripped before parsing`() = runBlocking {
        val parsed = FullBodyJson.parse("\uFEFF{\"ok\":true}", "test body")
        assertTrue(parsed.getBoolean("ok"))
    }

    @Test
    fun `repeated BOMs and surrounding whitespace are all stripped`() {
        assertEquals("{\"a\":1}", FullBodyJson.stripBomAndTrim("\uFEFF \uFEFF\n {\"a\":1} \n"))
    }

    @Test
    fun `an empty body says so instead of printing an org json internal`() = runBlocking {
        val e = assertThrows(LLMError.DecodingError::class.java) {
            runBlocking { FullBodyJson.parse("   \n\t ", "chat-completions body") }
        }
        val message = e.message.orEmpty()
        assertTrue("expected the empty-body fact, got: $message", message.contains("empty body"))
        assertTrue("expected the byte count, got: $message", message.contains("bytes after trim"))
        assertTrue(
            "an empty body must not be reported as a zero-width excerpt, got: $message",
            !message.endsWith("but got: "),
        )
    }

    @Test
    fun `a non empty but unparseable body keeps a bounded excerpt`() = runBlocking {
        val e = assertThrows(LLMError.DecodingError::class.java) {
            runBlocking { FullBodyJson.parse("<html>gateway error</html>", "chat-completions body") }
        }
        val message = e.message.orEmpty()
        assertTrue("expected the raw excerpt, got: $message", message.contains("<html>gateway error</html>"))
    }

    @Test
    fun `a long unparseable body is truncated instead of dumped whole`() = runBlocking {
        val huge = "x".repeat(5_000)
        val e = assertThrows(LLMError.DecodingError::class.java) {
            runBlocking { FullBodyJson.parse(huge, "test body") }
        }
        val message = e.message.orEmpty()
        assertTrue("expected a bounded excerpt, got ${message.length} chars", message.length < 400)
    }
}
