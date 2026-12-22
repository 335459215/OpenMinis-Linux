package com.openminis.app.ui.chat

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import com.openminis.app.data.model.LLMUsage
import com.openminis.app.data.model.ThinkingLevel
import com.openminis.app.data.repository.MultiAgentSettings
import com.openminis.app.logging.AppLogger
import com.openminis.app.service.ActiveRun

/**
 * [T-team-invoke-nudge] EFFICIENT mode should not depend on the model
 * *choosing* to delegate. When a run did real work itself (several tool calls)
 * and never touched a dispatch tool, the loop tail pushes it once to put the
 * remaining steps on the board and hand the parallel slices to sub-agents.
 *
 * Hung off [nudgePlanBoardCloseFor] (already called at the loop tail) instead
 * of adding statements to runAgentLoopBody — that JVM method is already at
 * the 64 KB bytecode ceiling.
 */
object TeamInvokeNudge {
    const val MAX_NUDGES = 1

    private val DISPATCH_TOOLS = setOf("spawn_agent", "dispatch_agents", "agent_plan")

    // [T-team-invoke-nudge-per-run] Keyed by session AND run generation: the
    // old session-only key burnt the one nudge for the whole app lifetime, so
    // a later turn that again did everything alone was never reminded.
    private val nudgedRuns = java.util.Collections.synchronizedMap(
        object : java.util.LinkedHashMap<String, Boolean>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?) = size > 64
        },
    )

    /** One push per run: marks (session, runGeneration) and returns the text, or null when none is owed. */
    fun nudgeOnce(sessionId: String, toolUseNames: List<String>, mode: String, enabled: Boolean, runGeneration: Long = 0L): String? {
        val key = "$sessionId#$runGeneration"
        if (nudgedRuns.containsKey(key)) return null
        val text = nudge(toolUseNames, mode, enabled, 0) ?: return null
        nudgedRuns[key] = true
        return text
    }

    fun nudge(toolUseNames: List<String>, mode: String, enabled: Boolean, nudgesUsed: Int): String? {
        if (!enabled || nudgesUsed >= MAX_NUDGES) return null
        if (MultiAgentSettings.isSavingMode(mode)) return null
        if (toolUseNames.any { it in DISPATCH_TOOLS }) return null
        val workCalls = toolUseNames.count { it.isNotBlank() }
        if (workCalls < 3) return null
        return "<system-reminder>\nTeam invoke mode is EFFICIENT, but this run made $workCalls tool calls " +
            "without ever calling spawn_agent or agent_plan. Do not finish the multi-step task alone. " +
            "Now: (1) call agent_plan op=replace with the remaining steps, (2) dispatch the independent " +
            "slices in ONE spawn_agent tasks[] call, (3) verify the results and finish the rest. " +
            "If the remaining work is truly a single atomic step, say so in one line and close the task.\n" +
            "</system-reminder>"
    }
}

internal suspend fun ChatViewModel.nudgeTeamInvokeFor(
    isFinalTurn: Boolean,
    sessionId: String,
    allToolBlocks: List<AssistantBlock>,
    turnStartBlockIndex: Int,
    allToolInputs: Map<String, String>,
    lastUsage: LLMUsage?,
    turnReasoningContent: String?,
    turnThinkingLevel: ThinkingLevel,
    accumulatedText: String,
    activeRun: ActiveRun?,
): PlanBoardCloseResult {
    if (!isFinalTurn || activeRun?.isStopped == true) return PlanBoardCloseResult.NONE
    val names = allToolBlocks.filter { it.kind == "tool_use" }.map { it.toolName }
    val msg = TeamInvokeNudge.nudgeOnce(
        sessionId = sessionId,
        toolUseNames = names,
        mode = multiAgentSettings.teamInvokeMode.value,
        enabled = multiAgentSettings.enabled.value,
        runGeneration = activeRun?.generation ?: 0L,
    ) ?: return PlanBoardCloseResult.NONE
    val turnParts = buildTurnParts(allToolBlocks, turnStartBlockIndex, allToolInputs)
    val blockMeta = allToolBlocks.filter { it.kind == "tool_use" }.associateBy { it.id }
    persistAssistantTurnForRun(
        checkNotNull(activeRun) { "Agent loop has no persistence owner" }, turnParts, lastUsage, turnReasoningContent, blockMeta, accumulatedText,
        requestedLevel = turnThinkingLevel,
    )
    if (activeRun?.isStopped == true) return PlanBoardCloseResult.STOPPED
    appendBoundedHistory(
        LLMMessage(role = LLMMessage.Role.USER, content = msg, contentParts = listOf(AgentContentPart.Text(msg))),
    )
    AppLogger.info(ChatViewModel.TAG_STREAM, "team invoke nudge delivered (session=$sessionId)")
    return PlanBoardCloseResult.NUDGED
}
