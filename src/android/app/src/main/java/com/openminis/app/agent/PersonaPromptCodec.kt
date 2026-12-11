package com.openminis.app.agent

import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON codec for the persona prompt index.
 *
 * [T-persona-codec-split] Moved out of `PersonaPromptLibrary.kt` verbatim: that
 * file had crossed the architecture ceiling, and the codec is pure — it takes a
 * string and returns a [PersonaPromptIndex], touches no files and holds no
 * state, so it is the one piece that can leave without dragging any I/O with it.
 *
 * Round-trip invariant: [serialize] always writes [PersonaPromptLogic.normalizeIndex]
 * output, so `parse(serialize(x))` is normalised even when `x` was not. That is
 * what lets a hand-edited `index.json` carry a stale `selectedId` without
 * silently pinning the wrong persona.
 */
object PersonaPromptCodec {
    fun parse(json: String): PersonaPromptIndex {
        if (json.isBlank()) return PersonaPromptLogic.emptyIndex()
        return try {
            val root = JSONObject(json)
            val prompts = mutableListOf<PersonaPromptEntry>()
            val arr = root.optJSONArray("prompts") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                prompts += PersonaPromptEntry(
                    id = id,
                    fileName = o.optString("fileName").ifBlank { id },
                    storedName = o.optString("storedName"),
                    builtin = o.optBoolean("builtin") || id == PersonaPromptLogic.BUILTIN_ID,
                )
            }
            val providers = mutableMapOf<String, String>()
            val sel = root.optJSONObject("providerSelections")
            if (sel != null) {
                val keys = sel.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = sel.optString(k)
                    if (k.isNotBlank() && v.isNotBlank()) providers[k] = v
                }
            }
            PersonaPromptLogic.normalizeIndex(
                PersonaPromptIndex(
                    prompts = prompts,
                    selectedId = root.optString("selectedId"),
                    providerSelections = providers,
                ),
            )
        } catch (_: Exception) {
            PersonaPromptLogic.emptyIndex()
        }
    }

    fun serialize(index: PersonaPromptIndex): String {
        val normalized = PersonaPromptLogic.normalizeIndex(index)
        val arr = JSONArray()
        for (p in normalized.prompts) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("fileName", p.fileName)
                    .put("storedName", p.storedName)
                    .put("builtin", p.builtin),
            )
        }
        val providers = JSONObject()
        for ((k, v) in normalized.providerSelections) providers.put(k, v)
        return JSONObject()
            .put("prompts", arr)
            .put("selectedId", normalized.selectedId)
            .put("providerSelections", providers)
            .toString()
    }
}