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
        Bucket("文本对话", { it.acceptsText && !it.isEmbeddingOnly }, RoutingStrategy.loadBalance),
        Bucket("深度思考", { it.model.supportsReasoning == true }, RoutingStrategy.loadBalance),
        Bucket("读图与 OCR", { it.supportsImageInput }, RoutingStrategy.loadBalance),
        Bucket("读文档", { it.supportsPdfInput }, RoutingStrategy.fallback),
        Bucket("视频理解", { it.supportsVideoInput }, RoutingStrategy.fallback),
        Bucket("语音输入", { it.supportsAudioInput }, RoutingStrategy.fallback),
        Bucket("图片生成", { it.generatesImages }, RoutingStrategy.fallback),
        Bucket("语音合成", { it.generatesAudio }, RoutingStrategy.fallback),
        Bucket("视频生成", { it.generatesVideo }, RoutingStrategy.fallback),
        Bucket("向量嵌入", { it.isEmbeddingOnly }, RoutingStrategy.loadBalance),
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
     * Write [proposals] into the provider config, OVERWRITING the previous
     * automatic grouping: every existing group whose name carries
     * [AutoGroupPlanner.AUTO_PREFIX] is removed first, then the proposals are
     * re-created from scratch (new group ids). Hand-made groups are never
     * touched. Applying the wand twice therefore leaves exactly the groups of
     * the latest run, never a union of old and new buckets.
     *
     * @return `groups written` to `entries grouped`, for the inline result line.
     */
    fun apply(
        providerRepository: com.openminis.app.data.repository.ProviderRepository,
        proposals: List<CatalogGroupProposal>,
    ): Pair<Int, Int> {
        // [T-auto-group-overwrite] 每次自动分组都覆盖上一次的结果：先删掉旧的
        // 自动组（带 AUTO_PREFIX 的），再按本次提案重建；手工分组不动。
        providerRepository.config.value.modelGroups
            .filter { it.name.startsWith(AutoGroupPlanner.AUTO_PREFIX) }
            .forEach { providerRepository.removeGroup(it.id) }
        var grouped = 0
        proposals.forEach { proposal ->
            val entryIds = proposal.models
                .flatMap { model -> model.memberEntryIds }
                .distinct()
            if (entryIds.isEmpty()) return@forEach
            providerRepository.addGroup(
                ModelGroup(
                    name = proposal.label,
                    memberEntryIds = entryIds.toMutableList(),
                    strategy = proposal.strategy,
                ),
            )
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

private val PublicModelChoice.supportsVideoInput: Boolean
    get() = "video" in model.inputModalities.orEmpty()

private val PublicModelChoice.generatesAudio: Boolean
    get() = model.outputModalities.orEmpty().any { it.equals("audio", ignoreCase = true) }

private val PublicModelChoice.generatesVideo: Boolean
    get() = model.outputModalities.orEmpty().any { it.equals("video", ignoreCase = true) }

/** Embedding-only models: declared output has no text, or the id says embed. */
private val PublicModelChoice.isEmbeddingOnly: Boolean
    get() {
        val out = model.outputModalities.orEmpty().map { it.lowercase() }
        if (out.isNotEmpty() && "text" !in out && out.none { it == "image" || it == "audio" || it == "video" }) return true
        val n = (model.id + " " + model.displayName).lowercase()
        return "embedding" in n || "embed-" in n || "-embed" in n
    }
