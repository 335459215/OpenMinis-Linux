package com.openminis.app.routing

import android.content.Context
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.data.model.LLMError
import com.openminis.app.data.model.ProviderInstance
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import com.openminis.app.provider.LLMProvider
import com.openminis.app.provider.SamplingIdentity
import java.util.WeakHashMap

/** Application-local facade registry; the existing ProviderRepository remains configuration authority. */
object ModelFacadeRuntime {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val facades = WeakHashMap<ProviderRepository, ModelFacade>()
    @Volatile private var active: Pair<ProviderRepository, ModelFacade>? = null
    @Volatile private var installed: Pair<Context, ProviderRepository>? = null

    /** Installs only references; no preferences, assets, JSON, credentials or source construction on Main. */
    fun install(context: Context, repository: ProviderRepository) {
        installed = context.applicationContext to repository
    }

    fun get(context: Context, repository: ProviderRepository): ModelFacade = synchronized(facades) {
        install(context, repository)
        facades[repository] ?: run {
            val source = ProviderModelSourceAdapter(context.applicationContext, repository)
            val native = com.openminis.app.gateway.GatewayRuntime.repository?.let { gateway -> GatewayModelSourceAdapter(gateway) { alias ->
                val config = repository.config.value
                val ids = config.instances.filter { it.providerType == com.openminis.app.data.model.ProviderType.gateway }
                    .mapTo(HashSet()) { it.id }
                config.modelEntries.firstOrNull { it.providerInstanceId in ids && it.model.id == alias }?.id
            } }
            val module = A2aModuleModelSourceAdapter(context.applicationContext)
            val facade = ModelFacade(listOfNotNull(source, native, module), aliases = PreferencesModelAliasStore(context.applicationContext))
            facades[repository] = facade
            active = repository to facade
            scope.launch {
                repository.awaitConfigLoaded()
                source.changes.collectLatest { refresh(facade) }
            }
            scope.launch { module.changes.collectLatest { refresh(facade) } }
            facade
        }
    }

    fun knowsTransport(provider: LLMProvider): Boolean = SamplingIdentity.of(provider).isNotBlank()

    fun stableAccountRef(instanceId: String, fingerprint: String): String =
        if (installed?.second?.instance(instanceId)?.credentialType == com.openminis.app.data.model.ProviderCredential.oauth)
            "oauth" else fingerprint

    suspend fun forTransport(provider: LLMProvider): LLMProvider? {
        val instanceId = SamplingIdentity.of(provider).takeIf { it.isNotBlank() } ?: return null
        val (context, repository) = installed
            ?: throw LLMError.ProviderError("Model routing runtime is unavailable for this channel")
        val (instance, facade) = withContext(Dispatchers.IO) {
            repository.awaitConfigLoaded()
            val instance = requireEnabledTransport(instanceId, repository::instance)
            instance to get(context, repository).also { if (it.catalog.value.models.isEmpty()) it.refresh() }
        }
        val legacyModule = instance.id == com.openminis.app.a2a.A2aProviderBridge.INSTANCE_ID
        val source = if (legacyModule) "module" else if (instance.providerType == com.openminis.app.data.model.ProviderType.gateway) "gateway" else "provider"
        val id = facade.publicModelIdForTarget(source, instanceId, provider.model.id)
            ?: if (source != "provider") facade.catalog.value.models.firstOrNull { it.label == provider.model.id }?.id else null
        if (id != null) return facade.provider(id)
        if (source != "provider") throw com.openminis.app.data.model.LLMError.ProviderError("Selected routed model is unavailable")
        val explicit = ModelFacade(listOf(ExplicitTransportSourceAdapter(provider, instanceId, repository)), facade.router)
        explicit.refresh()
        return explicit.provider(explicit.catalog.value.models.single().id)
    }

    suspend fun operationOwner(provider: LLMProvider): Pair<String, com.openminis.app.gateway.router.Router>? {
        val instanceId = SamplingIdentity.of(provider).takeIf { it.isNotBlank() } ?: return null
        return operationOwnerById(instanceId)
    }

    suspend fun operationOwnerById(instanceId: String): Pair<String, com.openminis.app.gateway.router.Router>? {
        val (context, repository) = installed ?: return null
        repository.awaitConfigLoaded()
        val instance = repository.instance(instanceId)?.takeIf { it.isEnabled }
            ?: throw com.openminis.app.data.model.LLMError.ProviderError("Selected operation channel is unavailable")
        if (instance.id == com.openminis.app.a2a.A2aProviderBridge.INSTANCE_ID)
            throw com.openminis.app.data.model.LLMError.ProviderError("Module operations require their owned operation adapter")
        return instanceId to withContext(Dispatchers.IO) { get(context, repository).router }
    }

    fun register(context: Context, repository: ProviderRepository, source: ModelSourceAdapter) {
        val facade = get(context, repository)
        facade.register(source)
        scope.launch { refresh(facade); source.changes.collectLatest { refresh(facade) } }
    }

    fun refreshAsync(context: Context, repository: ProviderRepository) {
        val facade = get(context, repository)
        scope.launch { refresh(facade) }
    }

    private suspend fun refresh(facade: ModelFacade) {
        try { facade.refresh() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) {
            android.util.Log.w("ModelFacade", "catalog refresh failed: ${error.javaClass.simpleName}")
        }
    }
}

internal fun requireEnabledTransport(instanceId: String, lookup: (String) -> ProviderInstance?): ProviderInstance =
    lookup(instanceId)?.takeIf { it.isEnabled }
        ?: throw LLMError.ProviderError("Selected model channel is unavailable")
