package de.jeanlucmakiola.agendula.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import de.jeanlucmakiola.floret.locale.currentLocale
import de.jeanlucmakiola.floret.locale.localizedDateFormatter
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Weekday and date, with the year only when it isn't today's; [long] spells weekday and month out. */
class DayFormat(locale: Locale, long: Boolean = false) {
    private val thisYear: DateTimeFormatter = localizedDateFormatter(locale, if (long) "EEEEMMMMd" else "EEEdMMM")
    private val otherYear: DateTimeFormatter = localizedDateFormatter(locale, if (long) "EEEEMMMMdy" else "EEEdMMMyyyy")

    fun format(date: LocalDate, today: LocalDate): String = date.format(if (date.year == today.year) thisYear else otherYear)
}

/** A [DayFormat] in the current locale. */
@Composable
fun rememberDayFormat(long: Boolean = false): DayFormat {
    val locale = currentLocale()
    return remember(locale, long) { DayFormat(locale, long) }
}
