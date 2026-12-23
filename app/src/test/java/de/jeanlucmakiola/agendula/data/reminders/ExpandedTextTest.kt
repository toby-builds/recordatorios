package de.jeanlucmakiola.agendula.data.reminders

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ExpandedTextTest {

    @Test
    fun `no description means no expanded body`() {
        assertThat(expandedText("Due today", null)).isNull()
    }

    @Test
    fun `description alone when there is no due line`() {
        assertThat(expandedText(null, "Buy oat milk")).isEqualTo("Buy oat milk")
    }

    @Test
    fun `due line comes first, separated by a blank line`() {
        assertThat(expandedText("Due today", "Buy oat milk")).isEqualTo("Due today\n\nBuy oat milk")
    }
}
