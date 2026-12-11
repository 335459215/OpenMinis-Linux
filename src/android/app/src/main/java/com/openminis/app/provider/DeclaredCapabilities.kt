package com.openminis.app.provider

import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.model.ModelEntry
import com.openminis.app.data.model.normalizeModalityName

/**
 * [T-model-capability-union] One place that answers "what does this public name
 * actually accept", for every layer that publishes a merged model row.
 *
 * Why this exists: the same name can be served by several channels, and each
 * channel declares its own capability set. Publishing a merged row used to
 * rebuild the capability list from scratch in several places
 * (routing/ModelFacade, gateway/catalog/ModelCatalog, and the settings-side
 * aggregator that has since been deleted), each with its own lossy shorthand. The routing one — the one the chat model
 * picker and every provider-capability check read — kept only `text` and
 * `image`, so a PDF- or audio-capable model advertised itself as text-only, and
 * it copied `supportsReasoning` from a STAMPED model (see
 * applyUnrecognizedModelDefaults, which fills an undeclared flag with `true`),
 * so "supports reasoning" was true for essentially everything.
 *
 * Two rules the callers must respect:
 *  - Declared only. Never read `ModelEntry.model` for capabilities: it carries
 *    the unknown-model stamp, which is the right default for sending a request
 *    and the wrong answer for describing a model.
 *  - Absent stays absent. A channel that says nothing must not be read as a
 *    denial; a channel that explicitly declares a smaller set does not shrink
 *    what another channel can do under the same name.
 */
internal object DeclaredCapabilities {

    /** Display order: the reading order a person expects, with anything new appended alphabetically. */
    private val order = compareBy<String>(
        { name ->
            when (name) {
                "text" -> 0
                "image" -> 1
                "pdf" -> 2
                "audio" -> 3
                "video" -> 4
                else -> 5
            }
        },
        { it },
    )

    /**
     * De-duplicated, normalized, display-ordered. Unspecified input yields an
     * empty list — the caller decides whether that means "unknown" (null) or
     * "text only".
     */
    fun orderedModalities(values: Collection<String>): List<String> =
        values.map { it.normalizeModalityName() }.filter { it.isNotBlank() }.distinct().sortedWith(order)

    /**
     * Union across every channel publishing this name.
     *
     * `reasoning` is three-valued on purpose: true when any channel declares it,
     * false only when a channel explicitly says no and none say yes, null when
     * nobody spoke. The model layer treats null as "not stated", and the
     * capability consumers compare against `true`, so null never promises a
     * feature that was never declared.
     */
    fun union(models: List<LLMModel>): DeclaredCapabilities.Union {
        val modalities = orderedModalities(models.flatMap { it.inputModalities.orEmpty() })
        // Outputs are unioned for the same reason inputs are: the row answers
        // "what can this name produce", and the image-generation group is built
        // from this. Taking the first member's outputs would drop a channel that
        // is the only one declaring image output.
        val outputs = orderedModalities(models.flatMap { it.outputModalities.orEmpty() })
        val reasoning = when {
            models.any { it.supportsReasoning == true } -> true
            models.any { it.supportsReasoning == false } -> false
            else -> null
        }
        return Union(
            supportsReasoning = reasoning,
            inputModalities = modalities.takeIf { it.isNotEmpty() },
            outputModalities = outputs.takeIf { it.isNotEmpty() },
        )
    }

    data class Union(
        val supportsReasoning: Boolean?,
        val inputModalities: List<String>?,
        val outputModalities: List<String>? = null,
    )
}

/**
 * The model as its channels declared it, with user overrides applied and the
 * unknown-model stamp left off. See [DeclaredCapabilities] for why the stamp
 * must not be read as a capability statement.
 */
internal val ModelEntry.declared: LLMModel
    get() = baseModel.copy(
        displayName = overrides.displayName ?: baseModel.displayName,
        supportsReasoning = overrides.supportsReasoning ?: baseModel.supportsReasoning,
        inputModalities = overrides.inputModalities ?: baseModel.inputModalities,
        outputModalities = overrides.outputModalities ?: baseModel.outputModalities,
        maxThinkingLevel = overrides.maxThinkingLevel ?: baseModel.maxThinkingLevel,
    )
