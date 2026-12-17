package com.openminis.app.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openminis.app.R
import com.openminis.app.data.model.LLMModel
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.routing.ModelCatalogState
import com.openminis.app.routing.ModelFacadeRuntime
import com.openminis.app.ui.RoutingStrategyUi
import java.util.Locale

/**
 * [T-model-catalog-search] Below this many rows a filter field costs more than
 * the scrolling it saves: with two providers you can see the whole list.
 */
private const val FILTER_THRESHOLD = 12

/**
 * [T-model-catalog-single-source] The catalog every model surface reads.
 *
 * The model page and the provider list's "全部模型 N 个" row must count the same
 * rows the chat picker offers, so both come through here: one facade per
 * repository, one `StateFlow`, one merge key (`ModelFacade.publicId`). A screen
 * that re-merged the config on its own used to disagree with the picker by a
 * row or two, and nothing in the UI explained the difference.
 *
 * The refresh is guarded because the runtime only starts collecting after
 * `awaitConfigLoaded()`; a screen opened first after process start would
 * otherwise render an empty catalog until the next config write.
 */
@Composable
fun rememberModelCatalog(providerRepository: ProviderRepository): ModelCatalogState {
    val context = LocalContext.current
    val facade = remember(context, providerRepository) {
        ModelFacadeRuntime.get(context.applicationContext, providerRepository)
    }
    val catalog by facade.catalog.collectAsStateWithLifecycle()
    // The refresh goes through the runtime's own IO scope (the same entry point
    // the chat side uses on restore) rather than calling `facade.refresh()`
    // straight from composition: the adapters read the gateway catalog and the
    // module snapshot, and those reads do not belong on the frame thread.
    LaunchedEffect(facade) {
        if (catalog.models.isEmpty()) {
            ModelFacadeRuntime.refreshAsync(context.applicationContext, providerRepository)
        }
    }
    return catalog
}

/**
 * [T-model-catalog-aggregate] The model catalog, read from the routing facade.
 *
 * The list is deliberately source-less: one row per model, no channel name, no
 * "available on N channels" count. The product rule is that the user picks a
 * model and the gateway decides which channel serves it — naming the channel
 * here would just make the user pick for us.
 *
 * [T-model-catalog-single-source] The rows come from the routing facade's
 * catalog — the same `StateFlow` the chat picker renders — instead of being
 * merged again here. Merging by display name in this file and by public name in
 * the facade produced two different row sets for the same config, so the page
 * could say "7 models" while the picker offered 6. One source means the count
 * and the choices cannot disagree.
 *
 * A model name is a real, requestable target: mapping it to an alias is what
 * makes the gateway route on it (see `ModelCatalog` for the wire side). Tapping
 * a row opens that model's settings, which is where renaming, thinking level
 * and modalities live.
 */
@Composable
fun ModelCatalogScreen(
    providerRepository: ProviderRepository,
    onBack: () -> Unit,
    onModelClick: (instanceId: String, entryId: String) -> Unit,
    // [T-model-catalog-auto-group] Opening a group reuses the existing group
    // detail editor: it already owns member ordering, strategy and the
    // thinking defaults, so a second editor built here would drift from it.
    onGroupClick: ((groupId: String) -> Unit)? = null,
) {
    val models = rememberModelCatalog(providerRepository).models
    val config by providerRepository.config.collectAsStateWithLifecycle()
    val groups = config.modelGroups
    // [T-model-catalog-auto-group] The wand groups by what each model declares
    // it can do. It opens a preview sheet rather than writing straight away:
    // grouping rewrites routing, so the user sees the groups before they exist.
    var showGrouping by remember { mutableStateOf(false) }
    // [T-model-catalog-delete-confirm] 左滑删除先弹确认：一个目录行可能代表多条渠道条目，
    // 误触会级联清空分组绑定，不能无确认直接写 tombstone。
    var pendingDelete by remember { mutableStateOf<com.openminis.app.routing.PublicModelChoice?>(null) }
    // [T-model-catalog-search] This page lists every model every channel
    // publishes — several hundred rows once a couple of providers are added, in
    // alphabetical order. The composer's picker already filters by name for the
    // same reason; without this the only way to reach "Z" is to scroll past
    // everything before it. Search matches the readable name and the wire id,
    // because the two differ ("Baidu: ERNIE-5.5-Flash-Preview (free)" on top,
    // "baidu/ernie-5.5-flash-preview:free" underneath) and people quote either.
    var query by rememberSaveable { mutableStateOf("") }
    val visible = remember(models, query) {
        val key = query.trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) models else models.filter {
            (it.displayLabel + " " + it.label).lowercase(Locale.ROOT).contains(key)
        }
    }

    SettingsScaffold(
        title = stringResource(R.string.model_catalog_title),
        onBack = onBack,
        actions = {
            // [T-catalog-wand-hidden-when-empty] The wand groups the models on
            // this page; with none, there is nothing to group and the button
            // only rendered as a grey glyph that refused to be tapped.
            if (models.isNotEmpty()) IconButton(
                onClick = { showGrouping = true },
            ) {
                Icon(
                    Icons.Outlined.AutoAwesome,
                    contentDescription = stringResource(R.string.model_catalog_group_sheet_title),
                    modifier = Modifier.size(21.dp),
                )
            }
        },
    ) {
        if (models.size > FILTER_THRESHOLD) {
            // [T-model-catalog-search] A field, not a chip row: the catalog is
            // one flat alphabetical list with no facets to chip by. It sits
            // above the card, like the settings root's search, because an
            // outlined field with its own 20dp radius inside a 12dp-radius card
            // reads as two nested containers.
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.model_catalog_search_hint)) },
                leadingIcon = {
                    Icon(
                        Icons.Outlined.Search,
                        contentDescription = stringResource(R.string.model_catalog_search_hint),
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.browser_settings_clear),
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(20.dp),
                singleLine = true,
            )
        }
        SettingsSection(
            header = null,
            // [T-model-catalog-empty-is-empty] The merge rule explains a list;
            // under a first-run card whose only row says "no models yet" it
            // describes something the reader cannot see.
            footer = if (models.isEmpty()) null else stringResource(R.string.model_catalog_footer),
        ) {
            visible.forEachIndexed { index, model ->
                // A merged row can stand for entries on several channels, and
                // the detail page needs one concrete entry. The representative
                // is the same one the picker sends with, so "the row I tapped"
                // and "the channel that answers" stay the same model.
                val target: Pair<String, String>? = model.representativeEntryId?.let { entryId ->
                    config.modelEntries.firstOrNull { it.id == entryId }
                        ?.providerInstanceId
                        ?.let { instanceId -> instanceId to entryId }
                }
                // [T-model-catalog-swipe-delete] 模型行支持左滑删除：删除该行
                // 背后的所有渠道条目（与单条 removeEntry 的级联规则一致）。
                // key(model.id)：搜索/刷新后行顺序变化时，滑动展开状态与回调
                // 不错配到别的行上。
                key(model.id) {
                com.openminis.app.ui.components.SwipeRowActions(
                    actions = listOf(
                        com.openminis.app.ui.components.SwipeRowAction(
                            label = stringResource(R.string.common_delete),
                            icon = Icons.Filled.Delete,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            onClick = { pendingDelete = model },
                        ),
                    ),
                ) {
                    SettingsRow(
                        // [T-catalog-readable-name] `displayLabel`, not `label`: the
                        // label is the routing identity and for a provider channel it
                        // is the raw wire id, which is what this page used to print.
                        // The id stays off the subtitle on purpose — "Thinking · Text ·
                        // baidu/ernie-5.5-flash-preview:free" wraps on a phone, and the
                        // detail page this row opens shows the id as its own field.
                        title = model.displayLabel,
                        subtitle = capabilityLine(model.model),
                        showDivider = index != visible.lastIndex,
                        // Two-line row: name + capability line.
                        minHeight = 72.dp,
                        onClick = target?.let { (instanceId, entryId) ->
                            { onModelClick(instanceId, entryId) }
                        },
                    )
                }
                }
            }
            if (visible.isEmpty()) {
                // [T-model-catalog-search] An empty result is a state, not a
                // broken list: say so in the row area instead of leaving the
                // card with nothing under the field.
                // [T-model-catalog-empty-is-empty] Two different nothings: a
                // query that matched none of an existing catalog is a filter
                // result; a catalog with no models at all is a first-run state
                // whose answer is "add a provider", not "no models match" —
                // which reads as though it were hiding something.
                if (models.isEmpty()) {
                    SettingsRow(
                        title = stringResource(R.string.model_catalog_empty),
                        subtitle = stringResource(R.string.model_catalog_empty_hint),
                        showDivider = false,
                        minHeight = 72.dp,
                    )
                } else {
                    SettingsRow(
                        title = stringResource(R.string.model_catalog_no_match),
                        showDivider = false,
                        minHeight = 72.dp,
                    )
                }
            }
        }
        // [T-model-catalog-auto-group] Groups live under the model list, not on
        // a separate page: a group is a view of these models, and putting it
        // elsewhere would hide the connection the wand just made.
        // [T-index-no-double-gap] No Spacer here: SettingsSection already carries
        // SectionTopGap, so the explicit 24dp was added on top of it.
        if (groups.isNotEmpty()) {
            SettingsSection(
                header = stringResource(R.string.model_catalog_groups_header, groups.size),
                footer = stringResource(R.string.model_catalog_groups_footer),
            ) {
                groups.forEachIndexed { index, group ->
                    SettingsRow(
                        title = group.name,
                        subtitle = stringResource(
                            R.string.model_catalog_group_subtitle,
                            stringResource(RoutingStrategyUi.titleRes(group.strategy)),
                            group.memberEntryIds.size,
                        ),
                        showDivider = index != groups.lastIndex,
                        onClick = onGroupClick?.let { open -> { open(group.id) } },
                    )
                }
            }
        }
    }

    pendingDelete?.let { doomed ->
        com.openminis.app.ui.glass.GlassAlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.model_catalog_delete_title, doomed.displayLabel)) },
            text = { Text(stringResource(R.string.model_catalog_delete_body, doomed.memberEntryIds.size)) },
            confirmButton = {
                TextButton(onClick = {
                    doomed.memberEntryIds.forEach { providerRepository.removeEntry(it) }
                    pendingDelete = null
                }) { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }

    if (showGrouping) {
        CatalogGroupingSheet(
            models = models,
            providerRepository = providerRepository,
            onDismiss = { showGrouping = false },
        )
    }
}

/**
 * The capability summary under a model name — "思考 · 文本 · 图片 · PDF".
 *
 * Only what the model actually declares. An entry with no modality list is
 * text-only by the model layer's own rule (`LLMModel` treats null as text), so
 * this prints just 文本 rather than inventing abilities. The catalog row already
 * carries the union of its members' declarations, so this reads one model
 * rather than re-merging the channel list.
 */
@Composable
private fun capabilityLine(model: LLMModel): String {
    val parts = buildList {
        if (model.supportsReasoning == true) add(stringResource(R.string.model_catalog_cap_reasoning))
        val labels = model.inputModalities.orEmpty().mapNotNull { modalityLabel(it) }
        if (labels.isEmpty()) {
            add(stringResource(R.string.model_catalog_cap_text))
        } else {
            addAll(labels)
        }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun modalityLabel(modality: String): String? = when (modality) {
    "text" -> stringResource(R.string.model_catalog_cap_text)
    "image" -> stringResource(R.string.model_catalog_cap_image)
    "pdf" -> stringResource(R.string.model_catalog_cap_pdf)
    "audio" -> stringResource(R.string.model_catalog_cap_audio)
    "video" -> stringResource(R.string.model_catalog_cap_video)
    else -> null
}
