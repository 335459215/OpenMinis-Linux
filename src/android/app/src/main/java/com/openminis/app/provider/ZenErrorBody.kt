package com.openminis.app.provider

import org.json.JSONObject

/**
 * One parsed OpenCode Zen structured refusal:
 * `{"type":"error","error":{"type":"FreeTierError"|…,"message":…}}`.
 *
 * [T-free-lanes-removed] This used to live in `FreeLaneBodies.kt` and was shared
 * with the free-lane classifier. The lanes are gone; the reader stays because the
 * chat error mapper still needs it — a user who brings their own Zen key gets
 * these same structured bodies back, and `ModelError` / `RegionError` carry
 * semantics the generic HTTP mapping cannot see.
 *
 * [envelopeType] is the OUTER `type` field ("" when the body did not arrive as a
 * bare JSON object, e.g. an SSE frame); [errorType]/[errorMessage] come from the
 * nested `error` object.
 */
internal data class ZenErrorBody(
    val envelopeType: String,
    val errorType: String,
    val errorMessage: String,
) {
    companion object {
        /**
         * Null when [body] carries no structured `error` object in either
         * spelling (bare JSON or SSE `data:` frame).
         */
        fun parse(body: String): ZenErrorBody? {
            val error = errorObject(body) ?: return null
            return ZenErrorBody(
                envelopeType = bareEnvelopeType(body),
                errorType = error.optString("type"),
                errorMessage = error.optString("message"),
            )
        }

        /** The outer `type` of the bare spelling; "" for SSE frames/unparseable bodies. */
        private fun bareEnvelopeType(body: String): String = runCatching {
            JSONObject(body).optString("type")
        }.getOrDefault("")

        /**
         * The first structured `error` object, or null when the body carries none.
         *
         * Reads both spellings — the bare JSON object, and the same object inside
         * an SSE `data:` frame — because that is a property of HTTP+SSE, not of an
         * upstream. Deliberately strict about what counts as an error object:
         * `error` must be a nested JSON object. A string-shaped
         * `{"error":"Model is unavailable."}` has no structure to read, so it
         * returns null and the generic mapping speaks. The substring pre-check
         * keeps a long successful stream from being parsed at all.
         */
        private fun errorObject(body: String): JSONObject? {
            if (body.isEmpty() || !body.contains("error")) return null
            bareError(body)?.let { return it }
            if (!body.contains("data:")) return null
            return body.lineSequence()
                .map { it.substringAfter("data:", "").trim() }
                .filter { it.length > 1 && it != "[DONE]" && it.contains("error") }
                .firstNotNullOfOrNull { bareError(it) }
        }

        private fun bareError(json: String): JSONObject? = runCatching {
            JSONObject(json).optJSONObject("error")
        }.getOrNull()
    }
}
