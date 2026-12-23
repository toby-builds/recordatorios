package de.jeanlucmakiola.agendula.ui.filters

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CalendarViewWeek
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.DueSpec
import de.jeanlucmakiola.agendula.domain.Priority
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.ui.common.ListColorChip
import de.jeanlucmakiola.agendula.ui.settings.CategoryIcon
import de.jeanlucmakiola.agendula.ui.settings.ChipAccent
import de.jeanlucmakiola.floret.components.CustomAmountEditor
import de.jeanlucmakiola.floret.components.CustomExpandRow
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GroupedHint
import de.jeanlucmakiola.floret.components.GroupedListInset
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.GroupedSurface
import de.jeanlucmakiola.floret.components.InlineTextField
import de.jeanlucmakiola.floret.components.OptionPicker
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.positionOf

/**
 * The "next N days" ranges: the presets, then a custom number. [withNone] leads
 * with a row that drops the range, for the simple editor, where it is optional.
 */
@Composable
internal fun NextDaysPicker(
    selected: Int?,
    withNone: Boolean,
    onSelect: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    FullScreenPicker(title = stringResource(R.string.filter_next_days_title), onDismiss = onDismiss) {
        val pick = { days: Int? ->
            onSelect(days)
            onDismiss()
        }
        if (withNone) {
            GroupedRow(
                title = stringResource(R.string.filter_next_days_off),
                position = Position.Alone,
                checked = selected == null,
                onClick = { pick(null) },
            )
            Spacer(Modifier.height(16.dp))
        }
        NextDaysRows(selected, onPick = pick, first = 0, count = NEXT_DAYS_PRESETS.size + 1)
    }
}

/**
 * The preset "next N days" rows and the custom one, at [first] of a run of
 * [count] rows; [onPick] gets the number of days.
 */
@Composable
private fun NextDaysRows(selected: Int?, onPick: (Int) -> Unit, first: Int, count: Int) {
    NEXT_DAYS_PRESETS.forEachIndexed { index, days ->
        GroupedRow(
            title = dueLabel(DueSpec.NextDays(days)),
            position = positionOf(first + index, count),
            checked = selected == days,
            onClick = { onPick(days) },
        )
    }
    val custom = selected != null && selected !in NEXT_DAYS_PRESETS
    var expanded by rememberSaveable { mutableStateOf(false) }
    var amountText by rememberSaveable { mutableStateOf(selected?.takeIf { custom }?.toString().orEmpty()) }
    val value = amountText.toIntOrNull()?.takeIf { it in 1..NEXT_DAYS_MAX }
    CustomExpandRow(
        title = if (custom) {
            stringResource(R.string.reminder_custom_with_value, dueLabel(DueSpec.NextDays(selected!!)))
        } else {
            stringResource(R.string.reminder_custom)
        },
        position = positionOf(first + NEXT_DAYS_PRESETS.size, count),
        expanded = expanded,
        onExpandedChange = { expanded = it },
        checked = custom,
    ) {
        CustomAmountEditor(
            amountText = amountText,
            onAmountChange = { amountText = it },
            preview = value?.let { pluralStringResource(R.plurals.filter_due_next_days, it, it) }
                ?: stringResource(R.string.filter_next_days_amount),
            setLabel = stringResource(R.string.reminder_custom_set),
            confirmEnabled = value != null,
            onConfirm = { value?.let(onPick) },
            placeholder = "7",
        )
    }
}

/** A due (or, with [start], start) condition's value: a window, this week or month, or the next N days. */
@Composable
internal fun DuePicker(selected: DueSpec?, onSelect: (DueSpec) -> Unit, onDismiss: () -> Unit, start: Boolean = false) {
    val title = stringResource(if (start) R.string.filter_field_start else R.string.filter_field_due)
    FullScreenPicker(title = title, onDismiss = onDismiss) {
        val pick = { spec: DueSpec ->
            onSelect(spec)
            onDismiss()
        }
        val choices = if (start) START_CHOICES else DUE_CHOICES
        choices.forEachIndexed { index, spec ->
            GroupedRow(
                title = if (start) startLabel(spec) else dueLabel(spec),
                position = positionOf(index, choices.size),
                checked = spec == selected,
                onClick = { pick(spec) },
            )
        }
        GroupedSectionHeader(stringResource(R.string.filter_next_days_title))
        NextDaysRows(
            selected = (selected as? DueSpec.NextDays)?.days,
            onPick = { pick(DueSpec.NextDays(it)) },
            first = 0,
            count = NEXT_DAYS_PRESETS.size + 1,
        )
        Spacer(Modifier.height(16.dp))
    }
}

/** What a new or changed condition checks. */
@Composable
internal fun FieldPicker(selected: RuleField?, onSelect: (RuleField) -> Unit, onDismiss: () -> Unit) {
    OptionPicker(
        title = stringResource(R.string.filter_field_title),
        options = RuleField.entries,
        selected = selected,
        label = { fieldLabel(it!!) },
        leading = { Icon(fieldIcon(it!!), contentDescription = null) },
        onSelect = { it?.let(onSelect) },
        onDismiss = onDismiss,
    )
}

/**
 * The lists a list condition names, ticked on and off; [onDone] takes them, and
 * only while there is one.
 */
@Composable
internal fun ListsPicker(
    lists: List<TaskList>,
    selected: Set<Long>,
    onDone: (Set<Long>) -> Unit,
    onDismiss: () -> Unit,
) {
    var picked by remember { mutableStateOf(selected) }
    FullScreenPicker(
        title = stringResource(R.string.filter_section_lists),
        onDismiss = onDismiss,
        actions = {
            TextButton(
                onClick = {
                    onDone(picked)
                    onDismiss()
                },
                enabled = picked.isNotEmpty(),
                modifier = Modifier.padding(end = 8.dp),
            ) { Text(stringResource(R.string.picker_done)) }
        },
    ) {
        if (lists.isEmpty()) {
            GroupedHint(stringResource(R.string.filter_lists_none))
            return@FullScreenPicker
        }
        val showAccount = lists.mapTo(HashSet()) { it.accountName }.size > 1
        lists.forEachIndexed { index, list ->
            ChoiceRow(
                title = list.name,
                summary = list.accountName.takeIf { showAccount },
                position = positionOf(index, lists.size),
                selected = list.id in picked,
                leading = { ListColorChip(list.color) },
                onClick = { picked = picked.toggle(list.id) },
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** The tag a tag condition names: one in use, or another one typed in. */
@Composable
internal fun TagPicker(tags: List<String>, selected: String?, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val options = remember(tags, selected) {
        (tags + listOfNotNull(selected)).distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
    }
    val pick = { tag: String ->
        onSelect(tag)
        onDismiss()
    }
    FullScreenPicker(title = stringResource(R.string.filter_section_tags), onDismiss = onDismiss) {
        if (options.isEmpty()) GroupedHint(stringResource(R.string.filter_tags_none))
        val count = options.size + 1
        options.forEachIndexed { index, tag ->
            GroupedRow(
                title = tag,
                position = positionOf(index, count),
                checked = tag == selected,
                onClick = { pick(tag) },
            )
        }
        OtherTagRow(position = positionOf(options.size, count), known = options, startExpanded = options.isEmpty(), onAdd = pick)
        Spacer(Modifier.height(16.dp))
    }
}

/**
 * The "Other tag…" row closing a run of tag rows: it opens a field for a tag no
 * open task carries yet, and [onAdd] gets the tag typed, trimmed, in the
 * spelling of one of [known] that differs only in case.
 */
@Composable
internal fun OtherTagRow(position: Position, known: List<String>, onAdd: (String) -> Unit, startExpanded: Boolean = false) {
    var expanded by rememberSaveable { mutableStateOf(startExpanded) }
    var typed by rememberSaveable { mutableStateOf("") }
    val add = {
        typed.trim().takeIf { it.isNotEmpty() }?.let { tag ->
            // Tags match exactly, so one differing only in case takes the spelling in use.
            onAdd(known.firstOrNull { it.equals(tag, ignoreCase = true) } ?: tag)
            typed = ""
            expanded = false
        }
    }
    CustomExpandRow(
        title = stringResource(R.string.filter_tag_other),
        position = position,
        expanded = expanded,
        onExpandedChange = { expanded = it },
    ) {
        GroupedSurface(position = Position.Bottom, modifier = Modifier.padding(horizontal = GroupedListInset)) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InlineTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    placeholder = stringResource(R.string.filter_tag_other_hint),
                    capitalization = KeyboardCapitalization.None,
                    imeAction = ImeAction.Done,
                    onImeAction = { add() },
                    modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                )
                TextButton(onClick = { add() }, enabled = typed.isNotBlank()) {
                    Text(stringResource(R.string.reminder_custom_set))
                }
            }
        }
    }
}

/** The priority a priority condition asks for at least. */
@Composable
internal fun PriorityPicker(selected: Priority?, onSelect: (Priority) -> Unit, onDismiss: () -> Unit) {
    OptionPicker(
        title = stringResource(R.string.filter_section_priority),
        options = PRIORITY_CHOICES,
        selected = selected,
        label = { priorityName(it!!) },
        onSelect = { it?.let(onSelect) },
        onDismiss = onDismiss,
    )
}

/**
 * Where new rules start: empty, or one of the [FilterTemplate]s. *Next actions*
 * first asks which of [lists] holds them, which can be skipped. [onStart] gets
 * the template (`null` for empty), that list, and the template's name for an
 * unnamed filter; [onDismiss] leaves without starting.
 */
@Composable
internal fun TemplateChooser(
    title: String,
    lists: List<TaskList>,
    onStart: (template: FilterTemplate?, nextList: Long?, name: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var askingList by rememberSaveable { mutableStateOf(false) }
    if (askingList) {
        val name = stringResource(templateName(FilterTemplate.NEXT_ACTIONS))
        NextListPicker(
            lists = lists,
            onPick = { onStart(FilterTemplate.NEXT_ACTIONS, it, name) },
            onDismiss = { askingList = false },
        )
        return
    }
    val names = FilterTemplate.entries.associateWith { stringResource(templateName(it)) }
    FullScreenPicker(title = title, onDismiss = onDismiss) {
        GroupedRow(
            title = stringResource(R.string.filter_template_empty),
            summary = stringResource(R.string.filter_template_empty_hint),
            position = Position.Alone,
            leading = { CategoryIcon(Icons.Rounded.Add, ChipAccent.Primary) },
            onClick = { onStart(null, null, null) },
        )
        GroupedSectionHeader(stringResource(R.string.filter_templates_header))
        FilterTemplate.entries.forEachIndexed { index, template ->
            val (name, hint, icon) = templateLabels(template)
            GroupedRow(
                title = stringResource(name),
                summary = stringResource(hint),
                position = positionOf(index, FilterTemplate.entries.size),
                leading = { CategoryIcon(icon, ChipAccent.Primary) },
                onClick = {
                    if (template == FilterTemplate.NEXT_ACTIONS) askingList = true else onStart(template, null, names[template])
                },
            )
        }
        GroupedHint(stringResource(R.string.filter_templates_note), verticalPadding = 8.dp)
        Spacer(Modifier.height(16.dp))
    }
}

/** Which list holds the next actions; [onPick] gets `null` when skipped, for the tag alone. */
@Composable
private fun NextListPicker(lists: List<TaskList>, onPick: (Long?) -> Unit, onDismiss: () -> Unit) {
    FullScreenPicker(
        title = stringResource(R.string.filter_template_gtd_list_title),
        onDismiss = onDismiss,
        actions = {
            TextButton(onClick = { onPick(null) }, modifier = Modifier.padding(end = 8.dp)) {
                Text(stringResource(R.string.filter_template_gtd_skip))
            }
        },
    ) {
        GroupedHint(stringResource(R.string.filter_template_gtd_list_hint))
        Spacer(Modifier.height(8.dp))
        val showAccount = lists.mapTo(HashSet()) { it.accountName }.size > 1
        lists.forEachIndexed { index, list ->
            GroupedRow(
                title = list.name,
                summary = list.accountName.takeIf { showAccount },
                position = positionOf(index, lists.size),
                leading = { ListColorChip(list.color) },
                onClick = { onPick(list.id) },
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** The name a filter made from [template] starts with. */
private fun templateName(template: FilterTemplate): Int =
    if (template == FilterTemplate.NEXT_ACTIONS) R.string.filter_template_gtd_name else templateLabels(template).first

private fun templateLabels(template: FilterTemplate): Triple<Int, Int, ImageVector> = when (template) {
    FilterTemplate.NEXT_ACTIONS -> Triple(R.string.filter_template_gtd, R.string.filter_template_gtd_hint, Icons.Rounded.Bolt)
    FilterTemplate.THIS_WEEK -> Triple(R.string.filter_template_week, R.string.filter_template_week_hint, Icons.Rounded.CalendarViewWeek)
    FilterTemplate.THIS_MONTH -> Triple(R.string.filter_template_month, R.string.filter_template_month_hint, Icons.Rounded.CalendarMonth)
    FilterTemplate.HIGH_PRIORITY -> Triple(R.string.filter_template_high, R.string.filter_template_high_hint, Icons.Rounded.Flag)
    FilterTemplate.WAITING_FOR -> Triple(R.string.filter_template_waiting, R.string.filter_template_waiting_hint, Icons.Rounded.Schedule)
    FilterTemplate.NO_DATE -> Triple(R.string.filter_template_no_date, R.string.filter_template_no_date_hint, Icons.Rounded.EventBusy)
}

@Composable
internal fun fieldLabel(field: RuleField): String = stringResource(
    when (field) {
        RuleField.LIST -> R.string.filter_field_list
        RuleField.TAG -> R.string.filter_field_tag
        RuleField.PRIORITY -> R.string.filter_field_priority
        RuleField.DUE -> R.string.filter_field_due
        RuleField.START -> R.string.filter_field_start
    },
)

internal fun fieldIcon(field: RuleField): ImageVector = when (field) {
    RuleField.LIST -> Icons.AutoMirrored.Rounded.ListAlt
    RuleField.TAG -> Icons.Rounded.Sell
    RuleField.PRIORITY -> Icons.Rounded.Flag
    RuleField.DUE -> Icons.Rounded.Event
    RuleField.START -> Icons.Rounded.PlayCircleOutline
}
