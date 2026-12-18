package de.jeanlucmakiola.agendula.ui.quickadd

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.QuickAddContext
import de.jeanlucmakiola.agendula.domain.QuickAddKeywords
import de.jeanlucmakiola.agendula.domain.QuickAddParse
import de.jeanlucmakiola.agendula.domain.QuickAddSyntax
import de.jeanlucmakiola.agendula.domain.QuickDue
import de.jeanlucmakiola.agendula.domain.QuickToken
import de.jeanlucmakiola.agendula.domain.ShortDateFormat
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.ui.common.ActionShapes
import de.jeanlucmakiola.agendula.ui.common.LocalFirstDayOfWeek
import de.jeanlucmakiola.agendula.ui.common.LocalUse24HourFormat
import de.jeanlucmakiola.agendula.ui.common.formatMinuteOfDay
import de.jeanlucmakiola.agendula.ui.common.rememberDayFormat
import de.jeanlucmakiola.floret.components.ActionButton
import de.jeanlucmakiola.floret.components.InlineTextField
import de.jeanlucmakiola.floret.components.SnackChip
import de.jeanlucmakiola.floret.components.pastelize
import de.jeanlucmakiola.floret.identity.FloretDensity
import de.jeanlucmakiola.floret.identity.byDensity
import de.jeanlucmakiola.floret.identity.rememberReduceMotion
import de.jeanlucmakiola.floret.locale.currentLocale
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * The quick-add bar at the bottom of a view or list: a field reading the `@date`
 * and `+list` syntax as it is typed (see [QuickAddSyntax]), its tokens marked and
 * what they stand for shown as chips above it. [onAdd] takes what was typed and
 * empties [text]; [onExpand] opens it in the full editor instead, leaving it in
 * the bar in case the editor is left without saving. Rides above the keyboard and
 * clears the navigation bar.
 */
@Composable
fun QuickAddBar(
    text: String,
    onTextChange: (String) -> Unit,
    lists: List<TaskList>,
    onAdd: (QuickAddParse) -> Unit,
    onExpand: (QuickAddParse) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = rememberQuickAddContext(lists)
    val parse = remember(text, context) { QuickAddSyntax.parse(text, context) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.ime
                    .union(WindowInsets.navigationBars)
                    .union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
            ),
    ) {
        QuickAddChips(parse, context.today)
        QuickAddField(
            text = text,
            onTextChange = onTextChange,
            canSubmit = parse.title.isNotBlank(),
            // Read again as it is sent, should the day or a lone time have moved on since it was typed.
            onSubmit = { onAdd(QuickAddSyntax.parse(text, context.atNow())) },
            onExpand = { onExpand(QuickAddSyntax.parse(text, context.atNow())) },
            tokens = parse.tokens,
            elevated = true,
        )
    }
}

/** What [QuickAddSyntax] reads against here: today, the week start, the locale's words and date form, and [lists]. */
@Composable
private fun rememberQuickAddContext(lists: List<TaskList>): QuickAddContext {
    val locale = currentLocale()
    val resources = LocalContext.current.resources
    val weekStart = LocalFirstDayOfWeek.current
    val keywords = remember(locale, resources) {
        QuickAddKeywords.English + QuickAddKeywords.fromTranslations { name -> KEYWORD_RESOURCES[name]?.let(resources::getString) }
    }
    val shortDate = remember(locale) { ShortDateFormat.of(locale) }
    // Ticks each minute, so the chips follow a lone @time to tomorrow, and the day past midnight.
    val minute by produceState(LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)) {
        while (true) {
            val next = value.plusMinutes(1)
            delay(Duration.between(LocalDateTime.now(), next).toMillis().coerceAtLeast(0) + 1)
            value = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
        }
    }
    return remember(minute, weekStart, keywords, shortDate, lists) {
        QuickAddContext(minute.toLocalDate(), weekStart, keywords, shortDate, lists, minute.toLocalTime())
    }
}

/** This context read at this moment. */
private fun QuickAddContext.atNow(): QuickAddContext {
    val now = LocalDateTime.now()
    return copy(today = now.toLocalDate(), now = now.toLocalTime())
}

private val KEYWORD_RESOURCES: Map<String, Int> = mapOf(
    QuickAddKeywords.TODAY to R.string.quick_add_keyword_today,
    QuickAddKeywords.TOMORROW to R.string.quick_add_keyword_tomorrow,
    QuickAddKeywords.NEXT_WEEK to R.string.quick_add_keyword_next_week,
    QuickAddKeywords.weekdayName(java.time.DayOfWeek.MONDAY) to R.string.quick_add_keyword_monday,
    QuickAddKeywords.weekdayName(java.time.DayOfWeek.TUESDAY) to R.string.quick_add_keyword_tuesday,
    QuickAddKeywords.weekdayName(java.time.DayOfWeek.WEDNESDAY) to R.string.quick_add_keyword_wednesday,
    QuickAddKeywords.weekdayName(java.time.DayOfWeek.THURSDAY) to R.string.quick_add_keyword_thursday,
    QuickAddKeywords.weekdayName(java.time.DayOfWeek.FRIDAY) to R.string.quick_add_keyword_friday,
    QuickAddKeywords.weekdayName(java.time.DayOfWeek.SATURDAY) to R.string.quick_add_keyword_saturday,
    QuickAddKeywords.weekdayName(java.time.DayOfWeek.SUNDAY) to R.string.quick_add_keyword_sunday,
    QuickAddKeywords.DAYS to R.string.quick_add_keyword_days,
    QuickAddKeywords.WEEKS to R.string.quick_add_keyword_weeks,
    QuickAddKeywords.MONTHS to R.string.quick_add_keyword_months,
)

/** The due day and list [parse] found, as chips; announced as they change. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickAddChips(parse: QuickAddParse, today: LocalDate) {
    val due = parse.due
    val list = parse.list
    val reduceMotion = rememberReduceMotion()
    AnimatedVisibility(
        visible = due != null || list != null,
        enter = if (reduceMotion) EnterTransition.None else fadeIn() + expandVertically(),
        exit = if (reduceMotion) ExitTransition.None else fadeOut() + shrinkVertically(),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            if (due != null) {
                val label = dueLabel(due, today)
                QuickChip(
                    label = label,
                    description = stringResource(R.string.quick_add_due_chip, label),
                    leading = { Icon(Icons.Rounded.Event, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
            if (list != null) {
                val dot = pastelize(list.color, isSystemInDarkTheme())
                QuickChip(
                    label = list.name,
                    description = stringResource(R.string.quick_add_list_chip, list.name),
                    leading = { Box(Modifier.size(10.dp).background(dot, CircleShape)) },
                )
            }
        }
    }
}

@Composable
private fun dueLabel(due: QuickDue, today: LocalDate): String {
    val day = rememberDayFormat().format(due.date, today)
    val time = due.time ?: return day
    return "$day · ${formatMinuteOfDay(time.hour * 60 + time.minute, LocalUse24HourFormat.current, currentLocale())}"
}

@Composable
private fun QuickChip(label: String, description: String, leading: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.clearAndSetSemantics { contentDescription = description },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.heightIn(min = 32.dp).padding(horizontal = 8.dp),
        ) {
            leading()
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The rounded quick-add field: a title, [tokens] in it marked. [onExpand], when
 * set, adds a button to open the full editor. Shared with the onboarding step
 * that previews the bottom bar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QuickAddField(
    text: String,
    onTextChange: (String) -> Unit,
    canSubmit: Boolean,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    onExpand: (() -> Unit)? = null,
    tokens: List<QuickToken> = emptyList(),
    elevated: Boolean = false,
) {
    // Compose keeps a TextField focused (cursor blinking) even after the keyboard
    // is dismissed by a tap outside it — so when the IME hides, drop focus too.
    val focusManager = LocalFocusManager.current
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) {
        if (!imeVisible) focusManager.clearFocus()
    }
    val tokenStyle = SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
    val highlight = remember(tokens, tokenStyle) { TokenHighlight(tokens, tokenStyle) }
    Surface(
        shape = RoundedCornerShape(22.dp),
        // Floating use (bottom quick-add) steps up to the brightest container tone
        // — a real step above the surfaceContainerHigh task cards — and lifts off
        // the list with a heavier shadow, so it doesn't blend into the rows.
        color = if (elevated) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        shadowElevation = if (elevated) 8.dp else 0.dp,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = FloretDensity.cardRowInset),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = byDensity(56.dp, 48.dp))
                .padding(start = 16.dp, end = 4.dp),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Box(modifier = Modifier.weight(1f)) {
                InlineTextField(
                    value = text,
                    onValueChange = onTextChange,
                    placeholder = stringResource(R.string.add_task_hint),
                    textStyle = MaterialTheme.typography.bodyLarge,
                    imeAction = ImeAction.Done,
                    onImeAction = { if (canSubmit) onSubmit() },
                    visualTransformation = highlight,
                )
            }
            if (onExpand != null) {
                ActionButton(
                    shape = ActionShapes.ExpandQuickAdd,
                    icon = Icons.Rounded.OpenInFull,
                    contentDescription = stringResource(R.string.quick_add_expand),
                    onClick = onExpand,
                    iconSize = 20.dp,
                )
            }
            if (canSubmit) {
                IconButton(onClick = onSubmit) {
                    Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.cd_add_task))
                }
            } else if (onExpand == null) {
                Spacer(Modifier.width(12.dp))
            }
        }
    }
}

/** Marks [tokens] in [style], leaving the text as it is. */
private class TokenHighlight(private val tokens: List<QuickToken>, private val style: SpanStyle) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (tokens.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val marked = AnnotatedString.Builder(text).apply {
            tokens.forEach { if (it.end <= text.length) addStyle(style, it.start, it.end) }
        }.toAnnotatedString()
        return TransformedText(marked, OffsetMapping.Identity)
    }

    override fun equals(other: Any?) = other is TokenHighlight && other.tokens == tokens && other.style == style

    override fun hashCode() = 31 * tokens.hashCode() + style.hashCode()
}

/** [receipt] as the screen's snack chip; a task that went elsewhere offers to open its list. */
@Composable
fun QuickAddReceiptChip(receipt: QuickAddReceipt, onOpenList: (Long) -> Unit) {
    when (receipt) {
        is QuickAddReceipt.NotShown -> SnackChip(
            visible = true,
            message = stringResource(R.string.quick_add_not_shown, receipt.listName),
            actionLabel = stringResource(R.string.quick_add_open),
            onAction = { onOpenList(receipt.listId) },
            onClick = { onOpenList(receipt.listId) },
        )
        is QuickAddReceipt.Added -> SnackChip(visible = true, message = stringResource(R.string.quick_add_added, receipt.listName))
        is QuickAddReceipt.Failed -> SnackChip(visible = true, message = stringResource(R.string.edit_save_failed))
    }
}

/** A plain, unmarked quick-add field for a preview: nothing happens on it. */
@Composable
internal fun QuickAddFieldPreview(modifier: Modifier = Modifier) {
    var text by remember { mutableStateOf("") }
    QuickAddField(text = text, onTextChange = { text = it }, canSubmit = false, onSubmit = {}, modifier = modifier, elevated = true)
}
