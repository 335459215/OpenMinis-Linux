package com.openminis.app.a2a

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity

/** Historical login intents open the native channel login flow. */
class A2aLoginActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, A2aSettingsActivity::class.java))
        finish()
    }
    companion object {
        fun launch(context: Context, provider: String = "") {
            context.startActivity(Intent(context, A2aSettingsActivity::class.java)
                .putExtra("channel_id", provider).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
