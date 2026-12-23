package de.jeanlucmakiola.agendula.ui.tasklist

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/** Titles added from search whose task has not shown up yet, one entry per add so two of a title stay apart. */
internal class PendingAdds {
    private val next = AtomicLong()
    private val adds = MutableStateFlow<Map<Long, String>>(emptyMap())

    val titles: Collection<String> get() = adds.value.values

    val titlesFlow = adds.asStateFlow().map { it.values }

    /** Marks [title] pending; the token ends just this add. */
    fun start(title: String): Long = next.incrementAndGet().also { token -> adds.update { it + (token to title) } }

    fun finish(token: Long) = adds.update { it - token }

    fun clear() { adds.value = emptyMap() }
}
