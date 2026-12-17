package com.openminis.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.data.model.RoutingStrategy
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.provider.CatalogGroupProposal
import com.openminis.app.provider.CatalogGrouping
import com.openminis.app.routing.PublicModelChoice
import com.openminis.app.ui.RoutingStrategyUi
import com.openminis.app.ui.chat.StandardChatSheet
import com.openminis.app.ui.components.MinisButton
import com.openminis.app.ui.components.MinisTextButton

/**
 * [T-model-catalog-auto-group] Preview sheet for the models page wand.
 *
 * Shows the groups [CatalogGrouping] proposes and lets the user change each
 * one's routing strategy before anything is written. Nothing here decides the
 * bucketing — that lives in the provider layer so it stays unit-testable
 * without Compose.
 *
 * Each row expands to show its members. Seeing the names is what makes the
 * proposal reviewable: "读文档 3 个" alone does not tell the user whether the
 * model they care about landed in it.
 */
@Composable
fun CatalogGroupingSheet(
    models: List<PublicModelChoice>,
    providerRepository: ProviderRepository,
    onDismiss: () -> Unit,
) {
    val proposals = remember(models) { CatalogGrouping.propose(models) }
    // Local strategy overrides, keyed by group name. Kept out of the proposal
    // data so re-proposing (a refresh behind the sheet) cannot silently reset a
    // choice the user just made.
    var strategies by remember(proposals) {
        mutableStateOf(proposals.associate { it.label to it.strategy })
    }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    var result by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    // [T-auto-group-sheet-compact] 弹层不铺满屏宽、内容整体收紧：最宽 340dp，
    // 正文/行距统一 0.86 密度，一次能看到全部分组，不用滚动半屏。
    val base = androidx.compose.ui.platform.LocalDensity.current
    val compact = remember(base) {
        androidx.compose.ui.unit.Density(base.density * 0.86f, base.fontScale)
    }
    StandardChatSheet(
        title = stringResource(R.string.model_catalog_group_sheet_title),
        onDismiss = onDismiss,
        heightFraction = 0.56f,
        sheetMaxWidth = 340.dp,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides compact) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Text(
                text = stringResource(R.string.model_catalog_group_sheet_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            if (proposals.isEmpty()) {
                Text(
                    text = stringResource(R.string.model_catalog_group_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            proposals.forEach { proposal ->
                val strategy = strategies[proposal.label] ?: proposal.strategy
                ProposalRow(
                    proposal = proposal,
                    strategy = strategy,
                    expanded = proposal.label in expanded,
                    onToggleExpand = {
                        expanded = if (proposal.label in expanded) {
                            expanded - proposal.label
                        } else {
                            expanded + proposal.label
                        }
                    },
                    onStrategyChange = { strategies = strategies + (proposal.label to it) },
                )
            }

            Spacer(Modifier.height(16.dp))
            result?.let { (groups, entries) ->
                Text(
                    text = stringResource(R.string.model_catalog_group_done, groups, entries),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
            }
            MinisButton(
                onClick = {
                    val applied = proposals.map { it.copy(strategy = strategies[it.label] ?: it.strategy) }
                    result = CatalogGrouping.apply(providerRepository, applied)
                },
                enabled = proposals.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.model_catalog_group_apply, proposals.size))
            }
            Spacer(Modifier.height(6.dp))
            MinisTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
            Spacer(Modifier.height(12.dp))
        }
        }
    }
}

/**
 * One proposed group: name, member count, current strategy, and — when expanded
 * — the member names plus the strategy alternatives.
 */
@Composable
private fun ProposalRow(
    proposal: CatalogGroupProposal,
    strategy: RoutingStrategy,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onStrategyChange: (RoutingStrategy) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = proposal.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.model_catalog_group_models, proposal.models.size) +
                        " · " + stringResource(RoutingStrategyUi.titleRes(strategy)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (expanded) {
            Text(
                text = proposal.models.joinToString("、") { it.displayLabel },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                RoutingStrategy.entries.forEach { candidate ->
                    val selected = candidate == strategy
                    MinisTextButton(
                        onClick = { onStrategyChange(candidate) },
                        enabled = !selected,
                    ) {
                        Text(
                            text = stringResource(RoutingStrategyUi.titleRes(candidate)),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
