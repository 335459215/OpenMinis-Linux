package com.openminis.app.a2a.channels

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

data class A2aChannelsState(
    val loading: Boolean = false,
    val channels: List<A2aChannel> = emptyList(),
    val accounts: List<A2aAccount> = emptyList(),
    val models: List<A2aChannelModel> = emptyList(),
    val selectedChannelId: String? = null,
    val loginMethods: List<A2aLoginMethod> = emptyList(),
    val busy: Boolean = false,
    val error: String? = null,
    val lastResult: A2aActionResult? = null,
    val smsChallenge: A2aSmsChallenge? = null,
    val mappings: List<A2aModelMapping> = emptyList(),
    val mappingsReady: Boolean = false,
    val schedules: List<A2aSchedule> = emptyList(),
    val schedulesReady: Boolean = false,
    val tasks: List<A2aTask> = emptyList(),
    val tasksAccountId: String? = null,
    val officialLogin: A2aOfficialLoginSpec? = null,
)

/** Selection generations keep late responses and login challenges in their owning channel. */
class A2aChannelsViewModel(
    private val repository: A2aChannelRepository,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val _state = MutableStateFlow(A2aChannelsState())
    val state: StateFlow<A2aChannelsState> = _state.asStateFlow()
    private var snapshot = A2aChannelSnapshot()
    private val catalogGeneration = AtomicLong()
    private val selectionGeneration = AtomicLong()
    private val operationSequence = AtomicLong()
    private val activeOperation = AtomicLong()
    private var refreshJob: Job? = null
    private var methodsJob: Job? = null
    private var operation: Job? = null
    private var detailsJob: Job? = null
    private var tasksJob: Job? = null

    fun refresh() {
        val generation = catalogGeneration.incrementAndGet()
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                val latest = withContext(io) { repository.snapshot() }
                if (catalogGeneration.get() != generation) return@launch
                snapshot = latest
                val selected = _state.value.selectedChannelId?.takeIf { id -> latest.channels.any { it.id == id } }
                    ?: latest.channels.firstOrNull()?.id
                if (selected != _state.value.selectedChannelId) {
                    selectionGeneration.incrementAndGet()
                    operation?.cancel()
                    activeOperation.set(0)
                }
                _state.update {
                    it.copy(loading = false, channels = latest.channels, selectedChannelId = selected,
                        accounts = latest.accounts.filter { account -> account.channelId == selected },
                        models = latest.models.filter { model -> model.channelId == selected })
                }
                selected?.let { loadMethods(it, selectionGeneration.get()) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (catalogGeneration.get() == generation) _state.update { it.copy(loading = false, error = safeError(error)) }
            }
        }
    }

    fun selectChannel(id: String) {
        if (snapshot.channels.none { it.id == id }) return
        cancelOfficialLogin()
        val generation = selectionGeneration.incrementAndGet()
        operation?.cancel()
        activeOperation.set(0)
        detailsJob?.cancel()
        tasksJob?.cancel()
        _state.update {
            it.copy(selectedChannelId = id, accounts = snapshot.accounts.filter { account -> account.channelId == id },
                models = snapshot.models.filter { model -> model.channelId == id }, loginMethods = emptyList(),
                busy = false, error = null, lastResult = null, smsChallenge = null,
                mappings = emptyList(), mappingsReady = false, schedules = emptyList(), schedulesReady = false,
                tasks = emptyList(), tasksAccountId = null, officialLogin = null)
        }
        loadMethods(id, generation)
    }

    private fun loadMethods(channelId: String, generation: Long) {
        methodsJob?.cancel()
        methodsJob = viewModelScope.launch {
            try {
                val methods = withContext(io) { repository.loginMethods(channelId) }
                if (owns(channelId, generation)) _state.update { it.copy(loginMethods = methods) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (owns(channelId, generation)) _state.update { it.copy(error = safeError(error)) }
            }
        }
    }

    fun submitCredentials(name: String, inputs: Map<String, String>, methodIndex: Long? = null) {
        if (_state.value.channels.none { it.id == _state.value.selectedChannelId && it.credentialFallbackAllowed }) {
            _state.update { it.copy(error = "Use the channel verification-code login flow") }
            return
        }
        val method = _state.value.loginMethods.firstOrNull { it.index == methodIndex }
            ?: _state.value.loginMethods.firstOrNull()
        val resolved = method?.let { resolveLoginInputs(it, inputs) }
        if (method == null || !method.supported || resolved == null || resolved.prompts.any { !it.optional && resolved.inputs[it.key].isNullOrBlank() }) {
            _state.update { it.copy(error = "Required login fields are missing") }
            return
        }
        val frozenInputs = resolved.inputs
        runAction { channel -> repository.importAccount(channel, name.trim(), frozenInputs, method.index) }
    }

    fun sendSms(phone: String) {
        val channel = _state.value.selectedChannelId ?: return
        if (phone.isBlank() || snapshot.channels.none { it.id == channel && it.smsSupported }) return
        val generation = selectionGeneration.get()
        val token = beginOperation() ?: return
        operation = viewModelScope.launch {
            _state.update { it.copy(error = null, smsChallenge = null) }
            try {
                if (!owns(channel, generation)) return@launch
                val challenge = withContext(io) { repository.sendSms(channel, phone.trim()) }
                if (owns(channel, generation) && challenge.channelId == channel) _state.update { it.copy(smsChallenge = challenge) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { if (owns(channel, generation)) _state.update { it.copy(error = safeError(error)) } }
            finally { endOperation(token) }
        }
    }

    fun verifySms(code: String, name: String) {
        val challenge = _state.value.smsChallenge ?: return
        if (challenge.channelId != _state.value.selectedChannelId || code.isBlank() || !challenge.captchaUrl.isNullOrBlank()) return
        runAction { channel -> repository.verifySms(channel, challenge, code.trim(), name.trim()) }
    }

    fun perform(accountId: String, action: A2aAccountAction) {
        val account = _state.value.accounts.firstOrNull { it.id == accountId } ?: return
        val channel = _state.value.channels.firstOrNull { it.id == account.channelId } ?: return
        if (action == A2aAccountAction.REFRESH && !account.canRefresh) return
        if (action != A2aAccountAction.REFRESH && action !in channel.supportedActions) return
        runAction { id -> repository.accountAction(id, accountId, action) }
    }

    private fun runAction(block: suspend (String) -> A2aActionResult) {
        val channel = _state.value.selectedChannelId ?: return
        val token = beginOperation() ?: return
        val generation = selectionGeneration.get()
        operation = viewModelScope.launch {
            _state.update { it.copy(error = null, lastResult = null) }
            try {
                if (!owns(channel, generation)) return@launch
                val result = withContext(io) { block(channel) }
                if (owns(channel, generation)) {
                    _state.update { it.copy(lastResult = result, error = if (result.success) null else result.message) }
                    if (result.success) refresh()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { if (owns(channel, generation)) _state.update { it.copy(error = safeError(error)) } }
            finally { endOperation(token) }
        }
    }

    private fun beginOperation(): Long? {
        val token = operationSequence.incrementAndGet()
        if (!activeOperation.compareAndSet(0, token)) return null
        _state.update { it.copy(busy = true) }
        return token
    }

    private fun endOperation(token: Long) {
        if (activeOperation.compareAndSet(token, 0)) _state.update { it.copy(busy = false) }
    }

    fun dismissError() { _state.update { it.copy(error = null) } }

    fun beginOfficialLogin(methodIndex: Long? = null) {
        val channel = _state.value.selectedChannelId ?: return
        if (_state.value.channels.none { it.id == channel && it.browserLoginSupported }) return
        val token = beginOperation() ?: return
        val generation = selectionGeneration.get()
        operation = viewModelScope.launch {
            try {
                val spec = withContext(io) { repository.beginOfficialLogin(channel, methodIndex) }
                if (owns(channel, generation) && spec.channelId == channel) _state.update { it.copy(officialLogin = spec, error = null) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { if (owns(channel, generation)) _state.update { it.copy(error = safeError(error)) } }
            finally { endOperation(token) }
        }
    }

    fun finishOfficialLogin(id: String, callback: String? = null, captured: A2aCapturedSession? = null) {
        val spec = _state.value.officialLogin?.takeIf { it.id == id && it.channelId == _state.value.selectedChannelId } ?: return
        runAction { channel ->
            try {
                when {
                    captured != null -> repository.completeCapturedSession(channel, id, captured)
                    !callback.isNullOrBlank() -> repository.submitOfficialCallback(channel, id, callback)
                    else -> repository.awaitOfficialLogin(channel, id)
                }
            } finally { _state.update { if (it.officialLogin?.id == spec.id) it.copy(officialLogin = null) else it } }
        }
    }

    fun cancelOfficialLogin() {
        val spec = _state.value.officialLogin ?: return
        _state.update { it.copy(officialLogin = null) }
        viewModelScope.launch(io) {
            try { repository.cancelOfficialLogin(spec.channelId, spec.id) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Cancellation is not an authentication failure. */ }
        }
    }

    fun updateAccount(accountId: String, name: String? = null, enabled: Boolean? = null) {
        if (_state.value.accounts.none { it.id == accountId }) return
        runAction { channel -> repository.updateAccount(channel, accountId, name, enabled) }
    }

    fun deleteAccount(accountId: String) {
        if (_state.value.accounts.none { it.id == accountId }) return
        runAction { channel -> repository.deleteAccount(channel, accountId) }
    }

    fun saveMapping(alias: String, target: String) {
        if (alias.isBlank() || target.isBlank()) return
        runAction { channel -> repository.saveModelMapping(channel, alias.trim(), target.trim()) }
    }

    fun deleteMapping(mapping: A2aModelMapping) {
        if (mapping.channelId != _state.value.selectedChannelId) return
        runAction { channel -> repository.deleteModelMapping(channel, mapping.alias, mapping.target) }
    }

    fun saveSchedule(schedule: A2aSchedule) {
        if (schedule.channelId != _state.value.selectedChannelId) return
        runAction { channel -> repository.saveSchedule(channel, schedule) }
    }

    fun deleteSchedule(id: String) {
        if (_state.value.schedules.none { it.id == id }) return
        runAction { channel -> repository.deleteSchedule(channel, id) }
    }

    fun runSchedule(id: String) {
        if (_state.value.schedules.none { it.id == id }) return
        runAction { channel -> repository.runSchedule(channel, id) }
    }

    fun loadDetails(models: Boolean) {
        val channel = _state.value.selectedChannelId ?: return
        val generation = selectionGeneration.get()
        detailsJob?.cancel()
        detailsJob = viewModelScope.launch {
            try {
                if (models) {
                    val list = withContext(io) { repository.modelMappings(channel) }
                    if (owns(channel, generation)) _state.update { it.copy(mappings = list.filter { row -> row.channelId == channel }, mappingsReady = true) }
                } else {
                    val list = withContext(io) { repository.schedules(channel) }
                    if (owns(channel, generation)) _state.update { it.copy(schedules = list.filter { row -> row.channelId == channel }, schedulesReady = true) }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: UnsupportedOperationException) { /* Capability remains unavailable. */ }
            catch (error: Exception) { if (owns(channel, generation)) _state.update { it.copy(error = safeError(error)) } }
        }
    }

    fun loadAccountTasks(accountId: String) {
        if (_state.value.accounts.none { it.id == accountId }) return
        val channel = _state.value.selectedChannelId ?: return
        val generation = selectionGeneration.get()
        tasksJob?.cancel()
        _state.update { it.copy(tasksAccountId = accountId, tasks = emptyList()) }
        tasksJob = viewModelScope.launch {
            try {
                val list = withContext(io) { repository.accountTasks(channel, accountId) }
                if (owns(channel, generation) && _state.value.tasksAccountId == accountId) _state.update { it.copy(tasks = list) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: UnsupportedOperationException) { /* No invented growth/onboarding actions. */ }
            catch (error: Exception) { if (owns(channel, generation)) _state.update { it.copy(error = safeError(error)) } }
        }
    }

    fun runTask(accountId: String, taskId: String) {
        if (_state.value.tasksAccountId != accountId || _state.value.tasks.none { it.id == taskId && it.canRun }) return
        runAction { channel -> repository.runTask(channel, accountId, taskId) }
    }
    private fun owns(channel: String, generation: Long): Boolean =
        selectionGeneration.get() == generation && _state.value.selectedChannelId == channel

    // Backend exceptions must be sanitized; do not expose request bodies or credentials.
    private fun safeError(error: Exception): String = "Channel operation failed (${error.javaClass.simpleName})"

    companion object {
        fun create(context: Context) = A2aChannelsViewModel(A2aChannelRepository.create(context.applicationContext))

        /** [T-module-channel-in-provider-detail] For `viewModel(factory = …)`,
         *  where the ViewModelStoreOwner builds it: the compose entry point has
         *  no Activity to read `applicationContext` from at that moment. */
        fun factory(context: Context): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                A2aChannelsViewModel(A2aChannelRepository.create(context.applicationContext)) as T
        }
    }
}
