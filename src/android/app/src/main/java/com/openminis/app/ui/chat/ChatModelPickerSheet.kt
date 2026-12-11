package com.openminis.app.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openminis.app.R
import com.openminis.app.data.model.ModelGroup
import com.openminis.app.data.model.ProviderConfig
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.routing.ModelFacadeRuntime
import com.openminis.app.ui.components.PickerSelectionMark
import com.openminis.app.ui.components.PickerSheetShell
import java.util.Locale

/** The primary picker exposes public routes; channel/account selection stays in routing. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun ModelPickerSheet(
    groups: List<ModelGroup>,
    selectedGroupId: String?,
    activeEntryId: String?,
    defaultPrimaryGroupId: String?,
    config: ProviderConfig,
    providerRepository: ProviderRepository,
    onSelectGroup: (String) -> Unit,
    onSelectGroupEntry: (String, String) -> Unit,
    onSelectEntry: (String) -> Unit,
    onDismiss: () -> Unit,
    onEditGroups: (() -> Unit)? = null,
    onSelectPublicModel: ((String) -> Unit)? = null,
    selectedPublicModelId: String? = null,
) {
    val context = LocalContext.current
    val facade = remember(context, providerRepository) {
        ModelFacadeRuntime.get(context.applicationContext, providerRepository)
    }
    val catalog by facade.catalog.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    val searchIndex = remember(catalog.revision, catalog.models) {
        catalog.models.map { choice ->
            // [T-catalog-readable-name] Search the readable name too: a user who
            // read "Baidu: ERNIE-5.5-Flash-Preview" on the model page will type
            // that, not the wire id behind it.
            choice to (choice.displayLabel + " " + choice.label).lowercase(Locale.ROOT)
        }
    }
    val choices = remember(searchIndex, query) {
        val key = query.trim().lowercase(Locale.ROOT)
        searchIndex.filter { (_, text) -> key.isEmpty() || text.contains(key) }.map { it.first }
    }
    val selected = selectedPublicModelId ?: facade.publicModelIdForEntry(activeEntryId.orEmpty())
    PickerSheetShell(
        title = stringResource(R.string.model_picker_title),
        searchText = query,
        onSearchTextChange = { query = it },
        onDismiss = onDismiss,
    ) {
        items(choices, key = { it.id }, contentType = { "public-model" }) { choice ->
            val entryId = choice.representativeEntryId
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .clickable(enabled = choice.available && (onSelectPublicModel != null || entryId != null)) {
                        if (onSelectPublicModel != null) onSelectPublicModel(choice.id)
                        else entryId?.let(onSelectEntry)
                    }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val brand = remember(choice.id, choice.label) { ModelBrandResolver.resolve(choice.id, choice.label) }
                ModelBrandIcon(slug = brand, sizeDp = 18.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        // [T-catalog-readable-name] Readable name on top, the wire
                        // id underneath — the opposite of what this used to do.
                        // `label` is the routing identity (for a provider channel
                        // it IS the wire id), so comparing label to id only ever
                        // decided whether to print a sha256.
                        choice.displayLabel,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (choice.label != choice.displayLabel) {
                        Text(
                            choice.label,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!choice.available) {
                        Text(stringResource(R.string.native_channel_unavailable), fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                    }
                }
                PickerSelectionMark(selected = choice.id == selected, size = 18.dp)
            }
            HorizontalDivider(
                Modifier.padding(horizontal = 20.dp),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
            )
        }
        if (choices.isEmpty()) {
            item {
                Text(
                    stringResource(if (query.isBlank()) R.string.model_picker_no_models else R.string.model_picker_no_results),
                    Modifier.fillMaxWidth().padding(24.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
