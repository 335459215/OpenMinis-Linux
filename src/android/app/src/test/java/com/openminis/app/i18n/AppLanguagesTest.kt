package com.openminis.app.i18n

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [T-two-locales-only] The picker offers three rows but the app ships two
 * resource directories. These cases pin the seam between them: anything the
 * preference can still hold from an older build has to resolve to something
 * that exists, and "follow the system" has to stay distinguishable from
 * "English".
 */
class AppLanguagesTest {

    @Test
    fun `the two shipped languages survive unchanged`() {
        assertEquals("en", normalizeAppLanguage("en"))
        assertEquals("zh", normalizeAppLanguage("zh"))
    }

    @Test
    fun `follow the system stays the empty string`() {
        assertEquals("", normalizeAppLanguage(""))
        assertEquals("", normalizeAppLanguage(null))
        assertEquals("", normalizeAppLanguage("   "))
    }

    @Test
    fun `region and script variants collapse to the shipped directory`() {
        assertEquals("zh", normalizeAppLanguage("zh-Hant"))
        assertEquals("zh", normalizeAppLanguage("zh-rTW"))
        assertEquals("zh", normalizeAppLanguage("zh_Hant_TW"))
        assertEquals("en", normalizeAppLanguage("en-US"))
        assertEquals("en", normalizeAppLanguage("EN_gb"))
    }

    @Test
    fun `a locale that no longer ships falls back to following the system`() {
        assertEquals("", normalizeAppLanguage("ja"))
        assertEquals("", normalizeAppLanguage("pt-BR"))
        assertEquals("", normalizeAppLanguage("de"))
        assertEquals("", normalizeAppLanguage("fil"))
    }
}
