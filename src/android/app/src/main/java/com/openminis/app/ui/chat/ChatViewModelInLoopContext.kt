package com.openminis.app.ui.chat

import com.openminis.app.data.ContextPolicy
import com.openminis.app.agent.RoundCompactRuntime
import com.openminis.app.agent.RoundCompactPolicy
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import com.openminis.app.logging.AppLogger
import com.openminis.app.ui.chat.ChatViewModel.InLoopContextAction
import com.openminis.app.R

/**
 * [T-android-auto-compact-inloop] Max TOKEN-triggered compactions per runAgentLoop.
 * Round handoffs have their own minimum interval; neither resets the existing
 * MAX_AGENT_TURNS / ToolLimitPrefs global runaway ceiling.
 */
private val maxInLoopCompactions = 3

/** Freeze user settings for one bounded run; next run picks up edits. */
internal fun newRoundCompactRuntime(): RoundCompactRuntime = RoundCompactRuntime(
    RoundCompactPolicy(
        enabled = com.openminis.app.data.AutoCompactPrefs.roundEnabled(),
        roundLimit = com.openminis.app.data.AutoCompactPrefs.roundLimit(),
    ),
)

/**
 * Rounds already spent in this session since the last committed compact marker.
 * A single runAgentLoop only covers one user request, so the round budget has to
 * be restored from persisted assistant rows or the soft/hard window is
 * unreachable for normal conversations. Returns 0 when round compaction is off
 * (no query, no cost) and never throws — a failed read only under-counts.
 */
internal suspend fun ChatViewModel.seedRoundCompactRuntime(
    runtime: RoundCompactRuntime,
    sessionId: String? = activeSessionId,
): RoundCompactRuntime {
    if (!runtime.policy.enabled || sessionId.isNullOrBlank()) return runtime
    val spent = runCatching {
        val anchorSort = chatRepository.dao.compactAnchorSortOrder(sessionId)
        chatRepository.dao.countAssistantRowsAfterSort(sessionId, anchorSort)
    }.getOrDefault(0)
    runtime.seedSpentRounds(spent)
    return runtime
}

/**
 * [T-android-auto-compact-inloop] Re-evaluate [ContextPolicy] between agent
 * iterations and act on it (iOS f70ac173).
 *
 * Why this exists: [checkContextBeforeSend] only runs at the SEND entry
 * point. A single turn that fans out into many tool iterations can cross the
 * compact/exhausted thresholds mid-loop, and offload alone cannot recover
 * when the bulk is the model's own text — the turn then slams into the
 * provider's context ceiling.
 *
 * Blocks until the compaction attempt settles, because the next API call
 * must read the freshly-compacted history.
 */
internal suspend fun ChatViewModel.inLoopContextCheck(
    compactionsSoFar: Int,
    roundRuntime: RoundCompactRuntime? = null,
): InLoopContextAction {
    // Token pressure wins; round pressure is an explicitly separate reason,
    // never a coverage gap or UI-message count. Unknown usage must not disable it.
    val tokenAction = inLoopTokenContextCheck(compactionsSoFar, roundRuntime)
    if (tokenAction != InLoopContextAction.PROCEED) return tokenAction
    return inLoopRoundContextCheck(roundRuntime)
}

private suspend fun ChatViewModel.inLoopTokenContextCheck(
    compactionsSoFar: Int,
    roundRuntime: RoundCompactRuntime?,
): InLoopContextAction {
    val tokens = contextTokensForPolicy()
    if (tokens <= 0) return InLoopContextAction.PROCEED
    val window = effectiveContextWindowTokens() ?: return InLoopContextAction.PROCEED
    val policy = ContextPolicy.forContextWindow(window, effectiveCompactPercent())
    return when (policy.check(tokens, window)) {
        ContextPolicy.CheckResult.OK -> InLoopContextAction.PROCEED

        ContextPolicy.CheckResult.NEEDS_COMPACT -> {
            val tokenCompactions = roundRuntime?.tokenCompactions ?: compactionsSoFar
            if (tokenCompactions >= maxInLoopCompactions) {
                AppLogger.warning(
                    ChatViewModel.TAG,
                    "[AutoCompact] still over threshold after $compactionsSoFar compaction(s) — stopping",
                )
                return InLoopContextAction.STOP
            }
            // NOTE: deliberately NOT gated on AutoCompactPrefs. That flag
            // governs the SEND-time decision (compact silently vs. ask
            // first) — mid-loop there is nobody to ask, and the alternative
            // to compacting is aborting the user's turn outright. iOS makes
            // the same call: its in-loop branch
            // (AIChatViewModel.swift:4739) never consults
            // autoCompactEnabled either.
            AppLogger.info(
                ChatViewModel.TAG,
                "[AutoCompact] mid-loop compact #${compactionsSoFar + 1}: $tokens / $window tokens " +
                    "(autoCompactPref=${com.openminis.app.data.AutoCompactPrefs.isEnabled()}, not a gate here)",
            )
            appendSystemInfo(
                text = context.getString(R.string.vm_context_filling_compacting, tokens, window),
                iconKind = "compact",
            )
            val previousMarker = _cachedLatestMarker
            roundRuntime?.tokenAttemptStarted()
            val ok = awaitCompaction()
            currentCoroutineContext().ensureActive()
            val committed = ok && _cachedLatestMarker?.id != previousMarker?.id &&
                _cachedLatestMarker?.lastCompactedMessageId != previousMarker?.lastCompactedMessageId
            roundRuntime?.compactionFinished(committed)
            if (!ok || !committed) {
                // [T-compact-noop-recovery] A false return no longer means
                // "the turn is dead": it can also be a no-op compact (nothing
                // left to fold) or a transient provider failure. Re-measure the
                // payload the next request would actually carry; if it is back
                // under the threshold, proceed instead of stopping the turn.
                // This is the second half of the livelock fix: the first half
                // is ChatViewModelCompactExt reporting already-compacted as
                // success, this one covers every other false path.
                //
                // [T-compact-no-progress] ok-but-uncommitted IS that
                // already-covered no-op: the marker did not move, so the
                // payload is unchanged and returning COMPACTED would let the
                // next iteration read the same over-threshold estimate and
                // fire compactAll again (iOS: lastInLoopCompactionMadeNoProgress
                // — a compaction that did not shrink the request is not
                // retried). Treat it like a failure: proceed only if the
                // re-measured payload is under the threshold, else STOP.
                _lastTurnContextTokens.value = 0
                val after = contextTokensForPolicy()
                if (after > 0 && policy.check(after, window) != ContextPolicy.CheckResult.OK) {
                    AppLogger.warning(
                        ChatViewModel.TAG,
                        "[AutoCompact] compaction ${if (ok) "made no progress" else "returned false"} and the payload is still " +
                            "$after / $window — stopping",
                    )
                    return InLoopContextAction.STOP
                }
                AppLogger.info(
                    ChatViewModel.TAG,
                    "[AutoCompact] compaction ${if (ok) "made no progress" else "returned false"} but the payload is now " +
                        "$after / $window — proceeding",
                )
                return InLoopContextAction.COMPACTED
            }
            // [T-android-auto-compact-inloop] Invalidate the stale reading.
            // `_lastTurnContextTokens` is only refreshed by a usage chunk,
            // which needs a COMPLETED API call — but this path compacts and
            // `continue`s without one. Leaving the pre-compaction value in
            // place made the very next iteration read the same number and
            // compact again immediately, burning the whole budget in
            // seconds (observed on device: two compactions 3s apart, both
            // logging an identical 66358). Zeroing it makes the guard
            // PROCEED once, so the next real response measures the
            // post-compaction size and the decision is made on fresh data.
            _lastTurnContextTokens.value = 0
            InLoopContextAction.COMPACTED
        }

        // EXHAUSTED is only ever returned by `exhaustedOnly` tiers — windows
        // under 64K, where ContextPolicy sets compactThreshold = 0 precisely
        // BECAUSE the window is too small for auto-compact to pay for itself
        // (the summary plus re-appended recent turns would eat the headroom
        // it just freed). Attempting a "rescue" compaction here would
        // contradict the policy, so stop and let the user decide.
        ContextPolicy.CheckResult.EXHAUSTED -> {
            AppLogger.warning(
                ChatViewModel.TAG,
                "[AutoCompact] exhausted on a no-auto-compact tier ($tokens / $window) — stopping",
            )
            InLoopContextAction.STOP
        }
    }
}


/** Same atomic compactor and the same seal/swap continuation as the token path. */
private suspend fun ChatViewModel.inLoopRoundContextCheck(
    runtime: RoundCompactRuntime?,
): InLoopContextAction {
    if (runtime == null) return InLoopContextAction.PROCEED
    val decision = runtime.decision()
    if (decision == RoundCompactPolicy.Decision.PROCEED) return InLoopContextAction.PROCEED
    if (decision == RoundCompactPolicy.Decision.STOP) {
        runtime.stopReason = "Round handoff paused: no safe tool boundary or the summary reserve is spent. Resume to retry; history is unchanged."
        AppLogger.warning(ChatViewModel.TAG, "[RoundCompact] stopped at ${runtime.state.cycleRounds}/${runtime.policy.roundLimit}")
        return InLoopContextAction.STOP
    }
    val before = _cachedLatestMarker
    runtime.attemptStarted()
    AppLogger.info(
        ChatViewModel.TAG,
        "[RoundCompact] reason=$decision requests=${runtime.state.requests} " +
            "cycle=${runtime.state.cycleRounds}/${runtime.policy.roundLimit} " +
            "reserve=${runtime.policy.reserveRounds}",
    )
    val ok = awaitCompaction()
    currentCoroutineContext().ensureActive()
    val after = _cachedLatestMarker
    // compactAll's already-covered branch reports true. That is useful for
    // tokens, but cannot mint a fresh round cycle without advancing the anchor.
    val committed = ok && after != null && after.id != before?.id &&
        !after.lastCompactedMessageId.isNullOrBlank() &&
        after.lastCompactedMessageId != before?.lastCompactedMessageId
    runtime.compactionFinished(committed)
    if (committed) {
        _lastTurnContextTokens.value = 0
        return InLoopContextAction.COMPACTED
    }
    AppLogger.warning(ChatViewModel.TAG, "[RoundCompact] failed/no-op; keeping cycle and history")
    return if (decision == RoundCompactPolicy.Decision.COMPACT_FOR_RESERVE) {
        runtime.stopReason = "Round handoff failed; paused with history and round count preserved. Resume to retry."
        InLoopContextAction.STOP
    } else {
        // The early window permits progress before retry, never a tight loop.
        InLoopContextAction.PROCEED
    }
}
