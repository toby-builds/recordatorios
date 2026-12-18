package de.jeanlucmakiola.floret.android

import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class LauncherAliasesTest {

    private enum class Alias { A, B, C }

    @Test
    fun `never toggled resolves to the default`() {
        val states = Alias.entries.associateWith { COMPONENT_ENABLED_STATE_DEFAULT }
        assertThat(activeLauncherAlias(states, Alias.A)).isEqualTo(Alias.A)
    }

    @Test
    fun `an enabled non-default alias wins`() {
        val states = mapOf(
            Alias.A to COMPONENT_ENABLED_STATE_DISABLED,
            Alias.B to COMPONENT_ENABLED_STATE_DEFAULT,
            Alias.C to COMPONENT_ENABLED_STATE_ENABLED,
        )
        assertThat(activeLauncherAlias(states, Alias.A)).isEqualTo(Alias.C)
    }

    @Test
    fun `switched back to the default resolves to it`() {
        val states = mapOf(
            Alias.A to COMPONENT_ENABLED_STATE_ENABLED,
            Alias.B to COMPONENT_ENABLED_STATE_DISABLED,
            Alias.C to COMPONENT_ENABLED_STATE_DISABLED,
        )
        assertThat(activeLauncherAlias(states, Alias.A)).isEqualTo(Alias.A)
    }

    @Test
    fun `write plan enables the target before disabling the rest`() {
        val plan = launcherAliasWritePlan(Alias.B, Alias.entries)
        assertThat(plan).containsExactly(
            AliasStateChange(Alias.B, true),
            AliasStateChange(Alias.A, false),
            AliasStateChange(Alias.C, false),
        ).inOrder()
    }

    @Test
    fun `every target leaves exactly one alias enabled`() {
        for (target in Alias.entries) {
            val plan = launcherAliasWritePlan(target, Alias.entries)
            assertThat(plan.filter { it.enabled }.map { it.alias }).containsExactly(target)
            assertThat(plan.map { it.alias }).containsExactlyElementsIn(Alias.entries)
        }
    }
}
