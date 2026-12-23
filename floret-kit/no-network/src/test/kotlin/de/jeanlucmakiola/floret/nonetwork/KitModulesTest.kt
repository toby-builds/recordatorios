package de.jeanlucmakiola.floret.nonetwork

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test
import java.io.File

/** Keeps [FLORET_NETWORK_MODULES] true for this checkout of the kit. */
class KitModulesTest {

    private val kit = File("..").canonicalFile

    private val modules = (kit.listFiles().orEmpty().toList() + File(kit, "floret-core").listFiles().orEmpty())
        .filter { File(it, "src/main").isDirectory && it.name != "no-network" }
        .map { it.name }
        .toSet()

    @Test
    fun `only the network modules have network code`() {
        assertThat(modules).containsAtLeastElementsIn(FLORET_NETWORK_MODULES)
        assertNoNetworkCode(floretKitSources(kit, modules - FLORET_NETWORK_MODULES), apis = FLORET_NETWORK_APIS)
    }

    @Test
    fun `every network module has network code`() {
        FLORET_NETWORK_MODULES.forEach { module ->
            assertWithMessage(module).that(findNetworkCode(floretKitSources(kit, listOf(module)))).isNotEmpty()
        }
    }
}
