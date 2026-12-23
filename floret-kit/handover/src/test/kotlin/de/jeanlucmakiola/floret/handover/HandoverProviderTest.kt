package de.jeanlucmakiola.floret.handover

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import java.io.FileNotFoundException

class HandoverProviderTest {

    private val sibling = "com.example.app.offline"

    @Test
    fun `the sibling may read the settings`() {
        assertDoesNotThrow { HandoverProvider.checkRequest("r", listOf("settings"), sibling, sibling) }
    }

    @Test
    fun `any other caller is refused`() {
        assertThrows<SecurityException> { HandoverProvider.checkRequest("r", listOf("settings"), "com.other", sibling) }
        assertThrows<SecurityException> { HandoverProvider.checkRequest("r", listOf("settings"), null, sibling) }
    }

    @Test
    fun `only a read of the settings path is served`() {
        assertThrows<FileNotFoundException> { HandoverProvider.checkRequest("w", listOf("settings"), sibling, sibling) }
        assertThrows<FileNotFoundException> { HandoverProvider.checkRequest("r", listOf("other"), sibling, sibling) }
        assertThrows<FileNotFoundException> {
            HandoverProvider.checkRequest("r", listOf("settings", "x"), sibling, sibling)
        }
    }
}
