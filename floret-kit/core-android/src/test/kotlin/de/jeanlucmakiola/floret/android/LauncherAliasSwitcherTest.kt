package de.jeanlucmakiola.floret.android

import android.content.Intent
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class LauncherAliasSwitcherTest {

    /** A name, shown with a fixed icon or one with the day of month. */
    private data class Entry(val name: String, val dated: Boolean = false)

    private val plain = Entry("Default")
    private val tasks = Entry("Tasks")
    private val datedTasks = Entry("Tasks", dated = true)

    private var day = 1

    /** Computed: a dated entry's alias changes with [day], like a generated date icon. */
    private val aliases = object : LauncherAliasSet<Entry> {
        private val datedPattern = Regex("""Date_(\w+)_(\d+)""")
        override val default = plain
        override fun className(entry: Entry) = if (entry.dated) "Date_${entry.name}_$day" else "${entry.name}Alias"
        override fun entryOf(className: String): Entry? {
            datedPattern.matchEntire(className)?.let { return Entry(it.groupValues[1], dated = true) }
            return className.removeSuffix("Alias").takeIf { it != className }?.let(::Entry)
        }
        override fun precedence(entry: Entry) = when {
            entry.dated -> 0
            entry != default -> 1
            else -> 2
        }
    }

    private class FakeComponents : LauncherAliasSwitcher.Components {
        val states = mutableMapOf<String, Int>()
        val log = mutableListOf<String>()

        override fun enabled(): List<String> = (listOf(DEFAULT_ALIAS) + states.keys).distinct().filter {
            when (states[it] ?: COMPONENT_ENABLED_STATE_DEFAULT) {
                COMPONENT_ENABLED_STATE_ENABLED -> true
                COMPONENT_ENABLED_STATE_DEFAULT -> it == DEFAULT_ALIAS
                else -> false
            }
        }

        override fun setState(className: String, state: Int) {
            states[className] = state
            log += "${stateName(state)} $className"
        }

        override fun launch(className: String) {
            log += "launch $className"
        }

        private fun stateName(state: Int) = when (state) {
            COMPONENT_ENABLED_STATE_ENABLED -> "enable"
            COMPONENT_ENABLED_STATE_DISABLED -> "disable"
            else -> "reset"
        }
    }

    private class MemoryStore : LauncherAliasSwitcher.Store {
        var value: String? = null
        override fun read() = value
        override fun write(value: String?) {
            this.value = value
        }
    }

    private val components = FakeComponents()
    private val pending = MemoryStore()
    private val held = MemoryStore()
    private var sets = 0

    private fun switcher() = LauncherAliasSwitcher(aliases, NAMESPACE, components, pending, held) { sets++ }

    @Test
    fun `set enables the target first, disables the manifest default and resets the rest`() {
        val switcher = switcher()
        components.states["TasksAlias"] = COMPONENT_ENABLED_STATE_ENABLED

        switcher.set(datedTasks)

        assertThat(components.log).containsExactly(
            "enable Date_Tasks_1",
            "disable DefaultAlias",
            "reset TasksAlias",
        ).inOrder()
        assertThat(switcher.shown()).isEqualTo(datedTasks)
        assertThat(components.enabled()).containsExactly("Date_Tasks_1")
    }

    @Test
    fun `set to what is shown changes nothing but still reports`() {
        val switcher = switcher()

        switcher.set(plain)

        assertThat(components.log).isEmpty()
        assertThat(sets).isEqualTo(1)
    }

    @Test
    fun `while the app is on screen setWhenAway waits for the user to leave`() {
        val switcher = switcher()
        switcher.onActivityStarted()

        switcher.setWhenAway(tasks)
        switcher.onUserLeft()

        assertThat(components.log).isEmpty()
        assertThat(switcher.current()).isEqualTo(tasks)
        assertThat(switcher.shown()).isEqualTo(plain)

        switcher.onActivityStopped()
        switcher.onUserLeft()

        assertThat(switcher.shown()).isEqualTo(tasks)
        assertThat(pending.value).isNull()
    }

    @Test
    fun `away from the app setWhenAway switches at once`() {
        val switcher = switcher()

        switcher.setWhenAway(tasks)

        assertThat(switcher.shown()).isEqualTo(tasks)
        assertThat(pending.value).isNull()
    }

    @Test
    fun `a waiting entry survives a new instance`() {
        switcher().apply { onActivityStarted() }.setWhenAway(datedTasks)

        val restarted = switcher()
        assertThat(restarted.current()).isEqualTo(datedTasks)

        day = 2
        restarted.onUserLeft()

        assertThat(components.enabled()).containsExactly("Date_Tasks_2")
    }

    @Test
    fun `an unreadable stored entry is nothing`() {
        pending.value = "Something else"

        assertThat(switcher().current()).isEqualTo(plain)
    }

    @Test
    fun `a held entry waits for its reopen, even when the user leaves`() {
        val switcher = switcher()

        switcher.hold(tasks)
        switcher.onUserLeft()

        assertThat(components.log).isEmpty()
        assertThat(switcher.heldChange()).isEqualTo(tasks)
        assertThat(switcher.current()).isEqualTo(tasks)

        switcher.releaseHeld()
        assertThat(switcher.heldChange()).isNull()
    }

    @Test
    fun `holding what is shown drops the held entry`() {
        val switcher = switcher()
        switcher.hold(tasks)

        switcher.hold(plain)

        assertThat(held.value).isNull()
    }

    @Test
    fun `switchAndReopen keeps the old alias until the new task finishes the switch`() {
        val switcher = switcher()
        switcher.onActivityStarted()

        switcher.switchAndReopen(tasks)

        // The old task's alias stays enabled, so the old task survives the reopen.
        assertThat(components.log).containsExactly("enable TasksAlias", "launch TasksAlias").inOrder()
        assertThat(components.enabled()).containsExactly("DefaultAlias", "TasksAlias")

        assertThat(switcher.finishHeldSwitch("$NAMESPACE.TasksAlias")).isTrue()

        // Every old alias is off by the time the caller may close the old task.
        assertThat(components.log.last()).isEqualTo("disable DefaultAlias")
        assertThat(components.enabled()).containsExactly("TasksAlias")
        assertThat(held.value).isNull()
        assertThat(sets).isEqualTo(1)
    }

    @Test
    fun `a task started through another alias doesn't finish the switch`() {
        val switcher = switcher()
        switcher.onActivityStarted()
        switcher.switchAndReopen(tasks)
        components.log.clear()

        assertThat(switcher.finishHeldSwitch("$NAMESPACE.DefaultAlias")).isFalse()
        assertThat(switcher.finishHeldSwitch(null)).isFalse()

        assertThat(components.log).isEmpty()
        assertThat(held.value).isEqualTo("TasksAlias")
    }

    @Test
    fun `a reopen through a computed alias that moved on since still finishes, on that alias`() {
        val switcher = switcher()
        switcher.onActivityStarted()
        switcher.switchAndReopen(datedTasks)
        day = 2

        assertThat(switcher.finishHeldSwitch("$NAMESPACE.Date_Tasks_1")).isTrue()

        // Not today's alias yet: the task runs through yesterday's.
        assertThat(components.enabled()).containsExactly("Date_Tasks_1")
        assertThat(held.value).isNull()

        switcher.onActivityStopped()
        switcher.onUserLeft()
        assertThat(components.enabled()).containsExactly("Date_Tasks_2")
    }

    @Test
    fun `a begun switch whose reopen never arrived completes once the user leaves`() {
        val switcher = switcher()
        switcher.switchAndReopen(tasks)

        switcher.onUserLeft()

        assertThat(components.enabled()).containsExactly("TasksAlias")
        assertThat(held.value).isNull()
    }

    @Test
    fun `switchAndReopen to what is shown just sets it`() {
        val switcher = switcher()
        switcher.hold(tasks)

        switcher.switchAndReopen(plain)

        assertThat(components.log).isEmpty()
        assertThat(held.value).isNull()
    }

    @Test
    fun `set drops a waiting and a held entry`() {
        val switcher = switcher()
        switcher.onActivityStarted()
        switcher.setWhenAway(datedTasks)
        switcher.hold(tasks)

        switcher.set(plain)

        assertThat(pending.value).isNull()
        assertThat(held.value).isNull()
        assertThat(switcher.current()).isEqualTo(plain)
    }

    @Test
    fun `leaving moves a computed alias on to now`() {
        val switcher = switcher()
        switcher.set(datedTasks)
        sets = 0
        day = 2

        switcher.onUserLeft()

        assertThat(components.enabled()).containsExactly("Date_Tasks_2")
        assertThat(sets).isEqualTo(1)
    }

    @Test
    fun `leaving with no alias enabled restores the default`() {
        components.states["DefaultAlias"] = COMPONENT_ENABLED_STATE_DISABLED

        switcher().onUserLeft()

        assertThat(components.enabled()).containsExactly("DefaultAlias")
    }

    @Test
    fun `leaving after an interrupted switch keeps the winning alias only`() {
        components.states["Date_Tasks_1"] = COMPONENT_ENABLED_STATE_ENABLED
        components.states["TasksAlias"] = COMPONENT_ENABLED_STATE_ENABLED

        val switcher = switcher()
        assertThat(switcher.shown()).isEqualTo(datedTasks)
        switcher.onUserLeft()

        assertThat(components.enabled()).containsExactly("Date_Tasks_1")
    }

    @Test
    fun `leaving with the shown alias alone does nothing`() {
        switcher().onUserLeft()

        assertThat(components.log).isEmpty()
        assertThat(sets).isEqualTo(0)
    }

    @Test
    fun `the app reopens in a task of its own, not the current one`() {
        val flags = LauncherAliasSwitcher.REOPEN_FLAGS

        assertThat(flags and Intent.FLAG_ACTIVITY_NEW_TASK).isNotEqualTo(0)
        assertThat(flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK).isNotEqualTo(0)
        // Clearing the current task would reuse it, keeping the old alias as its base.
        assertThat(flags and Intent.FLAG_ACTIVITY_CLEAR_TASK).isEqualTo(0)
    }

    private companion object {
        const val NAMESPACE = "de.example.app"
        const val DEFAULT_ALIAS = "DefaultAlias"
    }
}
