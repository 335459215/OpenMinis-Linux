package com.openminis.app.a2a.channels

import java.io.File
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class A2aLoginAdapterTest {
    @Test fun `bundled native host hooks only name providers owned by their pack`() {
        val assets = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
            .flatMap { root -> sequenceOf(File(root, "src/main/assets/a2a/packs"), File(root, "src/android/app/src/main/assets/a2a/packs")) }
            .first { it.isDirectory }
        var count = 0
        for (pack in assets.listFiles().orEmpty()) {
            val file = File(pack, "native-login.json")
            if (!file.exists()) continue
            val manifest = JSONObject(File(pack, "pack.json").readText())
            val ids = manifest.objects("providers").map { it.getString("id") }.toSet()
            val adapters = parseLoginAdapters(JSONObject(file.readText()))
            assertTrue(adapters.keys.all { it in ids })
            assertTrue(adapters.values.all { it.sourceCommit.length == 40 && it.sourcePath.isNotBlank() })
            assertTrue(adapters.values.filter { it.official?.capture != null }.all { it.official!!.capture!!.domains.isNotEmpty() })
            count += adapters.size
        }
        assertTrue("Expected real bundled channel host adapters", count >= 31)
    }

    @Test fun `guest token cannot complete an account login despite a cookie already existing`() {
        val rule = A2aSessionCaptureRule(setOf("official.example"), cookieClaims = listOf(A2aCookieClaim("token", "is_guest", "false")))
        fun cookies(guest: Boolean): List<A2aCapturedCookie> {
            val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"is_guest\":$guest}".toByteArray())
            return listOf(A2aCapturedCookie("official.example", "token", "header.$payload.signature"))
        }
        assertFalse(captureClaimsMatch(rule, cookies(true)))
        assertTrue(captureClaimsMatch(rule, cookies(false)))
        assertFalse(captureClaimsMatch(rule, listOf(A2aCapturedCookie("official.example", "token", "malformed"))))
        assertFalse(captureClaimsMatch(rule, emptyList()))
    }
}
