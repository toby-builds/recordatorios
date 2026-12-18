package de.jeanlucmakiola.floret.backup

import androidx.datastore.preferences.core.mutablePreferencesOf
import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.floret.prefs.booleanPref
import de.jeanlucmakiola.floret.prefs.floatPref
import de.jeanlucmakiola.floret.prefs.get
import de.jeanlucmakiola.floret.prefs.intPref
import de.jeanlucmakiola.floret.prefs.longPref
import de.jeanlucmakiola.floret.prefs.nullableStringPref
import de.jeanlucmakiola.floret.prefs.set
import de.jeanlucmakiola.floret.prefs.stringSetPref
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class PrefsSectionTest {

    private val flag = booleanPref("flag", true)
    private val count = intPref("count", 3)
    private val stamp = longPref("stamp", 0L)
    private val ratio = floatPref("ratio", 1f)
    private val label = nullableStringPref("label")
    private val tags = stringSetPref("tags")
    private val section = PrefsSection(listOf(flag, count, stamp, ratio, label, tags))

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `only set keys are exported`() {
        val prefs = mutablePreferencesOf()
        prefs[count] = 5
        prefs[label] = "hi"

        assertThat(section.export(prefs)).isEqualTo(json("""{"count":5,"label":"hi"}"""))
    }

    @Test
    fun `every kind round-trips`() {
        val source = mutablePreferencesOf()
        source[flag] = false
        source[count] = 9
        source[stamp] = 1L shl 40
        source[ratio] = 0.5f
        source[label] = "x"
        source[tags] = setOf("a", "b")

        val target = mutablePreferencesOf()
        section.apply(target, section.read(section.export(source)))

        assertThat(target).isEqualTo(source)
    }

    @Test
    fun `apply removes the section's keys the file does not carry`() {
        val target = mutablePreferencesOf()
        target[count] = 9
        target[flag] = false

        section.apply(target, section.read(json("""{"flag":true}""")))

        assertThat(target[flag]).isTrue()
        assertThat(target[count]).isEqualTo(3)
        assertThat(target.asMap()).hasSize(1)
    }

    @Test
    fun `keys outside the section are left alone`() {
        val other = intPref("other", 0)
        val target = mutablePreferencesOf()
        target[other] = 4

        section.apply(target, emptyMap())

        assertThat(target[other]).isEqualTo(4)
    }

    @Test
    fun `unknown names and nulls are ignored`() {
        val values = section.read(json("""{"future":1,"label":null,"count":2}"""))

        assertThat(values).containsExactly(count, 2)
    }

    @Test
    fun `a value of the wrong type rejects the section`() {
        listOf(
            """{"count":"2"}""",
            """{"count":2.5}""",
            """{"count":4000000000}""",
            """{"flag":1}""",
            """{"label":3}""",
            """{"tags":"a"}""",
            """{"tags":[1]}""",
        ).forEach { text ->
            assertThrows<InvalidBackupException>(text) { section.read(json(text)) }
        }
    }

    @Test
    fun `a non-finite float is left out and a wrong kind refused`() {
        assertThat(section.encode(mapOf(ratio to Float.NaN))).isEqualTo(json("{}"))
        assertThrows<IllegalArgumentException> { section.encode(mapOf(count to "2")) }
    }

    @Test
    fun `duplicate names are refused`() {
        assertThrows<IllegalArgumentException> { PrefsSection(listOf(count, intPref("count", 1))) }
    }
}
