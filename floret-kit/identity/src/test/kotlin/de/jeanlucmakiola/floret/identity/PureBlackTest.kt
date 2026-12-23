package de.jeanlucmakiola.floret.identity

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** The pure-black take on a dark scheme: a black ground, a dimmed container ladder. */
class PureBlackTest {

    private val dark = darkColorScheme()

    @Test
    fun `toPureBlack sets the ground roles to black`() {
        val black = dark.toPureBlack()

        val ground = listOf(black.background, black.surface, black.surfaceDim, black.surfaceContainerLowest)

        assertThat(ground).containsExactly(Color.Black, Color.Black, Color.Black, Color.Black)
    }

    @Test
    fun `toPureBlack keeps the containers above black and in order`() {
        val black = dark.toPureBlack()

        val ladder = listOf(
            black.surfaceContainerLow,
            black.surfaceContainer,
            black.surfaceContainerHigh,
            black.surfaceContainerHighest,
        ).map { it.red + it.green + it.blue }

        assertThat(ladder.first()).isGreaterThan(0f)
        assertThat(ladder).isInStrictOrder()
    }

    @Test
    fun `toPureBlack dims each container below its stock tone`() {
        val black = dark.toPureBlack()

        val dimmed = listOf(
            black.surfaceContainer.red < dark.surfaceContainer.red,
            black.surfaceContainerHighest.red < dark.surfaceContainerHighest.red,
        )

        assertThat(dimmed).containsExactly(true, true)
    }

    @Test
    fun `toPureBlack scales a container's channels linearly`() {
        val black = dark.toPureBlack()

        val ratio = black.surfaceContainer.red / dark.surfaceContainer.red

        assertThat(ratio).isWithin(0.02f).of(0.80f)
    }

    @Test
    fun `toPureBlack leaves accent and content roles alone`() {
        val black = dark.toPureBlack()

        val kept = listOf(black.primary, black.onSurface, black.outline)

        assertThat(kept).containsExactly(dark.primary, dark.onSurface, dark.outline).inOrder()
    }
}
