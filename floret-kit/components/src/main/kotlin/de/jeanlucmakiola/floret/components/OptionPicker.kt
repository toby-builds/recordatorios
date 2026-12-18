package de.jeanlucmakiola.floret.components

import android.view.WindowManager
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import de.jeanlucmakiola.floret.identity.ImeInsetsResync
import de.jeanlucmakiola.floret.identity.LocalFloretDarkTheme

/**
 * Full-screen scaffold for selection pickers: a full-bleed [Dialog] that reuses
 * [CollapsingScaffold] with a pinned single-line bar, so a picker uses the full
 * width without a tall header — it's a short selection list, so the large
 * collapsing header would only be empty space to scroll past. [content] places
 * the connected grouped rows; selecting one calls [onDismiss].
 *
 * [scrollable] forwards to [CollapsingScaffold]: leave it on unless [content]
 * scrolls itself, which a picker only needs for an option list long enough to
 * warrant a lazy container.
 *
 * **Picker richness.** Three shapes, in ascending order — take the cheapest one
 * that makes the choice obvious:
 * 1. plain option rows, when the label *is* the meaning ("English", "Dark");
 * 2. rows plus a per-option summary of the concrete effect, when the meaning is
 *    a date, a time or a number the label only names ("Next 7 days" →
 *    "30 Jul – 5 Aug"). [OptionPicker]'s `summary` covers this;
 * 3. a live preview above the rows, when the effect is *visual* and no words
 *    carry it (month grid style, dimmed past events, week start).
 *
 * A picker of the third kind **must not close when an option is tapped** — it
 * applies immediately and stays open, because closing would hide the very thing
 * the screen exists to show. The user leaves via back. The first two kinds close
 * on tap as usual.
 */
@Composable
fun FullScreenPicker(
    title: String,
    onDismiss: () -> Unit,
    predictiveBack: Boolean = false,
    scrollable: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        // A Compose Dialog owns a separate android.view.Window whose bar-icon
        // appearance is seeded from the XML theme, not from the activity window's
        // runtime edge-to-edge state — so with decorFitsSystemWindows = false it
        // draws edge-to-edge under bars whose icons don't match the active theme
        // (dark icons on a dark picker). Drive the appearance from the runtime
        // [LocalFloretDarkTheme] so it tracks the in-app light/dark choice even
        // when that diverges from the system night qualifier.
        //
        // Same window also pans by default when the keyboard opens, which —
        // combined with the content's own imePadding — leaves a fixed black gap
        // above the keyboard. Switch it to ADJUST_NOTHING so the window stays
        // full-screen and imePadding alone lifts the focused field.
        val view = LocalView.current
        val darkTheme = LocalFloretDarkTheme.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
        ImeInsetsResync()
        CollapsingScaffold(
            title = title,
            onBack = onDismiss,
            largeTopBar = false,
            predictiveBack = predictiveBack,
            scrollable = scrollable,
            actions = actions,
            content = content,
        )
    }
}

/**
 * General single-select picker, full-screen: each option is a connected grouped
 * row and the current one carries a check. The drop-in for the family's option
 * dialogs (theme, default list, reminder offset, …).
 *
 * [summary] adds a second line per option — reserve it for the option's
 * *concrete effect*, the thing its label names but doesn't spell out: the dates
 * a range resolves to, the time a format renders as, what "follow the system"
 * currently means. Returning null leaves that row single-line, so one option
 * (typically the automatic one) can carry a note the others don't need. It is
 * the cheap middle rung of the richness ladder described on [FullScreenPicker]:
 * every option shows its effect at once and stays comparable, without the cost
 * of a live preview.
 *
 * [dismissOnSelect] closes the picker on a pick (the default). Pass false for a
 * preview picker, which applies at once and stays open (see [FullScreenPicker]).
 */
@Composable
fun <T> OptionPicker(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    summary: (@Composable (T) -> String?)? = null,
    leading: (@Composable (T) -> Unit)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    predictiveBack: Boolean = false,
    dismissOnSelect: Boolean = true,
) {
    FullScreenPicker(title = title, onDismiss = onDismiss, predictiveBack = predictiveBack) {
        header?.invoke(this)
        OptionRows(
            options = options,
            selected = selected,
            label = label,
            onSelect = {
                onSelect(it)
                if (dismissOnSelect) onDismiss()
            },
            summary = summary,
            leading = leading,
        )
    }
}

/**
 * [OptionPicker]'s option list on its own: one connected run of [GroupedRow]s,
 * the current option highlighted and checked. For a picker that composes its own
 * [FullScreenPicker] — a preview above the rows, a description between — but
 * wants the standard rows underneath. [onSelect] only reports the pick; closing
 * the picker is the caller's call.
 */
@Composable
fun <T> OptionRows(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    summary: (@Composable (T) -> String?)? = null,
    leading: (@Composable (T) -> Unit)? = null,
) {
    options.forEachIndexed { index, option ->
        GroupedRow(
            title = label(option),
            summary = summary?.invoke(option),
            position = positionOf(index, options.size),
            leading = leading?.let { { it(option) } },
            onClick = { onSelect(option) },
            checked = option == selected,
        )
    }
}

/**
 * The trailing check that marks the chosen row in a full-screen picker — the
 * family's single selection affordance, so every picker (option, reminder,
 * agenda range, timezone, calendar, recurrence) marks its selection the same
 * way. Pair it with `GroupedRow(selected = true)`: the tonal highlight carries
 * the state at a glance, the check confirms it unambiguously.
 *
 * Purely decorative — the row itself owns the semantics, so it takes no
 * content description.
 */
@Composable
fun SelectedCheck() {
    Icon(
        imageVector = Icons.Rounded.Check,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
    )
}

/**
 * Multi-select sibling of [OptionPicker]: every option is a connected grouped
 * row with a trailing checkbox, checked rows carrying the same tonal highlight
 * as a picked [OptionRows] row, and a tap toggles it through [onToggle] without
 * closing the picker. Changes apply as they're made; the user leaves via back.
 * [header] sits above the rows, typically a [GroupedHint] saying what a checked
 * row means.
 */
@Composable
fun <T> MultiOptionPicker(
    title: String,
    options: List<T>,
    selected: Set<T>,
    label: @Composable (T) -> String,
    onToggle: (option: T, checked: Boolean) -> Unit,
    onDismiss: () -> Unit,
    summary: (@Composable (T) -> String?)? = null,
    leading: (@Composable (T) -> Unit)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    predictiveBack: Boolean = false,
) {
    FullScreenPicker(title = title, onDismiss = onDismiss, predictiveBack = predictiveBack) {
        header?.invoke(this)
        MultiOptionRows(
            options = options,
            selected = selected,
            label = label,
            onToggle = onToggle,
            summary = summary,
            leading = leading,
        )
    }
}

/** [MultiOptionPicker]'s option list on its own, for a picker that composes its own [FullScreenPicker]. */
@Composable
fun <T> MultiOptionRows(
    options: List<T>,
    selected: Set<T>,
    label: @Composable (T) -> String,
    onToggle: (option: T, checked: Boolean) -> Unit,
    summary: (@Composable (T) -> String?)? = null,
    leading: (@Composable (T) -> Unit)? = null,
) {
    options.forEachIndexed { index, option ->
        val checked = option in selected
        GroupedRow(
            title = label(option),
            summary = summary?.invoke(option),
            position = positionOf(index, options.size),
            leading = leading?.let { { it(option) } },
            trailing = { Checkbox(checked = checked, onCheckedChange = null) },
            checked = checked,
            // One focus target that reads as a checkbox, not a button beside one.
            modifier = Modifier.semantics {
                role = Role.Checkbox
                toggleableState = ToggleableState(checked)
            },
            onClick = { onToggle(option, !checked) },
        )
    }
}
