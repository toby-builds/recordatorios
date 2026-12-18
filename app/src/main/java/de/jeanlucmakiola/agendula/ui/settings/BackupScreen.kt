package de.jeanlucmakiola.agendula.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.data.backup.AutoBackupPolicy
import de.jeanlucmakiola.agendula.data.backup.BackupFailure
import de.jeanlucmakiola.agendula.ui.common.reminderUnitLabel
import de.jeanlucmakiola.agendula.ui.export.failureMessage
import de.jeanlucmakiola.floret.components.CollapsingScaffold
import de.jeanlucmakiola.floret.components.CustomAmountEditor
import de.jeanlucmakiola.floret.components.CustomExpandRow
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GroupedHint
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.GroupedSwitchRow
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.positionOf
import de.jeanlucmakiola.floret.locale.relativeTimeAgo
import de.jeanlucmakiola.floret.reminders.ReminderUnit
import de.jeanlucmakiola.floret.reminders.decomposeReminderMinutes
import de.jeanlucmakiola.floret.components.BusyIndicator

/** Backup & restore: export, import and the automatic backup (after Calendula). */
@Composable
internal fun BackupScreen(
    onOpenExport: () -> Unit,
    onOpenImport: () -> Unit,
    onBack: () -> Unit,
    visible: Boolean,
    viewModel: AutoBackupViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val config = state.config
    var picker by rememberSaveable { mutableStateOf<BackupPicker?>(null) }

    val pickFolder = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> uri?.let(viewModel::chooseFolder) }
    val launchFolderPicker = { runCatching { pickFolder.launch(config.folderUri?.toUri()) } }

    CollapsingScaffold(
        title = stringResource(R.string.settings_section_backup),
        onBack = onBack,
        predictiveBack = true,
        visible = visible,
    ) {
        GroupedRow(
            title = stringResource(R.string.settings_export),
            summary = stringResource(R.string.settings_export_hint),
            position = Position.Top,
            onClick = onOpenExport,
        )
        GroupedRow(
            title = stringResource(R.string.import_title),
            summary = stringResource(R.string.settings_import_hint),
            position = Position.Bottom,
            onClick = onOpenImport,
        )

        Spacer(Modifier.height(16.dp))
        GroupedSectionHeader(stringResource(R.string.backup_auto_header))
        GroupedSwitchRow(
            title = stringResource(R.string.backup_auto),
            summary = stringResource(R.string.backup_auto_hint),
            checked = config.active,
            onCheckedChange = { on ->
                // No folder yet: the pick turns it on.
                if (on && config.folderUri == null) launchFolderPicker() else viewModel.setEnabled(on)
            },
            position = if (config.active) Position.Top else Position.Alone,
        )
        if (config.active) {
            GroupedRow(
                title = stringResource(R.string.backup_auto_folder),
                summary = state.folderName ?: stringResource(R.string.backup_auto_folder_unset),
                position = Position.Middle,
                onClick = { launchFolderPicker() },
            )
            GroupedRow(
                title = stringResource(R.string.backup_auto_interval),
                summary = backupIntervalLabel(config.intervalMinutes),
                position = Position.Middle,
                onClick = { picker = BackupPicker.Interval },
            )
            GroupedRow(
                title = stringResource(R.string.backup_auto_keep),
                summary = backupKeepLabel(config.keepCount),
                position = Position.Middle,
                onClick = { picker = BackupPicker.Keep },
            )
            GroupedRow(
                title = stringResource(R.string.backup_auto_now),
                position = Position.Bottom,
                dimmed = state.running,
                trailing = if (state.running) ({ BusyIndicator(Modifier.size(20.dp)) }) else null,
                onClick = viewModel::backUpNow.takeUnless { state.running },
            )
            GroupedHint(backupStatusText(state), style = MaterialTheme.typography.bodySmall)
        }
        if (state.folderRejected) {
            GroupedHint(stringResource(R.string.backup_auto_folder_rejected), style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(24.dp))
    }

    when (picker) {
        BackupPicker.Interval -> AmountPicker(
            title = stringResource(R.string.backup_auto_interval),
            hint = stringResource(R.string.backup_auto_interval_hint),
            presets = AutoBackupPolicy.INTERVAL_PRESETS,
            selected = config.intervalMinutes,
            label = { backupIntervalLabel(it) },
            units = INTERVAL_UNITS,
            onSelect = viewModel::setIntervalMinutes,
            onDismiss = { picker = null },
        )
        BackupPicker.Keep -> AmountPicker(
            title = stringResource(R.string.backup_auto_keep),
            hint = stringResource(R.string.backup_auto_keep_hint),
            presets = AutoBackupPolicy.KEEP_PRESETS,
            selected = config.keepCount,
            label = { backupKeepLabel(it) },
            units = emptyList(),
            onSelect = viewModel::setKeepCount,
            onDismiss = { picker = null },
        )
        null -> Unit
    }
}

private enum class BackupPicker { Interval, Keep }

private val INTERVAL_UNITS = listOf(ReminderUnit.Hours, ReminderUnit.Days, ReminderUnit.Weeks)

/**
 * Presets plus a custom amount, full-screen. [units] scale the custom amount
 * (to minutes, for the interval); empty means a plain count.
 */
@Composable
private fun AmountPicker(
    title: String,
    hint: String,
    presets: List<Int>,
    selected: Int,
    label: @Composable (Int) -> String,
    units: List<ReminderUnit>,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val customSelected = selected !in presets
    val seed = remember(selected) {
        if (units.isEmpty()) {
            selected.takeIf { customSelected } to null
        } else {
            val amount = decomposeReminderMinutes(selected.takeIf { customSelected })
            amount.amount to amount.unit.takeIf { it in units }
        }
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var amountText by rememberSaveable { mutableStateOf(seed.first?.toString().orEmpty()) }
    var unitIndex by rememberSaveable { mutableStateOf(seed.second?.let(units::indexOf) ?: 0) }
    val value = amountText.toIntOrNull()?.takeIf { it in 1..999 }
        ?.let { amount -> amount * (units.getOrNull(unitIndex)?.minutesFactor ?: 1) }

    FullScreenPicker(title = title, onDismiss = onDismiss) {
        GroupedHint(hint)
        Spacer(Modifier.height(8.dp))
        presets.forEachIndexed { index, preset ->
            GroupedRow(
                title = label(preset),
                position = positionOf(index, presets.size + 1),
                checked = preset == selected,
                onClick = {
                    onSelect(preset)
                    onDismiss()
                },
            )
        }
        CustomExpandRow(
            title = if (customSelected) {
                stringResource(R.string.reminder_custom_with_value, label(selected))
            } else {
                stringResource(R.string.reminder_custom)
            },
            position = Position.Bottom,
            expanded = expanded,
            onExpandedChange = { expanded = it },
            checked = customSelected,
        ) {
            CustomAmountEditor(
                amountText = amountText,
                onAmountChange = { amountText = it },
                preview = value?.let { label(it) } ?: stringResource(R.string.reminder_custom_amount),
                setLabel = stringResource(R.string.reminder_custom_set),
                confirmEnabled = value != null,
                onConfirm = {
                    value?.let {
                        onSelect(it)
                        onDismiss()
                    }
                },
                placeholder = "1",
                unitLabels = units.map { stringResource(reminderUnitLabel(it)) },
                selectedUnit = unitIndex,
                onUnitChange = { unitIndex = it },
            )
        }
    }
}

/** "Every 6 hours" / "Every day" / "Every 2 weeks": the interval in its largest whole unit. */
@Composable
private fun backupIntervalLabel(minutes: Int): String {
    val (amount, unit) = decomposeReminderMinutes(minutes)
    val count = amount ?: 1
    return when (unit) {
        ReminderUnit.Weeks -> pluralStringResource(R.plurals.backup_every_weeks, count, count)
        ReminderUnit.Days -> pluralStringResource(R.plurals.backup_every_days, count, count)
        ReminderUnit.Hours -> pluralStringResource(R.plurals.backup_every_hours, count, count)
        ReminderUnit.Minutes -> pluralStringResource(R.plurals.backup_every_hours, count / 60, count / 60)
    }
}

@Composable
private fun backupKeepLabel(count: Int): String = pluralStringResource(R.plurals.backup_keep_count, count, count)

@Composable
private fun backupStatusText(state: AutoBackupUiState): String {
    val status = state.status
    // Ticks so "5 minutes ago" moves on; never behind a run that just finished.
    val tick by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(STATUS_TICK_MILLIS)
            value = System.currentTimeMillis()
        }
    }
    val now = maxOf(tick, status.lastRunMillis, status.lastSuccessMillis)
    val failure = status.failure
    return when {
        state.running -> stringResource(R.string.backup_auto_status_running)
        status.lastRunMillis == 0L -> stringResource(R.string.backup_auto_status_never)
        failure == null -> stringResource(R.string.backup_auto_status_ok, relativeTimeAgo(status.lastRunMillis, now))
        status.lastSuccessMillis == 0L -> stringResource(
            R.string.backup_auto_status_failed,
            relativeTimeAgo(status.lastRunMillis, now),
            stringResource(backupFailureMessage(failure)),
        )
        // After a run of failures, when the last good one was is what matters.
        else -> stringResource(
            R.string.backup_auto_status_failed_last_ok,
            relativeTimeAgo(status.lastRunMillis, now),
            stringResource(backupFailureMessage(failure)),
            relativeTimeAgo(status.lastSuccessMillis, now),
        )
    }
}

private fun backupFailureMessage(failure: BackupFailure): Int = failure.export?.let(::failureMessage)
    ?: when (failure) {
        BackupFailure.NO_LISTS -> R.string.backup_failed_no_lists
        else -> R.string.backup_failed_read
    }

private const val STATUS_TICK_MILLIS = 60_000L

