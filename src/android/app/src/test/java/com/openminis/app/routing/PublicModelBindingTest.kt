package com.openminis.app.routing

import com.openminis.app.data.model.LLMModel
import com.openminis.app.gateway.router.Router
import org.junit.Assert.*
import org.junit.Test

class PublicModelBindingTest {
    @Test fun `public model binding round trips without a provider entry`() {
        val binding = PublicModelBinding("model:module-public", LLMModel("wire", "Public model", "router", supportsReasoning = true))
        assertEquals(binding, PublicModelBinding.decode(binding.encode()))
        assertFalse(binding.encode().contains("apiKey"))
        assertNull(PublicModelBinding.decode("{\"type\":\"entry\",\"entryId\":\"legacy\"}"))
    }

    @Test fun `restored unavailable public model remains selected and returns a deferred provider`() {
        val facade = ModelFacade(emptyList(), Router())
        facade.restoreSelection("session", "model:offline")
        assertEquals("model:offline", facade.selectedModelId("session", "some-default-entry"))
        val model = LLMModel("wire", "Unavailable chosen model", "router")
        assertEquals(model, facade.providerOrDeferred("model:offline", model).model)
        assertEquals("model:offline", facade.publicModelIdForEntry(ModelFacade.ENTRY_PREFIX + "model:offline"))
    }
}
