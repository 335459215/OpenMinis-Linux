package com.openminis.app.tools

import com.openminis.app.data.model.LLMStreamChunk
import com.openminis.app.provider.ProviderKeyGate
import com.openminis.app.provider.streamStallWatchdog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow

/**
 * [T-025] Queueing for the shared provider bucket is not a network stall.
 *
 * `LLMProvider.streamMessage` already takes [ProviderKeyGate] itself, but it
 * does so *inside* the flow, after `streamStallWatchdog` was attached by the
 * caller. A lane queued behind a sibling's stream would therefore spend that
 * sibling's remaining stream time on the first-event budget and be killed as a
 * "stall" before its own request even started.
 *
 * Taking the permit here, in the same coroutine, makes the provider's own
 * acquisition a reentrant no-op ([ProviderKeyGate.withPermit] tracks held keys
 * per coroutine), so the watchdog is only armed against a request that really
 * is on the wire. The permit is released when the block returns — before the
 * runner executes the turn's tools.
 */
internal fun subAgentRequestFlow(
    gateKey: String,
    firstTimeoutMs: Long,
    idleTimeoutMs: Long,
    firstContentTimeoutMs: Long = firstTimeoutMs,
    firstContentReason: String = "sub-agent stream connected but no first token " +
        "within ${firstTimeoutMs / 1000}s",
    request: () -> Flow<LLMStreamChunk>,
): Flow<LLMStreamChunk> = channelFlow {
    // [T-subagent-own-routing-budget] 每次子代理请求（= 每个 LLM turn 的一次
    // stream 调用）用全新 RoutingExecutionContext：request() 在收集者上下文里
    // 构造，FacadeModelProvider 的 claimAttempt() 从这里取预算。子代理此前
    // 继承父 agent loop 的外层上下文（SendExt 给整个 runAgentLoop 只建一个，
    // maxAttempts=32），父+多个 lane 的每轮请求共享这 32 次，长任务或并行
    // 派发时必然耗尽并全体抛 "request budget exhausted"——而主循环每回合
    // 走 routeAttemptContext() 新建，所以主代理照常可用。
    val parent = coroutineContext[com.openminis.app.routing.RoutingExecutionContext]
    val fresh = com.openminis.app.routing.RoutingExecutionContext(
        sessionId = parent?.sessionId,
        attribution = parent?.attribution,
    )
    ProviderKeyGate.withPermit(gateKey) {
        kotlinx.coroutines.withContext(fresh) {
            request().streamStallWatchdog(
                firstTimeoutMs = firstTimeoutMs,
                idleTimeoutMs = idleTimeoutMs,
                firstContentTimeoutMs = firstContentTimeoutMs,
                firstContentReason = firstContentReason,
            ).collect { send(it) }
        }
    }
}
