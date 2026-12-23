package de.jeanlucmakiola.floret.quickadd

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * The words the `@date` syntax understands, each lowercase. A word may be in
 * several languages at once (see [plus]), but must not stand for two things.
 */
data class QuickAddKeywords(
    val today: Set<String>,
    val tomorrow: Set<String>,
    val nextWeek: Set<String>,
    val weekdays: Map<DayOfWeek, Set<String>>,
    val days: Set<String>,
    val weeks: Set<String>,
    val months: Set<String>,
) {
    /** These words and [other]'s together. */
    operator fun plus(other: QuickAddKeywords) = QuickAddKeywords(
        today = today + other.today,
        tomorrow = tomorrow + other.tomorrow,
        nextWeek = nextWeek + other.nextWeek,
        weekdays = DayOfWeek.entries.associateWith { weekdays[it].orEmpty() + other.weekdays[it].orEmpty() },
        days = days + other.days,
        weeks = weeks + other.weeks,
        months = months + other.months,
    )

    /** The date words by what they mean, for telling whether one means two things. */
    val dateWords: Map<String, Set<String>>
        get() = buildMap {
            put("today", today)
            put("tomorrow", tomorrow)
            put("nextweek", nextWeek)
            DayOfWeek.entries.forEach { put(it.name, weekdays[it].orEmpty()) }
        }

    /** The unit letters of a relative date by unit. */
    val unitWords: Map<String, Set<String>> get() = mapOf("days" to days, "weeks" to weeks, "months" to months)

    /** Words standing for more than one thing, among the date words and among the units. */
    fun collisions(): Set<String> = listOf(dateWords, unitWords).flatMapTo(HashSet()) { groups ->
        groups.values.flatMap { it }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    }

    companion object {
        val English = QuickAddKeywords(
            today = setOf("today"),
            tomorrow = setOf("tomorrow"),
            nextWeek = setOf("nextweek"),
            weekdays = mapOf(
                DayOfWeek.MONDAY to setOf("monday", "mon"),
                DayOfWeek.TUESDAY to setOf("tuesday", "tue"),
                DayOfWeek.WEDNESDAY to setOf("wednesday", "wed"),
                DayOfWeek.THURSDAY to setOf("thursday", "thu"),
                DayOfWeek.FRIDAY to setOf("friday", "fri"),
                DayOfWeek.SATURDAY to setOf("saturday", "sat"),
                DayOfWeek.SUNDAY to setOf("sunday", "sun"),
            ),
            days = setOf("d"),
            weeks = setOf("w"),
            months = setOf("m"),
        )

        /** The words of a comma-separated list, as a translation gives them; one with a space can't be typed in a token. */
        fun words(list: String): Set<String> =
            list.split(',').map { it.trim().lowercase(Locale.ROOT) }.filterTo(LinkedHashSet()) { it.isNotEmpty() && it.none(Char::isWhitespace) }

        const val TODAY = "quick_add_keyword_today"
        const val TOMORROW = "quick_add_keyword_tomorrow"
        const val NEXT_WEEK = "quick_add_keyword_next_week"
        const val DAYS = "quick_add_keyword_days"
        const val WEEKS = "quick_add_keyword_weeks"
        const val MONTHS = "quick_add_keyword_months"

        /** The string resource translating [day]'s words. */
        fun weekdayName(day: DayOfWeek) = "quick_add_keyword_${day.name.lowercase(Locale.ROOT)}"

        /** The string resources translating the words, by name; each holds a comma-separated list. */
        val RESOURCE_NAMES: List<String> = listOf(TODAY, TOMORROW, NEXT_WEEK) + DayOfWeek.entries.map(::weekdayName) + listOf(DAYS, WEEKS, MONTHS)

        /** The words the string resources hold, [get] reading one by name; one it lacks has none. */
        fun fromTranslations(get: (String) -> String?): QuickAddKeywords {
            fun of(name: String) = get(name)?.let(::words).orEmpty()
            return QuickAddKeywords(
                today = of(TODAY),
                tomorrow = of(TOMORROW),
                nextWeek = of(NEXT_WEEK),
                weekdays = DayOfWeek.entries.associateWith { of(weekdayName(it)) },
                days = of(DAYS),
                weeks = of(WEEKS),
                months = of(MONTHS),
            )
        }
    }
}

/**
 * How a locale writes a day and month: `20.11.`, `11/20`, with the year after
 * them or, where [yearFirst], before them (`26-12-01`).
 */
data class ShortDateFormat(val dayFirst: Boolean, val separator: Char, val yearFirst: Boolean = false) {
    companion object {
        private const val SEPARATORS = "./-"

        /** The short form [locale]'s own short date pattern uses. */
        fun of(locale: Locale): ShortDateFormat {
            val pattern = runCatching {
                DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale)
            }.getOrDefault("M/d/yy")
            val day = pattern.indexOf('d')
            val month = pattern.indexOf('M')
            if (day < 0 || month < 0) return ShortDateFormat(dayFirst = false, separator = '/')
            val first = minOf(day, month)
            val separator = pattern.drop(first).firstOrNull { it in SEPARATORS } ?: '/'
            val year = pattern.indexOf('y')
            return ShortDateFormat(dayFirst = day < month, separator = separator, yearFirst = year in 0 until first)
        }
    }
}

/** A list a `+list` token can name, by its [name]. */
interface QuickAddList {
    val name: String
}

/** What quick-add reads its input against: [today] and [now], where weeks start, the words and the short date form. */
data class QuickAddContext<out L : QuickAddList>(
    val today: LocalDate,
    val weekStart: DayOfWeek,
    val keywords: QuickAddKeywords = QuickAddKeywords.English,
    val shortDate: ShortDateFormat = ShortDateFormat(dayFirst = false, separator = '/'),
    /** The lists a `+list` can name: the ones a task can be added to. */
    val lists: List<L> = emptyList(),
    /** The time now, which tells whether a lone `@time` is today's or tomorrow's. */
    val now: LocalTime = LocalTime.MIDNIGHT,
)

/**
 * A day, at [time] or all day when it has none. [endTime] is set by a range
 * (`@14-15`), which an event reads as its end; a task takes [time] alone.
 */
data class QuickDue(val date: LocalDate, val time: LocalTime? = null, val endTime: LocalTime? = null)

/** A recognised token, from [start] up to [end] (exclusive) of the input. */
data class QuickToken(val start: Int, val end: Int, val kind: Kind) {
    enum class Kind { DATE, LIST }
}

/** What quick-add made of an input: the [title] without its tokens, and what they set. */
data class QuickAddParse<out L : QuickAddList>(
    val title: String,
    val due: QuickDue? = null,
    val list: L? = null,
    val tokens: List<QuickToken> = emptyList(),
)

/**
 * The `@date` and `+list` syntax of the quick-add bar.
 *
 * A token starts a word: at the start of the input or after whitespace, so
 * `bob@example.com` and `C++` stay text. It runs to the next whitespace. The
 * last date and the last list are taken; an earlier one, or one that names
 * nothing, stays in the title as typed.
 *
 * `@date[@time]`, or `@time` alone for today at that time (tomorrow once it has
 * passed). A token is read as a date first, and as a lone time only when it is
 * none: `@20.11.` is a day, `@20` is 20:00, `@3d` three days. A time may be a
 * range, `@14-15`, `@fri@9:30-11`, `@9am-2pm`: its end is [QuickDue.endTime],
 * and where the locale writes dates with `-` a range that is also a date is the
 * date. The date is one of:
 * - `today`, `tomorrow`, `nextweek` (the first day of next week);
 * - a weekday, `fri` or `friday`: the next one, a week ahead on that day itself;
 * - `3d`, `2w`, `1m`: that many days, weeks or months ahead (up to 999);
 * - `2026-11-20`, or the locale's short form, `20.11.`, `20.11`, `20.11.26`,
 *   `20.11.2026` (`11/20`, `11/20/26`, `26-11-20`…): without a year, a day already past is next year's.
 *
 * Words come from [QuickAddKeywords], in any case. The time is `9`, `14:30`, `14h30`, `9am`,
 * `2:30pm`; with one that doesn't read the whole token stays text.
 *
 * `+list` names a list the task can be added to, ignoring case:
 * - `+"Shared household"`: exactly that name, spaces and all;
 * - `+Errands`: the list of that name, also with its spaces left out
 *   (`+sharedhousehold`), or else the one list whose name, spaces left out, starts with
 *   it (`+shared`), given at least two letters.
 *
 * Two lists of that name, or several starting with it, name none.
 */
object QuickAddSyntax {

    fun <L : QuickAddList> parse(input: String, context: QuickAddContext<L>): QuickAddParse<L> {
        var due: Pair<QuickDue, QuickToken>? = null
        var list: Pair<L, QuickToken>? = null
        var i = 0
        while (i < input.length) {
            if (input[i].isWhitespace()) {
                i++
                continue
            }
            val start = i
            var end = wordEnd(input, start)
            if (input[start] == '+') {
                val quoted = quotedList(input, start, context.lists)
                if (quoted != null) {
                    end = quoted.second
                    list = quoted.first to QuickToken(start, end, QuickToken.Kind.LIST)
                } else {
                    listNamed(input.substring(start + 1, end), context.lists)?.let {
                        list = it to QuickToken(start, end, QuickToken.Kind.LIST)
                    }
                }
            } else if (input[start] == '@') {
                parseDue(input.substring(start + 1, end), context)?.let {
                    due = it to QuickToken(start, end, QuickToken.Kind.DATE)
                }
            }
            i = end
        }
        val tokens = listOfNotNull(due?.second, list?.second).sortedBy { it.start }
        return QuickAddParse(title = stripped(input, tokens), due = due?.first, list = list?.first, tokens = tokens)
    }

    private fun wordEnd(input: String, from: Int): Int {
        var end = from
        while (end < input.length && !input[end].isWhitespace()) end++
        return end
    }

    /** `+"name"` at [start]: the list and where the token ends, when the quotes close a name that is a list's. */
    private fun <L : QuickAddList> quotedList(input: String, start: Int, lists: List<L>): Pair<L, Int>? {
        if (input.getOrNull(start + 1) != '"') return null
        val close = input.indexOf('"', start + 2)
        if (close < 0) return null
        val end = close + 1
        if (end < input.length && !input[end].isWhitespace()) return null
        val name = input.substring(start + 2, close).trim().lowercase(Locale.ROOT)
        if (name.isEmpty()) return null
        val found = lists.filter { it.name.trim().lowercase(Locale.ROOT) == name }
        return found.singleOrNull()?.let { it to end }
    }

    /** The list [word] names, by the rules of `+list`; `null` for none, or for more than one. */
    fun <L : QuickAddList> listNamed(word: String, lists: List<L>): L? {
        val key = word.lowercase(Locale.ROOT)
        if (key.isEmpty()) return null
        val exact = lists.filter { it.name.trim().lowercase(Locale.ROOT) == key || compact(it.name) == key }
        if (exact.isNotEmpty()) return exact.singleOrNull()
        if (key.length < MIN_PREFIX) return null
        return lists.filter { compact(it.name).startsWith(key) }.singleOrNull()
    }

    /** The fewest letters that name a list by the start of its name. */
    private const val MIN_PREFIX = 2

    private fun compact(name: String) = name.filterNot(Char::isWhitespace).lowercase(Locale.ROOT)

    /** The due [token] (what follows the `@`) stands for, or `null` when it reads as none. */
    fun parseDue(token: String, context: QuickAddContext<*>): QuickDue? {
        val at = token.indexOf('@')
        if (at < 0) {
            parseDate(token.lowercase(Locale.ROOT), context)?.let { return QuickDue(it) }
            val (time, end) = parseTimeRange(token) ?: return null
            val day = if (time.isAfter(context.now)) context.today else context.today.plusDays(1)
            return QuickDue(day, time, end)
        }
        val (time, end) = parseTimeRange(token.substring(at + 1)) ?: return null
        val date = parseDate(token.substring(0, at).lowercase(Locale.ROOT), context) ?: return null
        return QuickDue(date, time, end)
    }

    /** A time, or a range of two (`14-15`, `9:30-11`, `9am-2pm`); `null` for anything else. */
    fun parseTimeRange(text: String): Pair<LocalTime, LocalTime?>? {
        parseTime(text)?.let { return it to null }
        val dash = text.indexOf('-')
        if (dash <= 0) return null
        val start = parseTime(text.substring(0, dash)) ?: return null
        val end = parseTime(text.substring(dash + 1)) ?: return null
        return start to end
    }

    private val RELATIVE = Regex("""(\d{1,3})(\p{L}+)""")
    private val ISO = Regex("""(\d{4})-(\d{2})-(\d{2})""")

    private fun parseDate(word: String, context: QuickAddContext<*>): LocalDate? {
        if (word.isEmpty()) return null
        val k = context.keywords
        val today = context.today
        when (word) {
            in k.today -> return today
            in k.tomorrow -> return today.plusDays(1)
            in k.nextWeek -> return today.with(TemporalAdjusters.previousOrSame(context.weekStart)).plusWeeks(1)
        }
        k.weekdays.entries.firstOrNull { word in it.value }?.let { return today.with(TemporalAdjusters.next(it.key)) }
        RELATIVE.matchEntire(word)?.let { m ->
            val n = m.groupValues[1].toLong()
            val unit = m.groupValues[2]
            return when (unit) {
                in k.days -> today.plusDays(n)
                in k.weeks -> today.plusWeeks(n)
                in k.months -> today.plusMonths(n)
                else -> null
            }
        }
        ISO.matchEntire(word)?.let { m ->
            return dateOf(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        }
        return shortDate(word, context)
    }

    private fun shortDate(word: String, context: QuickAddContext<*>): LocalDate? {
        val format = context.shortDate
        val sep = Regex.escape(format.separator.toString())
        val pattern = if (format.yearFirst) {
            """(?:(\d{2}|\d{4})$sep)?(\d{1,2})$sep(\d{1,2})$sep?"""
        } else {
            """(\d{1,2})$sep(\d{1,2})(?:$sep(?:(\d{2}|\d{4}))?)?"""
        }
        val groups = Regex(pattern).matchEntire(word)?.groupValues ?: return null
        val (first, second, yearText) = if (format.yearFirst) listOf(groups[2], groups[3], groups[1]) else groups.drop(1)
        val day = (if (format.dayFirst) first else second).toInt()
        val month = (if (format.dayFirst) second else first).toInt()
        if (yearText.isNotEmpty()) {
            val year = yearText.toInt().let { if (yearText.length == 2) 2000 + it else it }
            return dateOf(year, month, day)
        }
        val today = context.today
        val thisYear = dateOf(today.year, month, day)
        if (thisYear != null && !thisYear.isBefore(today)) return thisYear
        return dateOf(today.year + 1, month, day)
    }

    private fun dateOf(year: Int, month: Int, day: Int): LocalDate? =
        try {
            LocalDate.of(year, month, day)
        } catch (_: DateTimeException) {
            null
        }

    private val TIME = Regex("""(\d{1,2})(?:[:h](\d{2}))?(am|pm)?""")

    /** `9`, `14:30`, `14h30`, `9am`, `2:30pm`; `null` for anything else. */
    fun parseTime(text: String): LocalTime? {
        val match = TIME.matchEntire(text.lowercase(Locale.ROOT)) ?: return null
        val (hourText, minuteText, half) = match.destructured
        var hour = hourText.toInt()
        val minute = minuteText.ifEmpty { "0" }.toInt()
        if (minute > 59) return null
        when (half) {
            "" -> if (hour > 23) return null
            else -> {
                if (hour !in 1..12) return null
                hour = hour % 12 + if (half == "pm") 12 else 0
            }
        }
        return LocalTime.of(hour, minute)
    }

    /** [input] without [tokens], the gaps they leave closed up. */
    private fun stripped(input: String, tokens: List<QuickToken>): String {
        if (tokens.isEmpty()) return input.trim()
        val parts = ArrayList<String>(tokens.size + 1)
        var last = 0
        tokens.sortedBy { it.start }.forEach { token ->
            parts += input.substring(last, token.start)
            last = token.end
        }
        parts += input.substring(last)
        return parts.map(String::trim).filter(String::isNotEmpty).joinToString(" ")
    }
}
