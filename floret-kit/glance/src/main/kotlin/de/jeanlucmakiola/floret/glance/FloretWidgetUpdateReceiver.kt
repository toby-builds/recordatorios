package de.jeanlucmakiola.floret.glance

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration

/**
 * Redraws an app's widgets when their day or language goes stale, and keeps
 * [WidgetRollover]'s midnight alarm armed. A subclass supplies the receiver(s)
 * to check for placed instances, the rollover action + `PendingIntent`, how to
 * redraw, and — for a widget whose data lives outside the app (a calendar
 * provider, say) — any extra action that should trigger a redraw without
 * re-arming the alarm, via [extraHandledActions]. Setting [extraRearmInterval]
 * lets those extra actions re-arm too, at most once per interval: the backstop
 * for an inexact alarm the system dropped in a restricted standby bucket, since a
 * data change is the one signal that keeps arriving.
 *
 * Exported for the system broadcasts; an extra redraw from another app is
 * harmless.
 */
abstract class FloretWidgetUpdateReceiver : BroadcastReceiver() {

    /** The action this app's own rollover alarm fires with. */
    protected abstract val rolloverAction: String

    /** Every widget receiver class whose placed instances this app's widgets span. */
    protected abstract val widgetReceiverClasses: List<Class<*>>

    /** Built once per call, so each firing targets the same alarm as the last. */
    protected abstract fun rolloverPendingIntent(context: Context): PendingIntent

    /** Redraws every widget this receiver is responsible for. */
    protected abstract suspend fun redraw(context: Context)

    /** Actions, beyond the shared set, that should redraw (never re-arm) — e.g. a content-provider change. */
    protected open val extraHandledActions: Set<String> = emptySet()

    /** When set, an [extraHandledActions] broadcast also re-arms, throttled to once per this interval. */
    protected open val extraRearmInterval: Duration? = null

    /**
     * Whether to skip the redraw for this broadcast, e.g. a `PROVIDER_CHANGED`
     * that only echoes a write the app has already redrawn for. Re-arming is
     * unaffected.
     */
    protected open fun skipRedraw(action: String): Boolean = false

    // `by lazy`, not eager: an eager initializer runs during *this* class's
    // construction, before the subclass's `override val rolloverAction`
    // initializer has run. `internal` (not `private`) so the wiring is directly
    // testable without reflecting into a `Lazy` delegate field.
    private val rearmOnlyActions = setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)
    internal val rearmActions by lazy {
        rearmOnlyActions + setOf(
            rolloverAction,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
        )
    }
    internal val handledActions by lazy { rearmActions + Intent.ACTION_LOCALE_CHANGED + extraHandledActions }

    final override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in handledActions) return
        val appContext = context.applicationContext
        val rearm = intent.action in rearmActions || (intent.action in extraHandledActions && extraRearmDue())
        val redraw = intent.action !in rearmOnlyActions && !skipRedraw(intent.action.orEmpty())
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                if (rearm) WidgetRollover.sync(appContext, widgetReceiverClasses, ::rolloverPendingIntent)
                if (redraw && WidgetRollover.hasPlacedWidgets(appContext, widgetReceiverClasses)) {
                    redraw(appContext)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private fun extraRearmDue(): Boolean {
        val interval = extraRearmInterval ?: return false
        return rearmThrottle.tryAcquire(SystemClock.elapsedRealtime(), interval.inWholeMilliseconds)
    }

    private companion object {
        // Process-wide: the system builds a new receiver instance per broadcast.
        val rearmThrottle = RearmThrottle()
    }
}

/** Lets one caller through per interval; the first call always passes. */
internal class RearmThrottle {
    private val last = AtomicLong(0L)

    fun tryAcquire(nowMillis: Long, intervalMillis: Long): Boolean {
        val previous = last.get()
        val due = previous == 0L || nowMillis - previous >= intervalMillis
        return due && last.compareAndSet(previous, nowMillis)
    }
}
