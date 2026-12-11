package com.openminis.app.ui.channels

import org.junit.Assert.*
import org.junit.Test

class LoginDataCleanupSessionTest {
    @Test fun `cleanup initiation failure retains lease and reports once`() {
        var releases = 0
        var failures = 0
        val session = LoginDataCleanupSession({ throw IllegalStateException("unavailable") }, { releases++ }, { failures++ })
        session.prepare { fail("Must not navigate after cleanup failure") }
        session.finish()
        assertEquals(0, releases)
        assertEquals(1, failures)
    }

    @Test fun `cancelled preparation keeps lease until the current clear completes`() {
        val callbacks = ArrayDeque<() -> Unit>()
        var releases = 0
        var navigations = 0
        val session = LoginDataCleanupSession({ callbacks.addLast(it) }, { releases++ })
        session.prepare { navigations++ }
        session.finish()
        session.finish()
        assertEquals(0, releases)
        assertEquals(1, callbacks.size)
        callbacks.removeFirst()()
        assertEquals(0, navigations)
        assertEquals(1, releases)
    }

    @Test fun `completed login clears once and releases before returning result`() {
        val callbacks = ArrayDeque<() -> Unit>()
        val events = mutableListOf<String>()
        val session = LoginDataCleanupSession({ callbacks.addLast(it) }, { events += "released" })
        session.prepare { events += "navigate" }
        callbacks.removeFirst()()
        session.finish { events += "result" }
        session.finish()
        assertEquals(listOf("navigate"), events)
        assertEquals(1, callbacks.size)
        callbacks.removeFirst()()
        assertEquals(listOf("navigate", "released", "result"), events)
        session.finish()
        assertTrue(callbacks.isEmpty())
    }
}
