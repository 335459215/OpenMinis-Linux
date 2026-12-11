package com.openminis.app.gateway

import android.app.Application
import androidx.room.Room
import com.openminis.app.data.db.ProviderDatabase
import com.openminis.app.gateway.store.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GatewayAggregateTest {
    private lateinit var db: ProviderDatabase
    private lateinit var repository: GatewayRepository
    private val keys = mutableMapOf<String, String>()
    private val pending = mutableSetOf<String>()
    private lateinit var keyStore: GatewayKeyStore
    private var failDeletion = false
    private var changes = 0

    @Before fun setup() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), ProviderDatabase::class.java)
            .allowMainThreadQueries().build()
        keyStore = object : GatewayKeyStore {
            override fun get(accountId: String) = keys[accountId]
            override fun put(accountId: String, key: String) { keys[accountId] = key }
            override fun delete(accountId: String) {
                check(!failDeletion) { "simulated key-store failure" }
                keys.remove(accountId)
                pending.remove(accountId)
            }
            override fun enqueueDeletions(accountIds: Set<String>) { pending.addAll(accountIds) }
            override fun pendingDeletions() = pending.toSet()
            override fun cancelPendingDeletions(accountIds: Set<String>) { pending.removeAll(accountIds) }
        }
        repository = GatewayRepository(db.gatewayDao(), keyStore)
        repository.onCatalogChanged = { changes++ }
    }

    @After fun close() = db.close()

    private suspend fun seed(id: String) {
        repository.upsertChannel(ChannelEntity(id, id, "openai", "http://localhost", sortOrder = 0, createdAt = 0))
        repository.upsertAccount(ChannelAccountEntity("$id-account", id, "account", "", priority = 0, createdAt = 0))
        repository.putApiKey("$id-account", "test-only-key")
        repository.upsertModel(ChannelModelEntity("$id:model", id, "model"))
        repository.upsertMapping(ChannelMappingEntity("$id:alias", id, "alias", "model"))
    }

    @Test fun deleteRemovesOnlyItsAggregateAndSecrets() = runBlocking {
        seed("remove")
        seed("keep")
        changes = 0
        repository.deleteChannel("remove")
        assertNull(repository.channelById("remove"))
        assertTrue(repository.accountsForChannel("remove").isEmpty())
        assertTrue(repository.modelsForChannel("remove").isEmpty())
        assertTrue(repository.mappingsForChannel("remove").isEmpty())
        assertFalse(keys.containsKey("remove-account"))
        assertNotNull(repository.channelById("keep"))
        assertEquals(1, repository.accountsForChannel("keep").size)
        assertTrue(keys.containsKey("keep-account"))
        assertEquals(1, changes)
    }

    @Test fun accountAvailabilityAndCredentialEditsInvalidateCatalog() = runBlocking {
        seed("channel")
        changes = 0
        val account = repository.accountById("channel-account")!!
        repository.upsertAccount(account.copy(enabled = 0))
        assertEquals(1, changes)
        repository.putApiKey(account.id, "replacement-test-key")
        assertEquals(2, changes)
        repository.deleteAccount(account.id)
        assertEquals(3, changes)
        assertFalse(keys.containsKey(account.id))
    }

    @Test fun failedSecretCleanupCanRecoverAfterRepositoryRestart() = runBlocking {
        seed("remove")
        failDeletion = true
        assertTrue(runCatching { repository.deleteChannel("remove") }.isFailure)
        assertNull(repository.channelById("remove"))
        assertEquals(setOf("remove-account"), pending)
        failDeletion = false
        GatewayRepository(db.gatewayDao(), keyStore).recoverPendingSecretDeletions()
        assertFalse(keys.containsKey("remove-account"))
        assertTrue(pending.isEmpty())
    }

    @Test fun cleanupIntentBeforeAnUncommittedDeletePreservesTheLiveAccountKey() = runBlocking {
        seed("keep")
        pending.add("keep-account")
        GatewayRepository(db.gatewayDao(), keyStore).recoverPendingSecretDeletions()
        assertTrue(keys.containsKey("keep-account"))
        assertTrue(pending.isEmpty())
    }

    @Test fun mappingAndItsModelPublishOneCatalogChange() = runBlocking {
        seed("channel")
        changes = 0
        repository.upsertModelAndMapping(
            ChannelModelEntity("channel:new", "channel", "new"),
            ChannelMappingEntity("channel:other", "channel", "other", "new"),
        )
        assertEquals(1, changes)
        assertEquals("new", repository.candidatesFor("other").single().wireModel)
    }

    @Test fun samePublicNameReferencesIndependentChannels() = runBlocking {
        seed("first")
        seed("second")
        val publicModel = com.openminis.app.gateway.catalog.ModelCatalog.models(repository).single()
        assertEquals("alias", publicModel.alias)
        assertEquals(setOf("first", "second"), publicModel.candidates.map { it.channelId }.toSet())
        assertEquals(2, repository.channels().size)
        repository.upsertMapping(ChannelMappingEntity("first:alias", "first", "alias", "model"))
        assertEquals(1, repository.mappingsForChannel("first").size)
        assertEquals(2, com.openminis.app.gateway.catalog.ModelCatalog.models(repository).single().candidates.size)
    }

    @Test fun aFrozenCandidateKeepsItsOriginalChannelConnection() = runBlocking {
        seed("channel")
        val candidate = repository.candidatesFor("alias").single()
        val channel = repository.channelById("channel")!!
        repository.upsertChannel(channel.copy(baseUrl = "http://other.invalid", headersJson = "{\"x-org\":\"new\"}"))
        assertEquals("http://localhost", candidate.connection!!.baseUrl)
        assertEquals("{}", candidate.connection!!.headersJson)
        assertEquals("http://other.invalid", repository.candidatesFor("alias").single().connection!!.baseUrl)
    }

    @Test fun sameChannelCannotHaveTwoMappingsWithTheSameName() = runBlocking {
        seed("channel")
        assertTrue(runCatching {
            repository.upsertMapping(ChannelMappingEntity("different-row-id", "channel", "alias", "model"))
        }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(1, repository.mappingsForChannel("channel").size)
    }
}
