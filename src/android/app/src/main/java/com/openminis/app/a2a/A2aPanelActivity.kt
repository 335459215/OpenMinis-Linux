package com.openminis.app.a2a

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity

/** Keeps existing notification/bubble intents compatible with the native channel UI. */
class A2aPanelActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, A2aSettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        })
        finish()
    }
}
