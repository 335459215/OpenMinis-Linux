package com.openminis.app.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.openminis.app.R
import com.openminis.app.a2a.channels.A2aCapturedSession
import com.openminis.app.a2a.channels.A2aChannelException
import com.openminis.app.a2a.channels.A2aChannelRepository
import com.openminis.app.a2a.channels.A2aLoginMethod
import com.openminis.app.a2a.channels.A2aOfficialLoginSpec
import com.openminis.app.a2a.channels.A2aSmsChallenge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * [T-module-channel-add-flow] Signing a module channel in from the add-provider flow.
 *
 * This is deliberately not [com.openminis.app.ui.channels.A2aChannelsViewModel]: that one drives
 * the channel screen, whose selection step only accepts channels the gateway has already deployed.
 * The add flow starts from the bundled catalog, where every channel is still undeployed, so it
 * needs a view model bound to one channel id from the first frame.
 */
internal data class ModuleChannelLoginState(
    val methods: List<A2aLoginMethod> = emptyList(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    /** A string resource, never a raw message: the repository speaks English for logs. */
    val errorRes: Int? = null,
    val challenge: A2aSmsChallenge? = null,
    val official: A2aOfficialLoginSpec? = null,
    val connected: Boolean = false,
)

internal class ModuleChannelLoginViewModel(
    private val repository: A2aChannelRepository,
    private val channelId: String,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _state = MutableStateFlow(ModuleChannelLoginState())
    val state: StateFlow<ModuleChannelLoginState> = _state.asStateFlow()

    fun load() {
        if (_state.value.methods.isNotEmpty() || !_state.value.loading) return
        viewModelScope.launch {
            try {
                val methods = withContext(io) { repository.loginMethods(channelId) }
                _state.update { it.copy(methods = methods, loading = false, errorRes = null) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // [T-module-login-load-error] load() only reads the method list; nobody has
                // tried to sign in yet. Reporting "sign-in did not complete" here told the
                // reader they had failed at something they had not started.
                _state.update { it.copy(loading = false, errorRes = R.string.module_channels_login_methods_failed) }
            }
        }
    }

    fun submitCredentials(name: String, inputs: Map<String, String>, methodIndex: Long?) = run {
        val method = _state.value.methods.firstOrNull { it.index == methodIndex }
        if (method != null && !method.supported) {
            _state.update { it.copy(errorRes = R.string.module_channels_login_unavailable) }
            return@run
        }
        mutate { repository.importAccount(channelId, name, inputs, methodIndex) }
    }

    fun sendSms(phone: String) = mutate { repository.sendSms(channelId, phone) }

    fun verifySms(code: String, name: String) {
        val challenge = _state.value.challenge ?: return
        mutate { repository.verifySms(channelId, challenge, code, name) }
    }

    fun beginOfficial(methodIndex: Long? = null) {
        val token = _state.value
        if (token.busy) return
        _state.update { it.copy(busy = true, errorRes = null) }
        viewModelScope.launch {
            try {
                val spec = withContext(io) { repository.beginOfficialLogin(channelId, methodIndex) }
                _state.update { it.copy(busy = false, official = spec) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update { it.copy(busy = false, errorRes = errorRes(error)) }
            }
        }
    }

    fun finishOfficial(id: String, callback: String? = null, captured: A2aCapturedSession? = null) {
        val spec = _state.value.official?.takeIf { it.id == id } ?: return
        _state.update { it.copy(official = null) }
        mutate {
            when {
                captured != null -> repository.completeCapturedSession(channelId, spec.id, captured)
                !callback.isNullOrBlank() -> repository.submitOfficialCallback(channelId, spec.id, callback)
                else -> repository.awaitOfficialLogin(channelId, spec.id)
            }
        }
    }

    fun cancelOfficial() {
        val spec = _state.value.official ?: return
        _state.update { it.copy(official = null) }
        viewModelScope.launch(io) {
            try {
                repository.cancelOfficialLogin(channelId, spec.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Cancelling a flow is not an authentication failure; stay quiet.
            }
        }
    }

    fun dismissError() {
        _state.update { it.copy(errorRes = null) }
    }

    /** Runs one login step, keeping [ModuleChannelLoginState.busy] honest across the suspend call. */
    private fun mutate(block: suspend () -> Any) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, errorRes = null) }
        viewModelScope.launch {
            try {
                val result = withContext(io) { block() }
                _state.update { current ->
                    when (result) {
                        is A2aSmsChallenge -> current.copy(busy = false, challenge = result)
                        is com.openminis.app.a2a.channels.A2aActionResult -> current.copy(
                            busy = false,
                            connected = result.success,
                            challenge = if (result.success) null else current.challenge,
                        )
                        else -> current.copy(busy = false)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update { it.copy(busy = false, errorRes = errorRes(error)) }
            }
        }
    }

    /**
     * The repository throws English messages aimed at logs (`require(...) { "Invalid phone number" }`).
     * The screen shows Chinese, so classify instead of echoing: a malformed input is something the
     * user can fix, anything else means the local service refused the attempt.
     */
    private fun errorRes(error: Exception): Int = when {
        error is IllegalArgumentException -> R.string.module_channels_login_failed_input
        error is A2aChannelException -> R.string.module_channels_login_failed_service
        error is UnsupportedOperationException -> R.string.module_channels_login_unavailable
        else -> R.string.module_channels_login_failed_generic
    }

    companion object {
        fun factory(context: Context, channelId: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ModuleChannelLoginViewModel(
                        repository = A2aChannelRepository.create(context.applicationContext),
                        channelId = channelId,
                    ) as T
                }
            }
    }
}
