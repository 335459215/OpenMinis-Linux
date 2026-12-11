package com.openminis.app.provider

/**
 * OpenCode Zen host recognition.
 * [T-free-lanes-removed]
 *
 * The keyless free lane is gone from this build (code, assets, seeding and the
 * recovery UI were removed by request), but the HOST CHECK stays: a user can
 * still add Opencode Zen as an ordinary OpenAI-compatible provider with their
 * own key, and Zen speaks its own error dialect
 * (`{"type":"error","error":{"type":"ModelError"|"RegionError"|"FreeTierError"}}`)
 * that the generic OpenAI mapping would misread as a bad key.
 *
 * Recognition covers all four spellings the service has used, so a base URL
 * written as `opencode.ai/zen/v1`, `opencode.ai/inference/v1`,
 * `inference.opencode.ai/v1` or `gateway.opencode.ai/v1` all get the dialect
 * mapping in [com.openminis.app.provider.openai.OpenAIProviderErrors].
 */
internal object ZenEndpoint {

    /** True when [baseURL] points at any Zen spelling. */
    fun isZenHost(baseURL: String?): Boolean =
        baseURL != null && (
            baseURL.contains("opencode.ai/zen", ignoreCase = true) ||
                baseURL.contains("opencode.ai/inference", ignoreCase = true) ||
                baseURL.contains("inference.opencode.ai", ignoreCase = true) ||
                baseURL.contains("gateway.opencode.ai", ignoreCase = true)
            )
}