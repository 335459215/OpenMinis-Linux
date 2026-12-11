package com.openminis.app.data.repository

import com.openminis.app.data.model.ProviderConfig

/**
 * Which config rows belong to a built-in lane this build no longer ships.
 * [T-free-lanes-removed]
 *
 * A retired lane leaves two things behind on an install that used it: the
 * provider row seeded under its id and the models the row listed. The
 * descriptor is gone, so nothing refreshes the row any more — and nothing
 * else in the app knows the id was ever ours. [RETIRED_IDS] is that memory,
 * and this is the only reader: the boot purge asks it which instances to
 * hand to [ProviderRepository.removeInstance], which owns the full cleanup
 * (models, groups, agent-loop membership, tombstones, credentials, OAuth,
 * voice shadow, last-used pointer, thinking rules).
 *
 * Pure by construction — no Context, no repository, no I/O — so the decision
 * is a JVM test rather than a device behaviour. Keeping it separate from the
 * removal is what makes "add a retired id, get a clean upgrade" a one-line
 * change for the next lane we retire, instead of a second cleanup routine.
 *
 * The free lanes (OpenCode Zen, Kilo) were removed wholesale — code, assets,
 * seeding, recovery UI — so their ids moved into [RETIRED_IDS]: an existing
 * install upgrades, the boot purge removes the rows exactly once, and no
 * code path can re-seed them because none exists any more.
 */
internal object BuiltinLaneRetirement {

    /**
     * Instance ids this build still ships that are NOT lanes, so they must
     * never appear in [RETIRED_IDS] — but they are still ours and alive.
     *
     * The Agent2API bridge registers its own provider row under a `builtin-`
     * id ([com.openminis.app.a2a.A2aProviderBridge.INSTANCE_ID], duplicated
     * here as a literal to keep this package free of an app/a2a dependency).
     * The boot purge retires every `builtin-` row it does not recognise, so
     * without this set the bridge's row — and with it the model rows, group
     * membership, agent-loop slots and credentials that hang off the id — is
     * deleted on every cold start and only partly rebuilt by the gateway's
     * own sync (which re-adds the row and models, never the groups).
     *
     * The value is a storage id, not a name: renaming it would orphan every
     * existing install.
     */
    val RESIDENT_INSTANCE_IDS: Set<String> = setOf("builtin-agent2api-local")

    /**
     * Instance ids of built-in lanes earlier builds seeded and this build no
     * longer ships:
     *
     * - `builtin-a2a-gateway` — the local a2a gateway, whose process, payload
     *   and lane all left the APK.
     * - `builtin-opencode-zen` / `builtin-kilo` — the keyless free lanes,
     *   removed by design (user request): no seeding, no recovery entry, no
     *   preset, nothing left that could resurrect them.
     *
     * These ids are load-bearing precisely because the descriptors are gone:
     * an install that ever carried one of these lanes still has a provider
     * row and model rows keyed by the id, and this list is the only thing
     * that tells the boot purge they are ours to remove.
     */
    val RETIRED_IDS: Set<String> = setOf(
        "builtin-a2a-gateway",
        "builtin-opencode-zen",
        "builtin-kilo",
    )

    /**
     * Instance ids present in [config] that a retired lane owns, in config
     * order. User-built providers are never candidates: they do not carry
     * the `builtin-` prefix. Residents ([RESIDENT_INSTANCE_IDS]) are never
     * candidates either, and that check comes first — a resident is ours and
     * alive, and putting the check in the caller instead would make the
     * guarantee only as good as every future caller remembering it.
     */
    fun instancesToPurge(config: ProviderConfig): List<String> =
        config.instances.map { it.id }.filter { id ->
            when {
                id in RESIDENT_INSTANCE_IDS -> false
                id in RETIRED_IDS -> true
                // Any other `builtin-` row is a lane this build never seeded
                // (the free-lane manifest is gone too), so it is stale by
                // definition: the only builtin rows this build ships are the
                // residents above.
                id.startsWith("builtin-") -> true
                else -> false
            }
        }
}
