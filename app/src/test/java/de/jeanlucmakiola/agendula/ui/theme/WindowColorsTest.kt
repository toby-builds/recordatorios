package de.jeanlucmakiola.agendula.ui.theme

import androidx.compose.ui.graphics.toArgb
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** The launch window's colour has to be the background Compose then draws, or the splash flashes. */
class WindowColorsTest {

    private fun fallbackIn(qualifier: String): Int {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/$qualifier/colors.xml"))
        val colors = doc.getElementsByTagName("color")
        val hex = (0 until colors.length).map { colors.item(it) }
            .single { it.attributes.getNamedItem("name").nodeValue == "window_background_fallback" }
            .textContent.trim().removePrefix("#")
        return hex.toLong(16).toInt()
    }

    @Test
    fun `the window matches the fallback schemes`() {
        assertThat(fallbackIn("values")).isEqualTo(AgendulaLightFallback.background.toArgb())
        assertThat(fallbackIn("values-night")).isEqualTo(AgendulaDarkFallback.background.toArgb())
    }
}
