package de.jeanlucmakiola.floret.ical.ics

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class IcsComponentWriterTest {

    @Test
    fun `a line is folded at 75 octets, not 75 characters`() {
        // Each 'ä' is two octets, so 40 of them is 80 — over the limit at 40
        // characters, which a character-counting folder would let through.
        val property = IcsProperty("SUMMARY", value = "ä".repeat(40))
        val folded = foldLine(IcsComponentWriter.render(property))

        assertThat(folded).contains("\r\n ")
        folded.split("\r\n").forEach {
            assertThat(it.toByteArray(Charsets.UTF_8).size).isAtMost(75)
        }
    }

    @Test
    fun `folding never splits a multi-byte character`() {
        val value = "🌱".repeat(30)
        val folded = foldLine("SUMMARY:$value")
        val unfolded = unfoldLines(folded + "\r\n").single()
        assertThat(unfolded).isEqualTo("SUMMARY:$value")
    }

    @Test
    fun `a parameter value is quoted only when the grammar forces it`() {
        assertThat(IcsComponentWriter.render(IcsProperty("X", listOf(IcsParam("P", "plain")), "v")))
            .isEqualTo("X;P=plain:v")
        assertThat(IcsComponentWriter.render(IcsProperty("X", listOf(IcsParam("P", "a:b")), "v")))
            .isEqualTo("""X;P="a:b":v""")
        assertThat(IcsComponentWriter.render(IcsProperty("X", listOf(IcsParam("P", "a,b")), "v")))
            .isEqualTo("""X;P="a,b":v""")
    }

    @Test
    fun `an embedded double quote survives when the value need not be quoted`() {
        // The parser only unquotes a matched leading/trailing pair, so stripping
        // unconditionally would lose two characters from a value it never quoted.
        assertThat(IcsComponentWriter.render(IcsProperty("X", listOf(IcsParam("P", """a"b""")), "v")))
            .isEqualTo("""X;P=a"b:v""")
    }

    @Test
    fun `an embedded double quote is dropped only when quoting is forced`() {
        assertThat(IcsComponentWriter.render(IcsProperty("X", listOf(IcsParam("P", """a"b,c""")), "v")))
            .isEqualTo("""X;P="ab,c":v""")
    }

    @Test
    fun `components round-trip through serialise and parse`() {
        val original = IcsComponent(
            name = "VTODO",
            properties = listOf(IcsProperty("UID", value = "x")),
            components = listOf(
                IcsComponent("VALARM", listOf(IcsProperty("ACTION", value = "DISPLAY"))),
            ),
        )
        assertThat(IcsComponentParser.parse(IcsComponentWriter.write(original))).isEqualTo(original)
    }
}
