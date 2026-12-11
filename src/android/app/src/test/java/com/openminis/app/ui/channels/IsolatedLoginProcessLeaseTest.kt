package com.openminis.app.ui.channels

import org.junit.Assert.*
import org.junit.Test

class IsolatedLoginProcessLeaseTest {
    @Test fun consecutiveFlowsInitializeSuffixOnlyOnce() {
        val lease = IsolatedLoginProcessLease()
        var initializations = 0
        assertTrue(lease.acquire("first") { initializations++ })
        lease.release("first")
        assertTrue(lease.acquire("second") { initializations++; error("WebView is already initialized") })
        assertEquals(1, initializations)
    }

    @Test fun anotherFlowCannotClearTheOwnersCookiesOrReleaseItsLease() {
        val lease = IsolatedLoginProcessLease()
        assertTrue(lease.acquire("owner") {})
        assertFalse(lease.acquire("another") { error("must not initialize or clear") })
        lease.release("another")
        assertFalse(lease.acquire("another") {})
        lease.release("owner")
        assertTrue(lease.acquire("another") {})
    }
}
