package de.jeanlucmakiola.agendula.ui.quickadd

import com.google.common.truth.Truth.assertWithMessage
import de.jeanlucmakiola.floret.quickadd.QuickAddKeywords
import org.junit.jupiter.api.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The `@date` words as the string resources give them, in English and in every translation. */
class QuickAddKeywordsResourcesTest {

    private val res = File("src/main/res")

    private fun strings(file: File): Map<String, String> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
        return (0 until nodes.length).associate { i ->
            val node = nodes.item(i)
            node.attributes.getNamedItem("name").nodeValue to node.textContent.replace("\\'", "'").replace("\\\"", "\"")
        }
    }

    private val base = strings(File(res, "values/strings.xml"))

    @Test
    fun `the English resources are the built-in words`() {
        assertWithMessage("values/strings.xml").that(QuickAddKeywords.RESOURCE_NAMES.filterNot { it in base }).isEmpty()
        assertWithMessage("values/strings.xml").that(QuickAddKeywords.fromTranslations(base::get)).isEqualTo(QuickAddKeywords.English)
    }

    @Test
    fun `no translation makes a word stand for two things, English ones included`() {
        val translations = res.listFiles { dir -> dir.isDirectory && dir.name.startsWith("values-") }.orEmpty()
            .map { File(it, "strings.xml") }
            .filter { it.exists() }
        assertWithMessage("translations found").that(translations).isNotEmpty()
        translations.forEach { file ->
            val translated = strings(file)
            if (QuickAddKeywords.RESOURCE_NAMES.none { it in translated }) return@forEach
            // A word left untranslated is the English one at runtime.
            val keywords = QuickAddKeywords.English + QuickAddKeywords.fromTranslations { translated[it] ?: base[it] }
            assertWithMessage("${file.parentFile.name}: words standing for two things").that(keywords.collisions()).isEmpty()
        }
    }
}
