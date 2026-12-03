package com.openminis.app.ui.chat

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage

/**
 * A rendered transcript line. Tool results are the only content that may be
 * shortened: user/assistant text and tool arguments can contain instructions,
 * decisions, or paths whose middle is not recoverable from an edge preview.
 */
internal data class SummaryTranscriptSegment(
    val message: LLMMessage,
    val sourceDbMessageIds: Set<String>,
    val sourceToolCallIds: Set<String>,
    val sourceArchivePaths: Set<String>,
)

private data class SummaryTranscriptLine(
    val prefix: String,
    val body: String,
    val output: SummaryOutput? = null,
    val dbMessageId: String? = null,
    val toolCallId: String? = null,
)

private data class SummaryOutput(
    val content: String,
    val dbMessageId: String?,
    val toolCallId: String,
)

/**
 * Format the agent history as a plain-text transcript for the summarisation
 * LLM. The old implementation applied a fixed 500-character edge preview to
 * every field. That silently removed the middle of ordinary user messages,
 * where decisions and paths commonly live. The transcript now keeps ordinary
 * content verbatim and only budgets oversized tool results.
 */
internal fun ChatViewModel.buildConversationTextForSummary(history: List<LLMMessage>): String =
    buildConversationTextForSummary(
        history,
        contextWindow = currentModel?.contextWindow ?: DEFAULT_SUMMARY_CONTEXT_WINDOW,
    )

/**
 * Pure form used by the ViewModel and by retention tests. [contextWindow] is
 * the model window used by the existing compaction policy; the resulting
 * transcript is measured with the same token estimator as the split/leaf
 * compaction path. A single oversized ordinary message is intentionally not
 * mutilated here: the caller's message-count splitter must receive its full
 * evidence rather than an unrecoverable edge preview.
 */
internal fun buildConversationTextForSummary(
    history: List<LLMMessage>,
    contextWindow: Int,
    truncateOversizedToolResults: Boolean = true,
): String {
    val lines = ArrayList<SummaryTranscriptLine>()
    for (msg in history) {
        val role = msg.role.name.lowercase()
        if (msg.content.isNotEmpty()) {
            // LLMMessage.content is normal conversation text. In particular,
            // do not apply a preview merely because it is long.
            lines += SummaryTranscriptLine(
                "$role: ",
                msg.content,
                dbMessageId = msg.dbMessageId,
            )
        }
        for (part in msg.contentParts) {
            when (part) {
                is AgentContentPart.Text -> {
                    lines += SummaryTranscriptLine(
                        "$role: ",
                        part.text,
                        dbMessageId = msg.dbMessageId,
                    )
                }
                is AgentContentPart.ToolUse -> {
                    // Tool arguments may carry file_write/file_edit payloads,
                    // paths, and user-authored decisions. Keep them complete;
                    // the message-count splitter bounds the request as a whole.
                    lines += SummaryTranscriptLine(
                        "$role [tool:${part.name}]: ",
                        part.input.toString(),
                        dbMessageId = msg.dbMessageId,
                        toolCallId = part.id,
                    )
                }
                is AgentContentPart.ToolResult -> {
                    lines += SummaryTranscriptLine(
                        "$role [result:${part.name}]: ",
                        part.content,
                        SummaryOutput(part.content, msg.dbMessageId, part.id),
                        dbMessageId = msg.dbMessageId,
                        toolCallId = part.id,
                    )
                }
                is AgentContentPart.ImageData -> {
                    lines += SummaryTranscriptLine(
                        "$role [image: ${part.mimeType}]",
                        "",
                        dbMessageId = msg.dbMessageId,
                    )
                }
            }
        }
    }

    val complete = renderSummaryTranscript(lines, Int.MAX_VALUE)
    if (!truncateOversizedToolResults) return complete
    val budgetTokens = CompactPolicy.compactSegmentTokenBudget(contextWindow)

    // Find the largest common edge-preview allowance that keeps the rendered
    // tool output within the real segment budget. This is deliberately a
    // budget search, not another fixed per-message cap. Short results remain
    // verbatim, while every shortened result carries its locator and marker.
    val largestOutput = lines.asSequence()
        .mapNotNull { it.output?.content?.length }
        .maxOrNull()
        ?: return complete
    var low = 0
    var high = largestOutput
    while (low < high) {
        val mid = low + (high - low + 1) / 2
        val candidate = renderSummaryTranscript(lines, mid)
        if (CompactPolicy.estimateCompactTokens(candidate) <= budgetTokens) {
            low = mid
        } else {
            high = mid - 1
        }
    }
    return renderSummaryTranscript(lines, low)
}

private fun renderSummaryTranscript(
    lines: List<SummaryTranscriptLine>,
    outputEdgeChars: Int,
): String = buildString {
    for (line in lines) {
        append(line.prefix)
        val output = line.output
        if (output == null) {
            append(line.body)
        } else {
            // Preserve short tool results even when another result consumes
            // the budget. This keeps the historical short-message behavior.
            val limit = if (output.content.length <= SUMMARY_SHORT_OUTPUT_CHARS) {
                output.content.length
            } else {
                outputEdgeChars.coerceAtMost(output.content.length)
            }
            append(renderSummaryOutput(output, limit))
        }
        append('\n')
    }
}

private fun renderSummaryOutput(output: SummaryOutput, edgeChars: Int): String {
    if (edgeChars >= output.content.length) return output.content

    val path = SUMMARY_ARCHIVE_PATH.find(output.content)?.value
    val preview = ChatViewModel.preserveSummaryEdges(output.content, edgeChars)
    return buildString {
        append("[SUMMARY TRUNCATED: original_chars=")
            .append(output.content.length)
            .append("; omitted_chars=")
            .append((output.content.length - edgeChars).coerceAtLeast(0))
        if (!output.dbMessageId.isNullOrBlank()) {
            append("; db_message_id=").append(output.dbMessageId)
        }
        append("; tool_call_id=").append(output.toolCallId)
        if (path != null) append("; archive_path=").append(path)
        append("]; retrieve the original from the DB/archive\n")
        append(preview)
    }
}

internal fun segmentSummaryMessagesForSummary(
    history: List<LLMMessage>,
    contextWindow: Int,
    previousSummary: String? = null,
): List<LLMMessage> {
    val budget = CompactPolicy.compactSegmentTokenBudget(contextWindow)
    val fields = ArrayList<SummarySourceField>()
    previousSummary?.takeIf { it.isNotBlank() }?.let {
        fields += SummarySourceField(
            role = LLMMessage.Role.USER,
            prefix = "previous summary: ",
            text = it,
            dbMessageId = null,
            toolCallId = null,
        )
    }
    for (message in history) {
        val role = message.role
        if (message.content.isNotEmpty()) {
            fields += SummarySourceField("${role.name.lowercase()}: ", role, message.content, message.dbMessageId, null)
        }
        for (part in message.contentParts) {
            when (part) {
                is AgentContentPart.Text -> fields += SummarySourceField(
                    "$role: ", role, part.text, message.dbMessageId, null,
                )
                is AgentContentPart.ToolUse -> fields += SummarySourceField(
                    "$role [tool:${part.name}]: ", role, part.input.toString(), message.dbMessageId, part.id,
                )
                is AgentContentPart.ToolResult -> fields += SummarySourceField(
                    "$role [result:${part.name}]: ", role, part.content, message.dbMessageId, part.id,
                )
                is AgentContentPart.ImageData -> fields += SummarySourceField(
                    "$role [image: ${part.mimeType}]", role, "", message.dbMessageId, null,
                )
            }
        }
    }
    return fields.flatMap { field -> chunkSummaryField(field, budget) }
}

private data class SummarySourceField(
    val prefix: String,
    val role: LLMMessage.Role,
    val text: String,
    val dbMessageId: String?,
    val toolCallId: String?,
)

private fun chunkSummaryField(field: SummarySourceField, budget: Int): List<LLMMessage> {
    if (field.text.isEmpty()) {
        return listOf(LLMMessage(field.role, summarySegmentMarker(field, 1, 1)))
    }
    val chunks = ArrayList<String>()
    var offset = 0
    while (offset < field.text.length) {
        var low = 1
        var high = field.text.codePointCount(offset, field.text.length)
        var best = 0
        while (low <= high) {
            val count = (low + high) ushr 1
            val end = field.text.offsetByCodePoints(offset, count)
            val candidate = summarySegmentMarker(field, 99999, 99999) + field.text.substring(offset, end)
            if (CompactPolicy.estimateCompactTokens(field.prefix + candidate) <= budget) {
                best = count
                low = count + 1
            } else {
                high = count - 1
            }
        }
        // The marker is tiny relative to the policy's minimum segment budget;
        // retaining one complete code point is safer than silently dropping it
        // if a future policy makes the marker unusually large.
        if (best == 0) best = 1
        val end = field.text.offsetByCodePoints(offset, best.coerceAtMost(
            field.text.codePointCount(offset, field.text.length),
        ))
        chunks += field.text.substring(offset, end)
        offset = end
    }
    val total = chunks.size
    return chunks.mapIndexed { index, chunk ->
        LLMMessage(
            field.role,
            field.prefix + summarySegmentMarker(field, index + 1, total) + chunk,
            dbMessageId = field.dbMessageId,
        )
    }
}

private fun summarySegmentMarker(field: SummarySourceField, part: Int, total: Int): String = buildString {
    append("[COMPACTION SEGMENT part=").append(part).append('/').append(total)
    if (!field.dbMessageId.isNullOrBlank()) append(" db_message_id=").append(field.dbMessageId)
    if (!field.toolCallId.isNullOrBlank()) append(" tool_call_id=").append(field.toolCallId)
    SUMMARY_ARCHIVE_PATH.find(field.text)?.value?.let { append(" archive_path=").append(it) }
    append("]\\n")
}

/** True when one source field cannot fit in a single provider segment. */
internal fun hasOversizedSummaryField(
    history: List<LLMMessage>,
    contextWindow: Int,
    previousSummary: String? = null,
): Boolean {
    val budget = CompactPolicy.compactSegmentTokenBudget(contextWindow)
    if (previousSummary != null && CompactPolicy.estimateCompactTokens(previousSummary) > budget) return true
    return segmentSummaryFields(history).any { field ->
        CompactPolicy.estimateCompactTokens(field.prefix + field.text) > budget
    }
}

private fun segmentSummaryFields(history: List<LLMMessage>): List<SummarySourceField> = buildList {
    for (message in history) {
        val role = message.role
        if (message.content.isNotEmpty()) add(SummarySourceField("$role: ", role, message.content, message.dbMessageId, null))
        for (part in message.contentParts) when (part) {
            is AgentContentPart.Text -> add(SummarySourceField("${role.name.lowercase()}: ", role, part.text, message.dbMessageId, null))
            is AgentContentPart.ToolUse -> add(SummarySourceField("${role.name.lowercase()} [tool:${part.name}]: ", role, part.input.toString(), message.dbMessageId, part.id))
            is AgentContentPart.ToolResult -> add(SummarySourceField("${role.name.lowercase()} [result:${part.name}]: ", role, part.content, message.dbMessageId, part.id))
            is AgentContentPart.ImageData -> Unit
        }
    }
}


private val SUMMARY_ARCHIVE_PATH =
    Regex("""/var/minis/[A-Za-z0-9._%+/@_-]+""")

private const val SUMMARY_SHORT_OUTPUT_CHARS = 500
private const val DEFAULT_SUMMARY_CONTEXT_WINDOW = 128_000

