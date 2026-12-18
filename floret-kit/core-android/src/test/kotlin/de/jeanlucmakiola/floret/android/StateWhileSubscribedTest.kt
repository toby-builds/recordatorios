package de.jeanlucmakiola.floret.android

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StateWhileSubscribedTest {

    @Test
    fun `starts at the initial value and follows upstream while collected`() = runTest {
        val upstream = MutableStateFlow(1)
        val state = upstream.stateWhileSubscribed(backgroundScope, initialValue = 0)
        assertThat(state.value).isEqualTo(0)

        backgroundScope.launch { state.collect {} }
        runCurrent()
        assertThat(state.value).isEqualTo(1)

        upstream.value = 2
        runCurrent()
        assertThat(state.value).isEqualTo(2)
    }

    @Test
    fun `keeps upstream alive for the stop timeout after the last collector leaves`() = runTest {
        val upstream = MutableStateFlow(1)
        val state = upstream.stateWhileSubscribed(backgroundScope, initialValue = 0, stopTimeoutMillis = 1_000L)

        val collector = backgroundScope.launch { state.collect {} }
        runCurrent()
        collector.cancel()
        runCurrent()
        assertThat(upstream.subscriptionCount.value).isEqualTo(1)

        advanceTimeBy(1_001L)
        runCurrent()
        assertThat(upstream.subscriptionCount.value).isEqualTo(0)
    }
}
