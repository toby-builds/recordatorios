package de.jeanlucmakiola.agendula.ui.common

import androidx.annotation.StringRes
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.UpcomingRange

@StringRes
internal fun upcomingRangeLabel(range: UpcomingRange): Int = when (range) {
    UpcomingRange.ALL -> R.string.upcoming_range_all
    UpcomingRange.WEEK -> R.string.upcoming_range_week
    UpcomingRange.TWO_WEEKS -> R.string.upcoming_range_two_weeks
    UpcomingRange.MONTH -> R.string.upcoming_range_month
    UpcomingRange.THREE_MONTHS -> R.string.upcoming_range_three_months
    UpcomingRange.YEAR -> R.string.upcoming_range_year
}
