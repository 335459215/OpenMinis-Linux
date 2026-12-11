package com.openminis.app.ui.gateway

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openminis.app.R
import com.openminis.app.data.model.RoutingStrategy
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.gateway.router.RouteTuning
import com.openminis.app.ui.RoutingStrategyUi
import com.openminis.app.ui.glass.GlassAlertDialog
import com.openminis.app.ui.settings.SettingsRow
import com.openminis.app.ui.settings.SettingsScaffold
import com.openminis.app.ui.settings.SettingsSection
import com.openminis.app.ui.settings.SettingsSwitchRow
import com.openminis.app.ui.settings.SettingsValueRow
import com.openminis.app.ui.theme.m3Icon

/**
 * [T-gateway-routing-screen] The gateway page: routing policy plus the four
 * fault-tolerance knobs, and nothing else.
 *
 * This screen used to be three tabs over the gateway's own channel store
 * (channels / accounts / model mappings). That store is still what the router
 * reads, but hand-maintaining a second set of upstreams here contradicted the
 * product model — a user adds providers, and the gateway routes between them.
 * Two places to type an endpoint meant two sources of truth, and the one under
 * "gateway" had no provider row, no model list and no credential pool behind
 * it.
 *
 * What only the gateway owns is how a request picks a candidate: the strategy
 * and the four guard rails. That is what is left.
 *
 * The strategy row edits the model groups, because a strategy is stored on
 * [com.openminis.app.data.model.ModelGroup] and read by
 * [com.openminis.app.data.GroupRoutingState] — the gateway has no group of its
 * own to hold one. Editing it here applies it to every existing group (a group
 * detail page can still override its own), and records it as the default for
 * groups created later.
 */
@Composable
fun GatewaySettingsScreen(
    onBack: () -> Unit,
    providerRepository: ProviderRepository,
) {
    val vm: GatewaySettingsViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val config by providerRepository.config.collectAsStateWithLifecycle()

    // The row shows a real, current value: the group that fronts new
    // conversations when there is one, otherwise whatever a new group would get.
    // Computed inline rather than remembered — ModelGroup lives in a mutable
    // list shared across config copies, so the list identity does not change
    // when a strategy does.
    val activeGroup = config.modelGroups.firstOrNull { it.id == config.defaultPrimaryGroupId }
        ?: config.modelGroups.firstOrNull()
    val strategy = activeGroup?.strategy ?: RouteTuning.defaultStrategy

    var strategyExpanded by rememberSaveable { mutableStateOf(false) }
    var editingCooldown by rememberSaveable { mutableStateOf(false) }
    var editingFirstToken by rememberSaveable { mutableStateOf(false) }
    var editingBackoff by rememberSaveable { mutableStateOf(false) }
    var editingBreaker by rememberSaveable { mutableStateOf(false) }

    SettingsScaffold(title = stringResource(R.string.gw_title), onBack = onBack) {
        // ── 路由 ────────────────────────────────────────────────────────────
        SettingsSection(header = stringResource(R.string.gw_group_routing)) {
            // Collapsed by default, exactly like the mock: the header line
            // already names the active choice and explains it, so opening the
            // drawer is only needed when the user actually wants to change it.
            SettingsRow(
                title = stringResource(R.string.gw_default_strategy),
                subtitle = stringResource(RoutingStrategyUi.titleRes(strategy)) +
                    " · " + stringResource(strategyHintRes(strategy)),
                showChevron = false,
                onClick = { strategyExpanded = !strategyExpanded },
                showDivider = strategyExpanded,
                trailing = {
                    Icon(
                        imageVector = m3Icon(Icons.Default.KeyboardArrowDown),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier
                            .size(20.dp)
                            .rotate(if (strategyExpanded) 180f else 0f),
                    )
                },
            )
            if (strategyExpanded) {
                RoutingStrategy.entries.forEachIndexed { index, candidate ->
                    StrategyRow(
                        strategy = candidate,
                        selected = strategy == candidate,
                        showDivider = index != RoutingStrategy.entries.lastIndex,
                        onClick = {
                            RouteTuning.setDefaultStrategy(candidate)
                            // Snapshot first: updateGroup swaps the entry in the
                            // backing list, so iterating it live is a hazard.
                            config.modelGroups.toList().forEach { group ->
                                if (group.strategy != candidate) {
                                    providerRepository.updateGroup(group.copy(strategy = candidate))
                                }
                            }
                        },
                    )
                }
            }
        }

        // ── 会话与容错 ──────────────────────────────────────────────────────
        SettingsSection(header = stringResource(R.string.gw_group_failover)) {
            SettingsSwitchRow(
                title = stringResource(R.string.gw_sticky_title),
                subtitle = stringResource(R.string.gw_sticky_subtitle),
                checked = state.stickyEnabled,
                onCheckedChange = vm::setStickyEnabled,
            )
            SettingsValueRow(
                title = stringResource(R.string.gw_cooldown_title),
                subtitle = stringResource(R.string.gw_cooldown_subtitle),
                value = secondsLabel(state.cooldownSec),
                onClick = { editingCooldown = true },
            )
            SettingsValueRow(
                title = stringResource(R.string.gw_backoff_title),
                subtitle = stringResource(R.string.gw_backoff_subtitle),
                value = if (state.backoffEnabled) {
                    stringResource(R.string.vm_state_enabled)
                } else {
                    stringResource(R.string.vm_state_disabled)
                },
                onClick = { editingBackoff = true },
            )
            SettingsValueRow(
                title = stringResource(R.string.gw_breaker_title),
                subtitle = stringResource(R.string.gw_breaker_subtitle),
                value = if (state.breakerEnabled) {
                    stringResource(R.string.vm_state_enabled)
                } else {
                    stringResource(R.string.vm_state_disabled)
                },
                onClick = { editingBreaker = true },
            )
            SettingsValueRow(
                title = stringResource(R.string.gw_first_token_title),
                subtitle = stringResource(R.string.gw_first_token_subtitle),
                value = if (state.firstTokenSec > 0) {
                    secondsLabel(state.firstTokenSec)
                } else {
                    stringResource(R.string.gw_not_set)
                },
                onClick = { editingFirstToken = true },
                showDivider = false,
            )
        }
    }

    if (editingCooldown) {
        NumberDialog(
            title = stringResource(R.string.gw_cooldown_title),
            help = stringResource(R.string.gw_cooldown_help),
            initial = state.cooldownSec,
            min = RouteTuning.MIN_COOLDOWN_SEC,
            max = RouteTuning.MAX_COOLDOWN_SEC,
            onDismiss = { editingCooldown = false },
            onConfirm = vm::setCooldownSec,
        )
    }
    if (editingFirstToken) {
        NumberDialog(
            title = stringResource(R.string.gw_first_token_title),
            help = stringResource(R.string.gw_first_token_help),
            initial = state.firstTokenSec,
            min = RouteTuning.MIN_FIRST_TOKEN_SEC,
            max = RouteTuning.MAX_FIRST_TOKEN_SEC,
            onDismiss = { editingFirstToken = false },
            onConfirm = vm::setFirstTokenSec,
        )
    }
    if (editingBackoff) {
        ToggleDialog(
            title = stringResource(R.string.gw_backoff_title),
            subtitle = stringResource(R.string.gw_backoff_subtitle),
            checked = state.backoffEnabled,
            onCheckedChange = vm::setBackoffEnabled,
            onDismiss = { editingBackoff = false },
        )
    }
    if (editingBreaker) {
        ToggleDialog(
            title = stringResource(R.string.gw_breaker_title),
            subtitle = stringResource(R.string.gw_breaker_subtitle),
            checked = state.breakerEnabled,
            onCheckedChange = vm::setBreakerEnabled,
            onDismiss = { editingBreaker = false },
        )
    }
}

/** One strategy row inside the drawer: name, one-line explanation, check when active. */
@Composable
private fun StrategyRow(
    strategy: RoutingStrategy,
    selected: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    SettingsRow(
        title = stringResource(RoutingStrategyUi.titleRes(strategy)),
        subtitle = stringResource(strategyHintRes(strategy)),
        onClick = onClick,
        showChevron = false,
        showDivider = showDivider,
        trailing = {
            if (selected) {
                Icon(
                    imageVector = m3Icon(Icons.Default.Check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    )
}

/**
 * Short one-line hint per strategy. Deliberately separate from
 * `model_group_detail_routing_*_footer`: those explain the strategy in terms of
 * a group's ordered members ("the last member", "the first member"), which is
 * wrong wording when the gateway is the one picking.
 */
private fun strategyHintRes(strategy: RoutingStrategy): Int = when (strategy) {
    RoutingStrategy.smart -> R.string.gw_strategy_smart_hint
    RoutingStrategy.fallback -> R.string.gw_strategy_fallback_hint
    RoutingStrategy.loadBalance -> R.string.gw_strategy_load_balance_hint
    RoutingStrategy.roundRobin -> R.string.gw_strategy_round_robin_hint
    RoutingStrategy.weighted -> R.string.gw_strategy_weighted_hint
    RoutingStrategy.leastUsed -> R.string.gw_strategy_least_used_hint
    RoutingStrategy.quotaWindow -> R.string.gw_strategy_quota_window_hint
}

@Composable
private fun secondsLabel(seconds: Int): String = stringResource(R.string.gw_seconds_value, seconds)

/** Seconds editor. Empty input means "0" for cooldown and "not set" for first token. */
@Composable
private fun NumberDialog(
    title: String,
    help: String,
    initial: Int,
    min: Int,
    max: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(if (initial > 0) initial.toString() else "") }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(
                    text = help,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { raw -> text = raw.filter { it.isDigit() }.take(4) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.gw_seconds_unit)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm((text.toIntOrNull() ?: 0).coerceIn(min, max))
                    onDismiss()
                },
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** On/off editor for the two guard rails that are plain toggles. */
@Composable
private fun ToggleDialog(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (checked) {
                            stringResource(R.string.vm_state_enabled)
                        } else {
                            stringResource(R.string.vm_state_disabled)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = checked, onCheckedChange = onCheckedChange)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_done)) }
        },
    )
}
