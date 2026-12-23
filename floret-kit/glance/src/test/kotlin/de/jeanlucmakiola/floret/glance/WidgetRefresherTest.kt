package de.jeanlucmakiola.floret.glance

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class WidgetRefresherTest {

    @Test
    fun `a burst of requests redraws once`() = runTest {
        var redraws = 0
        val refresher = WidgetRefresher(backgroundScope, 300.milliseconds) { redraws++ }
        repeat(5) { refresher.request() }
        advanceTimeBy(1_000)
        assertThat(redraws).isEqualTo(1)
    }

    @Test
    fun `requests further apart than the window redraw each time`() = runTest {
        var redraws = 0
        val refresher = WidgetRefresher(backgroundScope, 300.milliseconds) { redraws++ }
        refresher.request()
        advanceTimeBy(500)
        refresher.request()
        advanceTimeBy(1_000)
        assertThat(redraws).isEqualTo(2)
    }

    @Test
    fun `a failing redraw doesn't stop later ones`() = runTest {
        var calls = 0
        val refresher = WidgetRefresher(backgroundScope, 300.milliseconds) {
            calls++
            if (calls == 1) error("boom")
        }
        refresher.request()
        advanceTimeBy(500)
        refresher.request()
        advanceTimeBy(1_000)
        assertThat(calls).isEqualTo(2)
    }
}
