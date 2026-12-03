package com.openminis.app.ui.chat

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal suspend fun ChatViewModel.runTwoShotCompact(
    messages: List<LLMMessage>,
    previousSummary: String?,
    stages: List<ChatViewModel.CompactAttempt>,
    timeoutMs: Long,
): String {
    // Scan raw text, not the head/tail transcript preview. Citations are opaque
    // locators and cannot be recreated reliably by a summarization model.
    val references = CompactHandoffRetention.originalReferences(sequence {
        previousSummary?.let { yield(it) }
        for (message in messages) {
            yield(message.content)
            for (part in message.contentParts) when (part) {
                is AgentContentPart.Text -> yield(part.text)
                is AgentContentPart.ToolResult -> yield(part.content)
                else -> Unit
            }
        }
    })
    try {
        return CompactHandoffRetention.summarizeWithFallback(
            stages = stages.withIndex().toList(),
            previousSummary = previousSummary,
            references = references,
            acceptable = { it.isNotEmpty() && ChatViewModel.isCompactSummaryAcceptable(it, messages) },
            retryable = { it !is CancellationException || it is TimeoutCancellationException },
            onFailure = { (_, stage), error ->
                AppLogger.warning(ChatViewModel.TAG, "[Compact] stage ${stage.kind} failed: ${error.message}")
            },
        ) { (index, stage) ->
            val stageNo = index + 1
            compactLeafAttempt = stage
            compactCallsIssued.set(0)
            _compactProgress.value = _compactProgress.value?.copy(
                stage = stageNo,
                stageBudget = stages.size,
                stageKind = stage.kind,
                modelLabel = stage.label,
                nextHint = stage.nextHint,
                callsIssued = 0,
                callBudget = compactCallBudget,
            )
            withContext(Dispatchers.Main) {
                appendSystemInfo(
                    "Compressing ($stageNo/${stages.size}) with ${stage.label}. " +
                        if (stageNo < stages.size) "If this fails, the next model is tried."
                        else "If this fails, the previous summary and original history are kept.",
                    "compact",
                )
            }
            try {
                withTimeout(minOf(timeoutMs, 240_000L)) {
                    generateCompactSummaryWithSplitting(messages, previousSummary, 0)
                }
            } finally {
                compactLeafAttempt = null
            }
        }
    } finally {
        compactLeafAttempt = null
    }
    // No reduced-tail retry: it used to advance the full-range marker after
    // summarizing only the tail. Existing fallback models still see the entire
    // range, without recursively dispatching tools or launching a sub-agent.
}
