package de.jeanlucmakiola.floret.reminders

/** The unit of a custom reminder lead time; [minutesFactor] converts to minutes. */
enum class ReminderUnit(val minutesFactor: Int) {
    Minutes(1),
    Hours(60),
    Days(1_440),
    Weeks(10_080),
}

/**
 * A reminder lead time broken into a whole [amount] of a [unit] — the seed for a
 * custom-amount editor. [amount] is null when there is no lead time to show.
 */
data class ReminderAmount(val amount: Int?, val unit: ReminderUnit)

/**
 * Decompose a reminder lead time (minutes before due) into the largest unit that
 * divides it evenly: 120 → 2 hours, 1 440 → 1 day, 10 080 → 1 week, 90 → 90
 * minutes. null or a non-positive lead time → no amount, defaulting to minutes.
 */
fun decomposeReminderMinutes(minutes: Int?): ReminderAmount = when {
    minutes == null || minutes <= 0 -> ReminderAmount(null, ReminderUnit.Minutes)
    minutes % ReminderUnit.Weeks.minutesFactor == 0 ->
        ReminderAmount(minutes / ReminderUnit.Weeks.minutesFactor, ReminderUnit.Weeks)
    minutes % ReminderUnit.Days.minutesFactor == 0 ->
        ReminderAmount(minutes / ReminderUnit.Days.minutesFactor, ReminderUnit.Days)
    minutes % ReminderUnit.Hours.minutesFactor == 0 ->
        ReminderAmount(minutes / ReminderUnit.Hours.minutesFactor, ReminderUnit.Hours)
    else -> ReminderAmount(minutes, ReminderUnit.Minutes)
}
