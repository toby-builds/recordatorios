package de.jeanlucmakiola.agendula.ui.edit

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.calendarDate
import de.jeanlucmakiola.agendula.ui.common.DatePickerAlert
import de.jeanlucmakiola.agendula.ui.common.LocalUse24HourFormat
import de.jeanlucmakiola.agendula.ui.common.TimePickerAlert
import de.jeanlucmakiola.agendula.ui.common.formatMinuteOfDay
import de.jeanlucmakiola.agendula.ui.common.rememberDayFormat
import de.jeanlucmakiola.agendula.ui.common.toLocalTime
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.positionOf
import de.jeanlucmakiola.floret.locale.currentLocale
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.time.Instant

/**
 * Start / due picker (#101): quick dates and preset times of day in one
 * full-screen sheet, so either half can be changed without walking through the
 * other, and "No time" for a date alone. A tap that completes the value applies
 * it and closes: any time, "No time", or a date for a value that is already
 * set. A date for an empty value is staged with a default time and committed by
 * Done, unless [dateOnly] (the other end has no time either), where it applies
 * as a date alone. Back discards anything staged.
 *
 * [initial] is read as all-day when [allDay], and its time only when
 * [hasTime]. [linkedNote] explains a store where the other end's time comes
 * and goes with this one's. [notBefore] / [notAfter] keep a date or time filled
 * in for an empty value on the right side of the other end (the start for a
 * due, the due for a start). [onChange] gets the date and the time, null for none.
 */
@Composable
internal fun DateTimePickerSheet(
    title: String,
    initial: Instant?,
    allDay: Boolean,
    hasTime: Boolean,
    dateOnly: Boolean,
    linkedNote: String?,
    notBefore: LocalDateTime?,
    notAfter: LocalDateTime?,
    onChange: (LocalDate, LocalTime?) -> Unit,
    onDismiss: () -> Unit,
    requireTime: Boolean = false,
) {
    val staging = (initial == null || (requireTime && !hasTime)) && (!dateOnly || requireTime)
    var date by rememberSaveable { mutableStateOf(initial?.calendarDate(allDay)) }
    var time by rememberSaveable { mutableStateOf(initial?.takeIf { hasTime }?.toLocalTime()) }
    var showCalendar by rememberSaveable { mutableStateOf(false) }
    var showClock by rememberSaveable { mutableStateOf(false) }

    val today = LocalDate.now()
    val is24Hour = LocalUse24HourFormat.current
    val locale = currentLocale()
    val dayFormat = rememberDayFormat()
    fun dayLabel(d: LocalDate) = dayFormat.format(d, today)
    fun timeLabel(t: LocalTime) = formatMinuteOfDay(t.hour * 60 + t.minute, is24Hour, locale)

    fun stagedTime(d: LocalDate) = defaultPickerTime(d, LocalDateTime.now(), notBefore, notAfter)

    fun commit(d: LocalDate, t: LocalTime?) {
        onChange(d, t)
        onDismiss()
    }
    fun pickDate(d: LocalDate) {
        if (staging) {
            date = d
            time = stagedTime(d)
        } else {
            commit(d, time)
        }
    }
    fun pickTime(t: LocalTime) {
        commit(date ?: defaultPickerDate(t, LocalDateTime.now(), notBefore, notAfter), t)
    }

    FullScreenPicker(
        title = title,
        onDismiss = onDismiss,
        actions = {
            if (staging) {
                TextButton(
                    onClick = { date?.let { commit(it, time ?: stagedTime(it)) } },
                    enabled = date != null,
                ) { Text(stringResource(R.string.picker_done)) }
            }
        },
    ) {
        val quickDate = date?.let { QuickDate.of(it, today) }
        val dateRows = QuickDate.entries.size + 1
        GroupedSectionHeader(stringResource(R.string.picker_section_date))
        QuickDate.entries.forEachIndexed { index, quick ->
            GroupedRow(
                title = stringResource(quick.labelRes),
                summary = dayLabel(quick.resolve(today)),
                position = positionOf(index, dateRows),
                checked = quick == quickDate,
                onClick = { pickDate(quick.resolve(today)) },
            )
        }
        val customDate = date?.takeIf { quickDate == null }
        GroupedRow(
            title = stringResource(R.string.picker_date_pick),
            summary = customDate?.let(::dayLabel),
            position = positionOf(QuickDate.entries.size, dateRows),
            checked = customDate != null,
            onClick = { showCalendar = true },
        )

        val quickTime = time?.let { QuickTime.of(it) }
        val timeRows = QuickTime.entries.size + if (requireTime) 1 else 2
        Spacer(Modifier.height(8.dp))
        GroupedSectionHeader(stringResource(R.string.picker_section_time))
        QuickTime.entries.forEachIndexed { index, quick ->
            GroupedRow(
                title = stringResource(quick.labelRes),
                summary = timeLabel(quick.time),
                position = positionOf(index, timeRows),
                checked = quick == quickTime,
                onClick = { pickTime(quick.time) },
            )
        }
        val customTime = time?.takeIf { quickTime == null }
        GroupedRow(
            title = stringResource(R.string.picker_time_custom),
            summary = customTime?.let(::timeLabel),
            position = positionOf(QuickTime.entries.size, timeRows),
            checked = customTime != null,
            onClick = { showClock = true },
        )
        if (!requireTime) GroupedRow(
            title = stringResource(R.string.picker_time_none),
            position = positionOf(QuickTime.entries.size + 1, timeRows),
            checked = date != null && time == null,
            onClick = { commit(date ?: defaultNoTimeDate(today, notBefore, notAfter), null) },
        )
        linkedNote?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }

    if (showCalendar) {
        DatePickerAlert(
            initial = date ?: today,
            onConfirm = {
                showCalendar = false
                pickDate(it)
            },
            onDismiss = { showCalendar = false },
        )
    }

    if (showClock) {
        TimePickerAlert(
            initial = time ?: stagedTime(date ?: today),
            onConfirm = {
                showClock = false
                pickTime(it)
            },
            onDismiss = { showClock = false },
        )
    }
}

private val QuickDate.labelRes: Int
    get() = when (this) {
        QuickDate.Today -> R.string.picker_date_today
        QuickDate.Tomorrow -> R.string.picker_date_tomorrow
        QuickDate.NextWeek -> R.string.picker_date_next_week
    }

private val QuickTime.labelRes: Int
    get() = when (this) {
        QuickTime.Morning -> R.string.picker_time_morning
        QuickTime.Noon -> R.string.picker_time_noon
        QuickTime.Afternoon -> R.string.picker_time_afternoon
        QuickTime.Evening -> R.string.picker_time_evening
    }
