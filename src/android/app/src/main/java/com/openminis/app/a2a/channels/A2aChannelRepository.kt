package com.openminis.app.a2a.channels

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID

/** Module identities and credentials stay separate from ordinary API provider records. */
class DefaultA2aChannelRepository(
    private val client: A2aChannelClient,
    private val bundled: List<A2aChannel>,
    private val catalogLoader: (() -> List<A2aChannel>)? = null,
) : A2aChannelRepository {
    private val catalogLock = Mutex()
    @Volatile private var current: A2aChannelSnapshot? = null
    @Volatile private var mappings: List<A2aModelMapping> = emptyList()
    @Volatile private var cachedAtRevision = -1L
    private val official by lazy { A2aOfficialLoginController(client, ::channel, ::invalidate) }

    override suspend fun snapshot(): A2aChannelSnapshot = catalogLock.withLock {
        val revision = A2aChannelChanges.revision.value
        val (session, catalog, plugins, checkin) = client.snapshotData()
        val accountData = session.optJSONObject("accounts") ?: JSONObject()
        val deployed = accountData.objects("providers").associateBy { it.optString("id") }
        val docs = plugins.objects("providerDocs").flatMap { it.objects("providers") }.associateBy { it.optString("id") }
        val daily = checkin.optJSONObject("daily")?.objects("providers").orEmpty().associateBy { it.optString("id") }
        val extras = checkin.optJSONObject("extras") ?: JSONObject()
        val configuredChannels = catalogLoader?.let { loader -> withContext(Dispatchers.IO) { loader() } } ?: bundled
        val channels = configuredChannels.filter { it.id in deployed }.map { channel ->
            val doc = docs[channel.id]
            val actions = mutableSetOf<A2aAccountAction>()
            if (doc?.optJSONObject("capabilities")?.optJSONObject("usage")?.optString("status") in IMPLEMENTED) actions += A2aAccountAction.USAGE
            if (channel.id in daily) actions += A2aAccountAction.CHECK_IN
            if (daily[channel.id]?.strings("modes")?.contains("keepalive") == true) actions += A2aAccountAction.KEEP_ALIVE
            channel.copy(label = deployed[channel.id]?.optString("label", channel.label) ?: channel.label,
                available = doc?.let { it.optBoolean("enabled", false) && it.optBoolean("loaded", false) } ?: false,
                smsSupported = channel.loginAdapter?.sms != null, supportedActions = actions,
                browserLoginSupported = channel.loginAdapter?.official != null,
                credentialFallbackAllowed = channel.loginAdapter?.credentialFallbackAllowed == true,
                onboardingSupported = extras.objects("onboarding").any { it.optString("provider") == channel.id },
                growthSupported = extras.objects("growth").any { it.optString("provider") == channel.id })
        }
        val ids = channels.map { it.id }.toSet()
        val accounts = accountData.objects("accounts").mapNotNull { row ->
            val provider = row.optString("provider")
            val id = row.optString("id")
            if (provider !in ids || id.isBlank()) null else A2aAccount(id, provider, row.optString("name", id),
                row.optBoolean("enabled", true), row.optBoolean("available", false), row.optBoolean("canRefresh"),
                row.optBoolean("needsRelogin"), row.longOrNull("expiresAtMs") ?: row.longOrNull("expiresAt"))
        }
        val models = catalog.objects("models").mapNotNull { row ->
            val provider = row.optString("provider")
            val id = row.optString("id")
            if (provider !in ids || id.isBlank() || !row.optBoolean("enabled", true)) null else {
                val capabilities = row.optJSONObject("capabilities")
                A2aChannelModel(provider, id, row.optString("name", id),
                    capabilities?.booleanOrNull("supportsToolCall"), capabilities?.booleanOrNull("supportsReasoning"),
                    capabilities?.let { caps ->
                        val images = caps.booleanOrNull("supportsImages")
                        val video = caps.booleanOrNull("supportsVideo")
                        if (images == null && video == null) null else buildList {
                            add("text"); if (images == true) add("image"); if (video == true) add("video")
                        }
                    })
            }
        }.distinctBy { it.channelId to it.id }
        mappings = catalog.objects("mappings").mapNotNull { row ->
            val provider = row.optString("provider")
            if (provider !in ids) null else A2aModelMapping(provider, row.optString("alias"), row.optString("target"), row.optBoolean("enabled", true))
        }
        A2aChannelSnapshot(channels, accounts, models, mappings).also {
            cachedAtRevision = revision
            current = it.takeIf { revision == A2aChannelChanges.revision.value }
        }
    }

    private fun invalidate() { current = null; A2aChannelChanges.invalidate() }
    private suspend fun data(): A2aChannelSnapshot = current?.takeIf { cachedAtRevision == A2aChannelChanges.revision.value } ?: snapshot()
    private suspend fun channel(id: String): A2aChannel = data().channels.firstOrNull { it.id == id }
        ?: throw IllegalArgumentException("Unknown module channel")
    private suspend fun account(channelId: String, id: String): A2aAccount = data().accounts.firstOrNull { it.channelId == channelId && it.id == id }
        ?: throw IllegalArgumentException("Account does not belong to this channel")

    override suspend fun loginMethods(channelId: String): List<A2aLoginMethod> {
        val declaredFallback = channel(channelId).loginAdapter?.takeIf { it.credentialFallbackAllowed }?.manualMethod?.let { listOf(it) }.orEmpty()
        val response = try { client.get("/api/session/login/methods?provider=${encoded(channelId)}") }
        catch (error: A2aChannelException) { if (error.status == 404 || error.status == 501) return declaredFallback else throw error }
        return response.objects("methods").mapNotNull { method ->
            val index = if (method.has("methodIndex") && !method.isNull("methodIndex")) method.optLong("methodIndex", -1).takeIf { it >= 0 } else null
            if (index == null) return@mapNotNull null
            val kind = method.optString("type")
            A2aLoginMethod(index, kind, method.optString("label", kind), method.objects("prompts").map { prompt ->
                A2aLoginPrompt(prompt.optString("key"), prompt.optString("label", prompt.optString("key")),
                    prompt.optBoolean("secret", true), prompt.optBoolean("optional"), prompt.optString("placeholder"),
                    prompt.optString("type", "text"), prompt.objects("options").map { A2aPromptOption(it.optString("value"), it.optString("label")) },
                    if (!prompt.optBoolean("secret", true) && !prompt.isNull("default")) prompt.optString("default").takeIf { prompt.has("default") } else null,
                    prompt.optJSONObject("when")?.let { A2aPromptCondition(it.optString("key"), it.optString("op"), it.optString("value")) })
            }, supported = kind == "api" && !method.optBoolean("localOnly") && !method.optBoolean("embeddedOnly"))
        } + declaredFallback
    }

    override suspend fun importAccount(channelId: String, name: String, inputs: Map<String, String>, methodIndex: Long?): A2aActionResult {
        channel(channelId)
        val method = loginMethods(channelId).firstOrNull { it.index == methodIndex }
            ?: throw UnsupportedOperationException("A declared native credential method is required")
        require(method.supported) { "This login method needs an external flow" }
        require(inputs.keys.all { key -> method.prompts.any { it.key == key } }) { "Unknown credential field" }
        val resolved = resolveLoginInputs(method, inputs)
        val checked = resolved.inputs
        for (prompt in resolved.prompts) {
            require(prompt.optional || !checked[prompt.key].isNullOrBlank()) { "Required credential is missing" }
            checked[prompt.key]?.takeIf { it.isNotEmpty() && prompt.options.isNotEmpty() }?.let { value ->
                require(prompt.options.any { it.value == value }) { "Invalid credential option" }
            }
        }
        if (method.kind == "manual") {
            require(channel(channelId).credentialFallbackAllowed) { "Manual login is unavailable for this channel" }
            client.send("POST", "/api/accounts", JSONObject(checked).put("provider", channelId).apply { if (name.isNotBlank()) put("name", name.trim().take(100)) })
            invalidate()
            return A2aActionResult(true, "Account connected")
        }
        val start = client.send("POST", "/api/session/login/start", JSONObject().put("provider", channelId)
            .put("methodIndex", method.index).put("inputs", JSONObject(checked)))
        val state = start.optString("state", start.optString("flow"))
        check(state.isNotBlank()) { "Local login returned no challenge" }
        var complete = false
        try {
            return withTimeout(60_000) {
                while (true) {
                    val status = client.get("/api/session/login/wait?state=${encoded(state)}")
                    if (status.optBoolean("done")) {
                        check(!status.has("error") || status.isNull("error") || status.optString("error").isBlank()) { "Module credentials were rejected" }
                        complete = true
                        invalidate()
                        return@withTimeout A2aActionResult(true, "Account connected")
                    }
                    delay(500)
                }
                @Suppress("UNREACHABLE_CODE") A2aActionResult(false, "Login pending")
            }
        } finally {
            if (!complete) withContext(NonCancellable) { withTimeoutOrNull(2_000) {
                runCatching { client.send("POST", "/api/session/login/cancel", JSONObject().put("state", state)) }
            } }
        }
    }

    override suspend fun sendSms(channelId: String, phone: String): A2aSmsChallenge {
        val adapter = channel(channelId).loginAdapter?.sms ?: throw UnsupportedOperationException("This module has no native SMS API")
        val (path, ticketKey) = adapter
        require(phone.length <= 64 && Regex(adapter.phonePattern).matches(phone)) { "Invalid phone number" }
        val result = client.send("POST", "$path/send", JSONObject(adapter.fields).put("phone", phone))
        var captchaValue: Any? = result
        for (key in adapter.captchaUrlPath) captchaValue = (captchaValue as? JSONObject)?.opt(key)
        val captcha = (captchaValue as? String)?.takeIf { url ->
            runCatching { java.net.URI(url) }.getOrNull()?.let { uri -> uri.scheme == "https" && uri.userInfo == null &&
                adapter.captchaHosts.any { host -> uri.host == host || uri.host?.endsWith(".$host") == true } } == true
        }
        val status = if (result.optString("status") == "captcha" || captcha != null) "captcha" else "sent"
        return A2aSmsChallenge(channelId, phone, status, result.optInt("retryAfter", 60).coerceIn(1, 600), captcha, ticketKey, result.optString(ticketKey))
    }

    override suspend fun verifySms(channelId: String, challenge: A2aSmsChallenge, code: String, name: String): A2aActionResult {
        require(challenge.channelId == channelId) { "SMS challenge belongs to another channel" }
        require(challenge.status == "sent" && challenge.captchaUrl == null) { "SMS challenge is not ready" }
        val adapter = channel(channelId).loginAdapter?.sms ?: throw UnsupportedOperationException("This module has no native SMS API")
        require(code.length <= 32 && Regex(adapter.codePattern).matches(code)) { "Invalid verification code" }
        val (path, ticketKey) = adapter
        require(challenge.ticketKey == ticketKey) { "Invalid SMS challenge" }
        client.send("POST", "$path/verify", JSONObject(adapter.fields).put("phone", challenge.phone).put("code", code).put("name", name).put(ticketKey, challenge.ticket))
        invalidate()
        return A2aActionResult(true, "Account connected")
    }

    override suspend fun accountAction(channelId: String, accountId: String, action: A2aAccountAction): A2aActionResult {
        val account = account(channelId, accountId)
        val channel = channel(channelId)
        if (action == A2aAccountAction.REFRESH) {
            if (!account.canRefresh) throw UnsupportedOperationException("Account cannot renew its credentials")
        } else if (action !in channel.supportedActions) throw UnsupportedOperationException("Module does not support this action")
        val body = JSONObject().put("id", accountId)
        val response = when (action) {
            A2aAccountAction.USAGE -> client.get("/api/accounts/usage?id=${encoded(accountId)}")
            A2aAccountAction.REFRESH -> client.send("POST", "/api/accounts/refresh", body)
            A2aAccountAction.CHECK_IN -> client.send("POST", "/api/accounts/checkin", body)
            A2aAccountAction.KEEP_ALIVE -> client.send("POST", "/api/checkin-activity", body.put("mode", "keepalive"))
        }
        if (action == A2aAccountAction.USAGE && response.objects("results").none { it.optString("id") == accountId })
            return A2aActionResult(false, "Module returned no usage for this account")
        if (action != A2aAccountAction.USAGE) invalidate()
        return actionResult(response, accountId)
    }

    override suspend fun updateAccount(channelId: String, accountId: String, name: String?, enabled: Boolean?): A2aActionResult {
        account(channelId, accountId)
        require(name != null || enabled != null) { "No account changes" }
        require(name == null || name.isNotBlank()) { "Account name is empty" }
        client.send("PATCH", "/api/accounts/${encoded(accountId)}", JSONObject().apply { name?.let { put("name", it.trim().take(128)) }; enabled?.let { put("enabled", it) } })
        invalidate()
        return A2aActionResult(true, "Account updated")
    }

    override suspend fun deleteAccount(channelId: String, accountId: String): A2aActionResult {
        account(channelId, accountId)
        client.send("DELETE", "/api/accounts/${encoded(accountId)}")
        invalidate()
        return A2aActionResult(true, "Account removed")
    }

    override suspend fun modelMappings(channelId: String): List<A2aModelMapping> {
        channel(channelId)
        return mappings.filter { it.channelId == channelId }
    }
    override suspend fun saveModelMapping(channelId: String, alias: String, target: String): A2aActionResult = A2aChannelChanges.mappingMutation.withLock {
        snapshot()
        catalogLock.withLock {
        val snapshot = current ?: throw IllegalStateException("Refresh channel models before editing")
        require(snapshot.channels.any { it.id == channelId }) { "Unknown channel" }
        require(Regex("[A-Za-z0-9._/:-]{1,128}").matches(alias)) { "Invalid model alias" }
        require(snapshot.models.any { it.channelId == channelId && it.id == target }) { "Target model is not in this channel" }
        require(mappings.none { it.channelId == channelId && it.alias.equals(alias, ignoreCase = true) && it.target != target }) { "Alias already exists in this channel" }
        // Unmapped models also publish their raw id; a collision would invalidate the whole routing catalog.
        require(snapshot.models.none { model ->
            model.channelId == channelId && model.id != target && model.id.equals(alias, ignoreCase = true) &&
                mappings.none { it.channelId == channelId && it.target == model.id }
        }) { "Alias conflicts with another public model in this channel" }
        client.send("POST", "/api/models/mappings", JSONObject().put("provider", channelId).put("alias", alias).put("target", target).put("enabled", true))
        mappings = mappings.filterNot { it.channelId == channelId && it.alias == alias } + A2aModelMapping(channelId, alias, target)
        invalidate()
        A2aActionResult(true, "Model mapping saved")
        }
    }
    override suspend fun deleteModelMapping(channelId: String, alias: String, target: String): A2aActionResult {
        require(modelMappings(channelId).any { it.alias == alias && it.target == target }) { "Mapping does not belong to this channel" }
        client.send("POST", "/api/models/mappings/remove", JSONObject().put("provider", channelId).put("alias", alias).put("target", target))
        invalidate()
        return A2aActionResult(true, "Model mapping removed")
    }

    override suspend fun schedules(channelId: String): List<A2aSchedule> {
        require(A2aAccountAction.CHECK_IN in channel(channelId).supportedActions) { "Channel does not support scheduled check-in" }
        val state = client.get("/api/checkin-schedules")
        // A legacy cross-channel schedule cannot safely be edited or executed from one channel.
        return state.objects("schedules").filter { it.strings("providers") == listOf(channelId) }.map { row ->
            A2aSchedule(row.optString("id"), channelId, row.optString("label"), row.optString("time"), row.optBoolean("enabled"),
                row.optString("timeEnd"), row.optString("retryTime"), row.optInt("retryGapMinutes", 10), row.optInt("retryLimit", 3),
                row.longOrNull("nextRunAt"), state.optBoolean("enabled"))
        }
    }
    override suspend fun saveSchedule(channelId: String, schedule: A2aSchedule): A2aActionResult {
        require(schedule.channelId == channelId) { "Schedule belongs to another channel" }
        val existing = schedules(channelId)
        require(schedule.id.isBlank() || existing.any { it.id == schedule.id }) { "Schedule does not belong to this channel" }
        require(Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]").matches(schedule.time)) { "Invalid schedule time" }
        require(schedule.retryGapMinutes in 0..120 && schedule.retryLimit in 0..20) { "Invalid retry policy" }
        client.send("POST", "/api/checkin-schedules", JSONObject().put("id", schedule.id.ifBlank { "minis-${UUID.randomUUID()}" })
            .put("label", schedule.label.take(128)).put("enabled", schedule.enabled).put("time", schedule.time)
            .put("providers", JSONArray(listOf(channelId))).put("retryTime", schedule.retryTime)
            .put("retryGapMinutes", schedule.retryGapMinutes).put("retryLimit", schedule.retryLimit)
            .apply { if (schedule.timeEnd.isNotBlank()) put("timeEnd", schedule.timeEnd) })
        invalidate()
        return A2aActionResult(true, if (schedule.masterEnabled) "Check-in schedule saved" else "Schedule saved; automatic check-in master switch is off")
    }
    override suspend fun deleteSchedule(channelId: String, scheduleId: String): A2aActionResult = scheduleAction(channelId, scheduleId, "delete")
    override suspend fun runSchedule(channelId: String, scheduleId: String): A2aActionResult = scheduleAction(channelId, scheduleId, "run")
    private suspend fun scheduleAction(channelId: String, id: String, action: String): A2aActionResult {
        require(schedules(channelId).any { it.id == id }) { "Schedule does not belong to this channel" }
        return actionResult(client.send("POST", "/api/checkin-schedules/${encoded(id)}/$action")).also { invalidate() }
    }

    override suspend fun accountTasks(channelId: String, accountId: String): List<A2aTask> {
        account(channelId, accountId)
        val channel = channel(channelId)
        val tasks = mutableListOf<A2aTask>()
        if (channel.onboardingSupported) {
            val state = client.get("/api/accounts/${encoded(accountId)}/onboarding")
            tasks += state.objects("tasks").map { row -> A2aTask("onboarding:${row.optString("key")}", row.optString("title"),
                if (row.optBoolean("done")) "done" else if (row.optBoolean("blocked")) "blocked" else "pending", row.safeNumber("points")) }
            if (!state.optBoolean("settled", true)) tasks += A2aTask("onboarding:claim", "Claim available onboarding rewards", "pending", canRun = true)
        }
        if (channel.growthSupported) {
            val state = client.get("/api/accounts/${encoded(accountId)}/growth")
            tasks += state.optJSONObject("tasks")?.objects("tasks").orEmpty().mapNotNull { row ->
                val code = row.optString("code").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val completed = row.optString("status") == "completed" || (row.optDouble("target", 0.0) > 0 && row.optDouble("current", 0.0) >= row.optDouble("target"))
                val runnable = row.optBoolean("supported") && !row.optBoolean("locked") && row.optString("status") != "claimed" && (!row.optBoolean("unforgeable") || completed)
                A2aTask("growth:$code", row.optString("title", code), row.optString("status", "unknown"), row.safeNumber("points"),
                    runnable)
            }
            state.optJSONObject("travel")?.takeUnless { it.hasNonemptyError() }?.let { tasks += A2aTask("growth:travel", "Inspect travel activity", "available", canRun = true) }
            state.optJSONObject("school")?.takeUnless { it.hasNonemptyError() }?.let { tasks += A2aTask("growth:school", "School activities", "available", canRun = true) }
        }
        return tasks
    }
    override suspend fun runTask(channelId: String, accountId: String, taskKey: String): A2aActionResult {
        val task = accountTasks(channelId, accountId).firstOrNull { it.id == taskKey && it.canRun }
            ?: throw IllegalArgumentException("Task is unavailable for this account")
        val root = "/api/accounts/${encoded(accountId)}"
        return (if (taskKey == "onboarding:claim") actionResult(client.send("POST", "$root/onboarding/claim"))
        else if (taskKey == "growth:travel") actionResult(client.send("POST", "$root/growth/travel"))
        else if (taskKey == "growth:school") actionResult(client.send("POST", "$root/growth/school", JSONObject().put("lottery", false)))
        else actionResult(client.send("POST", "$root/growth/task", JSONObject().put("code", taskKey.removePrefix("growth:")).put("mode", if (task.status == "completed") "claim" else "full")))).also { invalidate() }
    }

    override suspend fun beginOfficialLogin(channelId: String, methodIndex: Long?): A2aOfficialLoginSpec = official.begin(channelId, methodIndex)
    // [T-module-channel-add-flow] A finished official sign-in is what makes the gateway
    // deploy the channel into /api/session, so the provider list only learns about it after
    // a revision bump. The other login paths invalidate inside their own bodies; these three
    // used to just forward, which left a freshly connected channel invisible until some
    // unrelated action bumped the revision.
    override suspend fun awaitOfficialLogin(channelId: String, id: String): A2aActionResult =
        official.await(channelId, id).also { if (it.success) invalidate() }
    override suspend fun submitOfficialCallback(channelId: String, id: String, url: String): A2aActionResult =
        official.callback(channelId, id, url).also { if (it.success) invalidate() }
    override suspend fun completeCapturedSession(channelId: String, id: String, session: A2aCapturedSession): A2aActionResult =
        official.captured(channelId, id, session).also { if (it.success) invalidate() }
    override suspend fun cancelOfficialLogin(channelId: String, id: String) { official.cancel(channelId, id) }

    private fun actionResult(response: JSONObject, accountId: String? = null): A2aActionResult {
        val results = response.objects("results")
        val result = if (accountId == null) response else results.firstOrNull { it.optString("id") == accountId } ?: response
        val detail = result.optJSONObject("claim") ?: result
        val outcome = detail.optString("outcome")
        val failed = result.hasNonemptyError() || detail.hasNonemptyError() || when (outcome) {
            "claimed", "done" -> false
            "captcha", "failed", "ineligible", "inactive" -> true
            else -> !detail.optBoolean("success", true) || !detail.optBoolean("ok", true)
        }
        val usage = result.optJSONObject("usage") ?: detail
        val metrics = usage.keys().asSequence().filter { key -> METRICS.any { it.equals(key, ignoreCase = true) } }
            .mapNotNull { key -> usage.safeNumber(key)?.let { A2aMetric(key, it) } }.toList()
        val message = when (outcome) {
            "captcha" -> "Complete verification on the official channel"
            "ineligible" -> "This account is not eligible for the activity"
            "inactive" -> "No reward activity is currently available"
            "done" -> "Already completed"
            else -> if (failed) "Module operation failed" else "Operation completed"
        }
        return A2aActionResult(!failed, message, metrics)
    }

    companion object {
        private val IMPLEMENTED = setOf("supported", "implemented_unverified")
        private val METRICS = setOf("credits", "credit", "points", "remaining", "balance", "used", "total", "energy", "earned", "unclaimed", "claimedPoints")
    }
}

internal fun JSONObject.objects(key: String): List<JSONObject> = optJSONArray(key)?.let { rows ->
    (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
}.orEmpty()
internal fun JSONObject.strings(key: String): List<String> = optJSONArray(key)?.let { rows ->
    (0 until rows.length()).map { rows.optString(it) }
}.orEmpty()
internal fun JSONObject.longOrNull(key: String): Long? = if (has(key) && !isNull(key)) optLong(key).takeIf { it > 0 } else null
internal fun JSONObject.booleanOrNull(key: String): Boolean? = opt(key) as? Boolean
internal fun JSONObject.safeNumber(key: String): String? = (opt(key) as? Number)?.toString()
internal fun JSONObject.hasNonemptyError(): Boolean = has("error") && !isNull("error") && optString("error").isNotBlank()
internal fun encoded(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
