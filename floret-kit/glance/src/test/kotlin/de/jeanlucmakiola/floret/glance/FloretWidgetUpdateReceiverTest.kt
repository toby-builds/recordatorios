package de.jeanlucmakiola.floret.glance

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** Exercises the action-set wiring via reflection, since it's computed from `protected` members. */
class FloretWidgetUpdateReceiverTest {

    private class Fake(override val extraHandledActions: Set<String> = emptySet()) : FloretWidgetUpdateReceiver() {
        override val rolloverAction = "app.widget.ROLLOVER"
        override val widgetReceiverClasses: List<Class<*>> = emptyList()
        override fun rolloverPendingIntent(context: Context): PendingIntent = error("not exercised")
        override suspend fun redraw(context: Context) = Unit
    }

    @Test
    fun `the rollover action is handled and re-arms`() {
        val receiver = Fake()
        assertThat(receiver.handledActions).contains("app.widget.ROLLOVER")
        assertThat(receiver.rearmActions).contains("app.widget.ROLLOVER")
    }

    @Test
    fun `a language change redraws without re-arming`() {
        val receiver = Fake()
        assertThat(receiver.handledActions).contains(Intent.ACTION_LOCALE_CHANGED)
        assertThat(receiver.rearmActions).doesNotContain(Intent.ACTION_LOCALE_CHANGED)
    }

    @Test
    fun `everything that loses the alarm re-arms it`() {
        assertThat(Fake().rearmActions).containsAtLeast(
            "app.widget.ROLLOVER",
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
        )
    }

    @Test
    fun `an extra action is handled but never re-arms`() {
        val receiver = Fake(extraHandledActions = setOf("app.PROVIDER_CHANGED"))
        assertThat(receiver.handledActions).contains("app.PROVIDER_CHANGED")
        assertThat(receiver.rearmActions).doesNotContain("app.PROVIDER_CHANGED")
    }
}

class RearmThrottleTest {

    @Test
    fun `the first call passes`() {
        assertThat(RearmThrottle().tryAcquire(nowMillis = 1_000, intervalMillis = 60_000)).isTrue()
    }

    @Test
    fun `calls inside the interval are refused`() {
        val throttle = RearmThrottle()
        throttle.tryAcquire(1_000, 60_000)
        assertThat(throttle.tryAcquire(30_000, 60_000)).isFalse()
    }

    @Test
    fun `a call after the interval passes again`() {
        val throttle = RearmThrottle()
        throttle.tryAcquire(1_000, 60_000)
        assertThat(throttle.tryAcquire(61_000, 60_000)).isTrue()
    }
}
