package com.openminis.app.ui.gateway

import androidx.lifecycle.ViewModel
import com.openminis.app.gateway.router.RouteParams
import com.openminis.app.gateway.router.RouteTuning
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * [T-gateway-routing-screen] The gateway screen's fault-tolerance state.
 *
 * This screen used to be three tabs over the gateway channel store (channels /
 * accounts / model mappings). Those tables were retired as a UI surface: the
 * user's mental model is "providers, plus one gateway that routes between
 * them", and a second place to hand-maintain upstream endpoints contradicted
 * it. What is left is the part only the gateway owns — how a request is
 * allowed to move between candidates: the routing strategy and the guard
 * rails around it.
 *
 * The strategy itself is NOT here. It is a property of the model group that
 * fronts a conversation (`ModelGroup.strategy`, read by
 * [com.openminis.app.data.GroupRoutingState]), so the screen reads and writes
 * it through the provider repository. Everything below is a thin view over
 * [RouteTuning]; the screen never keeps its own copy, so a write here is
 * immediately what [com.openminis.app.gateway.router.Router] reads on the next
 * request.
 */
data class GatewayRoutingState(
    val stickyEnabled: Boolean = RouteTuning.DEFAULT_STICKY_ENABLED,
    val stickyTtlSec: Int = (RouteParams.STICKY_TTL_MS / 1000L).toInt(),
    val cooldownSec: Int = (RouteParams.RATE_LIMIT_DEFAULT_MS / 1000L).toInt(),
    val backoffEnabled: Boolean = RouteTuning.DEFAULT_BACKOFF_ENABLED,
    val breakerEnabled: Boolean = RouteTuning.DEFAULT_BREAKER_ENABLED,
    val firstTokenSec: Int = RouteTuning.DEFAULT_FIRST_TOKEN_SEC,
)

class GatewaySettingsViewModel : ViewModel() {

    private val _state = MutableStateFlow(read())
    val state: StateFlow<GatewayRoutingState> = _state.asStateFlow()

    private fun read(): GatewayRoutingState = GatewayRoutingState(
        stickyEnabled = RouteTuning.stickyEnabled,
        stickyTtlSec = (RouteTuning.stickyTtlMs / 1000L).toInt(),
        cooldownSec = (RouteTuning.cooldownMs / 1000L).toInt(),
        backoffEnabled = RouteTuning.backoffEnabled,
        breakerEnabled = RouteTuning.breakerEnabled,
        firstTokenSec = (RouteTuning.firstTokenOverrideMs / 1000L).toInt(),
    )

    fun setStickyEnabled(value: Boolean) {
        RouteTuning.setStickyEnabled(value)
        _state.update { it.copy(stickyEnabled = value) }
    }

    fun setCooldownSec(value: Int) {
        RouteTuning.setCooldownSec(value)
        _state.update { it.copy(cooldownSec = (RouteTuning.cooldownMs / 1000L).toInt()) }
    }

    fun setBackoffEnabled(value: Boolean) {
        RouteTuning.setBackoffEnabled(value)
        _state.update { it.copy(backoffEnabled = value) }
    }

    fun setBreakerEnabled(value: Boolean) {
        RouteTuning.setBreakerEnabled(value)
        _state.update { it.copy(breakerEnabled = value) }
    }

    fun setFirstTokenSec(value: Int) {
        RouteTuning.setFirstTokenSec(value)
        _state.update { it.copy(firstTokenSec = (RouteTuning.firstTokenOverrideMs / 1000L).toInt()) }
    }
}
