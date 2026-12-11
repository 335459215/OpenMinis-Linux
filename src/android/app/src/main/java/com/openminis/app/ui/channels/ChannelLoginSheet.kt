package com.openminis.app.ui.channels

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.a2a.channels.*
import com.openminis.app.ui.chat.StandardChatSheet
import com.openminis.app.ui.components.MinisMenu
import kotlinx.coroutines.delay

/** Renders the selected module's schema; credential keys are never inferred from labels. */
@Composable
internal fun ChannelLoginSheet(
    channel: A2aChannel,
    methods: List<A2aLoginMethod>,
    busy: Boolean,
    challenge: A2aSmsChallenge?,
    error: String?,
    onCredentials: (String, Map<String, String>, Long?) -> Unit,
    onSendSms: (String) -> Unit,
    onVerifySms: (String, String) -> Unit,
    onOfficial: () -> Unit,
    onDismiss: () -> Unit,
) {
    val available = methods.filter { it.supported && channel.credentialFallbackAllowed }
    var selectedIndex by remember(channel.id) { mutableStateOf<Long?>(null) }
    var sms by remember(channel.id) { mutableStateOf(channel.smsSupported) }
    var official by remember(channel.id) { mutableStateOf(!channel.smsSupported && channel.browserLoginSupported) }
    var expanded by remember { mutableStateOf(false) }
    val method = available.firstOrNull { it.index == selectedIndex } ?: available.firstOrNull()
    var name by remember(channel.id) { mutableStateOf("") }
    val inputs = remember(channel.id, method?.index) { mutableStateMapOf<String, String>() }
    val resolved = method?.let { resolveLoginInputs(it, inputs) }
    var phone by remember(channel.id) { mutableStateOf("") }
    var code by remember(channel.id) { mutableStateOf("") }
    var retrySeconds by remember(challenge) { mutableIntStateOf(challenge?.retryAfterSeconds ?: 0) }
    LaunchedEffect(challenge) {
        retrySeconds = challenge?.retryAfterSeconds ?: 0
        while (retrySeconds > 0) { delay(1000); retrySeconds-- }
    }
    StandardChatSheet(title = stringResource(R.string.native_account_add), onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .imePadding().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Box {
                TextButton(onClick = { expanded = true }, enabled = !busy) {
                    Text(when {
                        sms -> stringResource(R.string.native_login_sms)
                        official -> stringResource(R.string.a2a_action_login)
                        else -> method?.label ?: stringResource(R.string.native_login_unavailable)
                    })
                }
                MinisMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    available.forEach { choice ->
                        DropdownMenuItem(
                            text = { Text(choice.label, style = MaterialTheme.typography.bodySmall) },
                            onClick = { selectedIndex = choice.index; sms = false; official = false; expanded = false },
                        )
                    }
                    if (channel.smsSupported) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.native_login_sms)) }, onClick = { sms = true; official = false; expanded = false })
                    }
                    if (channel.browserLoginSupported) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.a2a_action_login)) }, onClick = { sms = false; official = true; expanded = false })
                    }
                }
            }
            if (!official && (sms || method != null)) OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text(stringResource(R.string.native_account_name)) },
                modifier = Modifier.fillMaxWidth().testTag("login-name"),
                singleLine = true, enabled = !busy, textStyle = MaterialTheme.typography.bodySmall,
            )
            if (official) {
                Button(onClick = onOfficial, enabled = !busy, modifier = Modifier.testTag("login-official")) {
                    Text(stringResource(R.string.a2a_action_login))
                }
            } else if (sms) {
                OutlinedTextField(
                    value = phone, onValueChange = { phone = it },
                    label = { Text(stringResource(R.string.native_phone)) },
                    modifier = Modifier.fillMaxWidth().testTag("login-phone"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true, enabled = !busy,
                )
                OutlinedButton(
                    onClick = { onSendSms(phone) },
                    enabled = phone.isNotBlank() && !busy && retrySeconds == 0,
                    modifier = Modifier.testTag("login-send-sms"),
                ) { Text(if (retrySeconds > 0) stringResource(R.string.native_sms_retry, retrySeconds) else stringResource(R.string.native_sms_send)) }
                challenge?.let { value ->
                    // [T-a2a-chinese-messages] `value.status` is a wire value ("sent" / "captcha"),
                    // never a sentence, so it is mapped rather than printed.
                    Text(a2aSmsStatusText(value.status), style = MaterialTheme.typography.bodySmall)
                    if (!value.captchaUrl.isNullOrBlank()) {
                        Text(stringResource(R.string.native_sms_captcha_required), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedTextField(
                    value = code, onValueChange = { code = it },
                    label = { Text(stringResource(R.string.native_sms_code)) },
                    modifier = Modifier.fillMaxWidth().testTag("login-code"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true, enabled = !busy,
                )
                Button(
                    onClick = { onVerifySms(code, name) },
                    enabled = code.isNotBlank() && challenge != null && challenge.phone == phone.trim() && !busy && challenge.captchaUrl.isNullOrBlank(),
                    modifier = Modifier.testTag("login-submit"),
                ) { Text(stringResource(R.string.native_login_submit)) }
            } else if (method != null) {
                resolved?.prompts.orEmpty().forEach { prompt ->
                    SchemaPrompt(prompt, resolved?.inputs?.get(prompt.key).orEmpty(), !busy) { inputs[prompt.key] = it }
                }
                Button(
                    onClick = { onCredentials(name, resolved?.inputs.orEmpty(), method.index) },
                    enabled = !busy && resolved != null && resolved.prompts.all { it.optional || !resolved.inputs[it.key].isNullOrBlank() },
                    modifier = Modifier.testTag("login-submit"),
                ) { Text(stringResource(R.string.native_login_submit)) }
            } else {
                Text(stringResource(R.string.native_login_unavailable), style = MaterialTheme.typography.bodySmall)
            }
            error?.let { Text(a2aMessageText(it) ?: it, Modifier.testTag("login-error"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SchemaPrompt(prompt: A2aLoginPrompt, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    var expanded by remember(prompt.key) { mutableStateOf(false) }
    if (prompt.options.isNotEmpty()) {
        Box {
            OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag("login-field-${prompt.key}")) {
                Text(prompt.options.firstOrNull { it.value == value }?.label ?: prompt.label)
            }
            MinisMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                prompt.options.forEach { option ->
                    DropdownMenuItem(text = { Text(option.label) }, onClick = { onChange(option.value); expanded = false })
                }
            }
        }
    } else {
        OutlinedTextField(
            value = value, onValueChange = onChange,
            label = { Text(prompt.label) },
            placeholder = { Text(prompt.placeholder) },
            visualTransformation = if (prompt.secret) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth().testTag("login-field-${prompt.key}"),
            enabled = enabled, singleLine = true, textStyle = MaterialTheme.typography.bodySmall,
        )
    }
}
