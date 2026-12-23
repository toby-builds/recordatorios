package de.jeanlucmakiola.floret.backup

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class ValueMapTest {

    @Test
    fun `every supported type keeps its type`() {
        val values = mapOf(
            "s" to "text",
            "b" to true,
            "i" to 7,
            "l" to 5_000_000_000L,
            "f" to 1.5f,
            "d" to 2.25,
            "set" to setOf("a", "b"),
        )

        val decoded = decodeValueMap(Json.parseToJsonElement(encodeValueMap(values).toString()))

        assertThat(decoded).isEqualTo(values)
        assertThat(decoded["l"]).isInstanceOf(Long::class.javaObjectType)
        assertThat(decoded["f"]).isInstanceOf(Float::class.javaObjectType)
    }

    @Test
    fun `unsupported values are left out`() {
        val encoded = encodeValueMap(mapOf("list" to listOf(1), "nan" to Float.NaN, "inf" to Double.POSITIVE_INFINITY, "ok" to 1))

        assertThat(encoded.keys).containsExactly("ok")
        assertThat(Json.parseToJsonElement(encoded.toString())).isEqualTo(encoded)
    }

    @Test
    fun `malformed entries are dropped, the rest is kept`() {
        val json = Json.parseToJsonElement(
            """
            {
              "ok": {"type": "int", "value": 3},
              "quoted": {"type": "int", "value": "3"},
              "notString": {"type": "string", "value": 3},
              "unknown": {"type": "uri", "value": "x"},
              "bare": 3,
              "noValue": {"type": "long"},
              "mixedSet": {"type": "strings", "value": ["a", 1]}
            }
            """,
        )

        assertThat(decodeValueMap(json)).containsExactly("ok", 3, "mixedSet", setOf("a"))
    }

    @Test
    fun `not an object reads as empty`() {
        assertThat(decodeValueMap(null)).isEmpty()
        assertThat(decodeValueMap(Json.parseToJsonElement("[1]"))).isEmpty()
    }
}
