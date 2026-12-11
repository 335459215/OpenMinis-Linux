package com.openminis.app.ui.chat

import com.openminis.app.logging.AppLogger

/**
 * [T-agent-loop-diagnostics] The long, heavily interpolated warnings the agent
 * loop emits when a turn goes wrong.
 *
 * They were inline in [runAgentLoopBody], where each one spanned five to seven
 * lines of string concatenation and arguments in the middle of the control
 * flow — the loop's actual decisions (compact, retry, fall back, stop) were
 * separated by screens of diagnostic text that only matters when reading logs.
 * Moving them here does not change a single byte of what gets logged: same
 * tag, same message, same order. It only lets the loop read as control flow,
 * and gives the diagnostics one place to be reviewed when a log line needs to
 * change.
 *
 * Deliberately NOT a class: the loop calls these on hot paths and none of them
 * needs state.
 */

internal fun logEmptyTurn(
    turn: Int,
    finishReason: String?,
    reasoningLen: Int,
    reasoningBlobLen: Int,
    modelId: String,
    providerName: String,
) {
    AppLogger.warning(
        ChatViewModel.TAG_STREAM,
        "empty turn detected: turn=$turn finishReason=$finishReason " +
            "reasoningLen=$reasoningLen reasoningBlobLen=$reasoningBlobLen " +
            "model=$modelId provider=$providerName",
    )
}

internal fun logDsmlLeakRetry(turn: Int, attempt: Int, maxRetries: Int, marker: String, modelId: String) {
    AppLogger.warning(
        ChatViewModel.TAG_STREAM,
        "[dsml-leak] turn=$turn retry=$attempt/$maxRetries " +
            "marker=$marker model=$modelId — resending the same request",
    )
}

internal fun logSubAgentCollectNudge(count: Int, max: Int, sessionId: String, dispatches: Int) {
    AppLogger.info(
        ChatViewModel.TAG_STREAM,
        "sub-agent collect nudge $count/$max (session=$sessionId, dispatches=$dispatches)",
    )
}

/** The stream closed with no finish reason and the run still had budget: it continues. */
internal fun logStreamDropContinuing(chars: Int, count: Int, max: Int, turn: Int, modelId: String, providerName: String) {
    AppLogger.warning(
        ChatViewModel.TAG_STREAM,
        "stream closed without a finish reason after $chars chars — " +
            "auto-continuation $count/$max (turn=$turn, model=$modelId, provider=$providerName)",
    )
}

/** Same stream-drop, but the continuation budget is spent: the reply is surfaced as interrupted. */
internal fun logStreamDropSurfaced(chars: Int, turn: Int) {
    AppLogger.warning(
        ChatViewModel.TAG_STREAM,
        "stream closed without a finish reason after $chars chars — surfacing as an interrupted reply (turn=$turn)",
    )
}

internal fun logRefusal(stopReason: String?, turn: Int, modelId: String, textLen: Int) {
    AppLogger.warning(
        ChatViewModel.TAG_STREAM,
        "Agent loop ended with stop_reason=$stopReason — model declined the request " +
            "(turn=$turn model=$modelId textLen=$textLen)",
    )
}

internal fun logEmptyTurnFallback(
    fromModel: String,
    toModel: String,
    route: EmptyTurnFallback.Route,
    reasoningOnly: Boolean,
    spent: Int,
    turn: Int,
) {
    AppLogger.warning(
        ChatViewModel.TAG_STREAM,
        "🔀 empty turn on $fromModel, switching to $toModel " +
            "(route=$route reasoningOnly=$reasoningOnly spent=$spent turn=$turn)",
    )
}
