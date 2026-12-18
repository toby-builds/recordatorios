package de.jeanlucmakiola.floret.locale

import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A [DateTimeFormatter] for [skeleton]'s fields laid out in [locale]'s own order,
 * via Android's best-pattern matching.
 *
 * A skeleton lists the *fields* you want, not their arrangement: "dMMMy" asks for
 * day, abbreviated month and year, and the locale decides that en-US renders
 * "Jul 17, 2026" while de-DE renders "17. Juli 2026". Hand-rolled templates like
 * `"$day. $month $year"` can't do this — they bake one locale's order (and its
 * separators, and its ordinal dot) into every language the app ships.
 *
 * Drop a field to drop it from the output: "dMMM" is the same date without the
 * year, still in the locale's order. Prefer that over post-processing a longer
 * pattern, which cannot know which separators belonged to the removed field.
 *
 * Common skeletons: "LLLLy" (standalone month + year), "dMMMy" (day, month, year),
 * "EEEdMMM" (weekday too). [locale] should come from [currentLocale] in Compose,
 * so formatting follows an in-process language change.
 *
 * NB: this delegates to `android.text.format.DateFormat`, so it needs a real
 * Android runtime — under unit tests with `isReturnDefaultValues` it yields no
 * pattern. Test the skeleton *choice* in your own code; the layout itself is ICU's
 * job and is not worth mocking.
 */
fun localizedDateFormatter(locale: Locale, skeleton: String): DateTimeFormatter =
    DateTimeFormatter.ofPattern(
        android.text.format.DateFormat.getBestDateTimePattern(locale, skeleton),
        locale,
    )

/**
 * Upper-cases the first letter per [locale]'s rules, for formatted dates that open
 * a title or label. Many languages write month and day names in lower case
 * ("novembre", "lunes"), which reads wrong at the start of a heading.
 */
fun String.capitalizeStart(locale: Locale): String =
    replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
