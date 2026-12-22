package com.openminis.app.ui.chat

import com.openminis.app.data.repository.MemoryLineAnchor
import java.util.Collections
import java.util.WeakHashMap

/**
 * [T-hook-dedupe] Per-VM anchors of the native memory lines the last prompt
 * build put into the system prompt. ChatViewModel.kt sits at its architecture
 * line ceiling, so the state lives here next to the hook code that reads it
 * (same pattern as ToolSetDelta's vmToolTrackers).
 */
private val vmResidentLineAnchors: MutableMap<ChatViewModel, List<String>> =
    Collections.synchronizedMap(WeakHashMap())

/** 16-hex anchors of the native lines the last prompt build admitted. */
internal var ChatViewModel.residentLineAnchors: List<String>
    get() = vmResidentLineAnchors[this].orEmpty()
    set(value) {
        vmResidentLineAnchors[this] = value
    }

/**
 * Cache key fragment for [ChatViewModel.refreshExternalHookPrompt]: the anchor
 * set changes whenever a new daily log / recall note enters the prompt, so the
 * cached hook block must not be reused across that change.
 */
internal fun ChatViewModel.hookAnchorKey(): String {
    val anchors = hookInjectedAnchors()
    return if (anchors.isEmpty()) "0" else "${anchors.size}:${anchors.hashCode()}"
}

/**
 * [T-hook-dedupe] Native memory lines already visible to the model this turn:
 * the admitted prompt block (standing rules + daily window) plus every recall
 * note line delivered earlier this session. The plugin hook receives these as
 * `injected.line_hashes` and skips matching rows, so a memory that is already
 * in the prompt is never injected a second time as a summarized hit.
 */
internal fun ChatViewModel.hookInjectedAnchors(): List<String> {
    if (residentLineAnchors.isEmpty() && announcedRecallKeys.isEmpty()) return emptyList()
    val out = LinkedHashSet<String>(residentLineAnchors)
    // announcedRecallKeys entries are "day:line" (see newRecallReminder); hash
    // the line part so the anchor matches the plugin row for that line.
    for (key in announcedRecallKeys) {
        val line = key.substringAfter(':', "")
        if (line.isEmpty()) continue
        val hash = MemoryLineAnchor.anchorHash(line)
        if (hash.isNotEmpty()) out += hash
    }
    return out.toList()
}
