package com.openminis.app.ui.settings

import com.openminis.app.navigation.Routes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Protect entry-point reachability when regrouping the settings home. */
class SettingsCatalogTest {
    @Test
    fun everyExistingFeatureHasExactlyOneCategory() {
        val destinations = SettingsCategory.entries.flatMap { it.groups.flatten() }
        // [T-one-gateway] 32, not 33: A2A was merged into GATEWAY.
        // [T-model-catalog-aggregate] 33, not 32: the all-models page joined.
        // [T-network-row-lives-on-index] 32, not 33: NETWORK left CONNECTIONS
        // because the index prints it directly, which made it the one
        // destination with two rows one level apart.
        assertEquals(32, destinations.size)
        assertEquals(
            SettingsDestination.entries.toSet() - INDEX_ONLY_DESTINATIONS,
            destinations.toSet(),
        )
        assertEquals(destinations.size, destinations.toSet().size)
        // Index-only rows must still be printed on the index, or they lose
        // every entry point at once.
        assertTrue(settingsIndexModelRows.containsAll(INDEX_ONLY_DESTINATIONS))
    }

    /**
     * [T-index-models-four] The index has to PRINT every destination, not merely
     * catalogue it.
     *
     * This is the assertion whose absence let 模型组 and Token 用量 sit in
     * SettingsCategory.MODELS while no screen offered them: the catalogue test
     * above only says each destination lives in some category, which was true the
     * whole time. Reachability is decided by what the settings root renders — a
     * destination that is catalogued but unrendered needs a deep link to reach,
     * which is the same as gone.
     *
     * [T-settings-flat-root] The root prints the two halves directly: MODELS is
     * expanded into rows ([settingsIndexModelRows]) because it is not a page,
     * and every other category is a row that opens its own page
     * ([settingsIndexCategories]).
     */
    @Test
    fun theIndexRendersEveryCatalogueEntry() {
        assertEquals(
            SettingsDestination.entries.toSet(),
            (settingsIndexModelRows + settingsIndexCategories.flatMap { it.groups.flatten() }).toSet(),
        )
        // MODELS must not also be printed as a category row, or the index would
        // show a page that does not exist and hide its children behind it.
        assertFalse(SettingsCategory.MODELS in settingsIndexCategories)
        assertTrue(SettingsDestination.MODEL_GROUPS in settingsIndexModelRows)
        assertTrue(SettingsDestination.USAGE in settingsIndexModelRows)
    }

    @Test
    fun theIndexOnlyRowsAreNotAlsoPrintedByACategory() {
        // [T-network-row-lives-on-index] A destination that a category prints
        // AND the index prints gets two rows one level apart, and the deeper
        // page opens onto the row you just came from. Overlap here is what
        // search then reports twice.
        val inCategories = SettingsCategory.entries.flatMap { it.groups.flatten() }.toSet()
        assertEquals(emptySet<SettingsDestination>(), inCategories intersect INDEX_ONLY_DESTINATIONS)
    }

    @Test
    fun runtimeTuningRemainsReachableThroughAgentSettings() {
        assertTrue(SettingsDestination.RUNTIME in SettingsCategory.AGENT.groups.flatten())
        assertEquals(Routes.AGENT_RUNTIME, SettingsDestination.RUNTIME.route)
        assertTrue(SettingsCategory.AGENT.groups.flatten().containsAll(listOf(
            SettingsDestination.MULTI_AGENT,
            SettingsDestination.LIFECYCLE_HOOKS,
            SettingsDestination.SOUL,
        )))
    }

    @Test
    fun credentialsAndGrantsAreGroupedAwayFromToolLaunchers() {
        val connections = SettingsCategory.CONNECTIONS.groups.flatten()
        assertTrue(connections.containsAll(listOf(SettingsDestination.ENV_VARS, SettingsDestination.SSH_HOSTS)))
        val tools = SettingsCategory.TOOLS.groups.flatten()
        assertFalse(SettingsDestination.PERMISSIONS in tools)
        assertFalse(SettingsDestination.ENV_VARS in tools)
    }

    @Test
    fun categoryIdsSurviveRouteRestorationAndUnknownIdsAreRejected() {
        assertEquals(SettingsCategory.entries.size, SettingsCategory.entries.map { it.id }.toSet().size)
        SettingsCategory.entries.forEach { category ->
            assertEquals(category, SettingsCategory.fromId(category.id))
            assertEquals("settings/category/${category.id}", Routes.settingsCategory(category.id))
        }
        assertNull(SettingsCategory.fromId(null))
        assertNull(SettingsCategory.fromId("removed-or-corrupt"))
    }

    @Test
    fun externalAndSheetActionsRemainExplicitAndDoNotNavigateToBlankRoutes() {
        // [T-one-gateway] A2A is gone: the settings list used to show two gateways
        // ("网关" and "Agent2API 网关") for what is a single local gateway.
        assertEquals(setOf(
            SettingsDestination.SSH_WORKSPACE,
            SettingsDestination.PRIVACY_POLICY,
            SettingsDestination.FEEDBACK,
        ), SettingsDestination.entries.filter { it.route == null }.toSet())
        assertTrue(SettingsDestination.entries.mapNotNull { it.route }.all { it.isNotBlank() })
    }

    @Test
    fun searchFindsHiddenDescriptionsAndCombinesTermsAcrossFields() {
        assertTrue(matchesSettingsSearch("retry", "Agent", "Runtime", "Compaction and retry settings"))
        assertTrue(matchesSettingsSearch("  AGENT   retry  ", "Agent", "Retry options"))
        assertTrue(matchesSettingsSearch("压缩", "智能体", "自动压缩阈值"))
        assertFalse(matchesSettingsSearch("retry network", "Agent", "Retry options"))
        assertFalse(matchesSettingsSearch("unrelated", "Agent", "Memory"))
        assertTrue(matchesSettingsSearch("   ", "Any setting"))
    }
}
