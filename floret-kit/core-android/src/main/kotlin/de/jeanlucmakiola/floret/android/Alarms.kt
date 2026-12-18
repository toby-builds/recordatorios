package de.jeanlucmakiola.floret.android

import android.app.AlarmManager
import android.app.PendingIntent
import android.os.Build

/**
 * True below API 31 (no restriction), and on 31+ when the exact-alarm capability
 * is held — `USE_EXACT_ALARM`, or a `SCHEDULE_EXACT_ALARM` the user hasn't
 * revoked.
 */
fun AlarmManager.canScheduleExactCompat(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S || canScheduleExactAlarms()

/**
 * A doze-proof wake-up at [triggerAtMillis]: exact when [canScheduleExactCompat],
 * otherwise the inexact allow-while-idle alarm, which needs no permission.
 * Returns whether the exact alarm was set.
 */
fun AlarmManager.setWakeup(
    triggerAtMillis: Long,
    operation: PendingIntent,
    type: Int = AlarmManager.RTC_WAKEUP,
): Boolean {
    val exact = canScheduleExactCompat()
    if (exact) {
        setExactAndAllowWhileIdle(type, triggerAtMillis, operation)
    } else {
        setAndAllowWhileIdle(type, triggerAtMillis, operation)
    }
    return exact
}
