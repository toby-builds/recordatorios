package de.jeanlucmakiola.agendula.ui.edit

import de.jeanlucmakiola.agendula.domain.TaskReminder

/**
 * The editor's note that [listName]'s own defaults decided the reminders;
 * [none] = they added none to this task.
 */
data class ListDefaultsHint(val listName: String, val none: Boolean)

/**
 * The hint once the defaults have been applied, or null. [applied] = the defaults
 * played a part (a gained or revived date, or an all-day switch that swapped them
 * in); [wanted] are the reminders before that and [result] after. Only a list
 * that overrides the general default ([ownDefaults]) gets one: naming it when its
 * defaults added reminders, and saying it added none when the task is left with
 * no reminder at all.
 */
internal fun listDefaultsHint(
    listName: String?,
    ownDefaults: Boolean,
    applied: Boolean,
    wanted: List<TaskReminder>,
    result: List<TaskReminder>,
): ListDefaultsHint? {
    if (listName == null || !ownDefaults || !applied) return null
    return when {
        (result - wanted.toSet()).isNotEmpty() -> ListDefaultsHint(listName, none = false)
        result.isEmpty() -> ListDefaultsHint(listName, none = true)
        else -> null
    }
}
