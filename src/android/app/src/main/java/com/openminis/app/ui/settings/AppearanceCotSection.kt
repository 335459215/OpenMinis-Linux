package com.openminis.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import com.openminis.app.R
import com.openminis.app.cottranslate.TranslationProvider
import com.openminis.app.ui.theme.IosGreen
import java.util.Locale

/**
 * [T-cot-translate] Reasoning-translation preferences, extracted from
 * AppearanceScreen when its architecture ceiling left no room. Master toggle +
 * provider + target language; the privacy notice is always visible.
 */
@Composable
internal fun CotTranslationSection() {
    val context = LocalContext.current
    val prefs = remember { com.openminis.app.cottranslate.CotTranslationPrefs }
    var enabled by remember { mutableStateOf(prefs.enabled(context)) }
    var provider by remember { mutableStateOf(prefs.provider(context)) }
    var language by remember { mutableStateOf(prefs.targetLanguage(context)) }
    // [T-cot-translate-settings] The anonymous-endpoint notice only applies
    // to the web routes; the LLM route stays on the user's own provider.
    val footer = stringResource(R.string.cot_translate_privacy_notice) +
        if (provider == TranslationProvider.LLM) {
            ""
        } else {
            " " + stringResource(R.string.cot_translate_anonymous_notice)
        }
    SettingsSection(
        header = stringResource(R.string.cot_translate_settings_header),
        footer = footer,
    ) {
        SettingsSwitchRow(
            icon = Icons.Outlined.Translate,
            iconColor = IosGreen,
            title = stringResource(R.string.cot_translate_settings_enabled),
            checked = enabled,
            onCheckedChange = {
                enabled = it
                prefs.setEnabled(context, it)
            },
        )
        // [T-cot-rows-only-when-on] 两个选择行只在总开关打开时出现。关着的时候
        // 它们既不能改任何正在发生的事，又让人以为翻译已经在跑；省掉这两行之后
        // 整段只剩一个开关，一眼就知道当前是开还是关。
        if (enabled) {
            // [T-cot-provider-is-a-choice-not-a-cycle] 原来点一下就把值换成
            // 列表里的下一个（Bing→Google→LLM→Bing），看不到有哪些选项，也
            // 回不去上一个。三选一就给三行单选，跟「回车键」那一段一致。
            var showProviderPicker by remember { mutableStateOf(false) }
            SettingsValueRow(
                title = stringResource(R.string.cot_translate_settings_provider),
                value = providerDisplayName(provider),
                onClick = { showProviderPicker = true },
            )
            if (showProviderPicker) {
                ChoiceDialog(
                    title = stringResource(R.string.cot_translate_settings_provider),
                    options = TranslationProvider.entries.map { providerDisplayName(it) },
                    selected = providerDisplayName(provider),
                    onDismiss = { showProviderPicker = false },
                    onPick = { label ->
                        val next = TranslationProvider.entries.first {
                            providerDisplayName(it) == label
                        }
                        provider = next
                        prefs.setProvider(context, next)
                        showProviderPicker = false
                    },
                )
            }
            var showLanguagePicker by remember { mutableStateOf(false) }
            SettingsValueRow(
                title = stringResource(R.string.cot_translate_settings_language),
                value = languageLabel(language),
                onClick = { showLanguagePicker = true },
                showDivider = false,
            )
            if (showLanguagePicker) {
                // The picker works on (tag, label) pairs: an `onPick` lambda is not
                // a composable scope, so the labels are resolved once, up here.
                val labels = LANGUAGE_TAGS.associateWith { languageLabel(it) }
                ChoiceDialog(
                    title = stringResource(R.string.cot_translate_settings_language),
                    options = LANGUAGE_TAGS.map { labels.getValue(it) },
                    selected = labels.getValue(language),
                    onDismiss = { showLanguagePicker = false },
                    onPick = { picked ->
                        val tag = labels.entries.first { it.value == picked }.key
                        language = tag
                        prefs.setTargetLanguage(context, tag)
                        showLanguagePicker = false
                    },
                )
            }
        }
    }
}

/** Display names for the provider row (raw enum names read as "Llm"). */
private fun providerDisplayName(provider: TranslationProvider): String = when (provider) {
    TranslationProvider.BING -> "Bing"
    TranslationProvider.GOOGLE -> "Google"
    TranslationProvider.LLM -> "LLM"
}

/** Target languages offered by the picker; "auto" follows the app locale. */
private val LANGUAGE_TAGS = listOf("auto", "zh", "en", "ja")

/**
 * [T-cot-choice-dialog] 单选弹窗，沿用设置页卡片的行节奏：一行一个选项，
 * 右侧打勾。不用下拉菜单是因为选项只有三四个，弹窗能一次看全，也不会在
 * 点开时把背后的行挤动。
 */
@Composable
private fun ChoiceDialog(
    title: String,
    options: List<String>,
    selected: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    com.openminis.app.ui.glass.GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { index, label ->
                    SettingsChoiceRow(
                        title = label,
                        selected = label == selected,
                        onSelect = { onPick(label) },
                        showDivider = index < options.size - 1,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/**
 * [T-cot-language-in-ui-language] 目标语言原来写成 `Chinese` / `English` /
 * `Japanese` 三个英文常量，中文界面里跟着英文一起出现，和它上面那行 `Bing`
 * 一样是「术语表泄漏」。改成由系统按当前界面语言给出语言自身的名字 —— 中文界面
 * 显示「中文」「英文」「日文」，英文界面退回 `Chinese` 等，不需要再维护一份表。
 */
private fun languageDisplayName(tag: String): String = when (tag) {
    "auto" -> "auto"
    "zh" -> Locale.forLanguageTag("zh").displayLanguage
    "en" -> Locale.forLanguageTag("en").displayLanguage
    "ja" -> Locale.forLanguageTag("ja").displayLanguage
    else -> tag
}

/**
 * [T-cot-auto-language-is-resolved] "auto" is not a language, so it has no
 * `displayLanguage`. It resolves to the *interface* language's own name instead,
 * so the row reads 自动 on a Chinese UI and Auto on an English one.
 */
private fun cotLanguageLabel(tag: String, isChineseUi: Boolean): String = when (tag) {
    "auto" -> Locale.forLanguageTag(if (isChineseUi) "zh" else "en").displayLanguage
    else -> languageDisplayName(tag)
}

/**
 * [T-cot-auto-language-is-resolved] Wrapper that supplies the interface language
 * from the configuration, so every call site stays free of that lookup.
 */
@Composable
private fun languageLabel(tag: String): String {
    val isChineseUi = androidx.compose.ui.platform.LocalConfiguration
        .current.locales[0].language == "zh"
    return cotLanguageLabel(tag, isChineseUi)
}
