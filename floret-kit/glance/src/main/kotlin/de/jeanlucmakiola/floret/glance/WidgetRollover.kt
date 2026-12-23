package de.jeanlucmakiola.floret.glance

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.core.content.getSystemService
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * A widget family's own wake-up for the next local midnight, so a "Today" /
 * date-relative label flips over on the day boundary. `ACTION_DATE_CHANGED`
 * isn't delivered to manifest receivers since Android 8, which is why this
 * exists. One inexact alarm at a time, re-armed by every firing:
 * `setAndAllowWhileIdle` needs no permission and survives doze, and a rollover
 * a few minutes late is invisible on a sleeping screen.
 *
 * App-agnostic: [widgetReceiverClasses] names the receiver(s) whose placed
 * instances decide whether the alarm is worth keeping armed, and
 * [rolloverPendingIntent] builds the `PendingIntent` the app's own
 * `FloretWidgetUpdateReceiver` subclass will receive it on.
 */
object WidgetRollover {

    /** Fire just after midnight, so an early delivery doesn't still read the old date. */
    val ROLLOVER_SLACK = 5.seconds

    private const val MAX_LOOKAHEAD_DAYS = 3

    /** Arm the next rollover, or cancel it when no widget of [widgetReceiverClasses] is placed. Idempotent. */
    fun sync(
        context: Context,
        widgetReceiverClasses: List<Class<*>>,
        rolloverPendingIntent: (Context) -> PendingIntent,
    ) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService<AlarmManager>() ?: return
        val pendingIntent = rolloverPendingIntent(appContext)
        if (!hasPlacedWidgets(appContext, widgetReceiverClasses)) {
            alarmManager.cancel(pendingIntent)
            return
        }
        val triggerAt = nextRolloverAt(Clock.System.now(), TimeZone.currentSystemDefault())
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, triggerAt.toEpochMilliseconds(), pendingIntent,
        )
    }

    /**
     * The instant just after the next local midnight following [now] in [zone].
     * Uses the actual start of day, so it holds where DST skips midnight or a
     * date-line move skips a whole date.
     */
    fun nextRolloverAt(now: Instant, zone: TimeZone): Instant {
        val date = now.toLocalDateTime(zone).date
        var days = 1
        while (days <= MAX_LOOKAHEAD_DAYS) {
            val candidate = date.plus(days, DateTimeUnit.DAY).atStartOfDayIn(zone) + ROLLOVER_SLACK
            if (candidate > now) return candidate
            days++
        }
        // Unreachable for any real zone; an hour rather than the slack so it can't loop.
        return now + 1.hours
    }

    fun hasPlacedWidgets(context: Context, widgetReceiverClasses: List<Class<*>>): Boolean {
        val manager = AppWidgetManager.getInstance(context) ?: return false
        return widgetReceiverClasses.any { manager.getAppWidgetIds(ComponentName(context, it)).isNotEmpty() }
    }
}
