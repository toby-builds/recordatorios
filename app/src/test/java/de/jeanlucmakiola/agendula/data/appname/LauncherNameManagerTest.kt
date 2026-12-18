package de.jeanlucmakiola.agendula.data.appname

import android.content.pm.PackageManager
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class LauncherNameManagerTest {

    @Test
    fun `an enabled Tasks alias reads as Tasks`() {
        assertThat(launcherNameFor(PackageManager.COMPONENT_ENABLED_STATE_ENABLED)).isEqualTo(LauncherName.TASKS)
    }

    @Test
    fun `a default or disabled Tasks alias reads as Agendula`() {
        assertThat(launcherNameFor(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)).isEqualTo(LauncherName.AGENDULA)
        assertThat(launcherNameFor(PackageManager.COMPONENT_ENABLED_STATE_DISABLED)).isEqualTo(LauncherName.AGENDULA)
    }

    @Test
    fun `switching always enables the target before disabling the other`() {
        assertThat(aliasWritePlan(LauncherName.TASKS)).containsExactly(
            AliasStateChange(LauncherAlias.TASKS, enabled = true),
            AliasStateChange(LauncherAlias.DEFAULT, enabled = false),
        ).inOrder()
        assertThat(aliasWritePlan(LauncherName.AGENDULA)).containsExactly(
            AliasStateChange(LauncherAlias.DEFAULT, enabled = true),
            AliasStateChange(LauncherAlias.TASKS, enabled = false),
        ).inOrder()
    }
}
