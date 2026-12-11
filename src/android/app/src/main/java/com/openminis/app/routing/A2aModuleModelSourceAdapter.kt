package com.openminis.app.routing

import android.content.Context
import com.openminis.app.a2a.A2aGateway
import com.openminis.app.a2a.A2aGatewayPhase
import com.openminis.app.a2a.A2aPrefs
import com.openminis.app.a2a.channels.A2aChannelRepository
import com.openminis.app.a2a.channels.A2aChannelSnapshot
import com.openminis.app.data.model.LLMError
import com.openminis.app.data.model.LLMModel
import com.openminis.app.gateway.router.RouteCandidate
import com.openminis.app.provider.openai.OpenAIProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Exact native-module targets require the authenticated production routing extension, never model-only fallback. */
class A2aModuleModelSourceAdapter(
    private val context: Context,
    repository: A2aChannelRepository? = null,
    private val routingVersion: suspend () -> Int = ::localRoutingVersion,
) : ModelSourceAdapter {
    override val id = "module"
    override val kind = ModelSourceKind.MODULE
    override val changes: Flow<Unit> get() = merge(A2aGateway.state.map { Unit },
        com.openminis.app.a2a.channels.A2aChannelChanges.revision.map { Unit })
    private val versionCache = ModuleRoutingCapabilityCache()
    private val ownerRepository by lazy { repository ?: A2aChannelRepository.create(context) }

    override suspend fun targets(): List<RouteTarget> {
        if (!exactRoutingReady()) throw LLMError.ProviderError("Module runtime is not ready for exact target routing")
        val revision = com.openminis.app.a2a.channels.A2aChannelChanges.revision.value
        val current = ownerRepository.snapshot()
        check(com.openminis.app.a2a.channels.A2aChannelChanges.revision.value == revision) { "module catalog changed during read" }
        return ModuleTargetCatalog.targets(current, current.mappings).map { it.copy(sourceRevision = revision) }
    }

    override suspend fun candidates(target: RouteTarget, request: ModelRouteRequest): List<RouteCandidate> {
        if (!exactRoutingReady()) return emptyList()
        if (target.sourceRevision != com.openminis.app.a2a.channels.A2aChannelChanges.revision.value) return emptyList()
        return target.candidateSnapshot.orEmpty()
    }

    override suspend fun bind(target: RouteTarget, candidate: RouteCandidate, request: ModelRouteRequest): SourceBinding {
        if (!exactRoutingReady()) throw LLMError.ProviderError("Installed module runtime cannot route to an exact channel/account")
        check(target.sourceRevision == com.openminis.app.a2a.channels.A2aChannelChanges.revision.value) { "module account state changed before execution" }
        require(candidate.channelId == target.ref.channelId && candidate.wireModel == target.ref.remoteModel)
        // Only the owned local runtime receives this secret; it is never exposed in catalog/UI/logs.
        val headers = mapOf(
            "X-Minis-Bridge-Token" to A2aPrefs.routingBridgeToken(context),
            "X-Minis-Channel" to candidate.channelId,
            "X-Minis-Account" to candidate.accountId,
        )
        val provider = OpenAIProvider("", target.model, "http://127.0.0.1:${A2aGateway.PORT}/v1", extraHeaders = headers)
            .apply { appClientIdentityEnabled = false }
        return SourceBinding(provider, CallAttribution(null, "module:${target.ref.channelId}", null, null), headers)
    }

    private suspend fun exactRoutingReady(): Boolean {
        val state = A2aGateway.state.value
        return versionCache.version(state.generation, state.phase == A2aGatewayPhase.READY, {
            A2aGateway.state.value.let { it.phase == A2aGatewayPhase.READY && it.generation == state.generation }
        }, routingVersion) >= 1
    }

    companion object {
        private suspend fun localRoutingVersion(): Int = withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("http://127.0.0.1:${A2aGateway.PORT}/health").openConnection() as HttpURLConnection)
                    .apply { connectTimeout = 2_000; readTimeout = 2_000; instanceFollowRedirects = false }
                if (connection.responseCode !in 200..299) return@withContext 0
                JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).optInt("nativeRoutingVersion", 0)
            } catch (_: java.io.IOException) { 0 }
            finally { connection?.disconnect() }
        }
    }
}
