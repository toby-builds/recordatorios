package de.jeanlucmakiola.agendula.data.backup

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

class AutoBackupPolicyTest {

    private fun at(day: Int, hour: Int = 3): Instant =
        Instant.parse("2026-11-%02dT%02d:00:05Z".format(day, hour))

    private fun name(day: Int, hour: Int = 3) = AutoBackupPolicy.fileName(at(day, hour))

    private fun stale(names: List<String>, keep: Int, current: String = names.max()) =
        AutoBackupPolicy.staleBackups(names, keep, current)

    @Test
    fun `names a backup by its UTC time`() {
        assertThat(AutoBackupPolicy.fileName(Instant.parse("2026-01-02T09:04:07Z")))
            .isEqualTo("agendula-backup-2026-01-02-090407Z.zip")
    }

    @Test
    fun `reads the time back out of its own names only`() {
        assertThat(AutoBackupPolicy.timestampOf(name(17))).isEqualTo(at(17))
        assertThat(AutoBackupPolicy.timestampOf("agendula-tasks.zip")).isNull()
        assertThat(AutoBackupPolicy.timestampOf("agendula-backup-2026-11-17-030005Z (1).zip")).isNull()
        assertThat(AutoBackupPolicy.timestampOf("agendula-backup-2026-13-40-030005Z.zip")).isNull()
        assertThat(AutoBackupPolicy.timestampOf(AutoBackupPolicy.partialName(name(17)))).isNull()
    }

    @Test
    fun `rotation drops everything beyond the newest kept`() {
        val names = listOf(name(3), name(1), name(5), name(4), name(2))
        assertThat(stale(names, keep = 3)).containsExactly(name(2), name(1)).inOrder()
    }

    @Test
    fun `rotation orders by time within a day`() {
        val names = listOf(name(1, hour = 23), name(1, hour = 9), name(1, hour = 10))
        assertThat(stale(names, keep = 1)).containsExactly(name(1, hour = 10), name(1, hour = 9))
    }

    @Test
    fun `rotation leaves files that are not backups alone`() {
        val names = listOf("notes.txt", "agendula-tasks.zip", AutoBackupPolicy.partialName(name(3)), name(1), name(2))
        assertThat(stale(names, keep = 1, current = name(2))).containsExactly(name(1))
    }

    @Test
    fun `rotation keeps at least the newest backup`() {
        assertThat(stale(listOf(name(1), name(2)), keep = 0)).containsExactly(name(1))
    }

    @Test
    fun `nothing is stale while under the limit`() {
        assertThat(stale(listOf(name(1), name(2)), keep = 7)).isEmpty()
    }

    @Test
    fun `a backup dated in the future never outranks the one just written`() {
        val future = "agendula-backup-2027-06-01-000000Z.zip"
        assertThat(stale(listOf(future, name(5), name(4)), keep = 1, current = name(5)))
            .containsExactly(future, name(4))
        assertThat(stale(listOf(future, name(5), name(4)), keep = 2, current = name(5)))
            .containsExactly(name(4))
    }

    @Test
    fun `finds partial backups a killed run left behind`() {
        val partial = AutoBackupPolicy.partialName(name(1))
        assertThat(AutoBackupPolicy.abandonedPartials(listOf(partial, name(1), "notes.partial"))).containsExactly(partial)
    }

    @Test
    fun `a backup taken in a second that has one already gets a name of its own`() {
        val base = name(17)
        assertThat(AutoBackupPolicy.freeName(at(17), setOf("notes.txt"))).isEqualTo(base)
        val second = AutoBackupPolicy.freeName(at(17), setOf(base))
        assertThat(second).isEqualTo("agendula-backup-2026-11-17-030005Z-1.zip")
        assertThat(AutoBackupPolicy.freeName(at(17), setOf(base, second)))
            .isEqualTo("agendula-backup-2026-11-17-030005Z-2.zip")
        assertThat(AutoBackupPolicy.freeName(at(17), setOf(AutoBackupPolicy.partialName(base)))).isEqualTo(second)
        assertThat(AutoBackupPolicy.timestampOf(second)).isEqualTo(at(17))
        assertThat(AutoBackupPolicy.timestampOf("agendula-backup-2026-11-17-030005Z-0.zip")).isNull()
    }

    @Test
    fun `a backup of the same second never keeps its place over an older good one`() {
        val clash = name(5)
        val written = AutoBackupPolicy.freeName(at(5), setOf(clash))
        val names = listOf(clash, written, name(4), name(3))
        assertThat(stale(names, keep = 3, current = written)).containsExactly(clash)
        assertThat(stale(names, keep = 2, current = written)).containsExactly(clash, name(3))
    }

    @Test
    fun `numbered backups of one second sort after the bare one`() {
        val later = AutoBackupPolicy.fileName(at(4), 2)
        val names = listOf(AutoBackupPolicy.fileName(at(4), 1), later, name(4), name(5))
        assertThat(stale(names, keep = 2, current = name(5)))
            .containsExactly(AutoBackupPolicy.fileName(at(4), 1), name(4)).inOrder()
    }

    @Test
    fun `clamps the user's choices`() {
        assertThat(AutoBackupPolicy.clampInterval(15)).isEqualTo(AutoBackupPolicy.MIN_INTERVAL_MINUTES)
        assertThat(AutoBackupPolicy.clampInterval(1_440)).isEqualTo(1_440)
        assertThat(AutoBackupPolicy.clampInterval(90)).isEqualTo(60)
        assertThat(AutoBackupPolicy.clampKeep(0)).isEqualTo(1)
        assertThat(AutoBackupPolicy.clampKeep(5_000)).isEqualTo(AutoBackupPolicy.MAX_KEEP)
    }
}
