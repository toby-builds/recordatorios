package de.jeanlucmakiola.floret.handover

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class HandoverFormatTest {

    private val format = HandoverFormat("app-handover", version = 2)

    @Test
    fun `round trips the settings and the widgets' typed values`() {
        val handover = Handover(
            settings = """{"format":"app-settings"}""",
            widgets = listOf(
                WidgetPreset("agenda", mapOf("cfg_range" to 7, "cfg_since" to 1_700_000_000_000L, "cfg_ids" to setOf("1", "2"))),
                WidgetPreset("month", mapOf("cfg_alpha" to 0.5f, "cfg_dark" to true, "cfg_name" to "Work")),
            ),
        )

        assertThat(format.decode(format.encode(handover))).isEqualTo(handover)
    }

    @Test
    fun `rejects another format, a newer version, and no settings`() {
        assertThat(format.decode("""{"format":"other","version":1,"settings":""}""")).isNull()
        assertThat(format.decode("""{"format":"app-handover","version":3,"settings":""}""")).isNull()
        assertThat(format.decode("""{"format":"app-handover","version":0,"settings":""}""")).isNull()
        assertThat(format.decode("""{"format":"app-handover","version":"1","settings":""}""")).isNull()
        assertThat(format.decode("""{"format":"app-handover","version":1}""")).isNull()
        assertThat(format.decode("not json")).isNull()
    }

    @Test
    fun `reads an older version and drops unreadable widgets`() {
        val text = """
            {"format":"app-handover","version":1,"settings":"s","widgets":[
              {"kind":"agenda","values":{"cfg_range":{"type":"int","value":3}}},
              {"values":{}},
              "junk"
            ]}
        """

        assertThat(format.decode(text)).isEqualTo(Handover("s", listOf(WidgetPreset("agenda", mapOf("cfg_range" to 3)))))
    }

    @Test
    fun `stored presets round trip, and none store as null`() {
        val presets = listOf(WidgetPreset("agenda", mapOf("cfg_range" to 3)))

        assertThat(decodeWidgetPresets(encodeWidgetPresets(presets))).isEqualTo(presets)
        assertThat(encodeWidgetPresets(emptyList())).isNull()
        assertThat(decodeWidgetPresets(null)).isEmpty()
        assertThat(decodeWidgetPresets("{broken")).isEmpty()
    }

    @Test
    fun `reads what Calendula 2_28 writes`() {
        val calendula = HandoverFormat("calendula-handover")
        val text = """{"format":"calendula-handover","version":1,"settings":"{}","widgets":""" +
            """[{"kind":"MonthWidget","values":{"cfg_week_start":{"type":"string","value":"MONDAY"}}}]}"""

        assertThat(calendula.decode(text)).isEqualTo(
            Handover("{}", listOf(WidgetPreset("MonthWidget", mapOf("cfg_week_start" to "MONDAY")))),
        )
    }
}
