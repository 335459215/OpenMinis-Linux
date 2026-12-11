package com.openminis.app.a2a.channels

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class A2aChannelsViewModelTest {
    private val main = StandardTestDispatcher()
    @Before fun before() { Dispatchers.setMain(main) }
    @After fun after() { Dispatchers.resetMain() }

    @Test fun selectedChannelProjectsOnlyItsAccountsAndModels() = runTest(main) {
        val vm = A2aChannelsViewModel(Fake(), main)
        vm.refresh(); advanceUntilIdle()
        vm.selectChannel("two"); advanceUntilIdle()
        assertEquals(listOf("b"), vm.state.value.accounts.map { it.id })
        assertEquals(listOf("m2"), vm.state.value.models.map { it.id })
        assertNull(vm.state.value.smsChallenge)
    }

    @Test fun blankRequiredFieldNeverReachesTheRepository() = runTest(main) {
        val backend = Fake()
        val vm = A2aChannelsViewModel(backend, main)
        vm.refresh(); advanceUntilIdle()
        vm.submitCredentials("name", emptyMap(), 0)
        advanceUntilIdle()
        assertEquals(0, backend.imports)
        assertNotNull(vm.state.value.error)
    }

    @Test fun challengeForAnotherChannelIsDiscarded() = runTest(main) {
        val backend = Fake().apply { wrongChallenge = true }
        val vm = A2aChannelsViewModel(backend, main)
        vm.refresh(); advanceUntilIdle()
        vm.sendSms("13800000000"); advanceUntilIdle()
        assertNull(vm.state.value.smsChallenge)
    }

    @Test fun doubleSubmissionBeforeTheCoroutineRunsExecutesOnlyOnce() = runTest(main) {
        val backend = Fake()
        val vm = A2aChannelsViewModel(backend, main)
        vm.refresh(); advanceUntilIdle()
        vm.perform("a", A2aAccountAction.REFRESH)
        vm.perform("a", A2aAccountAction.REFRESH)
        advanceUntilIdle()
        assertEquals(1, backend.actions)
    }

    @Test fun officialCallbackFromAnotherFlowNeverReachesTheAdapter() = runTest(main) {
        val backend = Fake()
        val vm = A2aChannelsViewModel(backend, main)
        vm.refresh(); advanceUntilIdle()
        vm.beginOfficialLogin(); advanceUntilIdle()
        assertNotNull(vm.state.value.officialLogin)
        vm.finishOfficialLogin("another-flow", callback = "fixture://callback")
        advanceUntilIdle()
        assertEquals(0, backend.callbacks)
    }

    @Test fun switchingChannelsCancelsTheOwnedOfficialFlow() = runTest(main) {
        val backend = Fake()
        val vm = A2aChannelsViewModel(backend, main)
        vm.refresh(); advanceUntilIdle()
        vm.beginOfficialLogin(); advanceUntilIdle()
        vm.selectChannel("two"); advanceUntilIdle()
        assertNull(vm.state.value.officialLogin)
        assertEquals(1, backend.cancellations)
    }

    private class Fake : A2aChannelRepository {
        var imports = 0
        var actions = 0
        var wrongChallenge = false
        var callbacks = 0
        var cancellations = 0
        override suspend fun snapshot() = A2aChannelSnapshot(
            channels = listOf(A2aChannel("one", "One", smsSupported = true, browserLoginSupported = true, credentialFallbackAllowed = true), A2aChannel("two", "Two")),
            accounts = listOf(A2aAccount("a", "one", "A", canRefresh = true), A2aAccount("b", "two", "B")),
            models = listOf(A2aChannelModel("one", "m1", "M1"), A2aChannelModel("two", "m2", "M2")),
        )
        override suspend fun loginMethods(channelId: String) = listOf(A2aLoginMethod(0, "prompt", "Cookie", listOf(A2aLoginPrompt("cookie", "Cookie"))))
        override suspend fun importAccount(channelId: String, name: String, inputs: Map<String, String>, methodIndex: Long?): A2aActionResult {
            imports++; return A2aActionResult(true, "ok")
        }
        override suspend fun sendSms(channelId: String, phone: String) = A2aSmsChallenge(if (wrongChallenge) "two" else channelId, phone, "sent")
        override suspend fun verifySms(channelId: String, challenge: A2aSmsChallenge, code: String, name: String) = A2aActionResult(true, "ok")
        override suspend fun accountAction(channelId: String, accountId: String, action: A2aAccountAction): A2aActionResult {
            actions++; return A2aActionResult(true, "ok")
        }
        override suspend fun beginOfficialLogin(channelId: String, methodIndex: Long?) = A2aOfficialLoginSpec(channelId, "owned-flow", "https://login.example.test", setOf("login.example.test"), A2aLoginCompletion.CALLBACK_URL, "fixture")
        override suspend fun submitOfficialCallback(channelId: String, id: String, url: String): A2aActionResult { callbacks++; return A2aActionResult(true, "ok") }
        override suspend fun cancelOfficialLogin(channelId: String, id: String) { cancellations++ }
    }
}
