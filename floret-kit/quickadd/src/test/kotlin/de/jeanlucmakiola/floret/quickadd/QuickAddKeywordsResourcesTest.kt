package de.jeanlucmakiola.floret.quickadd

import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The `@date` words as the module's string resources give them. */
class QuickAddKeywordsResourcesTest {

    private val strings: Map<String, String> = run {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/values/strings.xml")).getElementsByTagName("string")
        (0 until nodes.length).associate { i ->
            val node = nodes.item(i)
            node.attributes.getNamedItem("name").nodeValue to node.textContent
        }
    }

    @Test
    fun `the resources are the built-in English words`() {
        assertWithMessage("missing").that(QuickAddKeywords.RESOURCE_NAMES.filterNot { it in strings }).isEmpty()
        assertWithMessage("words").that(QuickAddKeywords.fromTranslations(strings::get)).isEqualTo(QuickAddKeywords.English)
    }

    @Test
    fun `every word has its resource`() {
        assertWithMessage("mapped").that(KEYWORD_RESOURCES.keys).containsExactlyElementsIn(QuickAddKeywords.RESOURCE_NAMES)
    }
}
