package com.openminis.app.ui.channels

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openminis.app.a2a.channels.A2aChannelsViewModel

/**
 * [T-module-channel-in-provider-detail] The module-channel detail as a nav
 * destination instead of an Activity.
 *
 * The channel list was reachable only through `A2aSettingsActivity`, which meant
 * "my providers" and "my channels" were two front doors for one collection —
 * and the provider list already showed the channels as rows, so tapping a row
 * left the app. This route builds the same view model and hands it to
 * [A2aChannelsScreen] with the tapped channel preselected, so back returns to
 * the provider list like every other detail page.
 *
 * The activity stays: the Web panel and the login deep links still start it.
 * This does not replace it, it adds the in-app path.
 */
@Composable
internal fun ModuleChannelDetailRoute(
    channelId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val vm: A2aChannelsViewModel = viewModel(
        factory = A2aChannelsViewModel.factory(context),
    )
    A2aChannelsScreen(
        viewModel = vm,
        onBack = onBack,
        initialChannelId = channelId,
    )
}
