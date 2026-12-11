package com.openminis.app.automation

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.openminis.app.R
import java.util.Calendar

/**
 * [T-trigger-summary-l10n] Localized trigger summary for anything a human reads:
 * the automation rule list row, the scheduled task card.
 *
 * [Trigger.summarize] keeps producing the static English string on purpose —
 * it feeds the agent-facing JSON tools (`AutomationRuleTools`), where the
 * payload should stay machine-stable and locale-independent. This file is the
 * UI-side twin, and the two must agree on ordering (repeat pattern, then time).
 */

/** ISO 1..7 (Mon..Sun) short day name. */
@Composable
internal fun isoDayLabel(isoDay: Int): String = stringResource(
    when (isoDay) {
        1 -> R.string.automation_day_mon
        2 -> R.string.automation_day_tue
        3 -> R.string.automation_day_wed
        4 -> R.string.automation_day_thu
        5 -> R.string.automation_day_fri
        6 -> R.string.automation_day_sat
        else -> R.string.automation_day_sun
    }
)

/** ISO days joined with the locale's list separator ("Mon,Tue" / "一、二"). */
@Composable
internal fun isoDaysLabel(days: List<Int>): String {
    val parts = mutableListOf<String>()
    for (day in days.sorted()) parts.add(isoDayLabel(day))
    return parts.joinToString(stringResource(R.string.automation_day_separator))
}

/** `java.util.Calendar.DAY_OF_WEEK` (1=Sunday..7=Saturday) → ISO 1..7. */
internal fun calendarDowToIso(dow: Int): Int = if (dow == Calendar.SUNDAY) 7 else dow - 1

@Composable
fun Trigger.summaryText(): String = when (this) {
    is Trigger.Time -> when {
        onceAtEpochMs != null -> stringResource(R.string.automation_trigger_once)
        everyMinutes > 0 -> {
            val m = everyMinutes
            when {
                m % 1440L == 0L ->
                    stringResource(R.string.automation_trigger_every_days, (m / 1440L).toInt())
                m % 60L == 0L ->
                    stringResource(R.string.automation_trigger_every_hours, (m / 60L).toInt())
                else -> stringResource(R.string.automation_trigger_every_minutes, m.toInt())
            }
        }
        days.isEmpty() ->
            stringResource(R.string.automation_trigger_daily_at, at ?: "--:--")
        else ->
            stringResource(
                R.string.automation_trigger_weekly_at,
                isoDaysLabel(days),
                at ?: "--:--",
            )
    }
    is Trigger.WifiConnect -> ssid
        ?.let { stringResource(R.string.automation_trigger_wifi_named, it) }
        ?: stringResource(R.string.automation_rule_trigger_wifi)
    is Trigger.BluetoothConnect -> deviceName
        ?.let { stringResource(R.string.automation_trigger_bluetooth_named, it) }
        ?: stringResource(R.string.automation_rule_trigger_bluetooth)
    is Trigger.PowerConnected -> stringResource(R.string.automation_rule_trigger_power)
    is Trigger.BatteryLow ->
        stringResource(R.string.automation_trigger_battery_low, percent)
    is Trigger.ScreenOn -> stringResource(R.string.automation_rule_trigger_screen_on)
    is Trigger.ScreenOff -> stringResource(R.string.automation_rule_trigger_screen_off)
    is Trigger.ScreenUnlock -> stringResource(R.string.automation_rule_trigger_unlock)
    // A keyword says more about why the rule exists than the package does, and
    // the row is one ellipsized line — show the keyword when both are set.
    is Trigger.NotificationReceived -> when {
        keyword != null ->
            stringResource(R.string.automation_trigger_notification_keyword, keyword)
        packageName != null ->
            stringResource(R.string.automation_trigger_notification_app, packageName)
        else -> stringResource(R.string.automation_rule_trigger_notification)
    }
    is Trigger.AppOpened ->
        stringResource(R.string.automation_trigger_app_opened, packageName)
    is Trigger.Unknown ->
        stringResource(R.string.automation_trigger_unknown, rawType)
}
