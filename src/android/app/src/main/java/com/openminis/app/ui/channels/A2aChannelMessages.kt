package com.openminis.app.ui.channels

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.openminis.app.R

/**
 * [T-a2a-chinese-messages] The channel layer speaks English on purpose.
 *
 * `DefaultA2aChannelRepository` and `A2aOfficialLoginController` write their outcomes as
 * `require(...) { "Invalid phone number" }` and `A2aActionResult(true, "Account connected")`.
 * Those strings are debug-grade: they name a condition, they are stable, and they are asserted by
 * nothing but human eyes. Screens must not print them, because the app ships in Chinese.
 *
 * So the UI translates by *classifying* the message instead of echoing it. An unrecognised message
 * falls back to a general sentence rather than leaking English into a Chinese screen. When a new
 * repository message is added, the worst case is a generic sentence — never a raw one.
 */
private val exact: Map<String, Int> = mapOf(
    // Successes.
    "Account connected" to R.string.a2a_msg_connected,
    "Account updated" to R.string.a2a_msg_account_updated,
    "Account removed" to R.string.a2a_msg_account_removed,
    "Model mapping saved" to R.string.a2a_msg_mapping_saved,
    "Model mapping removed" to R.string.a2a_msg_mapping_removed,
    "Check-in schedule saved" to R.string.a2a_msg_schedule_saved,
    "Schedule saved; automatic check-in master switch is off" to R.string.a2a_msg_schedule_saved,
    "Operation completed" to R.string.a2a_msg_done,
    "Login pending" to R.string.a2a_msg_login_pending,
    "Login verification submitted" to R.string.a2a_msg_login_pending,

    // Inputs the user can fix.
    "Required credential is missing" to R.string.module_channels_login_failed_input,
    "Invalid credential option" to R.string.module_channels_login_failed_input,
    "Unknown credential field" to R.string.module_channels_login_failed_input,
    "Invalid phone number" to R.string.module_channels_login_failed_input,
    "Invalid verification code" to R.string.module_channels_login_failed_input,
    "Invalid SMS challenge" to R.string.module_channels_login_failed_input,
    "SMS challenge is not ready" to R.string.module_channels_login_failed_input,
    "Module credentials were rejected" to R.string.module_channels_login_failed_input,
    "Account name is empty" to R.string.module_channels_login_failed_input,
    "Invalid model alias" to R.string.module_channels_login_failed_input,
    "Target model is not in this channel" to R.string.module_channels_login_failed_input,
    "Alias already exists in this channel" to R.string.module_channels_login_failed_input,
    "Alias conflicts with another public model in this channel" to R.string.module_channels_login_failed_input,
    "Refresh channel models before editing" to R.string.module_channels_login_failed_input,
    "Invalid schedule time" to R.string.module_channels_login_failed_input,
    "Invalid retry policy" to R.string.module_channels_login_failed_input,

    // Things this module simply cannot do.
    "This login method needs an external flow" to R.string.module_channels_login_unavailable,
    "Manual login is unavailable for this channel" to R.string.module_channels_login_unavailable,
    "This module has no native SMS API" to R.string.module_channels_login_unavailable,
    "Module does not support this action" to R.string.module_channels_login_unavailable,
    "Account cannot renew its credentials" to R.string.module_channels_login_unavailable,
    "This channel operation is unavailable" to R.string.module_channels_login_unavailable,
    "Module has no verified native login adapter" to R.string.module_channels_login_unavailable,
    "Channel does not support scheduled check-in" to R.string.module_channels_login_unavailable,
    "A declared native credential method is required" to R.string.module_channels_login_unavailable,
)

/** Messages that arrive with an HTTP status or a path baked in cannot be matched exactly. */
private val fuzzy: List<Pair<String, Int>> = listOf(
    "Local channel" to R.string.module_channels_login_failed_service,
    "local service" to R.string.module_channels_login_failed_service,
    "Captured" to R.string.module_channels_login_failed_service,
    "Login flow" to R.string.module_channels_login_failed_service,
    "Module login" to R.string.module_channels_login_failed_service,
    "Unknown" to R.string.module_channels_login_failed_generic,
    "does not belong" to R.string.module_channels_login_failed_generic,
    "No account changes" to R.string.a2a_msg_nothing_changed,
)

/**
 * Resolves one channel-layer message to displayable Chinese. Returns null for blank input so
 * callers can keep using `?.let { }` around it.
 */
@Composable
fun a2aMessageText(message: String?): String? {
    val text = message?.trim().orEmpty()
    if (text.isEmpty()) return null
    val res = exact[text]
        ?: fuzzy.firstOrNull { (needle, _) -> text.contains(needle, ignoreCase = true) }?.second
        ?: R.string.module_channels_login_failed_generic
    return stringResource(res)
}

/**
 * The SMS challenge status is a wire value (`sent` / `captcha`), not a sentence, so it gets its own
 * mapping instead of going through [a2aMessageText].
 */
@Composable
fun a2aSmsStatusText(status: String): String = when (status) {
    "sent" -> stringResource(R.string.a2a_msg_code_sent)
    "captcha" -> stringResource(R.string.native_sms_captcha_required)
    else -> stringResource(R.string.native_sms_send)
}

/**
 * [T-a2a-chinese-messages] Two of the tasks are synthesised inside the repository with English
 * titles (`"Claim available onboarding rewards"` and friends) because the gateway has no title for
 * them; the rest carry a server-provided title and are shown as-is. Task ids are stable, so the
 * synthetic ones are recognised here.
 */
@Composable
fun a2aTaskTitle(id: String, title: String): String = when (id) {
    "onboarding:claim" -> stringResource(R.string.a2a_task_onboarding_claim)
    "growth:travel" -> stringResource(R.string.a2a_task_growth_travel)
    "growth:school" -> stringResource(R.string.a2a_task_growth_school)
    else -> title
}

/** Task status is also a wire value (`pending` / `done` / `blocked` / `available`). */
@Composable
fun a2aTaskStatus(status: String): String = when (status) {
    "pending" -> stringResource(R.string.a2a_task_status_pending)
    "done" -> stringResource(R.string.a2a_task_status_done)
    "blocked" -> stringResource(R.string.a2a_task_status_blocked)
    "available" -> stringResource(R.string.a2a_task_status_available)
    "claimed" -> stringResource(R.string.a2a_task_status_claimed)
    else -> stringResource(R.string.a2a_task_status_unknown)
}

/**
 * [T-a2a-chinese-messages] The channel list groups by the pack's `provider_category`. The two
 * values that exist are `web` and `agent`; printing them raw would put English words over a
 * Chinese list.
 */
@Composable
fun categoryLabel(category: String): String? = when {
    category.isBlank() -> null
    category == "web" -> stringResource(R.string.module_channels_group_web)
    category == "agent" -> stringResource(R.string.module_channels_group_agent)
    else -> category
}
