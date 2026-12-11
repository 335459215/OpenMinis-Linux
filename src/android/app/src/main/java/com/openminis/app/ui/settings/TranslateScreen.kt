package com.openminis.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.i18n.TranslationOutcome
import com.openminis.app.i18n.TranslationPrefs
import com.openminis.app.i18n.TranslationRunner
import com.openminis.app.ui.components.DialogTextField
import com.openminis.app.ui.components.MinisButton
import kotlinx.coroutines.launch

/**
 * Standalone translation. Uses the language and model already saved in
 * Settings. The result stays on this page and is not written into a conversation.
 *
 * [T-translate-labelled-fields] [DialogTextField] 的布局要求是「标签画在输入框
 * 外面」（见 `ui/components/DialogTextField.kt:31-33` 的 KDoc：调用方渲染
 * `Text(label) + Spacer(6dp) + DialogTextField(...)`）。这一页原来把
 * 「要翻译的文字」「目标语言」塞进了 placeholder 槽 —— 空框时看着像标签，
 * 一旦开始输入就整条消失，两个框再也分不清谁是谁。改成真的标签。
 *
 * [T-translate-primary-action] 触发按钮原来是 [androidx.compose.material3.TextButton]，
 * 一段灰字「翻译」贴在输入框下面，和旁边的说明文字同一档视觉重量，不像能点
 * 的东西。换成全宽 [MinisButton]，与仓库里其它保存/提交动作一致。
 */
@Composable
fun TranslateScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf("") }
    var lang by remember { mutableStateOf(TranslationPrefs.lang(context)) }
    var result by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val entry = remember { TranslationRunner.resolveEntry(context) }

    BackHandler(onBack = onBack)
    SettingsScaffold(title = stringResource(R.string.translate_pad_title), onBack = null) {
        SettingsSection(footer = stringResource(R.string.translate_footer)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                FieldLabel(stringResource(R.string.translate_source))
                DialogTextField(
                    source,
                    { source = it },
                    singleLine = false,
                    fieldModifier = Modifier.heightIn(min = 120.dp),
                    modifier = Modifier.padding(top = 6.dp),
                )

                Spacer(Modifier.height(14.dp))
                FieldLabel(stringResource(R.string.translate_target))
                DialogTextField(
                    lang,
                    {
                        lang = it
                        TranslationPrefs.setLang(context, it)
                    },
                    modifier = Modifier.padding(top = 6.dp),
                )

                Spacer(Modifier.height(16.dp))
                MinisButton(
                    onClick = {
                        busy = true
                        result = ""
                        failed = false
                        val target = lang
                        scope.launch {
                            try {
                                when (val out = TranslationRunner.translate(context, source, target)) {
                                    is TranslationOutcome.Text -> {
                                        result = out.value
                                        failed = false
                                    }
                                    is TranslationOutcome.Failed -> {
                                        result = out.message
                                        failed = true
                                    }
                                }
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy && source.isNotBlank() && entry != null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(if (busy) R.string.translate_working else R.string.translate_run))
                }

                // 用的是哪套模型/语言。没配模型时这句话本身就是错误提示，
                // 这时不该再让按钮看起来「可用但点了没反应」—— enabled 已经
                // 在 entry == null 时置灰。
                Text(
                    if (entry == null) {
                        stringResource(R.string.translate_set_in_defaults)
                    } else {
                        stringResource(R.string.translate_using, entry.model.displayName)
                    },
                    modifier = Modifier.padding(top = 10.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (result.isNotBlank()) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        result,
                        color = if (failed) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}