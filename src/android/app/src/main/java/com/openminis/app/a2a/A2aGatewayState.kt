package com.openminis.app.a2a

/** Process liveness is deliberately separate from HTTP readiness. No credentials belong here. */
enum class A2aGatewayPhase { STOPPED, STARTING, READY, DEGRADED, STOPPING, FAILED }

data class A2aGatewayState(
    val phase: A2aGatewayPhase = A2aGatewayPhase.STOPPED,
    val generation: Long = 0,
    val errorType: String? = null,
)
