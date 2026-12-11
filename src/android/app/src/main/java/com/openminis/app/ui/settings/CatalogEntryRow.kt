package com.openminis.app.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.ui.components.SectionDesign
import com.openminis.app.ui.theme.m3Icon

/**
 * [T-model-catalog-aggregate] The "all models" row at the foot of the provider
 * list. It hangs off that page rather than off Settings: "which models can I
 * call" is a question about the channels the user just added, and a settings row
 * would make it look like an unrelated feature.
 *
 * [T-model-catalog-single-source] The count comes from the same facade catalog
 * the model page and the chat picker render — a local re-merge made them
 * disagree.
 *
 * Split out of ProviderListScreen.kt to stay under the architecture line
 * ceiling, exactly like ProviderListRows.kt.
 */
@Composable
internal fun CatalogEntryRow(
    providerRepository: ProviderRepository,
    onModelsClick: () -> Unit,
) {
    val models = rememberModelCatalog(providerRepository).models
    if (models.isEmpty()) return
    SettingsSection {
        SettingsRow(
            title = stringResource(R.string.model_catalog_entry),
            subtitle = stringResource(R.string.model_catalog_count, models.size),
            // [T-provider-row-text-column] A neutral `leading` glyph, not an
            // `icon` tile: this is the last row of a provider list, not a
            // navigation entry, and the tile-sized box is what keeps its text
            // column on the rows' shared inset.
            leading = {
                Box(
                    modifier = Modifier.size(SectionDesign.SettingsIconTileSize),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = m3Icon(Icons.Outlined.Layers),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            showDivider = false,
            onClick = onModelsClick,
        )
    }
}
