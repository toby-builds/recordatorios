package de.jeanlucmakiola.floret.quickadd

import android.content.res.Resources
import java.time.DayOfWeek

/** The `@date` words in the current language, the English ones always among them. */
fun Resources.quickAddKeywords(): QuickAddKeywords =
    QuickAddKeywords.English + QuickAddKeywords.fromTranslations { name -> KEYWORD_RESOURCES[name]?.let(::getString) }

/** The string resource holding each of [QuickAddKeywords.RESOURCE_NAMES]. */
val KEYWORD_RESOURCES: Map<String, Int> = mapOf(
    QuickAddKeywords.TODAY to R.string.quick_add_keyword_today,
    QuickAddKeywords.TOMORROW to R.string.quick_add_keyword_tomorrow,
    QuickAddKeywords.NEXT_WEEK to R.string.quick_add_keyword_next_week,
    QuickAddKeywords.weekdayName(DayOfWeek.MONDAY) to R.string.quick_add_keyword_monday,
    QuickAddKeywords.weekdayName(DayOfWeek.TUESDAY) to R.string.quick_add_keyword_tuesday,
    QuickAddKeywords.weekdayName(DayOfWeek.WEDNESDAY) to R.string.quick_add_keyword_wednesday,
    QuickAddKeywords.weekdayName(DayOfWeek.THURSDAY) to R.string.quick_add_keyword_thursday,
    QuickAddKeywords.weekdayName(DayOfWeek.FRIDAY) to R.string.quick_add_keyword_friday,
    QuickAddKeywords.weekdayName(DayOfWeek.SATURDAY) to R.string.quick_add_keyword_saturday,
    QuickAddKeywords.weekdayName(DayOfWeek.SUNDAY) to R.string.quick_add_keyword_sunday,
    QuickAddKeywords.DAYS to R.string.quick_add_keyword_days,
    QuickAddKeywords.WEEKS to R.string.quick_add_keyword_weeks,
    QuickAddKeywords.MONTHS to R.string.quick_add_keyword_months,
)
