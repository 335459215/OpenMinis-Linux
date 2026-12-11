package com.openminis.app.routing

import java.util.Locale
import java.util.TreeMap

private val authenticationHeaders = setOf("authorization", "x-api-key", "api-key", "proxy-authorization", "cookie")
private val portableHeaders = setOf("x-request-id", "traceparent", "tracestate")

internal fun mergeApiRouteHeaders(sourceHeaders: Map<String, String>, caller: Map<String, String>,
    sourceInstanceId: String?, callerInstanceId: String?): Map<String, String> {
    val merged = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
    sourceHeaders.forEach { (name, value) ->
        if (!name.isPrivateBridgeHeader()) merged[name] = value
    }
    val sameSource = !sourceInstanceId.isNullOrBlank() && sourceInstanceId == callerInstanceId
    caller.forEach { (name, value) ->
        val normalized = name.lowercase(Locale.ROOT)
        if (!name.isPrivateBridgeHeader() && normalized !in authenticationHeaders &&
            (sameSource || normalized in portableHeaders)) merged[name] = value
    }
    return merged
}

private fun String.isPrivateBridgeHeader(): Boolean = startsWith("x-minis-", ignoreCase = true)
