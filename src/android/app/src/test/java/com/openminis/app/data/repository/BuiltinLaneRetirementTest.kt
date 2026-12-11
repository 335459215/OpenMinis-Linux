package com.openminis.app.data.repository

import com.openminis.app.data.model.ProviderConfig
import com.openminis.app.data.model.ProviderCredential
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Retired builtin lanes must not survive an upgrade as dead provider rows.
 * [T-free-lanes-removed]
 *
 * Dropping a lane from the build does not remove the instance it seeded — the
 * row lives on in the config pointing at a host nothing answers, so every
 * refresh fails and the model picker keeps offering models that cannot answer.
 * [BuiltinLaneRetirement] is the single decision point for which shipped rows
 * are dead, and [ProviderConfigStore.purgeRetiredBuiltInLanes] is its only
 * caller.
 *
 * The free lanes (OpenCode Zen, Kilo) were removed wholesale: their code, the
 * manifest asset, the seeding pass and the recovery UI are all gone, so their
 * ids live in [BuiltinLaneRetirement.RETIRED_IDS] as the only memory that an
 * existing install still has rows under them.
 */
class BuiltinLaneRetirementTest {

    private fun instance(id: String) = ProviderInstance(
        id = id,
        label = id,
        providerType = ProviderType.openAI,
        credentialType = ProviderCredential.apiKey,
    )

    private fun configOf(vararg ids: String) = ProviderConfig(
        instances = ids.map { instance(it) }.toMutableList(),
    )

    @Test
    fun residentsAreNeverRetired() {
        // The a2a bridge row is ours and alive: retiring it on boot would wipe
        // its models, group membership and credentials every cold start.
        val resident = BuiltinLaneRetirement.RESIDENT_INSTANCE_IDS.first()
        assertFalse(resident in BuiltinLaneRetirement.RETIRED_IDS)

        val doomed = BuiltinLaneRetirement.instancesToPurge(configOf(resident))
        assertEquals(emptyList<String>(), doomed)
    }

    @Test
    fun theRemovedFreeLanesAreRetired() {
        // The ids this build no longer ships, kept so an upgrade cleans up.
        assertTrue("builtin-opencode-zen" in BuiltinLaneRetirement.RETIRED_IDS)
        assertTrue("builtin-kilo" in BuiltinLaneRetirement.RETIRED_IDS)
        assertTrue("builtin-a2a-gateway" in BuiltinLaneRetirement.RETIRED_IDS)
    }

    @Test
    fun onlyBuiltinRowsAreReturned() {
        val config = configOf(
            "user-own-relay",
            "builtin-opencode-zen",
            "builtin-kilo",
            "another-user-row",
        )
        val doomed = BuiltinLaneRetirement.instancesToPurge(config)
        assertEquals(listOf("builtin-opencode-zen", "builtin-kilo"), doomed)
    }

    @Test
    fun userProvidersAreNeverCandidates() {
        val config = configOf("openai-1", "anthropic-2", "my-relay")
        assertEquals(emptyList<String>(), BuiltinLaneRetirement.instancesToPurge(config))
    }

    @Test
    fun anyUnknownBuiltinPrefixIsStale() {
        // Nothing else seeds a `builtin-` row in this build (the free-lane
        // manifest is gone), so an unrecognised one can only be a leftover.
        val config = configOf("builtin-something-old")
        assertEquals(listOf("builtin-something-old"), BuiltinLaneRetirement.instancesToPurge(config))
    }

    @Test
    fun orderFollowsTheConfig() {
        val config = configOf("builtin-kilo", "user-row", "builtin-opencode-zen")
        assertEquals(
            listOf("builtin-kilo", "builtin-opencode-zen"),
            BuiltinLaneRetirement.instancesToPurge(config),
        )
    }
}
