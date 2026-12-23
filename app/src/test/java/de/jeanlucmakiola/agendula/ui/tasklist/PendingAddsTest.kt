package de.jeanlucmakiola.agendula.ui.tasklist

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PendingAddsTest {

    @Test
    fun `two adds of one title end on their own`() {
        val pending = PendingAdds()
        val first = pending.start("Milk")
        val second = pending.start("Milk")

        pending.finish(first)

        assertThat(pending.titles).containsExactly("Milk")
        pending.finish(second)
        assertThat(pending.titles).isEmpty()
    }

    @Test
    fun `an add that ends after a clear leaves a later one pending`() {
        val pending = PendingAdds()
        val before = pending.start("Milk")
        pending.clear()
        pending.start("Milk")

        pending.finish(before)

        assertThat(pending.titles).containsExactly("Milk")
    }
}
