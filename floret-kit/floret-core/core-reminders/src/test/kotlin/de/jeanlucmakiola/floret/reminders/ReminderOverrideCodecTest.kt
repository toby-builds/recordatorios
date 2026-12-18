package de.jeanlucmakiola.floret.reminders

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ReminderOverrideCodecTest {

    private val codec = ReminderOverrideCodec.DEFAULT

    @Test
    fun `round-trips ids, multi-value minutes and explicit none`() {
        val map = mapOf(12L to listOf(30, 60), 7L to emptyList(), 3L to listOf(0))
        assertThat(codec.parse(codec.serialize(map))).isEqualTo(map)
    }

    @Test
    fun `null or blank parses to empty`() {
        assertThat(codec.parse(null)).isEmpty()
        assertThat(codec.parse("")).isEmpty()
        assertThat(codec.parse("   ")).isEmpty()
    }

    @Test
    fun `empty map serializes to empty string`() {
        assertThat(codec.serialize(emptyMap())).isEmpty()
    }

    @Test
    fun `none token decodes to an empty-list value`() {
        assertThat(codec.parse("7:none")).isEqualTo(mapOf(7L to emptyList<Int>()))
    }

    @Test
    fun `a legacy single value round-trips byte-identically`() {
        // Pre-multi-reminders each target stored one value ("30"); it must still
        // parse to a one-element list and serialise back with no list separator.
        assertThat(codec.parse("12:30")).isEqualTo(mapOf(12L to listOf(30)))
        assertThat(codec.serialize(mapOf(12L to listOf(30)))).isEqualTo("12:30")
    }

    @Test
    fun `garbage entries are dropped, none is kept, valid ones kept`() {
        // 9:notnum parses to no valid minutes → dropped (inherit), not read as none.
        assertThat(codec.parse("12:30,60;garbage;x:5;9:notnum;7:none;4:10"))
            .isEqualTo(mapOf(12L to listOf(30, 60), 7L to emptyList(), 4L to listOf(10)))
    }

    @Test
    fun `a custom dialect keeps a separate on-disk format`() {
        // Calendula's dialect: id=minutes entries.
        val calendula = ReminderOverrideCodec(entrySep = ";", keyValueSep = "=", listSep = ",", noneToken = "none")
        val map = mapOf(12L to listOf(30, 60), 7L to emptyList())
        val stored = calendula.serialize(map)

        assertThat(stored).contains("12=30,60")
        assertThat(stored).contains("7=none")
        assertThat(calendula.parse(stored)).isEqualTo(map)
        // The Agendula dialect cannot read Calendula's bytes — the formats are distinct.
        assertThat(codec.parse(stored)).isEmpty()
    }

    @Test
    fun `tolerates spaces around ids and the none token`() {
        val codec = ReminderOverrideCodec()
        assertThat(codec.parse("12: 30 ; 7: none")).isEqualTo(mapOf(12L to listOf(30), 7L to emptyList()))
        assertThat(codec.parseLeads(" 7 :none")).isEqualTo(mapOf(7L to emptyList<ReminderLead>()))
    }
}
