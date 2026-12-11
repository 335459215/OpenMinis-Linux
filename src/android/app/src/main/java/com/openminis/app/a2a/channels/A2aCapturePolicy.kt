package com.openminis.app.a2a.channels

import org.json.JSONObject
import java.util.Base64

/** A readiness hint only. The module must still validate the captured session with its service. */
fun captureClaimsMatch(rule: A2aSessionCaptureRule, cookies: List<A2aCapturedCookie>): Boolean =
    rule.cookieClaims.all { condition ->
        val value = cookies.firstOrNull { it.name == condition.cookieName }?.value
        val claim = runCatching {
            val payload = value?.takeIf { it.length <= 32_768 }?.split('.')?.getOrNull(1) ?: return@runCatching null
            JSONObject(String(Base64.getUrlDecoder().decode(payload), Charsets.UTF_8)).opt(condition.claim)?.toString()
        }.getOrNull()
        claim == condition.expected
    }
