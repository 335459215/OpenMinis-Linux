package com.openminis.app.routing

import android.content.Context

/** Non-secret route metadata; source connection/account configuration remains in its owner. */
interface ModelAliasStore {
    fun alias(target: RouteTargetRef): String?
    fun put(target: RouteTargetRef, alias: String?)
}

class MemoryModelAliasStore : ModelAliasStore {
    private val values = java.util.concurrent.ConcurrentHashMap<RouteTargetRef, String>()
    override fun alias(target: RouteTargetRef): String? = values[target]
    override fun put(target: RouteTargetRef, alias: String?) {
        if (alias == null) values.remove(target) else values[target] = alias
    }
}

internal class PreferencesModelAliasStore(context: Context) : ModelAliasStore {
    private val prefs by lazy { context.getSharedPreferences("model_route_aliases", Context.MODE_PRIVATE) }
    override fun alias(target: RouteTargetRef): String? = prefs.getString(target.stableKey, null)
    override fun put(target: RouteTargetRef, alias: String?) {
        prefs.edit().apply {
            if (alias == null) remove(target.stableKey) else putString(target.stableKey, alias)
        }.apply()
    }
}
