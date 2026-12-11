package com.openminis.app.data

import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.model.ModelEntry
import com.openminis.app.data.model.hasAudioInput
import com.openminis.app.data.model.hasAudioOutput
import com.openminis.app.data.model.hasImageInput

/**
 * When a bound model group is asked to handle a turn that needs a modality
 * the currently selected member lacks, prefer a credentialed member that
 * actually supports it. Hard input requirements never fall back to an unsupported pool.
 */
enum class ModelCapability {
    IMAGE_INPUT,
    AUDIO_INPUT,
    AUDIO_OUTPUT,
    ;

    fun isSupportedBy(model: LLMModel): Boolean = when (this) {
        IMAGE_INPUT -> model.hasImageInput
        AUDIO_INPUT -> model.hasAudioInput
        AUDIO_OUTPUT -> model.hasAudioOutput
    }
}

data class RoutingDecision(
    val needed: Set<ModelCapability>,
    val members: List<ModelEntry>,
    val reason: String?,
)

object CapabilityRouter {

    fun neededForImages(hasImage: Boolean): Set<ModelCapability> =
        if (hasImage) setOf(ModelCapability.IMAGE_INPUT) else emptySet()

    @Suppress("UNUSED_PARAMETER")
    fun neededForTask(userText: String?, hasImage: Boolean): Set<ModelCapability> =
        // Text is an optional hint, not proof that a binary input exists.
        neededForImages(hasImage)

    fun decide(
        available: List<ModelEntry>,
        needed: Set<ModelCapability>,
        selectedId: String? = null,
    ): RoutingDecision {
        val members = pickMembers(available, needed)
        val capable = available.filter { entry -> needed.all { it.isSupportedBy(entry.model) } }
        val reason = when {
            needed.isEmpty() -> null
            capable.isEmpty() ->
                "no group member supports required ${needed.joinToString()}"
            selectedId != null && members.none { it.id == selectedId } &&
                available.any { it.id == selectedId } ->
                "routed away from $selectedId: need ${needed.joinToString()}"
            needed.isNotEmpty() -> "need ${needed.joinToString()}"
            else -> null
        }
        return RoutingDecision(needed, members, reason)
    }

    fun pickMembers(
        available: List<ModelEntry>,
        needed: Set<ModelCapability>,
    ): List<ModelEntry> {
        if (needed.isEmpty() || available.isEmpty()) return available
        val hit = available.filter { entry ->
            needed.all { it.isSupportedBy(entry.model) }
        }
        return hit
    }

}
