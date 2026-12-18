package de.jeanlucmakiola.floret.ring

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class VibrationPatternTest {

    @Test
    fun `the alarm pattern is a loopable, non-empty pair of timings and amplitudes`() {
        val pattern = VibrationPattern.Alarm

        assertThat(pattern.timings.size).isEqualTo(pattern.amplitudes.size)
        assertThat(pattern.timings.size).isGreaterThan(0)
        assertThat(pattern.repeatIndex).isIn(pattern.timings.indices.toList())
        assertThat(pattern.timings.filter { it <= 0L }).isEmpty()
        assertThat(pattern.amplitudes.filterNot { it in 0..255 }).isEmpty()
        assertThat(pattern.amplitudes.filter { it > 0 }).isNotEmpty()
    }
}
