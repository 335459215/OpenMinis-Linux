package com.openminis.app.ui.chat

import com.openminis.app.logging.AppLogger
import com.openminis.app.data.model.LLMMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withPermit

/**
 * Summarize [messages], recursively halving when a whole-input attempt
 * fails. Mirrors iOS `generateCompactSummaryWithSplitting`.
 *
 * Depth cap = 3 (matches iOS) so a pathologically large conversation
 * still terminates instead of fanning out indefinitely. At each split we
 * halve by message count, summarize each half independently, then
 * concatenate the partial summaries oldest-first. The concatenation is a
 * plain string join, NOT a further LLM call — see the comment at the join
 * for why the extra round-trip was removed. Both platforms must keep this
 * the same, or the summary a session carries differs by device.
 */
internal suspend fun ChatViewModel.generateCompactSummaryWithSplitting(
    messages: List<LLMMessage>,
    previousSummary: String? = null,
    depth: Int = 0,
): String {
    val summaryContextWindow = CompactPolicy.effectiveContextWindow(
        compactLeafAttempt?.model?.contextWindow,
        currentModel?.contextWindow,
    )
    val sourceOversized = depth == 0 && hasOversizedSummaryField(
        messages,
        summaryContextWindow,
        previousSummary,
    )
    // Segment one huge source field into complete, Unicode-safe messages before
    // the provider call. ToolUse JSON is intentionally plain text here, with a
    // locator marker; it is never parsed or cut as JSON.
    val inputMessages = if (sourceOversized) {
        segmentSummaryMessagesForSummary(
            messages,
            summaryContextWindow,
            previousSummary,
        )
    } else {
        messages
    }
    val inputPreviousSummary = if (sourceOversized) null else previousSummary
    val transcript = buildConversationTextForSummary(inputMessages)
    val conversationText = CompactHandoffRetention.conversationText(inputPreviousSummary, transcript)
    val tokenBudget = ChatViewModel.compactSegmentTokenBudget(summaryContextWindow)
    val estimatedTokens = ChatViewModel.estimateCompactTokens(conversationText)
    // [T-android-compact-large-history] Size the budget/depth from THIS
    // transcript before the first split decision, instead of pinning every
    // run to 6 calls and depth 3. A history needing 11 segments previously
    // threw at the 7th leaf and failed the whole stage.
    if (depth == 0) {
        compactCallBudget = ChatViewModel.compactCallBudgetFor(estimatedTokens, tokenBudget)
        compactMaxSplitDepth = ChatViewModel.compactMaxDepthFor(estimatedTokens, tokenBudget)
        compactLeafGate = kotlinx.coroutines.sync.Semaphore(ChatViewModel.COMPACT_LEAF_CONCURRENCY)
    }
    val callBudget = compactCallBudget
    val maxDepth = compactMaxSplitDepth
    if (ChatViewModel.shouldProactivelySplit(
            inputMessages.size,
            estimatedTokens,
            tokenBudget,
            depth,
            compactCallsIssued.get(),
            callBudget,
            maxDepth,
        )
    ) {
        AppLogger.info(
            ChatViewModel.TAG,
            "[Compact] proactive split ${inputMessages.size} msgs ~$estimatedTokens tok " +
                "(budget=$tokenBudget, depth=$depth)",
        )
        val partial = splitCompactHalves(inputMessages, inputPreviousSummary, depth)
        return if (depth == 0 && compactCallsIssued.get() > 1) {
            mergeCompactSummaries(partial)
        } else {
            partial
        }
    }
    // [T-android-compact-runaway] Spend one unit of the run's call budget.
    // The depth cap bounds how DEEP the recursion goes; this bounds how
    // WIDE it gets in total, which is what actually determines wall-clock
    // time when each call is slow rather than failing fast.
    val spent = compactCallsIssued.incrementAndGet()
    if (spent > callBudget) {
        throw IllegalStateException(
            "compaction exceeded its budget of $callBudget model calls"
        )
    }
    // [T-android-compact-progress] Publish before the call so the UI shows
    // the segment that is actually running, not the one that just finished.
    _compactProgress.value = _compactProgress.value?.copy(
        depth = depth,
        callsIssued = spent,
    )
    return try {
        val gate = compactLeafGate
        if (gate == null) {
            generateCompactSummary(conversationText, transcript, inputPreviousSummary)
        } else {
            gate.withPermit { generateCompactSummary(conversationText, transcript, inputPreviousSummary) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (!isSegmentRetryableError(e) || inputMessages.size < 2 || depth >= maxDepth) {
            throw e
        }
        // Don't start a split we cannot afford to finish: a half that
        // immediately throws on budget would discard the sibling's work.
        if (compactCallsIssued.get() + 2 > callBudget) {
            AppLogger.info(
                ChatViewModel.TAG,
                "[Compact] not splitting at depth=$depth — " +
                    "${compactCallsIssued.get()}/$callBudget calls already spent",
            )
            throw e
        }
        AppLogger.info(
            ChatViewModel.TAG,
            "[Compact] Splitting ${inputMessages.size} messages after retryable error (depth=$depth)",
        )
        val partial = splitCompactHalves(inputMessages, inputPreviousSummary, depth)
        return if (depth == 0 && compactCallsIssued.get() > 1) {
            mergeCompactSummaries(partial)
        } else {
            partial
        }
    }
}
