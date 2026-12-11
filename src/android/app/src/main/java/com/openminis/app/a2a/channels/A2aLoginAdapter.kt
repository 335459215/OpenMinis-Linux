package com.openminis.app.a2a.channels

/** Declarative Android host hooks live inside their channel pack, beside the module manifest. */
data class A2aLoginAdapter(
    val sourceCommit: String,
    val sourcePath: String,
    val sms: A2aSmsAdapter? = null,
    val official: A2aOfficialAdapter? = null,
    val credentialFallbackAllowed: Boolean = false,
    val manualMethod: A2aLoginMethod? = null,
)
data class A2aSmsAdapter(
    val path: String,
    val ticketKey: String,
    val fields: Map<String, String> = emptyMap(),
    val phonePattern: String = ".{1,64}",
    val codePattern: String = ".{1,32}",
    val captchaUrlPath: List<String> = emptyList(),
    val captchaHosts: Set<String> = emptySet(),
)
data class A2aOfficialAdapter(
    val directImportUrl: String? = null,
    val allowedHosts: Set<String> = emptySet(),
    val callbackScheme: String? = null,
    val capture: A2aSessionCaptureRule? = null,
    val userAgent: String? = null,
    val allowLoopback: Boolean = false,
    val defaultMethodIndex: Long? = null,
)
enum class A2aLoginCompletion { SERVER_SESSION, CALLBACK_URL, COOKIE_IMPORT }
enum class A2aCaptureEncoding { COOKIE_HEADER, COOKIE_JAR_JSON, FIELDS_JSON }
data class A2aSessionCaptureRule(
    val domains: Set<String>,
    val requiredAnyCookieNames: Set<String> = emptySet(),
    val cookieNames: Set<String> = emptySet(),
    val excludedCookieNames: Set<String> = emptySet(),
    val excludedCookiePrefixes: Set<String> = emptySet(),
    val encoding: A2aCaptureEncoding = A2aCaptureEncoding.COOKIE_HEADER,
    val cookieFields: Map<String, String> = emptyMap(),
    val storageFields: List<A2aStorageField> = emptyList(),
    val importPayloadField: String? = null,
    val importObject: Boolean = false,
    val stableMillis: Long = 4_000,
    val cookieClaims: List<A2aCookieClaim> = emptyList(),
)
data class A2aCookieClaim(val cookieName: String, val claim: String, val expected: String)
data class A2aStorageField(val origin: String, val key: String, val payloadField: String, val jsonValueField: String? = null)
data class A2aOfficialLoginSpec(
    val channelId: String,
    val id: String,
    val loginUrl: String,
    val allowedHosts: Set<String>,
    val completionCondition: A2aLoginCompletion,
    val callbackScheme: String? = null,
    val captureRule: A2aSessionCaptureRule? = null,
    val userAgent: String? = null,
    val allowLoopback: Boolean = false,
    val externalBrowser: Boolean = false,
) {
    override fun toString(): String = "A2aOfficialLoginSpec(channelId=$channelId, completion=$completionCondition)"
}
data class A2aCapturedCookie(val domain: String, val name: String, val value: String) {
    override fun toString(): String = "A2aCapturedCookie(domain=$domain, name=$name)"
}
class A2aCapturedSession(
    val cookies: List<A2aCapturedCookie>,
    /** key is the exact declared origin + newline + localStorage key. */
    val storage: Map<String, String> = emptyMap(),
    val userAgent: String? = null,
) {
    override fun toString(): String = "A2aCapturedSession(cookies=${cookies.size}, storageFields=${storage.size})"
}
