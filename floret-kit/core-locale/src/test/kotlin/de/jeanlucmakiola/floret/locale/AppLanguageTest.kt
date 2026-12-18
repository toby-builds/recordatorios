package de.jeanlucmakiola.floret.locale

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AppLanguageTest {

    @Test
    fun `autonym is the language's own name`() {
        assertThat(AppLanguage.displayName("en")).isEqualTo("English")
        assertThat(AppLanguage.displayName("de")).isEqualTo("Deutsch")
    }

    @Test
    fun `autonym is capitalised per the language's own rules`() {
        // French autonyms are lower-case in CLDR ("français"); the picker shows
        // them title-cased so each language reads as a proper name.
        assertThat(AppLanguage.displayName("fr")).isEqualTo("Français")
    }

    private val supported = listOf("en", "ar", "de", "es", "fr", "it", "pl", "pt-BR", "zh-CN")

    @Test
    fun `a script the platform filled in still resolves to the shipped tag`() {
        // The per-app-language store re-parses "zh-CN" through ICU likely
        // subtags and hands it back as "zh-Hans-CN"; the picker only has
        // "zh-CN" to offer, so without this the selected row loses its mark.
        assertThat(AppLanguage.resolveTag("zh-Hans-CN", supported)).isEqualTo("zh-CN")
    }

    @Test
    fun `tags that round-trip unchanged are returned as they are`() {
        assertThat(AppLanguage.resolveTag("pt-BR", supported)).isEqualTo("pt-BR")
        assertThat(AppLanguage.resolveTag("de", supported)).isEqualTo("de")
    }

    @Test
    fun `a region the app does not distinguish falls back to the language`() {
        assertThat(AppLanguage.resolveTag("en-US", supported)).isEqualTo("en")
    }

    @Test
    fun `an exact match wins over a looser one`() {
        // "pt" and "pt-BR" both name Portuguese; the regional entry must not
        // swallow the plain one just by being listed first.
        val both = listOf("pt-BR", "pt")
        assertThat(AppLanguage.resolveTag("pt", both)).isEqualTo("pt")
        assertThat(AppLanguage.resolveTag("pt-BR", both)).isEqualTo("pt-BR")
    }

    @Test
    fun `an unshipped language is left alone`() {
        assertThat(AppLanguage.resolveTag("ja", supported)).isEqualTo("ja")
    }

    @Test
    fun `following the system stays null`() {
        assertThat(AppLanguage.resolveTag(null, supported)).isNull()
    }
}
