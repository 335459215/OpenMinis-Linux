package com.openminis.app.gateway.router

/** Frozen non-secret channel transport configuration from the same structural DB revision. */
data class RouteConnection(val protocol: String, val baseUrl: String, val headersJson: String = "{}")
