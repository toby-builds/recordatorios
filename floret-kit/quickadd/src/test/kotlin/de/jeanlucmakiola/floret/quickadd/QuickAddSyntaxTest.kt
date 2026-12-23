package de.jeanlucmakiola.floret.quickadd

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

class QuickAddSyntaxTest {

    // A Friday.
    private val today = LocalDate.of(2026, 11, 27)

    private data class TestList(val id: Long, override val name: String) : QuickAddList

    private fun list(id: Long, name: String) = TestList(id, name)

    private val work = list(1, "Work")
    private val errands = list(2, "Errands")
    private val household = list(3, "Shared household")
    private val shopping = list(4, "Shopping")
    private val workshop = list(5, "Workshop")
    private val lists = listOf(work, errands, household, shopping, workshop)

    private val german = ShortDateFormat(dayFirst = true, separator = '.')
    private val us = ShortDateFormat(dayFirst = false, separator = '/')

    private fun parse(
        input: String,
        on: LocalDate = today,
        weekStart: DayOfWeek = DayOfWeek.MONDAY,
        shortDate: ShortDateFormat = german,
        keywords: QuickAddKeywords = QuickAddKeywords.English,
        lists: List<TestList> = this.lists,
        now: LocalTime = LocalTime.of(10, 0),
    ) = QuickAddSyntax.parse(input, QuickAddContext(on, weekStart, keywords, shortDate, lists, now))

    private fun due(input: String, on: LocalDate = today, shortDate: ShortDateFormat = german) = parse(input, on, shortDate = shortDate).due

    @Test
    fun `plain text is the title, trimmed`() {
        val result = parse("  Buy milk ")
        assertThat(result).isEqualTo(QuickAddParse<TestList>(title = "Buy milk"))
    }

    @Test
    fun `a date token is taken out of the title and marked`() {
        val result = parse("Call bob @tomorrow")
        assertThat(result.title).isEqualTo("Call bob")
        assertThat(result.due).isEqualTo(QuickDue(today.plusDays(1)))
        assertThat(result.tokens).containsExactly(QuickToken(9, 18, QuickToken.Kind.DATE))
    }

    @Test
    fun `tokens only start a word`() {
        assertThat(parse("Mail bob@example.com").due).isNull()
        assertThat(parse("Mail bob@example.com").title).isEqualTo("Mail bob@example.com")
        assertThat(parse("x@today").due).isNull()
        assertThat(parse("(@today)").due).isNull()
        assertThat(parse("Read C++ book").list).isNull()
        assertThat(parse("a+Work").list).isNull()
        assertThat(parse("Tab\t@today").due).isEqualTo(QuickDue(today))
    }

    @Test
    fun `a lone trigger stays text`() {
        assertThat(parse("@").tokens).isEmpty()
        assertThat(parse("+").tokens).isEmpty()
        assertThat(parse("a @ b + c").title).isEqualTo("a @ b + c")
    }

    @Test
    fun `the gap a token leaves closes up, wherever it is`() {
        assertThat(parse("Buy milk @today please").title).isEqualTo("Buy milk please")
        assertThat(parse("@today Buy milk").title).isEqualTo("Buy milk")
        assertThat(parse("Buy milk   @today").title).isEqualTo("Buy milk")
        assertThat(parse("@today +work").title).isEmpty()
    }

    @Test
    fun `the last date and the last list are taken, earlier ones stay text`() {
        val result = parse("a @today b @tomorrow +work c +errands")
        assertThat(result.due).isEqualTo(QuickDue(today.plusDays(1)))
        assertThat(result.list).isEqualTo(errands)
        assertThat(result.title).isEqualTo("a @today b +work c")
        assertThat(result.tokens).containsExactly(
            QuickToken(11, 20, QuickToken.Kind.DATE),
            QuickToken(29, 37, QuickToken.Kind.LIST),
        ).inOrder()
    }

    @Test
    fun `a later token that reads as nothing leaves the earlier one taken`() {
        val result = parse("a @tomorrow +work b @someday +garden")
        assertThat(result.due).isEqualTo(QuickDue(today.plusDays(1)))
        assertThat(result.list).isEqualTo(work)
        assertThat(result.title).isEqualTo("a b @someday +garden")
    }

    @Test
    fun `a token that reads as nothing stays text and doesn't stop a later one`() {
        val result = parse("a @someday @today")
        assertThat(result.due).isEqualTo(QuickDue(today))
        assertThat(result.title).isEqualTo("a @someday")
    }

    @Test
    fun `keywords ignore case`() {
        assertThat(due("@today")).isEqualTo(QuickDue(today))
        assertThat(due("@TODAY")).isEqualTo(QuickDue(today))
        assertThat(due("@Tomorrow")).isEqualTo(QuickDue(today.plusDays(1)))
    }

    @Test
    fun `next week starts on the week start`() {
        assertThat(parse("@nextweek", weekStart = DayOfWeek.MONDAY).due?.date).isEqualTo(LocalDate.of(2026, 11, 30))
        assertThat(parse("@nextweek", weekStart = DayOfWeek.SUNDAY).due?.date).isEqualTo(LocalDate.of(2026, 11, 29))
        assertThat(parse("@nextweek", weekStart = DayOfWeek.SATURDAY).due?.date).isEqualTo(LocalDate.of(2026, 11, 28))
        // On the week's first day itself, next week is a week on.
        assertThat(parse("@nextweek", on = LocalDate.of(2026, 11, 30)).due?.date).isEqualTo(LocalDate.of(2026, 12, 7))
    }

    @Test
    fun `a weekday is the next one, today's a week ahead`() {
        assertThat(due("@fri")?.date).isEqualTo(LocalDate.of(2026, 12, 4))
        assertThat(due("@friday")?.date).isEqualTo(LocalDate.of(2026, 12, 4))
        assertThat(due("@sat")?.date).isEqualTo(LocalDate.of(2026, 11, 28))
        assertThat(due("@mon")?.date).isEqualTo(LocalDate.of(2026, 11, 30))
        assertThat(due("@thursday")?.date).isEqualTo(LocalDate.of(2026, 12, 3))
        assertThat(due("@frid")).isNull()
    }

    @Test
    fun `relative days, weeks and months`() {
        assertThat(due("@3d")?.date).isEqualTo(LocalDate.of(2026, 11, 30))
        assertThat(due("@2w")?.date).isEqualTo(LocalDate.of(2026, 12, 11))
        assertThat(due("@1m")?.date).isEqualTo(LocalDate.of(2026, 12, 27))
        assertThat(due("@0d")?.date).isEqualTo(today)
        assertThat(due("@3D")?.date).isEqualTo(LocalDate.of(2026, 11, 30))
        assertThat(due("@1m", on = LocalDate.of(2027, 1, 31))?.date).isEqualTo(LocalDate.of(2027, 2, 28))
        assertThat(due("@3x")).isNull()
        assertThat(due("@1000d")).isNull()
        assertThat(due("@d")).isNull()
    }

    @Test
    fun `an ISO date is taken as it is, past or not`() {
        assertThat(due("@2026-11-20")?.date).isEqualTo(LocalDate.of(2026, 11, 20))
        assertThat(due("@2027-01-05")?.date).isEqualTo(LocalDate.of(2027, 1, 5))
        assertThat(due("@2026-02-30")).isNull()
        assertThat(due("@2026-1-5")).isNull()
    }

    @Test
    fun `the locale's short form, a past day rolling over to next year`() {
        assertThat(due("@28.11.")?.date).isEqualTo(LocalDate.of(2026, 11, 28))
        assertThat(due("@28.11")?.date).isEqualTo(LocalDate.of(2026, 11, 28))
        assertThat(due("@27.11.")?.date).isEqualTo(today)
        assertThat(due("@20.11.")?.date).isEqualTo(LocalDate.of(2027, 11, 20))
        assertThat(due("@1.1.")?.date).isEqualTo(LocalDate.of(2027, 1, 1))
        assertThat(due("@20.11.26")?.date).isEqualTo(LocalDate.of(2026, 11, 20))
        assertThat(due("@20.11.2028")?.date).isEqualTo(LocalDate.of(2028, 11, 20))
        assertThat(due("@31.2.")).isNull()
        assertThat(due("@20.13.")).isNull()
        // The other order's separator isn't this locale's.
        assertThat(due("@11/20")).isNull()
    }

    @Test
    fun `month first where the locale writes it so`() {
        assertThat(due("@11/20", shortDate = us)?.date).isEqualTo(LocalDate.of(2027, 11, 20))
        assertThat(due("@12/1", shortDate = us)?.date).isEqualTo(LocalDate.of(2026, 12, 1))
        assertThat(due("@12/1/", shortDate = us)?.date).isEqualTo(LocalDate.of(2026, 12, 1))
        assertThat(due("@12/1/27", shortDate = us)?.date).isEqualTo(LocalDate.of(2027, 12, 1))
        assertThat(due("@20.11.", shortDate = us)).isNull()
    }

    @Test
    fun `the year first where the locale writes it so`() {
        val swedish = ShortDateFormat(dayFirst = false, separator = '-', yearFirst = true)
        assertThat(due("@12-01", shortDate = swedish)?.date).isEqualTo(LocalDate.of(2026, 12, 1))
        assertThat(due("@11-20", shortDate = swedish)?.date).isEqualTo(LocalDate.of(2027, 11, 20))
        assertThat(due("@26-12-01", shortDate = swedish)?.date).isEqualTo(LocalDate.of(2026, 12, 1))
        assertThat(due("@2027-1-5", shortDate = swedish)?.date).isEqualTo(LocalDate.of(2027, 1, 5))
        assertThat(ShortDateFormat.of(Locale.forLanguageTag("sv-SE"))).isEqualTo(swedish)
    }

    @Test
    fun `dates across the year's end and a leap day`() {
        val newYearsEve = LocalDate.of(2026, 12, 31)
        assertThat(due("@tomorrow", on = newYearsEve)?.date).isEqualTo(LocalDate.of(2027, 1, 1))
        assertThat(due("@1.1.", on = newYearsEve)?.date).isEqualTo(LocalDate.of(2027, 1, 1))
        assertThat(due("@31.12.", on = newYearsEve)?.date).isEqualTo(newYearsEve)
        assertThat(due("@fri", on = newYearsEve)?.date).isEqualTo(LocalDate.of(2027, 1, 1))
        assertThat(due("@29.2.", on = LocalDate.of(2027, 3, 1))?.date).isEqualTo(LocalDate.of(2028, 2, 29))
        assertThat(due("@29.2.", on = LocalDate.of(2028, 1, 10))?.date).isEqualTo(LocalDate.of(2028, 2, 29))
        // Next year has no such day.
        assertThat(due("@29.2.")).isNull()
    }

    @Test
    fun `a time after a second at, in 24 or 12 hours`() {
        assertThat(due("@tomorrow@9")).isEqualTo(QuickDue(today.plusDays(1), LocalTime.of(9, 0)))
        assertThat(due("@fri@14:30")).isEqualTo(QuickDue(LocalDate.of(2026, 12, 4), LocalTime.of(14, 30)))
        assertThat(due("@3d@2pm")).isEqualTo(QuickDue(LocalDate.of(2026, 11, 30), LocalTime.of(14, 0)))
        assertThat(due("@today@2:30PM")?.time).isEqualTo(LocalTime.of(14, 30))
        assertThat(due("@today@9am")?.time).isEqualTo(LocalTime.of(9, 0))
        assertThat(due("@today@12am")?.time).isEqualTo(LocalTime.MIDNIGHT)
        assertThat(due("@today@12pm")?.time).isEqualTo(LocalTime.NOON)
        assertThat(due("@today@0")?.time).isEqualTo(LocalTime.MIDNIGHT)
        assertThat(due("@today@23:59")?.time).isEqualTo(LocalTime.of(23, 59))
        assertThat(due("@today@14h30")?.time).isEqualTo(LocalTime.of(14, 30))
        assertThat(due("@today@09:05")?.time).isEqualTo(LocalTime.of(9, 5))
        assertThat(due("@2026-12-24@18")).isEqualTo(QuickDue(LocalDate.of(2026, 12, 24), LocalTime.of(18, 0)))
        assertThat(due("@24.12.@18")).isEqualTo(QuickDue(LocalDate.of(2026, 12, 24), LocalTime.of(18, 0)))
    }

    @Test
    fun `a time that doesn't read leaves the whole token as text`() {
        listOf("@today@24", "@today@13pm", "@today@0am", "@today@9:60", "@today@", "@today@9:5", "@today@noon", "@today@9@10")
            .forEach { token ->
                val result = parse("Ring $token")
                assertThat(result.due).isNull()
                assertThat(result.title).isEqualTo("Ring $token")
            }
    }

    @Test
    fun `a time alone is today's, or tomorrow's once it has passed`() {
        // It is 10:00.
        assertThat(due("@14:30")).isEqualTo(QuickDue(today, LocalTime.of(14, 30)))
        assertThat(due("@9pm")).isEqualTo(QuickDue(today, LocalTime.of(21, 0)))
        assertThat(due("@20")).isEqualTo(QuickDue(today, LocalTime.of(20, 0)))
        assertThat(due("@9")).isEqualTo(QuickDue(today.plusDays(1), LocalTime.of(9, 0)))
        assertThat(due("@10")).isEqualTo(QuickDue(today.plusDays(1), LocalTime.of(10, 0)))
        assertThat(due("@10:01")).isEqualTo(QuickDue(today, LocalTime.of(10, 1)))
        assertThat(parse("@0", on = LocalDate.of(2026, 12, 31)).due).isEqualTo(QuickDue(LocalDate.of(2027, 1, 1), LocalTime.MIDNIGHT))
        assertThat(parse("Ring @14:30").title).isEqualTo("Ring")
    }

    @Test
    fun `a date reads before a lone time`() {
        // Day and month in the locale's form, not 20 o'clock with a dot.
        assertThat(due("@20.11")).isEqualTo(QuickDue(LocalDate.of(2027, 11, 20)))
        assertThat(due("@12/1", shortDate = us)).isEqualTo(QuickDue(LocalDate.of(2026, 12, 1)))
        assertThat(due("@3d")).isEqualTo(QuickDue(LocalDate.of(2026, 11, 30)))
        assertThat(due("@1m")).isEqualTo(QuickDue(LocalDate.of(2026, 12, 27)))
        // Neither a date nor a time.
        assertThat(due("@14.30")).isNull()
        assertThat(due("@25")).isNull()
        assertThat(due("@2026")).isNull()
    }

    @Test
    fun `a list by its name, ignoring case`() {
        assertThat(parse("Stamps +errands").list).isEqualTo(errands)
        assertThat(parse("Stamps +ERRANDS").list).isEqualTo(errands)
        assertThat(parse("Stamps +Errands").title).isEqualTo("Stamps")
        assertThat(parse("Stamps +Errands").tokens).containsExactly(QuickToken(7, 15, QuickToken.Kind.LIST))
    }

    @Test
    fun `an exact name wins over a longer one starting with it`() {
        assertThat(parse("+work").list).isEqualTo(work)
        assertThat(parse("+works").list).isEqualTo(workshop)
    }

    @Test
    fun `a unique start of a name names the list, spaces left out`() {
        assertThat(parse("+err").list).isEqualTo(errands)
        assertThat(parse("+shared").list).isEqualTo(household)
        assertThat(parse("+sharedhou").list).isEqualTo(household)
        assertThat(parse("+sharedhousehold").list).isEqualTo(household)
        assertThat(parse("+shop").list).isEqualTo(shopping)
    }

    @Test
    fun `a start of one letter names nothing, a one-letter name does`() {
        assertThat(parse("+e").list).isNull()
        assertThat(parse("+er").list).isEqualTo(errands)
        val x = list(9, "X")
        assertThat(parse("+x", lists = lists + x).list).isEqualTo(x)
        assertThat(parse("+X", lists = listOf(x, list(10, "Xmas"))).list).isEqualTo(x)
    }

    @Test
    fun `a start several names share, or no name, stays text`() {
        assertThat(parse("+sh").list).isNull()
        assertThat(parse("+wor").list).isNull()
        assertThat(parse("+garden").list).isNull()
        assertThat(parse("Call +garden").title).isEqualTo("Call +garden")
    }

    @Test
    fun `a name two lists have names neither`() {
        val twins = listOf(list(10, "Inbox"), list(11, "inbox"))
        assertThat(parse("+inbox", lists = twins).list).isNull()
        assertThat(parse("+\"Inbox\"", lists = twins).list).isNull()
    }

    @Test
    fun `a quoted name with spaces, exactly`() {
        val result = parse("Fix tap +\"shared household\" @tomorrow")
        assertThat(result.list).isEqualTo(household)
        assertThat(result.title).isEqualTo("Fix tap")
        assertThat(result.tokens.first()).isEqualTo(QuickToken(8, 27, QuickToken.Kind.LIST))
        assertThat(result.due?.date).isEqualTo(today.plusDays(1))
        assertThat(parse("+\" Shared household \"").list).isEqualTo(household)
    }

    @Test
    fun `a quoted name that isn't a whole list name, or isn't closed, stays text`() {
        assertThat(parse("+\"Shared\" x").list).isNull()
        assertThat(parse("+\"Shared household x").list).isNull()
        assertThat(parse("+\"Shared household\"x").list).isNull()
        assertThat(parse("+\"\"").list).isNull()
    }

    @Test
    fun `only the lists given can be named`() {
        assertThat(parse("+work", lists = listOf(errands)).list).isNull()
    }

    @Test
    fun `date, time and list together`() {
        val result = parse("Call supplier @fri@14 +Errands")
        assertThat(result.title).isEqualTo("Call supplier")
        assertThat(result.due).isEqualTo(QuickDue(LocalDate.of(2026, 12, 4), LocalTime.of(14, 0)))
        assertThat(result.list).isEqualTo(errands)
        assertThat(result.tokens.map { it.kind }).containsExactly(QuickToken.Kind.DATE, QuickToken.Kind.LIST).inOrder()
    }

    @Test
    fun `translated words work beside the English ones`() {
        val german = QuickAddKeywords.English + QuickAddKeywords.fromTranslations { name ->
            mapOf(
                QuickAddKeywords.TOMORROW to "morgen",
                QuickAddKeywords.weekdayName(DayOfWeek.FRIDAY) to "freitag, fr",
                QuickAddKeywords.DAYS to "t",
            )[name]
        }
        assertThat(parse("@morgen", keywords = german).due?.date).isEqualTo(today.plusDays(1))
        assertThat(parse("@Fr", keywords = german).due?.date).isEqualTo(LocalDate.of(2026, 12, 4))
        assertThat(parse("@freitag", keywords = german).due?.date).isEqualTo(LocalDate.of(2026, 12, 4))
        assertThat(parse("@3t", keywords = german).due?.date).isEqualTo(LocalDate.of(2026, 11, 30))
        assertThat(parse("@tomorrow", keywords = german).due?.date).isEqualTo(today.plusDays(1))
        assertThat(parse("@3d", keywords = german).due?.date).isEqualTo(LocalDate.of(2026, 11, 30))
    }

    @Test
    fun `a translation's words drop empty entries and ones with spaces`() {
        assertThat(QuickAddKeywords.words(" Morgen , ,next week,x ")).containsExactly("morgen", "x").inOrder()
    }

    @Test
    fun `the short form follows the locale's own pattern`() {
        assertThat(ShortDateFormat.of(Locale.GERMANY)).isEqualTo(ShortDateFormat(dayFirst = true, separator = '.'))
        assertThat(ShortDateFormat.of(Locale.US)).isEqualTo(ShortDateFormat(dayFirst = false, separator = '/'))
        assertThat(ShortDateFormat.of(Locale.UK)).isEqualTo(ShortDateFormat(dayFirst = true, separator = '/'))
        assertThat(ShortDateFormat.of(Locale.forLanguageTag("nl-NL"))).isEqualTo(ShortDateFormat(dayFirst = true, separator = '-'))
        assertThat(ShortDateFormat.of(Locale.JAPAN).dayFirst).isFalse()
        assertThat(ShortDateFormat.of(Locale.forLanguageTag("ar")).separator).isAnyOf('/', '.', '-')
    }

    @Test
    fun `English names nothing twice`() {
        assertThat(QuickAddKeywords.English.collisions()).isEmpty()
    }

    @Test
    fun `a word standing for two things is a collision`() {
        val clash = QuickAddKeywords.English + QuickAddKeywords.fromTranslations { name ->
            mapOf(QuickAddKeywords.TODAY to "mon", QuickAddKeywords.WEEKS to "m")[name]
        }
        assertThat(clash.collisions()).containsExactly("mon", "m")
    }

    @Test
    fun `a time range sets the end`() {
        assertThat(due("Meet @14-15")).isEqualTo(QuickDue(today, LocalTime.of(14, 0), LocalTime.of(15, 0)))
        assertThat(due("Meet @fri@9:30-11")).isEqualTo(QuickDue(today.plusDays(7), LocalTime.of(9, 30), LocalTime.of(11, 0)))
        // 9:00 has passed at 10:00, so tomorrow.
        assertThat(due("Meet @9am-2pm")).isEqualTo(QuickDue(today.plusDays(1), LocalTime.of(9, 0), LocalTime.of(14, 0)))
    }

    @Test
    fun `a range that is also a date is the date`() {
        val dashed = ShortDateFormat(dayFirst = true, separator = '-')
        assertThat(due("Trip @12-11", shortDate = dashed)?.time).isNull()
        assertThat(due("Meet @14-15", shortDate = dashed)?.endTime).isEqualTo(LocalTime.of(15, 0))
    }

    @Test
    fun `half a range stays text`() {
        assertThat(due("Meet @14-")).isNull()
        assertThat(due("Meet @14-xx")).isNull()
    }
}
