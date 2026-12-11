package com.openminis.app.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.openminis.app.R
import com.openminis.app.ui.glass.KEY_REDUCE_TRANSPARENCY
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ReduceTransparencyRow() {
    val context = LocalContext.current
    var reduced by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        reduced = withContext(Dispatchers.IO) {
            getAppearancePrefs(context).getBoolean(KEY_REDUCE_TRANSPARENCY, false)
        }
    }
    SettingsSwitchRow(
        icon = Icons.Outlined.Visibility,
        iconColor = MaterialTheme.colorScheme.primary,
        title = stringResource(R.string.appearance_reduce_transparency_title),
        checked = reduced,
        onCheckedChange = {
            reduced = it
            getAppearancePrefs(context).edit().putBoolean(KEY_REDUCE_TRANSPARENCY, it).apply()
        },
        showDivider = false,
    )
}
