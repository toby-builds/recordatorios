package de.jeanlucmakiola.floret.ical.ics

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/**
 * Every rejection here is one sabre answers with a 415, which retrying cannot
 * fix: the same bytes would go out on every sync.
 */
class VTodoResourceTest {

    @Nested
    inner class Rejection {

        @Test fun `an ordinary task passes`() {
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                SUMMARY:Buy milk
                END:VTODO
            """))).isNull()
        }

        @Test fun `DUE before DTSTART is refused`() {
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                DTSTART:20260301T100000Z
                DUE:20260301T090000Z
                END:VTODO
            """))).contains("DUE precedes DTSTART")
        }

        @Test fun `equal DUE and DTSTART is allowed`() {
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                DTSTART:20260301T100000Z
                DUE:20260301T100000Z
                END:VTODO
            """))).isNull()
        }

        @Test fun `a value-type mismatch is refused`() {
            // Reachable: set an all-day due date on a task that already has a timed
            // start.
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                DTSTART:20260301T100000Z
                DUE;VALUE=DATE:20260302
                END:VTODO
            """))).contains("disagree on value type")
        }

        @Test fun `two DATE values are not a mismatch`() {
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                DTSTART;VALUE=DATE:20260301
                DUE;VALUE=DATE:20260302
                END:VTODO
            """))).isNull()
        }

        @Test fun `METHOD makes it a scheduling message`() {
            assertThat(reject("""
                BEGIN:VCALENDAR
                VERSION:2.0
                METHOD:REQUEST
                BEGIN:VTODO
                UID:a
                END:VTODO
                END:VCALENDAR
            """)).contains("METHOD")
        }

        @Test fun `DUE with DURATION is refused`() {
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                DTSTART:20260301T100000Z
                DUE:20260301T110000Z
                DURATION:PT1H
                END:VTODO
            """))).contains("DUE and DURATION")
        }

        @Test fun `two UIDs in one resource are refused`() {
            // RFC 4791 §4.1 — this is the constraint that makes forking a conflicting
            // edit into the same resource impossible.
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                END:VTODO
                BEGIN:VTODO
                UID:b
                END:VTODO
            """))).contains("different UIDs")
        }

        @Test fun `overrides sharing a UID are fine`() {
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                RRULE:FREQ=DAILY
                END:VTODO
                BEGIN:VTODO
                UID:a
                RECURRENCE-ID:20260302T090000Z
                END:VTODO
            """))).isNull()
        }

        @Test fun `a mixed component type is refused`() {
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                END:VTODO
                BEGIN:VEVENT
                UID:a
                END:VEVENT
            """))).contains("VEVENT")
        }

        @Test fun `a VTIMEZONE alongside the task is not foreign`() {
            assertThat(reject(vcalendar("""
                BEGIN:VTIMEZONE
                TZID:Europe/Berlin
                END:VTIMEZONE
                BEGIN:VTODO
                UID:a
                END:VTODO
            """))).isNull()
        }

        @Test fun `a missing UID is refused`() {
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                SUMMARY:no identity
                END:VTODO
            """))).contains("no UID")
        }

        @Test fun `an implicit DATE does not falsely disagree`() {
            // Two value-type tests that disagree block a legitimate PUT: the mapper
            // reads a bare eight-digit value as a DATE, and so must this.
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                DTSTART:20260301
                DUE;VALUE=DATE:20260302
                END:VTODO
            """))).isNull()
        }

        @Test fun `an end-relative reminder with nothing to anchor it is refused`() {
            // Reachable from the UI: clear the due date on a task that has an
            // end-relative reminder.
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                BEGIN:VALARM
                TRIGGER;RELATED=END:-PT15M
                END:VALARM
                END:VTODO
            """))).contains("RELATED=END")
        }

        @Test fun `a TZID with no definition is refused`() {
            // A Windows zone name from another client survives in the residue, and
            // `java.time` cannot regenerate a VTIMEZONE for it.
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                DTSTART;TZID=W. Europe Standard Time:20260301T090000
                END:VTODO
            """))).contains("unknown time zone")
        }

        @Test fun `a solidus-prefixed TZID needs no local definition`() {
            // Thunderbird writes this on every zoned task. §3.2.19 exempts the
            // solidus form, and rejecting it would quarantine those tasks forever.
            assertThat(reject(vcalendar("""
                BEGIN:VTODO
                UID:a
                DTSTART;TZID=/mozilla.org/20050126_1/Europe/Berlin:20260301T090000
                END:VTODO
            """))).isNull()
        }

        @Test fun `a TZID with its definition present is fine`() {
            assertThat(reject(vcalendar("""
                BEGIN:VTIMEZONE
                TZID:Europe/Berlin
                END:VTIMEZONE
                BEGIN:VTODO
                UID:a
                DTSTART;TZID=Europe/Berlin:20260301T090000
                END:VTODO
            """))).isNull()
        }

        @Test fun `a calendar with no task is refused`() {
            assertThat(reject(vcalendar(""))).contains("no VTODO")
        }
    }

    @Nested
    inner class Wrapper {

        @Test fun `a zoned task carries the VTIMEZONE it references`() {
            val todo = todo(IcsParam("TZID", "Europe/Berlin"))

            val text = VTodoResource.write(PROD_ID, listOf(todo))

            // ⚠️ RFC 5545 §3.2.19: a TZID without a leading solidus must reference a
            // VTIMEZONE in the same object. Omitting it makes the resource malformed,
            // and `Prefer: handling=strict` turns malformed into rejected.
            assertThat(text).contains("BEGIN:VTIMEZONE")
            assertThat(text).contains("TZID:Europe/Berlin")
            // Definition before reference, for a server that parses as it streams.
            assertThat(text.indexOf("BEGIN:VTIMEZONE")).isLessThan(text.indexOf("BEGIN:VTODO"))
        }

        @Test fun `a UTC task carries no timezone at all`() {
            val text = VTodoResource.write(PROD_ID, listOf(todo()))
            assertThat(text).doesNotContain("VTIMEZONE")
        }

        @Test fun `one definition serves every task that shares a zone`() {
            val text = VTodoResource.write(
                PROD_ID,
                listOf(todo(IcsParam("TZID", "Europe/Berlin")), todo(IcsParam("TZID", "Europe/Berlin"))),
            )
            assertThat(text.split("BEGIN:VTIMEZONE")).hasSize(2)
        }

        @Test fun `the wrapper is a parseable VCALENDAR`() {
            val text = VTodoResource.write(PROD_ID, listOf(todo()))
            val parsed = VTodoResource.parse(text)

            assertThat(parsed).hasSize(1)
            assertThat(parsed.single().property("VERSION")!!.value).isEqualTo("2.0")
            assertThat(parsed.single().property("PRODID")!!.value)
                .isEqualTo(PROD_ID)
            assertThat(VTodoResource.todosIn(parsed)).hasSize(1)
        }

        @Test fun `a body that is not a calendar yields no calendars`() {
            assertThat(VTodoResource.parse("BEGIN:VCARD\r\nEND:VCARD\r\n")).isEmpty()
        }
    }

    @Nested
    inner class Problems {

        @Test
        fun `DUE before DTSTART is caught here, not as a 415 from sabre`() {
            val problems = VTodoResource.problems(
                vtodo("DTSTART:20260910T100000Z", "DUE:20260901T100000Z"),
            )
            assertThat(problems).contains("DUE precedes DTSTART")
        }

        @Test
        fun `DTSTART and DUE must agree on value type`() {
            val problems = VTodoResource.problems(
                vtodo("DTSTART;VALUE=DATE:20260901", "DUE:20260910T100000Z"),
            )
            assertThat(problems).contains("DTSTART and DUE disagree on value type")
        }

        @Test
        fun `an end-relative alarm with no DUE is invalid, and reachable from the UI`() {
            // Clearing the due date on a task that has an end-relative reminder is
            // an ordinary UI action that produces a permanently rejected resource.
            val withAlarm = IcsComponentParser.parse(
                """
                BEGIN:VTODO
                UID:t-1
                SUMMARY:x
                BEGIN:VALARM
                ACTION:DISPLAY
                TRIGGER;RELATED=END:-PT15M
                END:VALARM
                END:VTODO
                """.trimIndent(),
            )
            assertThat(VTodoResource.problems(withAlarm))
                .contains("TRIGGER;RELATED=END with neither DUE nor DTSTART+DURATION")
        }

        @Test
        fun `METHOD is rejected, because sabre answers 415 for it`() {
            assertThat(VTodoResource.problems(vtodo("METHOD:REQUEST")))
                .contains("METHOD is not allowed on a stored resource")
        }

        @Test
        fun `an implicit DATE is recognised as one, so value types do not falsely disagree`() {
            // A bare 8-digit value with no T is a DATE whether or not VALUE=DATE
            // says so. Two different date tests would block a legitimate PUT.
            assertThat(
                VTodoResource.problems(vtodo("DTSTART:20260101", "DUE;VALUE=DATE:20260102")),
            ).isEmpty()
        }

        @Test
        fun `a well-formed task has no problems`() {
            assertThat(
                VTodoResource.problems(vtodo("DTSTART:20260901T100000Z", "DUE:20260910T100000Z")),
            ).isEmpty()
        }
    }

    private fun reject(text: String): String? =
        VTodoResource.rejection(IcsComponentParser.parse(crlf(text)))

    private fun vcalendar(body: String) =
        "BEGIN:VCALENDAR\nVERSION:2.0\n$body\nEND:VCALENDAR"

    /** Indentation-insensitive, so the fixtures can be written inline. */
    private fun crlf(text: String) = text.lines()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\r\n") + "\r\n"

    private fun vtodo(vararg lines: String): IcsComponent =
        IcsComponentParser.parse((listOf("BEGIN:VTODO", "UID:t-1") + lines + "END:VTODO").joinToString("\r\n"))

    private fun todo(vararg params: IcsParam) = IcsComponent(
        name = "VTODO",
        properties = listOf(
            IcsProperty("UID", emptyList(), "a"),
            IcsProperty("DTSTART", params.toList(), "20260301T090000"),
        ),
        components = emptyList(),
    )

    private companion object {
        const val PROD_ID = "-//Floret//Test//EN"
    }
}
