package com.openminis.app.data.repository

import com.openminis.app.data.model.ProviderType
import java.util.concurrent.ConcurrentHashMap

/** Runtime availability revisions share their monitor with catalog publication, never contain secrets. */
object CatalogRuntimeRevision {
    private val revisions = ConcurrentHashMap<String, Long>()
    private const val GATEWAY = "@gateway-structure"
    @Synchronized fun invalidate(providerId: String) { revisions[providerId] = (revisions[providerId] ?: 0) + 1 }
    fun invalidateGateway() = invalidate(GATEWAY)
    @Synchronized fun capture(providerId: String, type: ProviderType): Long =
        revisions[if (type == ProviderType.gateway) GATEWAY else providerId] ?: 0

    @Synchronized internal fun publishIfCurrent(connection: ModelCatalogConnection, publish: () -> Boolean): Boolean =
        if (capture(connection.providerId, connection.providerType) != connection.runtimeRevision) false else publish()
}
