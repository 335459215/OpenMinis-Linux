package com.openminis.app.provider

import java.io.BufferedReader
import java.io.StringReader
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * [T-thinking-raw-sse] Regression net for the raw-SSE trace hook.
 *
 * The hook sits on the hot path of EVERY OpenAI-compatible stream
 * (`ssePayloads` is the single funnel for all of them), so the one thing that
 * must never regress is stream delivery: with tracing off the sequence must be
 * byte-identical to the pre-hook parser, and neither new entry point may throw
 * or write anything.
 *
 * Why tracing-off rather than tracing-on: `StreamTraceRecorder` resolves its
 * output directory from a `Context`, so exercising the writing path here would
 * pull Robolectric in for no extra coverage — the write itself is one
 * `appendText` inside `runCatching`. What is worth pinning is that the hook is
 * inert when disabled, which is the default state of every unit test and of
 * every user who never turned tracing on.
 */
class StreamTraceRecorderRawSseTest {

    @Test
    fun `tracing is off by default so the hook is inert`() {
        assertFalse(StreamTraceRecorder.enabled)
    }

    @Test
    fun `recordRawSse does not throw and writes nothing when tracing is off`() {
        // No assertion on files is possible without a Context; the contract is
        // "inert and silent", so surviving a call is the observable behaviour.
        StreamTraceRecorder.recordRawSse("""{"choices":[{"delta":{"reasoning_content":"x"}}]}""")
        StreamTraceRecorder.recordRawSse("")
    }

    @Test
    fun `recordRequest does not throw and writes nothing when tracing is off`() {
        val body = JSONObject()
            .put("model", "deepseek-v4")
            .put("messages", "[]")
            .put("reasoning_effort", "high")
        StreamTraceRecorder.recordRequest(body)
        StreamTraceRecorder.recordRequest(JSONObject())
    }

    @Test
    fun `payload sequence is unchanged by the raw-sse hook`() {
        val text = "data: {\"x\":\ndata: 1}\n\ndata: [DONE]\n\n"
        val payloads = ssePayloads(BufferedReader(StringReader(text))).toList()
        assertEquals(listOf("{\"x\":\n1}", "[DONE]"), payloads)
    }

    @Test
    fun `eof tail event is still delivered with the hook in place`() {
        // The second recordRawSse call sits on the EOF-flush path; a throw or a
        // reordering there would silently drop the trailing finish_reason event.
        val payloads = ssePayloads(BufferedReader(StringReader("data: a\n\ndata: tail"))).toList()
        assertEquals(listOf("a", "tail"), payloads)
    }

    @Test
    fun `large single event is still delivered whole to the caller`() {
        // recordRawSse clips its own COPY at 4000 chars; clipping must never
        // leak back into what the parser yields to the provider.
        val big = "x".repeat(9000)
        val payloads = ssePayloads(BufferedReader(StringReader("data: $big\n\n"))).toList()
        assertEquals(1, payloads.size)
        assertEquals(big, payloads[0])
    }
}
