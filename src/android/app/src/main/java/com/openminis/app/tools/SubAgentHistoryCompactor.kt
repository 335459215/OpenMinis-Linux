package com.openminis.app.tools

import com.openminis.app.data.model.AgentContentPart
import com.openminis.app.data.model.LLMMessage
import com.openminis.app.util.SecretMasking
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64
import kotlin.coroutines.coroutineContext

/**
 * Sliding-window compaction of old tool results. Replacement is transactional:
 * prepare nonempty excerpts, archive the COMPLETE input, then publish excerpts
 * with deterministic read-back references. No model/tool call (in particular no
 * spawn_agent) is involved. Without an archive writer this is a lossless no-op.
 */
object SubAgentHistoryCompactor {
    private const val PER_RESULT_CAP = 12_000
    private const val TOTAL_BUDGET = 120_000L
    private const val KEEP_FRESH = 4
    private const val HEAD = 1_500
    private const val TAIL = 500
    private val ARCHIVE_REF = Regex(
        "\\[sub-agent history archive: (/var/minis/workspace/tool-spill/[A-Za-z0-9._-]+\\.txt)\\]",
    )

    /**
     * Never mutates [history], including on a failed/empty summary or failed
     * write. [archive] must return only AFTER the full snapshot is durable.
     * [summarize] is an injectable pure excerpt builder, not an agent request.
     * Header values are accepted solely for masking accidental echoes; neither
     * the headers nor provider configuration are serialized into the archive.
     */
    suspend fun compact(
        history: List<LLMMessage>,
        archive: suspend (String) -> String? = { null },
        sensitiveValues: Collection<String> = emptyList(),
        summarize: suspend (content: String, toolName: String) -> String = ::excerpt,
    ): List<LLMMessage> {
        coroutineContext.ensureActive()
        if (estimateChars(history) <= TOTAL_BUDGET) return history
        val toolResultIndices = history.indices.filter { idx ->
            val msg = history[idx]
            msg.role == LLMMessage.Role.USER && msg.contentParts.any { it is AgentContentPart.ToolResult }
        }
        val fresh = toolResultIndices.takeLast(KEEP_FRESH).toHashSet()
        try {
            val replacements = linkedMapOf<Pair<Int, Int>, String>()
            for ((index, msg) in history.withIndex()) {
                if (index in fresh || msg.role != LLMMessage.Role.USER) continue
                for ((partIndex, part) in msg.contentParts.withIndex()) {
                    if (part !is AgentContentPart.ToolResult || part.content.length <= PER_RESULT_CAP) continue
                    val summary = summarize(part.content, part.name)
                    coroutineContext.ensureActive()
                    // Do not publish partial compactions if ANY excerpt failed.
                    if (summary.isBlank()) return history
                    replacements[index to partIndex] = summary
                }
            }
            if (replacements.isEmpty()) return history
            val inherited = linkedSetOf<String>()
            for (msg in history) {
                inherited.addAll(references(msg.content))
                for (part in msg.contentParts) {
                    when (part) {
                        is AgentContentPart.Text -> inherited.addAll(references(part.text))
                        is AgentContentPart.ToolResult -> inherited.addAll(references(part.content))
                        else -> Unit
                    }
                }
            }
            coroutineContext.ensureActive()
            val path = archive(archiveText(history, sensitiveValues))?.trim()
            coroutineContext.ensureActive()
            if (!ToolOutputSpill.isSpillGuestPath(path)) return history
            inherited.add(checkNotNull(path))
            val refs = inherited.joinToString("\n") { "[sub-agent history archive: $it]" }
            return history.mapIndexed { index, msg ->
                if (replacements.keys.none { it.first == index }) return@mapIndexed msg
                msg.copy(contentParts = msg.contentParts.mapIndexed { partIndex, part ->
                    val summary = replacements[index to partIndex]
                    if (summary == null || part !is AgentContentPart.ToolResult) part else part.copy(
                        content = "$summary\n\nFull original history (secrets redacted); use file_read to retrieve:\n$refs",
                    )
                })
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return history
        }
    }

    private fun references(text: String): List<String> =
        ARCHIVE_REF.findAll(text).map { it.groupValues[1] }.toList()

    private fun excerpt(content: String, toolName: String): String = buildString {
        append(ToolOutputPolicy.safeSubstring(content, 0, HEAD))
        append("\n\n…[sub-agent history compaction: excerpt of earlier `")
        append(toolName)
        append("` output; full original is archived below]…\n\n")
        append(ToolOutputPolicy.safeSubstring(content, content.length - TAIL, content.length))
    }

    /** Structured snapshot, not data-class toString (which loses image bytes). */
    private fun archiveText(history: List<LLMMessage>, sensitiveValues: Collection<String>): String {
        val sensitive = sensitiveValues.filter { it.isNotBlank() }.distinct().sortedByDescending { it.length }
        fun redact(value: String): String {
            var safe = value
            for (secret in sensitive) safe = safe.replace(secret, SecretMasking.REPLACEMENT)
            return SecretMasking.mask(ToolOutputPolicy.redactEnvVars(safe))
        }
        fun text(value: String?): Any = value?.let(::redact) ?: JSONObject.NULL
        fun bytes(value: ByteArray?): Any = value?.let { Base64.getEncoder().encodeToString(it) } ?: JSONObject.NULL
        val messages = JSONArray()
        for (msg in history) {
            val parts = JSONArray()
            for (part in msg.contentParts) {
                parts.put(when (part) {
                    is AgentContentPart.Text -> JSONObject().put("type", "text").put("text", text(part.text))
                    is AgentContentPart.ToolUse -> JSONObject().put("type", "tool_use")
                        .put("id", text(part.id)).put("name", text(part.name))
                        // Redact the decoded JSON, including escaped string values.
                        .put("input", redactJson(part.input, ::redact))
                        .put("thoughtSignature", text(part.thoughtSignature))
                    is AgentContentPart.ToolResult -> JSONObject().put("type", "tool_result")
                        .put("id", text(part.id)).put("name", text(part.name)).put("content", text(part.content))
                        .put("isError", part.isError).put("imageData", bytes(part.imageData))
                        .put("imageMimeType", text(part.imageMimeType)).put("imageLinuxPath", text(part.imageLinuxPath))
                    is AgentContentPart.ImageData -> JSONObject().put("type", "image")
                        .put("data", bytes(part.data)).put("mimeType", text(part.mimeType))
                        .put("linuxPath", text(part.linuxPath)).put("noVisionPlaceholder", text(part.noVisionPlaceholder))
                })
            }
            messages.put(JSONObject().put("role", msg.role.value).put("content", text(msg.content))
                .put("dbMessageId", text(msg.dbMessageId)).put("reasoningContent", text(msg.reasoningContent))
                .put("contentParts", parts).put("imageParts", JSONArray().apply {
                    msg.imageParts.forEach { image ->
                        put(JSONObject().put("data", bytes(image.data)).put("mimeType", text(image.mimeType))
                            .put("linuxPath", text(image.linuxPath)).put("noVisionPlaceholder", text(image.noVisionPlaceholder)))
                    }
                }).put("audioParts", JSONArray().apply {
                    msg.audioParts.forEach { audio ->
                        put(JSONObject().put("format", text(audio.format)).put("base64Data", text(audio.base64Data)))
                    }
                }))
        }
        return JSONObject().put("format", "sub-agent-history-v1").put("messages", messages).toString(2)
    }

    private fun redactJson(node: Any?, redact: (String) -> String): Any? = when (node) {
        is JSONObject -> JSONObject().apply {
            node.keys().forEach { key -> put(redact(key), redactJson(node.get(key), redact)) }
        }
        is JSONArray -> JSONArray().apply {
            for (i in 0 until node.length()) put(redactJson(node.get(i), redact))
        }
        is String -> redact(node)
        else -> node
    }

    private fun estimateChars(history: List<LLMMessage>): Long = history.sumOf { msg ->
        msg.content.length.toLong() + msg.contentParts.sumOf { part ->
            when (part) {
                is AgentContentPart.ToolResult -> part.content.length.toLong()
                is AgentContentPart.Text -> part.text.length.toLong()
                else -> 0L
            }
        }
    }
}
