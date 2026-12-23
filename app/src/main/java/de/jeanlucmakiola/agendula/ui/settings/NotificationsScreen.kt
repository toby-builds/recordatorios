package de.jeanlucmakiola.agendula.ui.settings

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.data.prefs.ListPersistence
import de.jeanlucmakiola.agendula.data.prefs.ReminderDescription
import de.jeanlucmakiola.agendula.data.prefs.SNOOZE_PRESETS
import de.jeanlucmakiola.agendula.data.reminders.TaskNotifier
import de.jeanlucmakiola.agendula.domain.TaskReminderOrder
import de.jeanlucmakiola.agendula.domain.asTaskReminder
import de.jeanlucmakiola.agendula.ui.common.LocalUse24HourFormat
import de.jeanlucmakiola.agendula.ui.common.OnResume
import de.jeanlucmakiola.agendula.ui.common.canScheduleExactAlarms
import de.jeanlucmakiola.agendula.ui.common.openExactAlarmSettings
import de.jeanlucmakiola.agendula.ui.common.AllDayDefaultPicker
import de.jeanlucmakiola.agendula.ui.common.ReminderDefaultPicker
import de.jeanlucmakiola.agendula.ui.common.taskReminderLabel
import de.jeanlucmakiola.agendula.domain.taskReminderDisplayOrder
import de.jeanlucmakiola.agendula.ui.common.TimePickerAlert
import de.jeanlucmakiola.agendula.ui.common.formatMinuteOfDay
import de.jeanlucmakiola.agendula.ui.common.reminderLabel
import de.jeanlucmakiola.floret.components.CollapsingScaffold
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.positionOf
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.IconButton
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSwitchRow
import de.jeanlucmakiola.floret.components.OptionPicker
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.SelectedCheck
import de.jeanlucmakiola.agendula.ui.common.listAccent
import de.jeanlucmakiola.floret.identity.collapseExit
import de.jeanlucmakiola.floret.identity.expandEnter
import de.jeanlucmakiola.floret.reminders.ReminderLead
import de.jeanlucmakiola.floret.reminders.ReminderOverride
import de.jeanlucmakiola.floret.reminders.reminderOverrideFor
import java.time.LocalTime

/** Whether due tasks notify at all, how far ahead, and which lists differ. */
@Composable
internal fun NotificationsScreen(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    visible: Boolean,
) {
    val context = LocalContext.current
    var notificationsAllowed by remember { mutableStateOf(context.notificationsAllowed()) }
    OnResume { notificationsAllowed = context.notificationsAllowed() }
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        // Pref already set; a denial just leaves the OS gate shut, and the warning row says so.
        notificationsAllowed = context.notificationsAllowed()
    }
    // From the warning row: a refusal the system no longer asks about can only be
    // undone in the app's notification settings.
    val fixLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationsAllowed = context.notificationsAllowed()
        val activity = context as? Activity
        if (!granted && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
        ) {
            context.openNotificationSettings()
        }
    }
    val fixNotifications = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !context.hasNotificationPermission()) {
            fixLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            context.openNotificationSettings()
        }
    }
    val toggleReminders: (Boolean) -> Unit = { enabled ->
        viewModel.setRemindersEnabled(enabled)
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !context.hasNotificationPermission()) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val canExact = rememberExactAlarmAllowed(context)
    val exactAlarmRow = showExactAlarmRow()
    val dark = isSystemInDarkTheme()
    var showOffset by remember { mutableStateOf(false) }
    var showAllDay by remember { mutableStateOf(false) }
    var showSnooze by remember { mutableStateOf(false) }
    var showDescription by remember { mutableStateOf(false) }
    var showAllDayTime by remember { mutableStateOf(false) }
    var showDigestTimes by remember { mutableStateOf(false) }
    var perListExpanded by remember { mutableStateOf(false) }
    var expandedLists by remember { mutableStateOf(emptySet<Long>()) }
    var overrideTarget by remember { mutableStateOf<OverrideTarget?>(null) }
    var persistenceTarget by remember { mutableStateOf<Long?>(null) }
    val allDayMinute = state.settings.allDayReminderMinuteOfDay
    val lists = state.lists.filter { it.id > 0L }
    val ownTimed = lists.count { state.settings.hasOwnReminders(it.id, allDay = false) }
    val ownAllDay = lists.count { state.settings.hasOwnReminders(it.id, allDay = true) }
    val ownAny = lists.count { state.settings.hasOwnReminders(it.id) }
    val ownPersistence = lists.count { it.id in state.settings.perListPersistentReminders }

    CollapsingScaffold(
        title = stringResource(R.string.settings_section_reminders),
        onBack = onBack,
        predictiveBack = true,
        visible = visible,
    ) {
        if (state.settings.remindersEnabled && !notificationsAllowed) {
            GroupedRow(
                title = stringResource(R.string.settings_notifications_blocked),
                summary = stringResource(R.string.settings_notifications_blocked_hint),
                position = Position.Alone,
                container = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                leading = { Icon(Icons.Rounded.NotificationsOff, contentDescription = null) },
                onClick = fixNotifications,
            )
            Spacer(Modifier.height(24.dp))
        }
        GroupedRow(
            title = stringResource(R.string.settings_reminders),
            summary = stringResource(R.string.settings_reminders_hint),
            position = Position.Top,
            trailing = { Switch(checked = state.settings.remindersEnabled, onCheckedChange = toggleReminders) },
            onClick = { toggleReminders(!state.settings.remindersEnabled) },
        )
        if (exactAlarmRow) {
            GroupedRow(
                title = stringResource(R.string.settings_exact_alarms),
                summary = stringResource(
                    if (canExact) R.string.settings_exact_alarms_allowed
                    else R.string.settings_exact_alarms_blocked,
                ),
                position = Position.Middle,
                trailing = if (canExact) ({ SelectedCheck() }) else null,
                onClick = { context.openExactAlarmSettings() },
            )
        }
        GroupedRow(
            title = stringResource(R.string.settings_default_reminder),
            summary = withOwnCount(reminderChoiceLabel(state.settings.defaultReminders), ownTimed),
            position = Position.Middle,
            onClick = { showOffset = true },
        )
        GroupedRow(
            title = stringResource(R.string.settings_default_reminder_allday),
            summary = withOwnCount(allDayChoiceLabel(state.settings.defaultAllDayReminders, allDayMinute), ownAllDay),
            position = Position.Middle,
            onClick = { showAllDay = true },
        )
        GroupedRow(
            title = stringResource(R.string.settings_allday_reminder_time),
            summary = stringResource(
                R.string.settings_allday_reminder_time_summary,
                formatMinuteOfDay(state.settings.allDayReminderMinuteOfDay, LocalUse24HourFormat.current),
            ),
            position = Position.Middle,
            onClick = { showAllDayTime = true },
        )
        GroupedSwitchRow(
            title = stringResource(R.string.settings_remind_past_on_save),
            summary = stringResource(R.string.settings_remind_past_on_save_hint),
            checked = state.settings.remindPastOnSave,
            onCheckedChange = { viewModel.setRemindPastOnSave(it) },
            position = Position.Middle,
        )
        GroupedRow(
            title = stringResource(R.string.settings_reminder_description),
            summary = reminderDescriptionLabel(state.settings.reminderDescription),
            position = Position.Bottom,
            onClick = { showDescription = true },
        )

        Spacer(Modifier.height(24.dp))
        val digest = state.settings.overdueDigestEnabled && state.settings.remindersEnabled
        GroupedSwitchRow(
            title = stringResource(R.string.settings_overdue_digest),
            summary = stringResource(R.string.settings_overdue_digest_hint),
            checked = state.settings.overdueDigestEnabled,
            onCheckedChange = { enabled ->
                viewModel.setOverdueDigestEnabled(enabled)
                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !context.hasNotificationPermission()) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            },
            position = if (digest) Position.Top else Position.Alone,
            enabled = state.settings.remindersEnabled,
        )
        val is24Hour = LocalUse24HourFormat.current
        AnimatedVisibility(visible = digest, enter = expandEnter(), exit = collapseExit()) {
            GroupedRow(
                title = stringResource(R.string.settings_overdue_digest_times),
                summary = state.settings.overdueDigestTimes
                    .joinToString(", ") { formatMinuteOfDay(it, is24Hour) },
                position = Position.Bottom,
                onClick = { showDigestTimes = true },
            )
        }

        Spacer(Modifier.height(24.dp))
        val batteryExempt = rememberBatteryOptimizationExempt(context)
        GroupedRow(
            title = stringResource(R.string.settings_reliable_delivery),
            summary = stringResource(
                if (batteryExempt) R.string.settings_reliable_delivery_exempt
                else R.string.settings_reliable_delivery_hint,
            ),
            position = Position.Top,
            trailing = if (batteryExempt) ({ SelectedCheck() }) else null,
            onClick = { context.openBatteryOptimizationSettings() },
        )
        GroupedSwitchRow(
            title = stringResource(R.string.settings_persistent_reminders),
            summary = stringResource(R.string.settings_persistent_reminders_hint),
            checked = state.settings.persistentReminders,
            onCheckedChange = viewModel::setPersistentReminders,
            position = Position.Middle,
            enabled = state.settings.remindersEnabled,
        )
        GroupedRow(
            title = stringResource(R.string.settings_snooze_duration),
            summary = snoozeLabel(state.settings.snoozeMinutes),
            position = Position.Bottom,
            onClick = { showSnooze = true },
        )

        // Per-list overrides: the whole section folds behind one header. Each
        // list may keep, drop, or replace the global default for its tasks.
        if (lists.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            // The header and the list rows form one connected run: the header
            // opens its bottom (Top) when expanded, and the last list rounds it off.
            GroupedRow(
                title = stringResource(R.string.settings_list_reminders_title),
                summary = listOfNotNull(
                    if (ownAny > 0) pluralStringResource(R.plurals.settings_list_reminders_own_count, ownAny, ownAny) else null,
                    if (ownPersistence > 0) {
                        pluralStringResource(R.plurals.settings_list_persistent_own_count, ownPersistence, ownPersistence)
                    } else {
                        null
                    },
                    stringResource(R.string.settings_list_reminders_hint),
                ).joinToString("\n"),
                position = if (perListExpanded) Position.Top else Position.Alone,
                trailing = {
                    Icon(
                        imageVector = if (perListExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                onClick = { perListExpanded = !perListExpanded },
            )
            AnimatedVisibility(
                visible = perListExpanded,
                enter = expandEnter(),
                exit = collapseExit(),
            ) {
                Column {
                    lists.forEachIndexed { index, list ->
                        val expanded = list.id in expandedLists
                        val last = index == lists.lastIndex
                        // Every list is mid-run under the header; the last rounds
                        // off, unless it is open and its two rows close the run.
                        GroupedRow(
                            title = AnnotatedString(list.name),
                            summary = listSourceSummary(
                                state.settings.hasOwnReminders(list.id),
                                state.settings.persistenceFor(list.id),
                            ),
                            position = if (last && !expanded) Position.Bottom else Position.Middle,
                            leading = {
                                Icon(Icons.Rounded.Circle, contentDescription = null, tint = listAccent(list.color, dark))
                            },
                            trailing = {
                                Icon(
                                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            onClick = {
                                expandedLists = if (expanded) expandedLists - list.id else expandedLists + list.id
                            },
                        )
                        AnimatedVisibility(visible = expanded, enter = expandEnter(), exit = collapseExit()) {
                            Column {
                                GroupedRow(
                                    title = stringResource(R.string.settings_default_reminder),
                                    summary = listOverrideSummary(
                                        state.settings.perListReminderOverride.reminderOverrideFor(list.id),
                                        state.settings.defaultReminders,
                                    ),
                                    position = Position.Middle,
                                    onClick = { overrideTarget = OverrideTarget(list.id, allDay = false) },
                                )
                                GroupedRow(
                                    title = stringResource(R.string.settings_default_reminder_allday),
                                    summary = listOverrideSummary(
                                        state.settings.perListAllDayReminderOverride.reminderOverrideFor(list.id),
                                        state.settings.defaultAllDayReminders,
                                        allDayMinute = allDayMinute,
                                    ),
                                    position = Position.Middle,
                                    onClick = { overrideTarget = OverrideTarget(list.id, allDay = true) },
                                )
                                GroupedRow(
                                    title = stringResource(R.string.settings_persistent_reminders),
                                    summary = listPersistenceSummary(
                                        state.settings.persistenceFor(list.id),
                                        state.settings.persistentReminders,
                                    ),
                                    position = Position.Middle,
                                    dimmed = !state.settings.remindersEnabled,
                                    onClick = if (state.settings.remindersEnabled) ({ persistenceTarget = list.id }) else null,
                                )
                                GroupedRow(
                                    title = stringResource(R.string.settings_list_notifications),
                                    summary = stringResource(R.string.settings_list_notifications_hint),
                                    position = if (last) Position.Bottom else Position.Middle,
                                    onClick = { context.openChannelSettings(viewModel.listChannelId(list)) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOffset) {
        ReminderDefaultPicker(
            title = stringResource(R.string.settings_default_reminder),
            selected = state.settings.defaultReminders.let {
                if (it.isEmpty()) ReminderOverride.None else ReminderOverride.Minutes.of(it)
            },
            allowInherit = false,
            onSelect = { viewModel.setDefaultReminders((it as? ReminderOverride.Minutes)?.leads.orEmpty()) },
            onDismiss = { showOffset = false },
        )
    }
    if (showAllDay) {
        AllDayDefaultPicker(
            title = stringResource(R.string.settings_default_reminder_allday),
            selected = state.settings.defaultAllDayReminders.let {
                if (it.isEmpty()) ReminderOverride.None else ReminderOverride.Minutes.of(it)
            },
            allowInherit = false,
            allDayMinuteOfDay = allDayMinute,
            onSelect = { viewModel.setDefaultAllDayReminders((it as? ReminderOverride.Minutes)?.leads.orEmpty()) },
            onDismiss = { showAllDay = false },
        )
    }
    if (showSnooze) {
        OptionPicker(
            title = stringResource(R.string.settings_snooze_duration),
            options = SNOOZE_PRESETS,
            selected = state.settings.snoozeMinutes,
            label = { snoozeLabel(it) },
            onSelect = viewModel::setSnoozeMinutes,
            onDismiss = { showSnooze = false },
        )
    }
    if (showDescription) {
        OptionPicker(
            title = stringResource(R.string.settings_reminder_description),
            options = ReminderDescription.entries,
            selected = state.settings.reminderDescription,
            label = { reminderDescriptionLabel(it) },
            summary = { reminderDescriptionSummary(it) },
            onSelect = viewModel::setReminderDescription,
            onDismiss = { showDescription = false },
        )
    }
    if (showAllDayTime) {
        val minute = state.settings.allDayReminderMinuteOfDay
        TimePickerAlert(
            initial = LocalTime.of(minute / 60, minute % 60),
            onConfirm = {
                viewModel.setAllDayReminderMinuteOfDay(it.hour * 60 + it.minute)
                showAllDayTime = false
            },
            onDismiss = { showAllDayTime = false },
        )
    }
    if (showDigestTimes) {
        DigestTimesPicker(
            times = state.settings.overdueDigestTimes,
            onChange = viewModel::setOverdueDigestTimes,
            onDismiss = { showDigestTimes = false },
        )
    }
    overrideTarget?.let { target ->
        val title = state.lists.firstOrNull { it.id == target.listId }?.name
            ?: stringResource(R.string.settings_default_reminder)
        if (target.allDay) {
            AllDayDefaultPicker(
                title = title,
                selected = state.settings.perListAllDayReminderOverride.reminderOverrideFor(target.listId),
                allowInherit = true,
                allDayMinuteOfDay = allDayMinute,
                onSelect = { viewModel.setListAllDayReminderOverride(target.listId, it) },
                onDismiss = { overrideTarget = null },
            )
        } else {
            ReminderDefaultPicker(
                title = title,
                selected = state.settings.perListReminderOverride.reminderOverrideFor(target.listId),
                allowInherit = true,
                onSelect = { viewModel.setListReminderOverride(target.listId, it) },
                onDismiss = { overrideTarget = null },
            )
        }
    }
    persistenceTarget?.let { listId ->
        OptionPicker(
            title = state.lists.firstOrNull { it.id == listId }?.name
                ?: stringResource(R.string.settings_persistent_reminders),
            options = ListPersistence.entries,
            selected = state.settings.persistenceFor(listId),
            label = { listPersistenceLabel(it) },
            summary = { listPersistenceOptionSummary(it, state.settings.persistentReminders) },
            onSelect = { viewModel.setListPersistence(listId, it) },
            onDismiss = { persistenceTarget = null },
        )
    }
}

/**
 * The overdue digest's times, full-screen: tap one to change it, the cross to
 * drop it (not the last), "Add time" for another. Changes apply live.
 */
@Composable
private fun DigestTimesPicker(times: List<Int>, onChange: (List<Int>) -> Unit, onDismiss: () -> Unit) {
    // Which time the clock is open for: an index into [times], or [times].size for a new one.
    var editing by remember { mutableStateOf<Int?>(null) }
    val is24Hour = LocalUse24HourFormat.current
    FullScreenPicker(title = stringResource(R.string.settings_overdue_digest_times), onDismiss = onDismiss) {
        val rowCount = times.size + 1 // + the add row
        times.forEachIndexed { index, minute ->
            val label = formatMinuteOfDay(minute, is24Hour)
            GroupedRow(
                title = label,
                position = positionOf(index, rowCount),
                trailing = if (times.size > 1) {
                    {
                        IconButton(onClick = { onChange(times - minute) }) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.settings_overdue_digest_remove_time, label),
                            )
                        }
                    }
                } else {
                    null
                },
                onClick = { editing = index },
            )
        }
        GroupedRow(
            title = stringResource(R.string.settings_overdue_digest_add_time),
            position = positionOf(times.size, rowCount),
            leading = { Icon(Icons.Rounded.Add, contentDescription = null) },
            onClick = { editing = times.size },
        )
    }
    editing?.let { index ->
        val initial = times.getOrNull(index) ?: times.lastOrNull()?.plus(60)?.rem(24 * 60) ?: (8 * 60)
        TimePickerAlert(
            initial = LocalTime.of(initial / 60, initial % 60),
            onConfirm = {
                val picked = it.hour * 60 + it.minute
                onChange(if (index < times.size) times.toMutableList().apply { set(index, picked) } else times + picked)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

/** "10 minutes", "1 hour". */
@Composable
private fun snoozeLabel(minutes: Int): String =
    if (minutes % 60 == 0) pluralStringResource(R.plurals.duration_hours, minutes / 60, minutes / 60)
    else pluralStringResource(R.plurals.duration_minutes, minutes, minutes)

@Composable
private fun reminderDescriptionLabel(pref: ReminderDescription): String = stringResource(
    when (pref) {
        ReminderDescription.HIDDEN -> R.string.settings_reminder_description_hidden
        ReminderDescription.SHORT -> R.string.settings_reminder_description_short
        ReminderDescription.FULL -> R.string.settings_reminder_description_full
    },
)

@Composable
private fun reminderDescriptionSummary(pref: ReminderDescription): String = stringResource(
    when (pref) {
        ReminderDescription.HIDDEN -> R.string.settings_reminder_description_hidden_summary
        ReminderDescription.SHORT -> R.string.settings_reminder_description_short_summary
        ReminderDescription.FULL -> R.string.settings_reminder_description_full_summary
    },
)

/** Which list's override picker is open, and for which kind of task. */
private data class OverrideTarget(val listId: Long, val allDay: Boolean)

/** The default row's summary, with a second line counting the lists that override it. */
@Composable
private fun withOwnCount(label: String, own: Int): String =
    if (own == 0) label
    else label + "\n" + pluralStringResource(R.plurals.settings_default_reminder_lists_own, own, own)

/**
 * Whether a list follows the general default, plus its persistence when it sets
 * its own; an override stands out in the primary colour.
 */
@Composable
private fun listSourceSummary(own: Boolean, persistence: ListPersistence): AnnotatedString {
    val ownText = stringResource(R.string.settings_list_reminder_own)
    val followsText = stringResource(R.string.settings_list_reminder_follows)
    // Spelled out, so it doesn't read as a reply to "Follows the default", which is about reminder times.
    val persistenceText = listPersistenceOptionSummary(persistence, appWide = false).takeIf { persistence != ListPersistence.INHERIT }
    val primary = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        if (own) withStyle(SpanStyle(color = primary)) { append(ownText) } else append(followsText)
        if (persistenceText != null) {
            append("\n")
            withStyle(SpanStyle(color = primary)) { append(persistenceText) }
        }
    }
}

@Composable
private fun listPersistenceLabel(persistence: ListPersistence): String = stringResource(
    when (persistence) {
        ListPersistence.INHERIT -> R.string.reminder_use_default
        ListPersistence.ALWAYS -> R.string.settings_list_persistent_on
        ListPersistence.NEVER -> R.string.settings_list_persistent_off
    },
)

/** A list's persistence row: its own choice, or the app setting it follows. */
@Composable
private fun listPersistenceSummary(persistence: ListPersistence, appWide: Boolean): String =
    if (persistence == ListPersistence.INHERIT) {
        stringResource(R.string.settings_list_reminder_inherits, appWideLabel(appWide))
    } else {
        listPersistenceLabel(persistence)
    }

@Composable
private fun listPersistenceOptionSummary(persistence: ListPersistence, appWide: Boolean): String = when (persistence) {
    ListPersistence.INHERIT -> appWideLabel(appWide)
    ListPersistence.ALWAYS -> stringResource(R.string.settings_list_persistent_on_summary)
    ListPersistence.NEVER -> stringResource(R.string.settings_list_persistent_off_summary)
}

@Composable
private fun appWideLabel(persistent: Boolean): String =
    listPersistenceLabel(if (persistent) ListPersistence.ALWAYS else ListPersistence.NEVER)

/**
 * Row summary for a list: its override, or the inherited global default. With
 * [allDayMinute], the leads are all-day ones, each naming its time.
 */
@Composable
private fun listOverrideSummary(choice: ReminderOverride, globalDefault: List<ReminderLead>, allDayMinute: Int? = null): String {
    @Composable
    fun label(leads: List<ReminderLead>) =
        if (allDayMinute == null) reminderChoiceLabel(leads) else allDayChoiceLabel(leads, allDayMinute)
    return when (choice) {
        ReminderOverride.Inherit -> stringResource(R.string.settings_list_reminder_inherits, label(globalDefault))
        ReminderOverride.None -> stringResource(R.string.reminder_none)
        is ReminderOverride.Minutes -> label(choice.leads)
    }
}

/** "On the day at 10:00, 1 day before at 18:00", or "No reminder" for an empty set. */
@Composable
private fun allDayChoiceLabel(leads: List<ReminderLead>, allDayMinute: Int): String {
    if (leads.isEmpty()) return stringResource(R.string.reminder_none)
    val reminders = leads.map { it.asTaskReminder() }.sortedWith(taskReminderDisplayOrder(allDay = true, allDayMinute))
    val anchored = reminders.any { it.fromStart }
    return reminders.map { taskReminderLabel(it, allDay = true, allDayMinute, anchored) }.joinToString(", ")
}

/**
 * "30 minutes before, At due time", or "No reminder" for an empty set. Each
 * names its date once any counts from the start.
 */
@Composable
private fun reminderChoiceLabel(leads: List<ReminderLead>): String {
    if (leads.isEmpty()) return stringResource(R.string.reminder_none)
    val reminders = leads.map { it.asTaskReminder() }.sortedWith(TaskReminderOrder)
    val anchored = reminders.any { it.fromStart }
    return reminders.map { reminder ->
        reminderLabel(reminder.minutesBefore, false, reminder.fromStart, anchored)
    }.joinToString(", ")
}

/** SCHEDULE_EXACT_ALARM is user-granted from API 31; below that exact alarms need no grant. */
private fun showExactAlarmRow(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
private fun rememberExactAlarmAllowed(context: Context): Boolean {
    var allowed by remember { mutableStateOf(context.canScheduleExactAlarms()) }
    OnResume { allowed = context.canScheduleExactAlarms() }
    return allowed
}

@Composable
private fun rememberBatteryOptimizationExempt(context: Context): Boolean {
    var exempt by remember { mutableStateOf(context.isIgnoringBatteryOptimizations()) }
    OnResume { exempt = context.isIgnoringBatteryOptimizations() }
    return exempt
}

private fun Context.isIgnoringBatteryOptimizations(): Boolean =
    getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

/**
 * The system's optimisation list, falling back to the app's own info page. Not the direct
 * exemption dialog: that needs REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, which Play restricts.
 */
private fun Context.openBatteryOptimizationSettings() {
    if (runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }.isFailure) {
        runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
        }
    }
}

private fun Context.hasNotificationPermission(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

/** Whether a reminder can actually reach the user: permission, app switch and reminder channels. */
private fun Context.notificationsAllowed(): Boolean {
    if (!hasNotificationPermission() || !NotificationManagerCompat.from(this).areNotificationsEnabled()) return false
    return TaskNotifier.remindersAudible(getSystemService(NotificationManager::class.java))
}

private fun Context.openNotificationSettings() {
    runCatching {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }
}

private fun Context.openChannelSettings(channelId: String) {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, channelId),
        )
    }
}
