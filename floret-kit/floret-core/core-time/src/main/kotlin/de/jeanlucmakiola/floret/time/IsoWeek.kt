package de.jeanlucmakiola.floret.time

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields

/**
 * ISO-8601 week-of-week-based-year (1..53) for [this] date: weeks start on
 * Monday and week 1 is the one containing the year's first Thursday. This is the
 * calendar-week number shown in week/month grids.
 *
 * Centralised here so every surface agrees on one scheme — "week number" has
 * several incompatible definitions (ISO vs. locale-first-day vs. US), and the
 * ISO year a date belongs to can differ from its calendar year around New Year
 * (e.g. 2018-12-31 is week 1 of 2019; 2021-01-01 is week 53 of 2020).
 */
fun LocalDate.isoWeekNumber(): Int = get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)

/**
 * Week number for a 7-day grid row whose first day is [this] date, numbered by
 * [fields] (ISO by default, or a locale's `WeekFields.of(locale)`), with any first
 * day of week. The row takes the week of its day in the middle of a [fields]
 * week (Thursday for ISO, Wednesday for a Sunday-first locale), so a
 * Sunday-first row holding 1 January is week 1 under ISO, not the previous
 * year's last week. Only meaningful on a row's first day.
 */
fun LocalDate.rowWeekNumber(fields: WeekFields = WeekFields.ISO): Int =
    with(TemporalAdjusters.nextOrSame(fields.firstDayOfWeek.plus(3))).get(fields.weekOfWeekBasedYear())
