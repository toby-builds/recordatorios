package de.jeanlucmakiola.agendula.data.reminders

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.agendula.data.prefs.ReminderDescription
import org.junit.jupiter.api.Test

class ShortDescriptionTest {

    @Test
    fun `short text is left alone`() {
        assertThat(shortDescription("Buy oat milk")).isEqualTo("Buy oat milk")
    }

    @Test
    fun `three short lines fit`() {
        assertThat(shortDescription("one\ntwo\nthree")).isEqualTo("one\ntwo\nthree")
    }

    @Test
    fun `lines past the third are cut with an ellipsis`() {
        assertThat(shortDescription("one\ntwo\nthree\nfour\nfive")).isEqualTo("one\ntwo\nthree…")
    }

    @Test
    fun `text that fits comes back unchanged, blank lines included`() {
        assertThat(shortDescription("one\n\ntwo")).isEqualTo("one\n\ntwo")
        assertThat(shortDescription("one\r\ntwo")).isEqualTo("one\r\ntwo")
    }

    @Test
    fun `a blank line counts as a row`() {
        assertThat(shortDescription("one\n\ntwo\n\nthree")).isEqualTo("one\n\ntwo…")
    }

    @Test
    fun `an ellipsis never follows a blank line`() {
        assertThat(shortDescription("one\ntwo\n\nthree")).isEqualTo("one\ntwo…")
    }

    @Test
    fun `a long paragraph is cut at a word within the line budget`() {
        val text = List(40) { "word" }.joinToString(" ")
        val short = shortDescription(text, maxLines = 3, lineChars = 40)
        assertThat(short).endsWith("word…")
        assertThat(short.length).isAtMost(3 * 40)
    }

    @Test
    fun `a wrapping line counts as the lines it takes`() {
        val long = "a".repeat(70)
        val short = shortDescription("$long\nsecond\nthird", maxLines = 3, lineChars = 40)
        assertThat(short).isEqualTo("$long\nsecond…")
    }

    @Test
    fun `a word with no break is cut hard`() {
        val short = shortDescription("x".repeat(200), maxLines = 3, lineChars = 40)
        assertThat(short).isEqualTo("x".repeat(119) + "…")
    }

    @Test
    fun `trailing punctuation gives way to the ellipsis`() {
        assertThat(shortDescription("one.\ntwo,\nthree.\nfour")).isEqualTo("one.\ntwo,\nthree…")
    }

    @Test
    fun `a line that fills the budget exactly leaves room for the ellipsis`() {
        val full = "a".repeat(120)
        val short = shortDescription("$full\nmore", maxLines = 3, lineChars = 40)
        assertThat(short).isEqualTo("a".repeat(119) + "…")
    }

    @Test
    fun `a cut never splits an emoji`() {
        val short = shortDescription("x".repeat(118) + "😀" + "y".repeat(10), maxLines = 3, lineChars = 40)
        assertThat(short).isEqualTo("x".repeat(118) + "…")
    }

    @Test
    fun `a word that ends right at the cut is kept`() {
        val short = shortDescription("aaaa bbbb cccc", maxLines = 1, lineChars = 10)
        assertThat(short).isEqualTo("aaaa bbbb…")
    }

    @Test
    fun `tabs count as word breaks`() {
        val short = shortDescription("Meeting\tagenda\tnotes", maxLines = 1, lineChars = 12)
        assertThat(short).isEqualTo("Meeting…")
    }

    @Test
    fun `no space is left before the ellipsis`() {
        assertThat(shortDescription("see list :\nmore", maxLines = 1, lineChars = 40)).isEqualTo("see list…")
    }

    @Test
    fun `wide characters take two cells`() {
        val short = shortDescription("中".repeat(30), maxLines = 1, lineChars = 20)
        assertThat(short).isEqualTo("中".repeat(9) + "…")
    }

    @Test
    fun `the setting picks what the reminder shows`() {
        val long = List(60) { "word" }.joinToString(" ")
        assertThat(reminderBody(ReminderDescription.FULL) { long }).isEqualTo(long)
        assertThat(reminderBody(ReminderDescription.SHORT) { long }).isEqualTo(shortDescription(long))
        assertThat(reminderBody(ReminderDescription.FULL) { "  " }).isNull()
    }

    @Test
    fun `hidden never converts the description`() {
        var read = false
        assertThat(reminderBody(ReminderDescription.HIDDEN) { read = true; "text" }).isNull()
        assertThat(read).isFalse()
    }

    @Test
    fun `a cut keeps a flag whole`() {
        val short = shortDescription("x".repeat(117) + "🇩🇪" + "y".repeat(10), maxLines = 3, lineChars = 40)
        assertThat(short).isEqualTo("x".repeat(117) + "🇩🇪…")
    }

    @Test
    fun `a cut keeps a skin tone with its emoji`() {
        val short = shortDescription("x".repeat(117) + "👍🏽" + "y".repeat(10), maxLines = 3, lineChars = 40)
        assertThat(short).isEqualTo("x".repeat(117) + "👍🏽…")
    }

    @Test
    fun `a cut keeps a ZWJ sequence whole`() {
        val short = shortDescription("x".repeat(117) + "👩‍💻" + "y".repeat(10), maxLines = 3, lineChars = 40)
        assertThat(short).isEqualTo("x".repeat(117) + "👩‍💻…")
    }

    @Test
    fun `a cut keeps a combining accent with its letter`() {
        val short = shortDescription("x".repeat(118) + "é" + "y".repeat(10), maxLines = 3, lineChars = 40)
        assertThat(short).isEqualTo("x".repeat(118) + "é…")
    }

    @Test
    fun `marks take no cells`() {
        assertThat(displayWidth("مَرْحَبًا")).isEqualTo(5)
        assertThat(displayWidth("é")).isEqualTo(1)
    }

    @Test
    fun `CJK punctuation is wide`() {
        assertThat(displayWidth("。、")).isEqualTo(4)
    }

    @Test
    fun `each emoji takes two cells, however many code points it has`() {
        assertThat(displayWidth("✅")).isEqualTo(2)
        assertThat(displayWidth("🇩🇪")).isEqualTo(2)
        assertThat(displayWidth("👍🏽")).isEqualTo(2)
        assertThat(displayWidth("👨‍👩‍👧‍👦")).isEqualTo(2)
    }

    @Test
    fun `line length follows the text width and size`() {
        assertThat(notificationLineChars(textWidthPx = 296f, textSizePx = 14f)).isEqualTo(40)
        assertThat(notificationLineChars(textWidthPx = 296f * 2.625f, textSizePx = 14f * 2.625f)).isEqualTo(40)
        assertThat(notificationLineChars(textWidthPx = 296f, textSizePx = 14f * 1.3f)).isEqualTo(31)
        assertThat(notificationLineChars(textWidthPx = 0f, textSizePx = 14f)).isEqualTo(NOTIFICATION_LINE_CHARS)
    }
}
