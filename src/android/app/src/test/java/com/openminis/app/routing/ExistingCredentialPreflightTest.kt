package com.openminis.app.routing

import com.openminis.app.data.model.LLMError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ExistingCredentialPreflightTest {
    @Test fun `existing token refresh is used once without creating a login flow`() = runTest {
        var refreshes = 0
        assertEquals("synthetic-refreshed-token", requireExistingOAuthCredential { refreshes++; "synthetic-refreshed-token" })
        assertEquals(1, refreshes)
    }

    @Test fun `missing stored OAuth credential fails without falling back to an unrelated key`() = runTest {
        try { requireExistingOAuthCredential { null }; fail("expected invalid credential") }
        catch (_: LLMError.InvalidApiKey) {}
    }

    @Test fun `token refresh cancellation propagates unchanged`() = runTest {
        val cancel = CancellationException("stop")
        try { requireExistingOAuthCredential { throw cancel }; fail("expected cancellation") }
        catch (actual: CancellationException) { assertSame(cancel, actual) }
    }
}
