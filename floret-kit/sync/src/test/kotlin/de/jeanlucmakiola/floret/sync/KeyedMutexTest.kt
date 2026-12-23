package de.jeanlucmakiola.floret.sync

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class KeyedMutexTest {

    private val locks = KeyedMutex<String>()
    private var active = 0
    private var peak = 0

    private suspend fun run(key: String) = locks.withLock(key) {
        active++
        peak = maxOf(peak, active)
        delay(100)
        active--
    }

    @Test fun `overlapping syncs of one account take turns`() = runTest {
        launch { run("alice") }
        launch { run("alice") }
        testScheduler.advanceUntilIdle()

        assertThat(peak).isEqualTo(1)
    }

    @Test fun `different accounts do not wait on each other`() = runTest {
        launch { run("alice") }
        launch { run("bob") }
        testScheduler.advanceUntilIdle()

        assertThat(peak).isEqualTo(2)
    }
}
