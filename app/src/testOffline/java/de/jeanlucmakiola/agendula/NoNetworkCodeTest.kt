package de.jeanlucmakiola.agendula

import de.jeanlucmakiola.floret.nonetwork.assertNoNetworkCode
import de.jeanlucmakiola.floret.nonetwork.floretKitSources
import org.junit.jupiter.api.Test
import java.io.File

/** The offline edition ships no network code, neither its own nor the kit's (#39). */
class NoNetworkCodeTest {

    private val kitDir = File("../floret-kit")

    @Test
    fun `offline sources use no network API`() {
        assertNoNetworkCode(listOf(File("src/main"), File("src/offline")))
    }

    @Test
    fun `kit modules the offline edition ships use no network API`() {
        assertNoNetworkCode(floretKitSources(kitDir, OFFLINE_KIT_MODULES))
    }

    private companion object {
        val OFFLINE_KIT_MODULES = listOf(
            "core-time", "core-reminders", "core-locale", "core-crash", "core-prefs",
            "core-android", "ical", "identity", "components", "glance", "quickadd",
        )
    }
}
