package com.openminis.app.routing

import com.openminis.app.data.model.*
import com.openminis.app.gateway.router.RouteCandidate
import com.openminis.app.gateway.router.Router
import com.openminis.app.provider.LLMProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ModelFacadeTest {
    private class FakeSource(private val firstMode: String = "fail", override val kind: ModelSourceKind = ModelSourceKind.API) : ModelSourceAdapter {
        override val id = "fake"
        var bindings = mutableListOf<String>()
        var publicCalls = 0
        val targets = listOf("channel-A", "channel-B").mapIndexed { order, channel ->
            RouteTarget(RouteTargetRef(id, channel, "wire-model"), "public-model",
                LLMModel("wire-model", "Model", "fake"), "entry-$channel", order)
        }
        override suspend fun targets() = targets
        override suspend fun candidates(target: RouteTarget, request: ModelRouteRequest) = listOf(
            RouteCandidate(target.ref.channelId, target.ref.channelId, target.ref.remoteModel, 0, target.order))
        override suspend fun bind(target: RouteTarget, candidate: RouteCandidate, request: ModelRouteRequest): SourceBinding {
            bindings.add(target.ref.channelId)
            return SourceBinding(object : LLMProvider {
                override val name = target.ref.channelId
                override var model = target.model
                override suspend fun sendMessage(messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int,
                    temperature: Double?, imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>,
                    thinkingLevel: ThinkingLevel, extraHeaders: Map<String,String>): LLMResponse {
                    publicCalls++
                    return sendMessageClamped(messages, systemPrompt, maxTokens, temperature, imageParts, tools, thinkingLevel, extraHeaders)
                }
                override suspend fun sendMessageClamped(messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int,
                    temperature: Double?, imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>,
                    thinkingLevel: ThinkingLevel, extraHeaders: Map<String,String>): LLMResponse {
                    if (name == "channel-A") throw LLMError.TransientError("unavailable")
                    return LLMResponse("from-B", "stop", null)
                }
                override fun streamMessageClamped(messages: List<LLMMessage>, systemPrompt: String?, maxTokens: Int,
                    temperature: Double?, imageParts: List<LLMMessage.ImagePart>, tools: List<AgentToolDefinition>,
                    thinkingLevel: ThinkingLevel, systemStablePrefixLen: Int, extraHeaders: Map<String,String>) = flow {
                    if (name == "channel-A") {
                        if (firstMode == "cancel") throw CancellationException("stop")
                        if (firstMode == "partial") { emit(LLMStreamChunk.Text("partial-A")); delay(1) }
                        throw LLMError.TransientError("unavailable")
                    }
                    emit(LLMStreamChunk.Text("from-B"))
                }
            }, CallAttribution(target.legacyEntryId, target.ref.channelId, null, null))
        }
    }

    @Test fun `one public model references two independent channels without binding during browsing`() = runTest {
        val source = FakeSource()
        val facade = ModelFacade(listOf(source), Router())
        facade.refresh()
        val choice = facade.catalog.value.models.single()
        assertEquals("public-model", choice.label)
        assertEquals(2, choice.targetCount)
        assertTrue(source.bindings.isEmpty())
        assertEquals(choice.id, facade.publicModelIdForEntry("entry-channel-A"))
        assertEquals(choice.id, facade.publicModelIdForEntry("entry-channel-B"))
        val result = facade.provider(choice.id).sendMessageClamped(emptyList(), null, 128, null,
            emptyList(), emptyList(), ThinkingLevel.OFF, emptyMap())
        assertEquals("from-B", result.text)
        assertEquals(listOf("channel-A", "channel-B"), source.bindings)
    }

    @Test fun `same channel cannot publish one public name twice`() = runTest {
        val source = FakeSource()
        val duplicate = object : ModelSourceAdapter by source {
            override suspend fun targets() = listOf(source.targets.first(), source.targets.first().copy(
                ref = source.targets.first().ref.copy(remoteModel = "other-wire")))
        }
        try { ModelFacade(listOf(duplicate), Router()).refresh(); fail("expected duplicate rejection") }
        catch (_: IllegalArgumentException) {}
    }

    @Test fun `cancellation does not cross to another channel`() = runTest {
        val source = FakeSource("cancel")
        val facade = ModelFacade(listOf(source), Router())
        facade.refresh()
        try {
            facade.provider(facade.catalog.value.models.single().id).streamMessageClamped(emptyList(), null, 128,
                null, emptyList(), emptyList(), ThinkingLevel.OFF, -1, emptyMap()).toList()
            fail("expected cancellation")
        } catch (_: CancellationException) {}
        assertEquals(listOf("channel-A"), source.bindings)
    }

    @Test fun `committed partial output is never replayed on another channel`() = runTest {
        val source = FakeSource("partial")
        val facade = ModelFacade(listOf(source), Router())
        facade.refresh()
        val chunks = mutableListOf<LLMStreamChunk>()
        try {
            facade.provider(facade.catalog.value.models.single().id).streamMessageClamped(emptyList(), null, 128,
                null, emptyList(), emptyList(), ThinkingLevel.OFF, -1, emptyMap()).collect { chunks.add(it) }
            fail("expected partial failure")
        } catch (_: PartialStreamFailure) {}
        assertEquals(listOf("partial-A"), chunks.filterIsInstance<LLMStreamChunk.Text>().map { it.text })
        assertEquals(listOf("channel-A"), source.bindings)
    }

    @Test fun `binding string never reveals private channel headers`() = runTest {
        val source = FakeSource()
        val target = source.targets.first()
        val request = ModelRouteRequest(RoutingExecutionContext(), "public")
        val bound = source.bind(target, source.candidates(target, request).first(), request)
        val guarded = SourceBinding(bound.provider, bound.attribution, mapOf("X-Minis-Bridge-Token" to "synthetic-secret"))
        assertFalse(guarded.toString().contains("synthetic-secret"))
    }

    @Test fun `alias mapping changes only a route reference and keeps channels independent`() = runTest {
        val source = FakeSource()
        val store = MemoryModelAliasStore()
        val facade = ModelFacade(listOf(source), Router(), store)
        facade.refresh()
        facade.mapAlias(source.targets.first().ref, "friendly-model")
        assertEquals(listOf("friendly-model", "public-model"), facade.catalog.value.models.map { it.label })
        assertEquals(listOf("public-model", "public-model"), source.targets.map { it.publicName })
        val route = facade.catalog.value.models.single { it.label == "friendly-model" }
        assertEquals(listOf(source.targets.first().ref), facade.targetReferences(route.id))
        assertTrue(source.bindings.isEmpty())
    }

    @Test fun `offline module cannot prevent ordinary relay catalog refresh or execution`() = runTest {
        val api = FakeSource()
        var offline = false
        val module = object : ModelSourceAdapter {
            override val id = "module-offline"
            override suspend fun targets(): List<RouteTarget> {
                if (offline) throw java.io.IOException("offline")
                return listOf(RouteTarget(RouteTargetRef(id, "module-channel", "module-wire"), "module-model",
                    LLMModel("module-wire", "Module", "module")))
            }
            override suspend fun candidates(target: RouteTarget, request: ModelRouteRequest) = emptyList<RouteCandidate>()
            override suspend fun bind(target: RouteTarget, candidate: RouteCandidate, request: ModelRouteRequest): SourceBinding =
                error("offline source must not bind")
        }
        val facade = ModelFacade(listOf(api, module), Router())
        facade.refresh()
        offline = true
        facade.refresh()
        assertFalse(facade.catalog.value.models.single { it.label == "module-model" }.available)
        val choice = facade.catalog.value.models.single { it.label == "public-model" }
        assertTrue(choice.available)
        assertEquals("from-B", facade.provider(choice.id).sendMessageClamped(emptyList(), null, 128, null,
            emptyList(), emptyList(), ThinkingLevel.OFF, emptyMap()).text)
    }

    @Test fun `module dispatch bypasses API-only application middleware while API sources keep it`() = runTest {
        for (kind in listOf(ModelSourceKind.API, ModelSourceKind.MODULE)) {
            val source = FakeSource(kind = kind)
            val facade = ModelFacade(listOf(source), Router())
            facade.refresh()
            facade.provider(facade.catalog.value.models.single().id).sendMessageClamped(emptyList(), null, 128, null,
                emptyList(), emptyList(), ThinkingLevel.OFF, mapOf("User-Agent" to "unrelated-API-identity"))
            assertEquals(if (kind == ModelSourceKind.MODULE) 0 else 2, source.publicCalls)
        }
    }

    /**
     * [T-model-capability-union] The merged row is the only capability statement
     * the chat picker and ProviderCapabilities get, and it used to answer with a
     * two-value guess (`text+image` or `text`) plus a reasoning flag read off the
     * stamped model. A name backed by channels that declare pdf, audio and image
     * therefore advertised itself as text-only, and reasoning was true for models
     * that never claimed it.
     *
     * Each pair here is (stamped model, declared model) — the same shape
     * ProviderModelSourceAdapter produces, because the two differ: the stamped
     * one is what a request is built from, the declared one is what a channel
     * actually stated.
     */
    private class DeclaringSource(
        private val declared: List<Pair<LLMModel, LLMModel>>,
        /** The routing identity this channel publishes; a provider channel uses the wire id. */
        private val publicName: String = "public-model",
    ) : ModelSourceAdapter {
        override val id = "declaring"
        override suspend fun targets() = declared.mapIndexed { order, (stamped, statement) ->
            RouteTarget(RouteTargetRef(id, "channel-$order", stamped.id), publicName, stamped,
                "entry-$order", order, declaredModel = statement)
        }
        override suspend fun candidates(target: RouteTarget, request: ModelRouteRequest) = listOf(
            RouteCandidate(target.ref.channelId, target.ref.channelId, target.ref.remoteModel, 0, target.order))
        override suspend fun bind(target: RouteTarget, candidate: RouteCandidate, request: ModelRouteRequest): SourceBinding =
            error("capability tests never bind")
    }

    /** An undeclared model as the rest of the app sees it: washed through the unknown-model stamp. */
    private fun stamped(id: String, declaredReasoning: Boolean? = null,
        declaredInputs: List<String>? = null) = LLMModel(id, "Model", "fake",
        supportsReasoning = declaredReasoning, inputModalities = declaredInputs)
        .let { com.openminis.app.data.model.applyUnrecognizedModelDefaults(it) }

    @Test fun `merged model keeps every modality a channel declares`() = runTest {
        val source = DeclaringSource(listOf(
            stamped("wire", declaredInputs = listOf("text", "pdf")) to
                LLMModel("wire", "Model", "fake", inputModalities = listOf("text", "pdf")),
            stamped("wire", declaredInputs = listOf("text", "image", "audio", "video")) to
                LLMModel("wire", "Model", "fake", inputModalities = listOf("text", "image", "audio", "video")),
        ))
        val facade = ModelFacade(listOf(source), Router())
        facade.refresh()
        val merged = facade.catalog.value.models.single().model.inputModalities
        assertEquals(listOf("text", "image", "pdf", "audio", "video"), merged)
    }

    @Test fun `an undeclared model does not inherit the stamped reasoning claim`() = runTest {
        val declared = LLMModel("wire", "Model", "fake", supportsReasoning = null)
        // The stamp turns the null into true; the merged row must read the
        // declaration instead, or every silent catalog entry reads as reasoning.
        assertEquals(true, stamped("wire").supportsReasoning)
        val source = DeclaringSource(listOf(stamped("wire") to declared))
        val facade = ModelFacade(listOf(source), Router())
        facade.refresh()
        assertNotEquals(true, facade.catalog.value.models.single().model.supportsReasoning)
    }

    @Test fun `merged model claims reasoning as soon as one channel declares it`() = runTest {
        val source = DeclaringSource(listOf(
            stamped("wire", declaredReasoning = false) to LLMModel("wire", "Model", "fake", supportsReasoning = false),
            stamped("wire", declaredReasoning = true) to LLMModel("wire", "Model", "fake", supportsReasoning = true),
        ))
        val facade = ModelFacade(listOf(source), Router())
        facade.refresh()
        assertEquals(true, facade.catalog.value.models.single().model.supportsReasoning)
    }

    @Test fun `a channel that stays silent does not erase what another channel declared`() = runTest {
        val source = DeclaringSource(listOf(
            stamped("wire") to LLMModel("wire", "Model", "fake"),
            stamped("wire", declaredReasoning = true, declaredInputs = listOf("text", "pdf")) to
                LLMModel("wire", "Model", "fake", supportsReasoning = true, inputModalities = listOf("text", "pdf")),
        ))
        val facade = ModelFacade(listOf(source), Router())
        facade.refresh()
        val merged = facade.catalog.value.models.single().model
        assertEquals(listOf("text", "pdf"), merged.inputModalities)
        assertEquals(true, merged.supportsReasoning)
    }

    /**
     * [T-model-catalog-single-source] The catalog row has to carry the entries it
     * merged, because the model page's wand turns a row into a `ModelGroup` and a
     * group is a list of entry ids. When the row could not say which entries it
     * stood for, the grouping code re-derived them from a second, differently
     * keyed aggregation — which is how a group could end up holding a model the
     * picker showed under a different row.
     */
    @Test fun `a merged row names every entry it merged`() = runTest {
        val source = FakeSource()
        val facade = ModelFacade(listOf(source), Router())
        facade.refresh()
        val choice = facade.catalog.value.models.single()
        assertEquals(listOf("entry-channel-A", "entry-channel-B"), choice.memberEntryIds)
    }

    /**
     * The placeholder row `providerOrDeferred` builds for a public id that is not
     * (yet) in the catalog has no entries behind it. `memberEntryIds` defaults to
     * empty so that path cannot claim members it does not have — a group written
     * from it would name an entry id that does not resolve.
     */
    @Test fun `a row built without members defaults to no members`() {
        val placeholder = PublicModelChoice(
            id = "model:deferred",
            label = "Deferred",
            model = LLMModel("wire", "Deferred", "fake"),
            representativeEntryId = null,
            targetCount = 0,
            available = false,
        )
        assertEquals(emptyList<String>(), placeholder.memberEntryIds)
    }

    /**
     * [T-catalog-readable-name] The row's label is the routing identity; the
     * name on screen is the model's own displayName. A provider channel's public
     * name IS the wire id, so the page printed `wire` for a model the detail page
     * called `Model`. Both surfaces have to agree on what the model is called.
     */
    @Test fun `a merged row keeps the readable display name`() = runTest {
        val source = DeclaringSource(listOf(
            stamped("wire") to LLMModel("wire", "Baidu: ERNIE-5.5-Flash-Preview (free)", "fake"),
        ), publicName = "wire")
        val facade = ModelFacade(listOf(source), Router())
        facade.refresh()
        val choice = facade.catalog.value.models.single()
        assertEquals("wire", choice.label)
        assertEquals("Baidu: ERNIE-5.5-Flash-Preview (free)", choice.displayLabel)
        assertEquals("Baidu: ERNIE-5.5-Flash-Preview (free)", choice.model.displayName)
    }

    /**
     * A channel that publishes no display name still has to render something, and
     * the public name is the only name it has. This is the gateway/module case: a
     * module model is `LLMModel(model.id, model.label, "module", …)`, so the two
     * already match and the fallback never fires — but an entry saved before
     * display names existed has a blank one.
     */
    @Test fun `a row with no display name falls back to its public name`() = runTest {
        val source = DeclaringSource(listOf(
            LLMModel("wire", "", "fake") to LLMModel("wire", "", "fake"),
        ), publicName = "wire")
        val facade = ModelFacade(listOf(source), Router())
        facade.refresh()
        assertEquals("wire", facade.catalog.value.models.single().displayLabel)
    }
}
