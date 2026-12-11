package com.openminis.app.data.repository

import com.openminis.app.data.model.ProviderCredential
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.data.model.ProviderType
import org.junit.Assert.*
import org.junit.Test

class CatalogRuntimeRevisionTest {
    private fun instance(id: String, type: ProviderType = ProviderType.openAI) = ProviderInstance(
        id = id, label = id, providerType = type, credentialType = ProviderCredential.apiKey,
        customBaseURL = "http://localhost", createdAt = 0,
    )

    @Test fun stoppedRuntimeCannotPublishAnOlderCatalog() {
        val provider = instance("stopped-test")
        val captured = ModelCatalogConnection.from(provider, 0, 0)
        CatalogRuntimeRevision.invalidate(provider.id)
        var writes = 0
        assertFalse(CatalogRuntimeRevision.publishIfCurrent(captured) { writes++; true })
        assertEquals(0, writes)
        assertTrue(CatalogRuntimeRevision.publishIfCurrent(ModelCatalogConnection.from(provider, 0, 0)) { writes++; true })
        assertEquals(1, writes)
    }

    @Test fun gatewayMutationInvalidatesEveryGatewayViewButNoIndependentRelay() {
        val first = ModelCatalogConnection.from(instance("gateway-a", ProviderType.gateway), 0, 0)
        val second = ModelCatalogConnection.from(instance("gateway-b", ProviderType.gateway), 0, 0)
        val relay = ModelCatalogConnection.from(instance("unchanged-relay"), 0, 0)
        CatalogRuntimeRevision.invalidateGateway()
        assertFalse(CatalogRuntimeRevision.publishIfCurrent(first) { true })
        assertFalse(CatalogRuntimeRevision.publishIfCurrent(second) { true })
        assertTrue(CatalogRuntimeRevision.publishIfCurrent(relay) { true })
    }
}
