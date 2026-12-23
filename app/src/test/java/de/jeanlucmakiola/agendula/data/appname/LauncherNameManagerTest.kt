package de.jeanlucmakiola.agendula.data.appname

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.floret.android.shownBy
import org.junit.jupiter.api.Test

class LauncherNameManagerTest {

    @Test
    fun `every name maps to its manifest alias and back`() {
        for (name in LauncherName.entries) {
            assertThat(LauncherNameAliases.entryOf(LauncherNameAliases.className(name))).isEqualTo(name)
        }
        assertThat(LauncherNameAliases.defaultClassName).isEqualTo("DefaultNameAlias")
    }

    @Test
    fun `an enabled Tasks alias reads as Tasks, also mid-switch`() {
        assertThat(LauncherNameAliases.shownBy(listOf("TasksNameAlias"))).isEqualTo(LauncherName.TASKS)
        assertThat(LauncherNameAliases.shownBy(listOf("DefaultNameAlias", "TasksNameAlias")))
            .isEqualTo(LauncherName.TASKS)
    }

    @Test
    fun `no known alias reads as Agendula`() {
        assertThat(LauncherNameAliases.shownBy(listOf("DefaultNameAlias"))).isEqualTo(LauncherName.AGENDULA)
        assertThat(LauncherNameAliases.shownBy(emptyList())).isEqualTo(LauncherName.AGENDULA)
    }
}
