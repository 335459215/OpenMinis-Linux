package com.openminis.app.a2a.channels

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class A2aChannelRepositoryTest {
    private class Wire : A2aChannelTransport {
        val calls = mutableListOf<Triple<String, String, JSONObject?>>()
        val replies = mutableMapOf(
            "/api/session" to """{"accounts":{"providers":[{"id":"a","label":"A"},{"id":"b","label":"B"},{"id":"unknown","label":"X"}],"accounts":[{"id":"aa","provider":"a","name":"Account A","enabled":true,"available":true,"canRefresh":true},{"id":"bb","provider":"b","name":"Account B","available":true} ]}}""",
            "/api/models/manage" to """{"models":[{"id":"same","name":"Same A","provider":"a","enabled":true},{"id":"same","name":"Same B","provider":"b","enabled":true}]}""",
            "/api/plugins" to """{"providerDocs":[{"providers":[{"id":"a","loaded":true,"enabled":true,"capabilities":{"usage":{"status":"supported"}}},{"id":"b","loaded":true,"enabled":true}]}]}""",
            "/api/checkin-center" to """{"daily":{"providers":[{"id":"a","modes":["keepalive","claim"]}]}}""",
        )
        override suspend fun request(method: String, path: String, body: JSONObject?): JSONObject {
            calls += Triple(method, path, body)
            return JSONObject(replies[path] ?: "{}")
        }
    }
    private fun repository(wire: Wire) = DefaultA2aChannelRepository(
        A2aChannelClient(wire), listOf(A2aChannel("a", "A"), A2aChannel("b", "B")),
    )

    @Test fun `snapshot preserves channel identities and excludes undeployed module ids`() = runTest {
        val snapshot = repository(Wire()).snapshot()
        assertEquals(listOf("a", "b"), snapshot.channels.map { it.id })
        assertEquals(listOf("a", "b"), snapshot.accounts.map { it.channelId })
        assertEquals(listOf("a" to "same", "b" to "same"), snapshot.models.map { it.channelId to it.id })
        assertTrue(snapshot.channels.first().supportedActions.containsAll(setOf(A2aAccountAction.USAGE, A2aAccountAction.KEEP_ALIVE)))
        assertTrue(snapshot.channels.last().supportedActions.isEmpty())
    }

    @Test fun `an account belonging to another channel never reaches a mutation endpoint`() = runTest {
        val wire = Wire()
        val repository = repository(wire)
        repository.snapshot()
        val failure = runCatching { repository.accountAction("a", "bb", A2aAccountAction.USAGE) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertFalse(wire.calls.any { it.second.startsWith("/api/accounts/usage") })
    }

    @Test fun `usage and checkin always name the exact selected account`() = runTest {
        val wire = Wire()
        wire.replies["/api/accounts/usage?id=aa"] = """{"results":[{"id":"aa","usage":{"credits":12}}]}"""
        val repo = repository(wire)
        repo.snapshot()
        val result = repo.accountAction("a", "aa", A2aAccountAction.USAGE)
        assertTrue(result.success)
        assertEquals("/api/accounts/usage?id=aa", wire.calls.last().second)
        assertTrue(result.metrics.any { it.value == "12" })
    }

    @Test fun `dynamic login schema keeps real method indices and never activates OAuth`() = runTest {
        val wire = Wire()
        wire.replies["/api/session/login/methods?provider=a"] = """{"methods":[{"methodIndex":7,"type":"api","label":"Cookie","prompts":[{"key":"cookie","label":"Cookie","secret":true}]},{"methodIndex":13,"type":"oauth","label":"Browser"}]}"""
        val methods = repository(wire).loginMethods("a")
        assertEquals(listOf(7L, 13L), methods.map { it.index })
        assertTrue(methods.first().prompts.single().secret)
        assertFalse(methods.last().supported)
    }

    @Test fun `SMS challenge cannot be reused across channels`() = runTest {
        val wire = Wire()
        val repo = repository(wire)
        val challenge = A2aSmsChallenge("loomy", "13800000000", "sent", ticketKey = "msgid", ticket = "sensitive-ticket")
        val failure = runCatching { repo.verifySms("a", challenge, "123456", "") }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(wire.calls.isEmpty())
        assertFalse(challenge.toString().contains("sensitive-ticket"))
        assertFalse(challenge.toString().contains("13800000000"))
    }

    @Test fun `unavailable account capability is rejected before executing side effects`() = runTest {
        val wire = Wire()
        val repo = repository(wire)
        repo.snapshot()
        val failure = runCatching { repo.accountAction("b", "bb", A2aAccountAction.KEEP_ALIVE) }.exceptionOrNull()
        assertTrue(failure is UnsupportedOperationException)
        assertFalse(wire.calls.any { it.first == "POST" })
    }

    @Test fun `zero based login method and real capability keys are preserved`() = runTest {
        val wire = Wire()
        wire.replies["/api/session/login/methods?provider=a"] = """{"methods":[{"methodIndex":0,"type":"api","label":"Token","prompts":[]}]}"""
        wire.replies["/api/models/manage"] = """{"models":[{"id":"same","provider":"a","capabilities":{"supportsToolCall":true,"supportsImages":true,"supportsVideo":false,"supportsReasoning":false}},{"id":"same","provider":"b","capabilities":{"supportsToolCall":null}}]}"""
        val repo = repository(wire)
        val models = repo.snapshot().models
        assertEquals(true, models.first().supportsTools)
        assertEquals(false, models.first().supportsReasoning)
        assertEquals(listOf("text", "image"), models.first().inputModalities)
        assertNull(models.last().supportsTools)
        assertEquals(0L, repo.loginMethods("a").single().index)
    }

    @Test fun `account rename disable and deletion are scoped to exact owning ids`() = runTest {
        val wire = Wire()
        val repo = repository(wire)
        repo.snapshot()
        assertTrue(runCatching { repo.deleteAccount("a", "bb") }.isFailure)
        repo.updateAccount("a", "aa", "Renamed", false)
        val patch = wire.calls.last()
        assertEquals("PATCH", patch.first)
        assertEquals("/api/accounts/aa", patch.second)
        assertEquals(false, patch.third!!.getBoolean("enabled"))
        assertEquals("Renamed", patch.third!!.getString("name"))
        repo.deleteAccount("a", "aa")
        assertEquals("DELETE", wire.calls.last().first)
        assertEquals("/api/accounts/aa", wire.calls.last().second)
    }

    @Test fun `mapping alias is unique within channel while another channel may use same alias`() = runTest {
        val wire = Wire()
        wire.replies["/api/models/manage"] = """{"models":[{"id":"one","provider":"a"},{"id":"two","provider":"a"},{"id":"one","provider":"b"}],"mappings":[{"provider":"a","alias":"friendly","target":"one"}]}"""
        val repo = repository(wire)
        repo.snapshot()
        assertTrue(runCatching { repo.saveModelMapping("a", "FRIENDLY", "two") }.isFailure)
        assertFalse(wire.calls.any { it.first == "POST" })
        repo.saveModelMapping("b", "friendly", "one")
        assertEquals("b", wire.calls.last().third!!.getString("provider"))
    }

    @Test fun `mapping cannot shadow an unmapped model in its channel but may reuse another channel name`() = runTest {
        val wire = Wire()
        wire.replies["/api/models/manage"] = """{"models":[{"id":"one","provider":"a"},{"id":"two","provider":"a"},{"id":"one","provider":"b"}]}"""
        val repo = repository(wire)

        val failure = runCatching { repo.saveModelMapping("a", "two", "one") }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertFalse(wire.calls.any { it.first == "POST" })

        repo.saveModelMapping("b", "two", "one")
        assertEquals("b", wire.calls.last().third!!.getString("provider"))
        assertEquals("two", wire.calls.last().third!!.getString("alias"))
    }

    @Test fun `mapping may keep its own name or reuse a name replaced by another mapping`() = runTest {
        val wire = Wire()
        wire.replies["/api/models/manage"] = """{"models":[{"id":"one","provider":"a"},{"id":"two","provider":"a"}],"mappings":[{"provider":"a","alias":"friendly","target":"two"}]}"""
        val repo = repository(wire)

        repo.saveModelMapping("a", "one", "one")
        assertEquals("one", wire.calls.last().third!!.getString("alias"))
        repo.saveModelMapping("a", "two", "one")
        assertEquals("two", wire.calls.last().third!!.getString("alias"))
        assertEquals("one", wire.calls.last().third!!.getString("target"))
    }

    @Test fun `legacy multi channel schedule cannot be run or changed from one channel`() = runTest {
        val wire = Wire()
        wire.replies["/api/checkin-schedules"] = """{"enabled":false,"schedules":[{"id":"all","providers":["a","b"],"time":"08:00"},{"id":"own","providers":["a"],"time":"09:00","enabled":true}]}"""
        val repo = repository(wire)
        assertEquals(listOf("own"), repo.schedules("a").map { it.id })
        assertFalse(repo.schedules("a").single().masterEnabled)
        assertTrue(runCatching { repo.runSchedule("a", "all") }.isFailure)
        assertFalse(wire.calls.any { it.first == "POST" })
        repo.runSchedule("a", "own")
        assertEquals("/api/checkin-schedules/own/run", wire.calls.last().second)
    }

    @Test fun `nested real growth schema only enables supported safe tasks`() = runTest {
        val wire = Wire()
        wire.replies["/api/checkin-center"] = """{"extras":{"growth":[{"provider":"a","id":"aa"}]}}"""
        wire.replies["/api/accounts/aa/growth"] = """{"tasks":{"tasks":[{"code":"safe","title":"Safe","supported":true,"status":"pending"},{"code":"human","supported":true,"unforgeable":true,"status":"pending"},{"code":"finished","supported":true,"unforgeable":true,"status":"completed"},{"code":"unsupported","supported":false}],"error":null},"travel":{"error":null},"school":{"error":null}}"""
        val repo = repository(wire)
        val tasks = repo.accountTasks("a", "aa")
        assertTrue(tasks.single { it.id == "growth:safe" }.canRun)
        assertFalse(tasks.single { it.id == "growth:human" }.canRun)
        assertTrue(tasks.single { it.id == "growth:finished" }.canRun)
        assertFalse(tasks.single { it.id == "growth:unsupported" }.canRun)
        assertTrue(runCatching { repo.runTask("a", "aa", "growth:human") }.isFailure)
        repo.runTask("a", "aa", "growth:finished")
        assertEquals("finished", wire.calls.last().third!!.getString("code"))
        assertEquals("claim", wire.calls.last().third!!.getString("mode"))
    }

    @Test fun `explicit null error is not failure but missing selected usage result is not success`() = runTest {
        val wire = Wire()
        val repo = repository(wire)
        wire.replies["/api/accounts/usage?id=aa"] = """{"results":[{"id":"aa","error":null,"usage":{"points":4}}]}"""
        assertTrue(repo.accountAction("a", "aa", A2aAccountAction.USAGE).success)
        wire.replies["/api/accounts/usage?id=aa"] = """{"results":[{"id":"bb","usage":{"points":100}}]}"""
        assertFalse(repo.accountAction("a", "aa", A2aAccountAction.USAGE).success)
    }

    @Test fun `nested module checkin captcha is not reported as completed`() = runTest {
        val wire = Wire()
        val repo = repository(wire)
        wire.replies["/api/accounts/checkin"] = """{"results":[{"id":"aa","error":null,"claim":{"outcome":"captcha","success":false}}]}"""
        assertFalse(repo.accountAction("a", "aa", A2aAccountAction.CHECK_IN).success)
        wire.replies["/api/accounts/checkin"] = """{"results":[{"id":"aa","error":null,"claim":{"outcome":"done","success":false}}]}"""
        assertTrue(repo.accountAction("a", "aa", A2aAccountAction.CHECK_IN).success)
    }
}
