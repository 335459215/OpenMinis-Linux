package com.openminis.app.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openminis.app.MinisApp
import com.openminis.app.R
import com.openminis.app.data.ClientDisguisePrefs
import com.openminis.app.data.model.ProviderInstance
import com.openminis.app.provider.disguise.DisguiseClients
import com.openminis.app.ui.components.MinisMenu as DropdownMenu

/**
 * [T-client-disguise-app-level] App 级「客户端伪装」设置屏。
 *
 * 三块，从上到下：
 *
 *  1. 总开关。关掉时下面两块**整块消失**（不是变灰）—— 关掉就等于「什么都没
 *     在伪装」，留着半灰的配置只会让人以为还在生效。
 *  2. 可伪装客户端：5 个官方 CLI 指纹（Codex CLI / Claude Code / Gemini CLI /
 *     Grok CLI / Kimi Code CLI）各占一行开关。开启的客户端才会出现在渠道的
 *     伪装下拉里。
 *  3. 渠道伪装：每个渠道一行下拉。首项「跟随服务商设置」= 空（回落到服务商
 *     详情/添加页里的指纹开关）；选定某个客户端后，这里的选择优先于那个开关。
 *
 * 数据层 [ClientDisguisePrefs] 是 object + 内存缓存（不是 StateFlow），所以
 * 每次写操作后 bump 一次 [revision] 把值重新读进组合；渠道列表则走
 * `providerRepository.config` 的 StateFlow，provider 还没加载完时不会停在空列表。
 */
@Composable
fun ClientDisguiseScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as MinisApp
    val instances = app.providerRepository.config.collectAsStateWithLifecycle().value.instances

    // 写操作后 +1，驱动下面的 remember(revision) 重新求值。
    var revision by remember { mutableStateOf(0) }

    // 与启动路径一样预热并迁移旧配置，确保进屏时展示磁盘上的规范客户端和绑定。
    LaunchedEffect(Unit) {
        ClientDisguisePrefs.prime(context)
        revision++
    }

    val enabled = remember(revision) { ClientDisguisePrefs.isEnabled() }
    val checkedClientIds = remember(revision) { ClientDisguisePrefs.enabledClients() }
    val bindings = remember(revision) { ClientDisguisePrefs.bindings() }

    // 同一时刻只展开一个渠道的下拉菜单。
    var expandedChannelId by remember { mutableStateOf<String?>(null) }

    SettingsScaffold(
        title = stringResource(R.string.client_disguise_title),
        onBack = onBack,
    ) {
        // ── 1. 总开关 ────────────────────────────────────────────────────────
        // [T-disguise-no-echo-header] The section header used to repeat the
        // page title verbatim ("客户端伪装" over "客户端伪装"), so the first
        // thing on screen was the same two words twice. The footer is not a
        // throwaway either — it promises that turning the switch off keeps the
        // bindings — so it rides the switch row's ? instead of printing.
        SettingsSection {
            SettingsSwitchRow(
                title = stringResource(R.string.client_disguise_master_title),
                helpText = stringResource(R.string.client_disguise_master_footer),
                checked = enabled,
                onCheckedChange = { on ->
                    ClientDisguisePrefs.setEnabled(context, on)
                    if (!on) expandedChannelId = null
                    revision++
                },
                showDivider = false,
            )
        }

        if (!enabled) return@SettingsScaffold

        // ── 2. 可伪装客户端：5 个指纹，一行一个开关 ───────────────────────────
        SettingsSection(
            header = stringResource(R.string.client_disguise_section_clients),
            footer = stringResource(R.string.client_disguise_clients_footer),
        ) {
            DisguiseClients.ALL.forEachIndexed { index, client ->
                SettingsSwitchRow(
                    title = client.displayName,
                    subtitle = client.subtitle,
                    checked = client.id in checkedClientIds,
                    onCheckedChange = { on ->
                        ClientDisguisePrefs.toggleClient(context, client.id, on)
                        revision++
                    },
                    showDivider = index < DisguiseClients.ALL.lastIndex,
                )
            }
        }

        // ── 3. 渠道伪装：每渠道一个下拉，首项「跟随服务商设置」= 空 ───────────
        val channels = remember(instances) {
            instances.filter { DisguiseClients.clientsForProvider(it.providerType.name).isNotEmpty() }
        }
        SettingsSection(
            header = stringResource(R.string.client_disguise_section_binding),
            footer = stringResource(R.string.client_disguise_binding_footer),
        ) {
            if (channels.isEmpty()) {
                Text(
                    text = stringResource(R.string.client_disguise_channel_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            } else {
                channels.forEachIndexed { index, instance ->
                    ChannelDisguiseRow(
                        instance = instance,
                        boundClientId = bindings[instance.id],
                        enabledClientIds = checkedClientIds,
                        expanded = expandedChannelId == instance.id,
                        showDivider = index < channels.lastIndex,
                        onExpandedChange = { open ->
                            expandedChannelId = if (open) instance.id else null
                        },
                        onPick = { clientId ->
                            expandedChannelId = null
                            if (clientId == null) {
                                ClientDisguisePrefs.unbindChannel(context, instance.id)
                            } else {
                                ClientDisguisePrefs.bindChannel(context, instance.id, clientId)
                            }
                            revision++
                        },
                    )
                }
            }
        }
    }
}

/**
 * 一个渠道的伪装下拉：标题是渠道名，右侧显示当前选择（客户端名 or
 * 「跟随服务商设置」）。菜单首项「跟随服务商设置」= 空（解绑），后面是
 * 该渠道家族可用、且已开启的客户端；当前绑定即使所在的开关已关，也仍然列出，
 * 保证用户能看到并改掉它。
 */
@Composable
private fun ChannelDisguiseRow(
    instance: ProviderInstance,
    boundClientId: String?,
    enabledClientIds: Set<String>,
    expanded: Boolean,
    showDivider: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onPick: (String?) -> Unit,
) {
    val candidates = remember(instance.providerType, enabledClientIds, boundClientId) {
        DisguiseClients.clientsForProvider(instance.providerType.name).filter {
            it.id in enabledClientIds || it.id == boundClientId
        }
    }
    val boundClient = DisguiseClients.byId(boundClientId)
    Box(modifier = Modifier.fillMaxWidth()) {
        SettingsRow(
            title = instance.label.ifBlank { instance.providerType.displayName },
            subtitle = instance.providerType.displayName,
            onClick = { onExpandedChange(!expanded) },
            showChevron = false,
            showDivider = showDivider,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = boundClient?.displayName
                            ?: stringResource(R.string.client_disguise_follow_provider),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (boundClient != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier.widthIn(min = 240.dp),
        ) {
            DropdownMenuItem(
                text = {
                    Column {
                        Text(
                            text = stringResource(R.string.client_disguise_follow_provider),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            text = stringResource(R.string.client_disguise_follow_provider_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                onClick = { onPick(null) },
                trailingIcon = { ChoiceCheck(boundClientId == null) },
            )
            candidates.forEach { client ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(text = client.displayName, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = client.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    onClick = { onPick(client.id) },
                    trailingIcon = { ChoiceCheck(boundClientId == client.id) },
                )
            }
        }
    }
}

@Composable
private fun ChoiceCheck(checked: Boolean) {
    if (checked) {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
    } else {
        // 占位，保证勾与未勾的行文字对齐。
        Spacer(Modifier.size(24.dp))
    }
}
