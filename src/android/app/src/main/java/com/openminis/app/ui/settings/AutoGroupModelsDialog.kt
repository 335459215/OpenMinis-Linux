package com.openminis.app.ui.settings

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.data.repository.ProviderRepository

/**
 * [T-android-auto-group] Entry point for one-tap model grouping on the groups page.
 *
 * [T-auto-group-unified] The dialog this used to open ran a second, older
 * 4-bucket planner with merge/rebuild modes. The product rule is "every auto
 * grouping overwrites the previous automatic groups", and the model page's wand
 * already implements the finer 10-bucket planner with overwrite semantics
 * ([CatalogGrouping]); so both entry points now go through the same
 * [CatalogGroupingSheet]. This icon stays a one-tap affordance identical to the
 * session list's magic button.
 */
@Composable
fun AutoGroupEntryButton(
    providerRepository: ProviderRepository,
    modifier: Modifier = Modifier,
) {
    var showSheet by remember { mutableStateOf(false) }
    // [T-android-auto-group] Icon-only, deliberately identical to the session
    // list's "magic" button: same Icons.Outlined.AutoAwesome, same 24.dp, same
    // IconButton in the top-bar actions slot. The label moves to
    // contentDescription — an icon-only control has no visible text left to
    // name it for TalkBack.
    IconButton(onClick = { showSheet = true }, modifier = modifier) {
        Icon(
            Icons.Outlined.AutoAwesome,
            contentDescription = stringResource(R.string.auto_group_models),
            modifier = Modifier.size(24.dp),
        )
    }
    if (showSheet) {
        val models = rememberModelCatalog(providerRepository).models
        CatalogGroupingSheet(
            models = models,
            providerRepository = providerRepository,
            onDismiss = { showSheet = false },
        )
    }
}
