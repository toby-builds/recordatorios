package de.jeanlucmakiola.agendula.data.reminders

import de.jeanlucmakiola.agendula.data.di.ApplicationScope
import de.jeanlucmakiola.agendula.data.tasks.StoreChangeDebouncer
import de.jeanlucmakiola.agendula.data.tasks.TasksDataSource
import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps reminders in step with the store: any change to tasks, lists or alarms —
 * a tick in the list or on a widget, a sync pulling in a completion from another
 * device, an edit, a store switch — runs one debounced [ReminderScheduler.sync].
 * Started once from `AgendulaApp`, after the startup gate, so it observes the
 * right store.
 */
@Singleton
class ReminderRefresher @Inject constructor(
    dataSource: TasksDataSource,
    scheduler: ReminderScheduler,
    @ApplicationScope scope: CoroutineScope,
) {
    private val changes = StoreChangeDebouncer(scope, DEBOUNCE_MILLIS, dataSource::registerTaskObserver) { scheduler.sync() }

    fun start() {
        changes.start()
    }

    /** Re-sync soon, folded into any pass a store change already asked for. */
    fun requestRefresh() = changes.request()

    private companion object {
        const val DEBOUNCE_MILLIS = 1_000L
    }
}
