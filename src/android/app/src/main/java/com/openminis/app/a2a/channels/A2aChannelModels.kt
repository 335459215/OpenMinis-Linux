package com.openminis.app.a2a.channels

enum class A2aAccountAction { REFRESH, CHECK_IN, KEEP_ALIVE, USAGE }

data class A2aChannel(
    val id: String,
    val label: String,
    val category: String = "agent",
    val available: Boolean = true,
    val smsSupported: Boolean = false,
    val supportedActions: Set<A2aAccountAction> = emptySet(),
    val onboardingSupported: Boolean = false,
    val growthSupported: Boolean = false,
    val browserLoginSupported: Boolean = false,
    val credentialFallbackAllowed: Boolean = false,
    val loginAdapter: A2aLoginAdapter? = null,
)

data class A2aAccount(
    val id: String,
    val channelId: String,
    val name: String,
    val enabled: Boolean = true,
    val available: Boolean = true,
    val canRefresh: Boolean = false,
    val needsRelogin: Boolean = false,
    val expiresAtMs: Long? = null,
)

data class A2aChannelModel(
    val channelId: String, val id: String, val label: String,
    val supportsTools: Boolean? = null, val supportsReasoning: Boolean? = null,
    val inputModalities: List<String>? = null,
)
data class A2aModelMapping(val channelId: String, val alias: String, val target: String, val enabled: Boolean = true)
data class A2aSchedule(
    val id: String, val channelId: String, val label: String, val time: String,
    val enabled: Boolean = true, val timeEnd: String = "", val retryTime: String = "",
    val retryGapMinutes: Int = 10, val retryLimit: Int = 3,
    val nextRunAtMs: Long? = null, val masterEnabled: Boolean = true,
)
data class A2aTask(val id: String, val title: String, val status: String, val points: String? = null, val canRun: Boolean = false)
data class A2aChannelSnapshot(
    val channels: List<A2aChannel> = emptyList(),
    val accounts: List<A2aAccount> = emptyList(),
    val models: List<A2aChannelModel> = emptyList(),
    val mappings: List<A2aModelMapping> = emptyList(),
)

data class A2aPromptOption(val value: String, val label: String)
data class A2aPromptCondition(val key: String, val op: String, val value: String)
data class A2aLoginPrompt(
    val key: String,
    val label: String,
    val secret: Boolean = true,
    val optional: Boolean = false,
    val placeholder: String = "",
    val type: String = "text",
    val options: List<A2aPromptOption> = emptyList(),
    val defaultValue: String? = null,
    val condition: A2aPromptCondition? = null,
)
data class A2aLoginMethod(
    val index: Long,
    val kind: String,
    val label: String,
    val prompts: List<A2aLoginPrompt> = emptyList(),
    val supported: Boolean = true,
)
data class A2aMetric(val label: String, val value: String)
data class A2aActionResult(
    val success: Boolean,
    val message: String,
    val metrics: List<A2aMetric> = emptyList(),
)

/** Ticket is kept in memory for one phone/channel attempt; never displayed or persisted. */
class A2aSmsChallenge(
    val channelId: String,
    internal val phone: String,
    val status: String,
    val retryAfterSeconds: Int = 60,
    val captchaUrl: String? = null,
    internal val ticketKey: String = "",
    internal val ticket: String = "",
) {
    override fun toString(): String = "A2aSmsChallenge(channelId=$channelId, status=$status)"
}

interface A2aChannelRepository {
    suspend fun snapshot(): A2aChannelSnapshot
    suspend fun loginMethods(channelId: String): List<A2aLoginMethod>
    suspend fun importAccount(channelId: String, name: String, inputs: Map<String, String>, methodIndex: Long? = null): A2aActionResult
    suspend fun sendSms(channelId: String, phone: String): A2aSmsChallenge
    suspend fun verifySms(channelId: String, challenge: A2aSmsChallenge, code: String, name: String): A2aActionResult
    suspend fun accountAction(channelId: String, accountId: String, action: A2aAccountAction): A2aActionResult
    suspend fun updateAccount(channelId: String, accountId: String, name: String? = null, enabled: Boolean? = null): A2aActionResult = unsupported()
    suspend fun deleteAccount(channelId: String, accountId: String): A2aActionResult = unsupported()
    suspend fun modelMappings(channelId: String): List<A2aModelMapping> = unsupported()
    suspend fun saveModelMapping(channelId: String, alias: String, target: String): A2aActionResult = unsupported()
    suspend fun deleteModelMapping(channelId: String, alias: String, target: String): A2aActionResult = unsupported()
    suspend fun schedules(channelId: String): List<A2aSchedule> = unsupported()
    suspend fun saveSchedule(channelId: String, schedule: A2aSchedule): A2aActionResult = unsupported()
    suspend fun deleteSchedule(channelId: String, scheduleId: String): A2aActionResult = unsupported()
    suspend fun runSchedule(channelId: String, scheduleId: String): A2aActionResult = unsupported()
    suspend fun accountTasks(channelId: String, accountId: String): List<A2aTask> = unsupported()
    suspend fun runTask(channelId: String, accountId: String, taskKey: String): A2aActionResult = unsupported()
    suspend fun beginOfficialLogin(channelId: String, methodIndex: Long? = null): A2aOfficialLoginSpec = unsupported()
    suspend fun awaitOfficialLogin(channelId: String, id: String): A2aActionResult = unsupported()
    suspend fun submitOfficialCallback(channelId: String, id: String, url: String): A2aActionResult = unsupported()
    suspend fun completeCapturedSession(channelId: String, id: String, session: A2aCapturedSession): A2aActionResult = unsupported()
    suspend fun cancelOfficialLogin(channelId: String, id: String) { }

    companion object {
        fun create(context: android.content.Context): A2aChannelRepository =
            DefaultA2aChannelRepository(A2aChannelClient.create(context), emptyList()) { A2aBundledCatalog.load(context.applicationContext) }
    }
}

private fun unsupported(): Nothing = throw UnsupportedOperationException("This channel operation is unavailable")
