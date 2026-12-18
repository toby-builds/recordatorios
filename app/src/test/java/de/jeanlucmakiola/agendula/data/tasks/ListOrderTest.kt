package de.jeanlucmakiola.agendula.data.tasks

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.domain.TaskList
import org.junit.jupiter.api.Test

class ListOrderTest {

    private fun list(id: Long, name: String, account: String = "Radicale") = TaskList(
        id = id, name = name, color = 0, accountName = account, accountType = "bitfire.at.davdroid",
        isSynced = true, isVisible = true, owner = null,
    )

    @Test
    fun `an order survives encoding`() {
        val order = mapOf(3L to 0, 1L to 1, 2L to 2)
        assertThat(ListOrder.decode(ListOrder.encode(order))).isEqualTo(order)
    }

    @Test
    fun `nothing stored and garbage both decode to no order`() {
        assertThat(ListOrder.decode(null)).isEmpty()
        assertThat(ListOrder.decode("x=1,2,=3,4=y")).isEmpty()
    }

    @Test
    fun `lists follow the stored order within their account (#136)`() {
        val lists = listOf(list(1, "Groceries"), list(2, "Home"), list(3, "Work"), list(4, "Inbox", account = "Local"))
        val order = ListOrder.reordered(listOf(4, 1, 2, 3), listOf(3, 1, 2))

        assertThat(ListOrder.sorted(lists, order).map { it.id }).containsExactly(4L, 3L, 1L, 2L).inOrder()
    }

    @Test
    fun `reordering one account leaves every other list in its slot`() {
        // 7 and 8 are another account; 5 joined this one after the screen was drawn.
        val order = ListOrder.reordered(listOf(7, 8, 1, 5, 2), listOf(2, 1))

        assertThat(order).isEqualTo(mapOf(7L to 0, 8L to 1, 2L to 2, 5L to 3, 1L to 4))
        assertThat(order.values.toSet()).hasSize(order.size)
    }

    @Test
    fun `names sort without regard to case`() {
        val lists = listOf(list(1, "Zeta"), list(2, "apple"))
        assertThat(ListOrder.sorted(lists, emptyMap()).map { it.id }).containsExactly(2L, 1L).inOrder()
    }

    @Test
    fun `a list without a position counts as the first, as in the own store`() {
        val lists = listOf(list(1, "Zeta"), list(2, "Alpha"), list(3, "Mid"))
        val order = mapOf(3L to 0, 1L to 1)

        assertThat(ListOrder.sorted(lists, order).map { it.id }).containsExactly(2L, 3L, 1L).inOrder()
    }
}
