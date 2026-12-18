package de.jeanlucmakiola.floret.android

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class FileNamesTest {

    @Test
    fun `reserved characters and whitespace are made safe`() {
        assertThat(safeFileName("Work/Home: \"plans\"")).isEqualTo("Work_Home_ _plans_")
        assertThat(safeFileName("a\tb\nc")).isEqualTo("a_b_c")
        assertThat(safeFileName("  ..hidden  ")).isEqualTo("hidden")
    }

    @Test
    fun `an empty result falls back`() {
        assertThat(safeFileName("   ", fallback = "calendar")).isEqualTo("calendar")
    }

    @Test
    fun `the byte limit never splits a code point`() {
        val emoji = "📅"
        assertThat(safeFileName("ab$emoji", maxBytes = 5)).isEqualTo("ab")
        assertThat(safeFileName("ab$emoji", maxBytes = 6)).isEqualTo("ab$emoji")
        assertThat(safeFileName(emoji.repeat(100)).toByteArray(Charsets.UTF_8).size).isAtMost(120)
    }
}
