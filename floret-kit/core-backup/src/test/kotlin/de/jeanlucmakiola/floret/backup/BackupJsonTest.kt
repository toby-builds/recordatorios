package de.jeanlucmakiola.floret.backup

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class BackupJsonTest {

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun `absent and null read as null`() {
        val obj = json("""{"a":null}""")

        assertThat(obj.optString("a")).isNull()
        assertThat(obj.optInt("b")).isNull()
        assertThat(obj.optIntList("a")).isNull()
    }

    @Test
    fun `present values read with their type`() {
        val obj = json("""{"s":"x","b":true,"i":4,"l":5000000000,"list":[1,2],"strs":["a","b"],"objs":[{}]}""")

        assertThat(obj.requireString("s")).isEqualTo("x")
        assertThat(obj.optBoolean("b")).isTrue()
        assertThat(obj.optInt("i")).isEqualTo(4)
        assertThat(obj.optLong("l")).isEqualTo(5_000_000_000)
        assertThat(obj.optIntList("list")).containsExactly(1, 2).inOrder()
        assertThat(obj.optStringList("strs")).containsExactly("a", "b").inOrder()
        assertThat(obj.optObjectList("objs")).hasSize(1)
    }

    @Test
    fun `a wrong type is rejected`() {
        val obj = json("""{"s":1,"b":"true","i":"4","list":[1,"2"],"strs":["a",1],"objs":[1]}""")

        assertThrows<InvalidBackupException> { obj.optString("s") }
        assertThrows<InvalidBackupException> { obj.optBoolean("b") }
        assertThrows<InvalidBackupException> { obj.optInt("i") }
        assertThrows<InvalidBackupException> { obj.optIntList("list") }
        assertThrows<InvalidBackupException> { obj.optStringList("strs") }
        assertThrows<InvalidBackupException> { obj.optObjectList("objs") }
        assertThrows<InvalidBackupException> { obj.requireString("missing") }
    }
}
