package de.jeanlucmakiola.agendula.ui.navigation

import android.net.Uri
import de.jeanlucmakiola.agendula.domain.SmartList

/**
 * A navigation something outside the app asked for — a notification tap.
 * Parsed from the launch intent in `MainActivity` and consumed once by
 * [AgendulaNavHost], which pushes it over whatever is showing.
 */
sealed interface NavRequest {
    /**
     * One task's detail; [occurrenceStart] (epoch millis) picks the occurrence of a series.
     * [returnHome] leaves the app once the detail is closed (a widget row, #93).
     */
    data class OpenTask(
        val taskId: Long,
        val occurrenceStart: Long? = null,
        val returnHome: Boolean = false,
    ) : NavRequest

    /** Settings → Accounts, where a sync report's detail lives. */
    data object OpenAccounts : NavRequest

    /** Settings → Backup & restore, from a failed automatic backup. */
    data object OpenBackup : NavRequest

    /** One account's detail — where "sign in again" lives. */
    data class OpenAccount(val accountId: Long) : NavRequest

    /**
     * A new task, optionally titled with text shared from another app, or
     * preset to a list — a widget's own add button, when it shows one list —
     * or to the saved filter or smart list a widget shows.
     * [returnHome] leaves the app once the form is closed (#93).
     */
    data class NewTask(
        val title: String? = null,
        val listId: Long? = null,
        val filterId: Long? = null,
        val smartList: SmartList? = null,
        val returnHome: Boolean = false,
    ) : NavRequest

    /** One of the smart lists — the launcher's "Today" shortcut, a widget header. */
    data class OpenSmart(val list: SmartList) : NavRequest

    /** One real list — a widget header. [overHomeOnly]: the start screen, dropped once something else is open. */
    data class OpenList(val listId: Long, val overHomeOnly: Boolean = false) : NavRequest

    /** One saved filter — a widget header. [overHomeOnly] as for [OpenList]. */
    data class OpenFilter(val filterId: Long, val overHomeOnly: Boolean = false) : NavRequest

    /** One view — its launcher shortcut. The view is switched to as the request is made. */
    data class OpenView(val viewId: Long) : NavRequest

    /** An `.ics` another app handed over. */
    data class Import(val uri: Uri) : NavRequest
}
