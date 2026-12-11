package com.openminis.app.a2a

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.openminis.app.a2a.channels.A2aChannelsViewModel
import com.openminis.app.ui.channels.A2aChannelsScreen
import com.openminis.app.ui.glass.legacyGlassDark
import com.openminis.app.ui.theme.MinisTheme

/** Native independent-channel management; the former Web panel is not loaded. */
class A2aSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val model = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                A2aChannelsViewModel.create(applicationContext) as T
        })[A2aChannelsViewModel::class.java]
        // [T-provider-list-module-marker] The provider list shows module channels
        // as rows; tapping one must land on THAT channel instead of the list, so
        // the caller passes the id through the intent.
        val initialChannelId = intent.getStringExtra(EXTRA_CHANNEL_ID)
        setContent {
            MinisTheme(darkTheme = legacyGlassDark(this)) {
                com.openminis.app.ui.components.StandaloneSystemBars()
                A2aChannelsScreen(
                    model,
                    onBack = { finish() },
                    initialChannelId = initialChannelId,
                )
            }
        }
    }

    companion object {
        const val EXTRA_CHANNEL_ID = "com.openminis.app.a2a.extra.CHANNEL_ID"
    }
}
