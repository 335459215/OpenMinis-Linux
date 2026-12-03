package com.openminis.app.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AutoCompactPrefsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val prefs
        get() = context.getSharedPreferences("minis_auto_compact_prefs", Context.MODE_PRIVATE)

    @Before
    fun reset() {
        prefs.edit().clear().commit()
        AutoCompactPrefs.prime(context)
    }

    @After
    fun cleanup() = reset()

    @Test
    fun roundCompactionDefaultsToOnAndOneHundredRounds() {
        assertTrue(AutoCompactPrefs.roundEnabled())
        assertEquals(100, AutoCompactPrefs.roundLimit())
    }

    @Test
    fun roundSettingsPersistAcrossPrime() {
        AutoCompactPrefs.setRoundEnabled(context, true)
        AutoCompactPrefs.setRoundLimit(context, 240)

        // Re-priming simulates process recreation using persisted preferences.
        AutoCompactPrefs.prime(context)

        assertTrue(AutoCompactPrefs.roundEnabled())
        assertEquals(240, AutoCompactPrefs.roundLimit())
    }

    @Test
    fun roundLimitSetterClampsToTwentyThroughOneThousand() {
        AutoCompactPrefs.setRoundLimit(context, Int.MIN_VALUE)
        assertEquals(20, AutoCompactPrefs.roundLimit())
        assertEquals(20, prefs.getInt("autoCompactRoundLimit", -1))

        AutoCompactPrefs.setRoundLimit(context, 550)
        assertEquals(550, AutoCompactPrefs.roundLimit())

        AutoCompactPrefs.setRoundLimit(context, Int.MAX_VALUE)
        assertEquals(1_000, AutoCompactPrefs.roundLimit())
        assertEquals(1_000, prefs.getInt("autoCompactRoundLimit", -1))

        // Persisted values read on startup are also normalized and rewritten.
        prefs.edit().putInt("autoCompactRoundLimit", -1).commit()
        AutoCompactPrefs.prime(context)
        assertEquals(20, AutoCompactPrefs.roundLimit())
        assertEquals(20, prefs.getInt("autoCompactRoundLimit", -1))
        prefs.edit().putInt("autoCompactRoundLimit", 1_001).commit()
        AutoCompactPrefs.prime(context)
        assertEquals(1_000, AutoCompactPrefs.roundLimit())
        assertEquals(1_000, prefs.getInt("autoCompactRoundLimit", -1))
    }

    @Test
    fun primeRecoversFromInvalidPersistedRoundValues() {
        prefs.edit()
            .putString("autoCompactRoundEnabled", "not-a-boolean")
            .putString("autoCompactRoundLimit", "not-an-int")
            .commit()

        AutoCompactPrefs.prime(context)

        assertTrue(AutoCompactPrefs.roundEnabled())
        assertEquals(true, prefs.getBoolean("autoCompactRoundEnabled", false))
        assertEquals(100, AutoCompactPrefs.roundLimit())
        assertEquals(100, prefs.getInt("autoCompactRoundLimit", -1))

        prefs.edit()
            .putInt("autoCompactRoundLimit", 5)
            .commit()
        AutoCompactPrefs.prime(context)
        assertEquals(20, AutoCompactPrefs.roundLimit())

        prefs.edit()
            .putInt("autoCompactRoundLimit", 1_500)
            .commit()
        AutoCompactPrefs.prime(context)
        assertEquals(1_000, AutoCompactPrefs.roundLimit())
    }

    @Test
    fun roundControlsDoNotChangeTokenBasedAutoCompactSwitch() {
        AutoCompactPrefs.setEnabled(context, false)

        AutoCompactPrefs.setRoundEnabled(context, true)
        AutoCompactPrefs.setRoundLimit(context, 200)
        assertTrue(AutoCompactPrefs.roundEnabled())
        assertEquals(200, AutoCompactPrefs.roundLimit())
        assertFalse(AutoCompactPrefs.isEnabled())
        assertFalse(prefs.getBoolean("autoCompactOnThreshold", true))

        AutoCompactPrefs.setRoundEnabled(context, false)
        assertFalse(AutoCompactPrefs.roundEnabled())
        assertFalse(AutoCompactPrefs.isEnabled())
        assertFalse(prefs.getBoolean("autoCompactOnThreshold", true))

        AutoCompactPrefs.setEnabled(context, true)
        AutoCompactPrefs.setRoundEnabled(context, true)
        assertTrue(AutoCompactPrefs.isEnabled())
        assertTrue(AutoCompactPrefs.roundEnabled())
        assertTrue(prefs.getBoolean("autoCompactOnThreshold", false))
    }
}
