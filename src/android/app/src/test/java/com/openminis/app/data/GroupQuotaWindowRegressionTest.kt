package com.openminis.app.data

import com.openminis.app.data.model.*
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupQuotaWindowRegressionTest {
    private val members = listOf("primary", "backup").map {
        ModelEntry("instance", LLMModel(it, it, "openai"), uuid = it)
    }

    @Test fun `expired window refills once and advances its boundary`() {
        GroupRoutingState.resetForTest()
        val group = ModelGroup(id = "quota", name = "quota", strategy = RoutingStrategy.quotaWindow,
            quotaWindowRemaining = 0, quotaWindowTotal = 2,
            quotaWindowPeriodMs = 60_000L, quotaWindowResetAt = 60_000L)
        fun pick(now: Long) = GroupRoutingState.pick(group, members, null, "session", nowMs = now)!!.entry.id
        assertEquals("backup", pick(59_000L))
        assertEquals(listOf("primary", "primary", "backup", "backup"), List(4) { pick(61_000L) })
        assertEquals(listOf("primary", "primary", "backup"), List(3) { pick(181_000L) })
        GroupRoutingState.resetForTest()
    }
}
