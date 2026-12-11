package com.openminis.app.gateway

import android.content.Context
import android.util.Log
import com.openminis.app.data.model.ProviderType
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.gateway.store.GatewayRepository
import com.openminis.app.routing.ModelFacadeRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One change consumer per application graph: coalesced IO, no overlapping refresh storm. */
object GatewayCatalogCoordinator {
    fun install(context: Context, scope: CoroutineScope, providers: ProviderRepository) {
        val app = context.applicationContext
        val channels = GatewayRepository.getInstance(app)
        GatewayRuntime.repository = channels
        ModelFacadeRuntime.install(app, providers) // No-IO boundary for first background requests.
        val changes = Channel<Unit>(Channel.CONFLATED)
        channels.onCatalogChanged = { changes.trySend(Unit); Unit }
        scope.launch {
            ModelFacadeRuntime.get(app, providers)
            runCatching { channels.recoverPendingSecretDeletions() }
                .onFailure { Log.w("GatewayCatalog", "pending secret cleanup: ${it.javaClass.simpleName}") }
            for (change in changes) {
                delay(120)
                while (changes.tryReceive().isSuccess) { /* one completed edit burst */ }
                providers.awaitConfigLoaded()
                providers.config.value.instances.filter { it.providerType == ProviderType.gateway }.forEach { instance ->
                    try { providers.refreshModels(instance, forceRefresh = true) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { Log.w("GatewayCatalog", "refresh failed: ${error.javaClass.simpleName}") }
                }
                ModelFacadeRuntime.refreshAsync(app, providers)
            }
        }
    }
}
