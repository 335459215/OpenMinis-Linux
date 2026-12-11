package com.openminis.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.i18n.TranslationPrefs
import com.openminis.app.i18n.TranslationRunner
import com.openminis.app.ui.components.DialogTextField
import com.openminis.app.ui.theme.m3Icon

@Composable
fun TranslationSettingsScreen(
    providerRepository: ProviderRepository,
    onBack: () -> Unit,
    onOpenPad: () -> Unit,
) {
    val context = LocalContext.current
    val config by providerRepository.config.collectAsStateWithLifecycle()
    var enabled by remember { mutableStateOf(TranslationPrefs.isEnabled(context)) }
    var lang by remember { mutableStateOf(TranslationPrefs.lang(context)) }
    var entryId by remember { mutableStateOf(TranslationPrefs.entryId(context)) }
    BackHandler(onBack = onBack)
    val entries = config.modelEntries.filter { entry ->
        if (entry.isHidden) return@filter false
        val inst = config.instances.find { it.id == entry.providerInstanceId } ?: return@filter false
        inst.isEnabled
    }
    // [T-translate-model-list] Mark the model the app would actually use, not
    // the saved id: with nothing saved TranslationRunner falls back to the
    // first usable entry, so the saved id alone leaves every row unmarked while
    // one of them is in force. Reading the same resolver keeps the tick and
    // the behaviour from drifting apart.
    val effectiveId = TranslationRunner.resolveEntry(config.modelEntries, config.instances, entryId)?.id

    SettingsScaffold(
        title = stringResource(R.string.settings_translate),
        onBack = null,
    ) {
        SettingsSection(header = stringResource(R.string.translate_settings_section)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        enabled = !enabled
                        TranslationPrefs.setEnabled(context, enabled)
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.translate_settings_enabled), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.translate_settings_enabled_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = {
                        enabled = it
                        TranslationPrefs.setEnabled(context, it)
                    },
                )
            }
            HorizontalDivider()
            Text(
                stringResource(R.string.translate_target),
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp),
                style = MaterialTheme.typography.labelLarge,
            )
            DialogTextField(
                value = lang,
                onValueChange = {
                    lang = it
                    TranslationPrefs.setLang(context, it)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        // [T-translate-model-list] This used to be a hand-rolled Row inside a
        // nested verticalScroll capped at 420dp: no dividers, no selection
        // marker unless something was already picked, and a scroll region
        // inside a page that already scrolls. Every other picker in the app is
        // SettingsRows in a SettingsSection, so this is too — the page scroll
        // carries it, and the footer rides the header's ? because "the chat
        // button reuses this language and never asks again" is not visible
        // from the screen.
        SettingsSection(
            header = stringResource(R.string.translate_pick_model),
            footer = stringResource(R.string.translate_settings_hint),
        ) {
            if (entries.isEmpty()) {
                Text(
                    stringResource(R.string.translate_no_model),
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                entries.forEachIndexed { index, entry ->
                    val provider = config.instances.find { it.id == entry.providerInstanceId }
                    val selected = entry.id == effectiveId
                    SettingsRow(
                        title = entry.model.displayName,
                        subtitle = provider?.label ?: entry.providerInstanceId,
                        showChevron = false,
                        showDivider = index != entries.lastIndex,
                        trailing = if (selected) {
                            {
                                Icon(
                                    m3Icon(Icons.Filled.Check),
                                    contentDescription = stringResource(R.string.cd_selected),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        } else null,
                        onClick = {
                            entryId = entry.id
                            TranslationPrefs.setEntryId(context, entry.id)
                        },
                    )
                }
            }
        }
        SettingsSection {
            SettingsRow(
                title = stringResource(R.string.translate_pad_open),
                onClick = onOpenPad,
                showDivider = false,
            )
        }
    }
}
