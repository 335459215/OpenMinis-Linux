package com.openminis.app.provider

import com.openminis.app.provider.openai.appClientIdentity
import org.junit.Assert.*
import org.junit.Test

class AppClientIdentityPolicyTest {
    @Test fun `module hop does not consult application disguise or legacy fingerprint`() {
        assertNull(appClientIdentity(false, "module", true) { error("module must not consult app fingerprint") })
    }
    @Test fun `ordinary API channel retains its configured client identity`() {
        assertEquals("existing-client", appClientIdentity(true, "api", false) { "existing-client" })
        assertEquals("codex-cli", appClientIdentity(true, "api", true) { null })
    }
}
