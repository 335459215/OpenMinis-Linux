package com.openminis.app.provider

import com.openminis.app.autogroup.AutoGroupPlanner
import com.openminis.app.data.model.ModelGroup
import com.openminis.app.data.model.RoutingStrategy
import com.openminis.app.routing.PublicModelChoice

/**
 * [T-model-catalog-auto-group] One proposed group on the model page.
 *
 * @param label human name shown in the sheet ("文本对话", "读文档", …).
 * @param models the catalog rows that belong to it.
 * @param strategy the routing strategy this group will be created with.
 */
data class CatalogGroupProposal(
    val label: String,
    val models: List<PublicModelChoice>,
    val strategy: RoutingStrategy,
)

/**
 * Capability buckets for the model page's wand.
 *
 * This is the *declared* counterpart to [AutoGroupPlanner]: that planner infers
 * a bucket from name tokens, which is the only thing available before a channel
 * has ever been queried. Here every [PublicModelChoice] already carries real
 * `inputModalities` / `outputModalities` from the model layer, so the bucket is
 * read off the declaration instead of guessed from the name. `qwen-image` is an
 * image generator because it says so, not because its name contains "image".
 *
 * Both use [AutoGroupPlanner.AUTO_PREFIX] so a rebuild from either entry point
 * cleans up after the other: two automatic grouping schemes that could not
 * delete each other's output would leave duplicates behind.
 */
object CatalogGrouping {

    /** A bucket: name plus the predicate that decides membership. */
    private class Bucket(
        val label: String,
        val pick: (PublicModelChoice) -> Boolean,
        val strategy: RoutingStrategy,
    )

    /**
     * Ordered buckets. Every model with text input lands in the first one, so
     * the groups are a refinement (a model can be in several) rather than a
     * partition — a vision model is still a chat model.
     */
    private val BUCKETS = listOf(
        Bucket("文本对话", { it.acceptsText }, RoutingStrategy.loadBalance),
        Bucket("读图与 OCR", { it.supportsImageInput }, RoutingStrategy.loadBalance),
        Bucket("读文档", { it.supportsPdfInput }, RoutingStrategy.fallback),
        Bucket("语音输入", { it.supportsAudioInput }, RoutingStrategy.fallback),
        Bucket("图片生成", { it.generatesImages }, RoutingStrategy.fallback),
    )

    /**
     * Bucket [models] by declared capability.
     *
     * Empty buckets are dropped, so the sheet never offers to create a group
     * with nothing in it. Input order is preserved inside each bucket, which
     * keeps the release-rank ordering the model list already uses.
     */
    fun propose(models: List<PublicModelChoice>): List<CatalogGroupProposal> =
        BUCKETS.mapNotNull { bucket ->
            val members = models.filter(bucket.pick)
            if (members.isEmpty()) {
                null
            } else {
                CatalogGroupProposal(
                    label = AutoGroupPlanner.AUTO_PREFIX + bucket.label,
                    models = members,
                    strategy = bucket.strategy,
                )
            }
        }

    /**
     * Write [proposals] into the provider config.
     *
     * A group with the same name absorbs the proposal's entries instead of
     * creating a second one, so applying the wand twice is idempotent. The
     * strategy is only overwritten on groups this feature owns (the auto
     * prefix), never on a hand-made group that happens to share a name.
     *
     * @return `groups written` to `entries grouped`, for the inline result line.
     */
    fun apply(
        providerRepository: com.openminis.app.data.repository.ProviderRepository,
        proposals: List<CatalogGroupProposal>,
    ): Pair<Int, Int> {
        var grouped = 0
        proposals.forEach { proposal ->
            // The catalog already decided which entries belong to one row; taking
            // its member list (rather than re-deriving one here) is what keeps a
            // group's membership identical to what the picker shows.
            val entryIds = proposal.models
                .flatMap { model -> model.memberEntryIds }
                .distinct()
            if (entryIds.isEmpty()) return@forEach
            val existing = providerRepository.config.value.modelGroups
                .firstOrNull { it.name == proposal.label }
            if (existing != null) {
                val merged = (existing.memberEntryIds + entryIds).distinct()
                existing.memberEntryIds.clear()
                existing.memberEntryIds.addAll(merged)
                existing.strategy = proposal.strategy
                providerRepository.updateGroup(existing)
            } else {
                providerRepository.addGroup(
                    ModelGroup(
                        name = proposal.label,
                        memberEntryIds = entryIds.toMutableList(),
                        strategy = proposal.strategy,
                    ),
                )
            }
            grouped += entryIds.size
        }
        return proposals.size to grouped
    }
}

/** Text input, or a model that declares no input list (text-only by rule). */
private val PublicModelChoice.acceptsText: Boolean
    get() {
        // Local binding, not a smart cast: `inputModalities` is a public property
        // from another module, so the compiler cannot keep the null check alive
        // across the second read.
        val declared = model.inputModalities
        return declared.isNullOrEmpty() || "text" in declared
    }

private val PublicModelChoice.supportsImageInput: Boolean
    get() = "image" in model.inputModalities.orEmpty()

private val PublicModelChoice.supportsPdfInput: Boolean
    get() = "pdf" in model.inputModalities.orEmpty()

private val PublicModelChoice.supportsAudioInput: Boolean
    get() = "audio" in model.inputModalities.orEmpty()

/** The row as a whole declares image output. */
private val PublicModelChoice.generatesImages: Boolean
    get() = model.outputModalities.orEmpty().any { it.equals("image", ignoreCase = true) }
