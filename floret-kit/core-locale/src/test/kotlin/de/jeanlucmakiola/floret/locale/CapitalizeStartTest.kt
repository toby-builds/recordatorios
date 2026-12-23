package de.jeanlucmakiola.floret.locale

import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.jupiter.api.Test

class CapitalizeStartTest {

    @Test
    fun `lower-case month name gets a capital`() {
        assertThat("novembre 2026".capitalizeStart(Locale.FRENCH)).isEqualTo("Novembre 2026")
    }

    @Test
    fun `already capitalised and non-letter starts are unchanged`() {
        assertThat("November".capitalizeStart(Locale.ENGLISH)).isEqualTo("November")
        assertThat("2026年11月".capitalizeStart(Locale.JAPANESE)).isEqualTo("2026年11月")
        assertThat("".capitalizeStart(Locale.ENGLISH)).isEmpty()
    }

    @Test
    fun `uses the locale's casing rules`() {
        assertThat("istanbul".capitalizeStart(Locale.forLanguageTag("tr"))).isEqualTo("İstanbul")
    }
}
