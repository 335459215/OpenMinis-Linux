package com.openminis.app.gateway.router

/** A reservation belongs to one router and one request; callers cannot manufacture it. */
class RouteLease internal constructor(
    internal val token: Long,
    val candidate: RouteCandidate,
    val stickyKey: String?,
)
