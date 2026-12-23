package de.jeanlucmakiola.floret.android

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class LauncherAliasesTest {

    private enum class Alias { A, B, C }

    private val aliases = object : LauncherAliasSet<Alias> {
        override val default = Alias.A
        override fun className(entry: Alias) = "${entry.name}Alias"
        override fun entryOf(className: String) = Alias.entries.firstOrNull { className(it) == className }
    }

    @Test
    fun `nothing enabled resolves to the default`() {
        assertThat(aliases.shownBy(emptyList())).isEqualTo(Alias.A)
    }

    @Test
    fun `an enabled non-default alias wins over the default`() {
        assertThat(aliases.shownBy(listOf("AAlias", "CAlias"))).isEqualTo(Alias.C)
    }

    @Test
    fun `unknown aliases are ignored`() {
        assertThat(aliases.shownBy(listOf("Gone", "AAlias"))).isEqualTo(Alias.A)
    }

    @Test
    fun `precedence decides between several enabled`() {
        val bFirst = object : LauncherAliasSet<Alias> by aliases {
            override fun precedence(entry: Alias) = if (entry == Alias.B) 0 else 1
        }
        assertThat(bFirst.shownBy(listOf("CAlias", "BAlias"))).isEqualTo(Alias.B)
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
