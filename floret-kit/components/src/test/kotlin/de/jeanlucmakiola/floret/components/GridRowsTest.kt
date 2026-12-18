package de.jeanlucmakiola.floret.components

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.floret.components.GridSpan.Full
import de.jeanlucmakiola.floret.components.GridSpan.Half
import org.junit.jupiter.api.Test

/** How [gridRows] packs half and full items into rows. */
class GridRowsTest {

    @Test
    fun `nothing packs into no rows`() {
        assertThat(gridRows(emptyList())).isEmpty()
    }

    @Test
    fun `full items stand alone`() {
        assertThat(gridRows(listOf(Full, Full))).containsExactly(listOf(0), listOf(1)).inOrder()
    }

    @Test
    fun `half items pair up`() {
        assertThat(gridRows(listOf(Half, Half, Half, Half)))
            .containsExactly(listOf(0, 1), listOf(2, 3)).inOrder()
    }

    @Test
    fun `a half item before a full one sits alone`() {
        assertThat(gridRows(listOf(Half, Full, Half, Half)))
            .containsExactly(listOf(0), listOf(1), listOf(2, 3)).inOrder()
    }

    @Test
    fun `a trailing half item sits alone`() {
        assertThat(gridRows(listOf(Full, Half, Half, Half)))
            .containsExactly(listOf(0), listOf(1, 2), listOf(3)).inOrder()
    }
}
