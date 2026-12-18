package de.jeanlucmakiola.floret.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.floret.identity.collapseExit
import de.jeanlucmakiola.floret.identity.expandEnter
import de.jeanlucmakiola.floret.identity.reducibleSpec

/**
 * A [GroupedRow] with a trailing [Switch], where a tap anywhere on the row flips
 * it — the family's settings toggle. [enabled] false dims the row and disables
 * both the row and the switch. [container] tints the row as on [GroupedRow].
 */
@Composable
fun GroupedSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    position: Position,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
    container: Color? = null,
    leading: @Composable (() -> Unit)? = null,
) {
    GroupedRow(
        title = title,
        position = position,
        modifier = modifier,
        summary = summary,
        dimmed = !enabled,
        container = container,
        leading = leading,
        trailing = {
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        },
        onClick = if (enabled) ({ onCheckedChange(!checked) }) else null,
    )
}

/**
 * A [GroupedSurface] with [title] and the current [valueLabel] over a [Slider],
 * for a continuous setting such as an opacity. [steps] and [valueRange] go to
 * the slider as they are; [titleAccessory] sits right after the title, e.g. an [InfoPopover].
 */
@Composable
fun GroupedSliderRow(
    title: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    position: Position,
    modifier: Modifier = Modifier,
    valueLabel: String? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    titleAccessory: @Composable (() -> Unit)? = null,
) {
    GroupedSurface(position = position, modifier = modifier.padding(horizontal = GroupedListInset)) {
        Column(modifier = Modifier.padding(start = GroupedListInset, end = GroupedListInset, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (titleAccessory != null) {
                    Spacer(Modifier.width(4.dp))
                    titleAccessory()
                }
                Spacer(Modifier.weight(1f))
                if (valueLabel != null) {
                    Text(
                        text = valueLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = valueRange,
                steps = steps,
                enabled = enabled,
                modifier = Modifier.semantics { contentDescription = title },
            )
        }
    }
}

/**
 * The "Custom…" row that closes a presets-plus-custom picker: a [GroupedRow] that
 * toggles [expanded] on tap and reveals [editor] beneath it (typically a
 * [CustomAmountEditor]). Expanded, the row takes [Position.Top] so it and the
 * editor read as one container; collapsed it sits at [position].
 *
 * [checked] marks the custom value as the current choice, as on the preset rows;
 * the caller names it through [title]/[summary].
 */
@Composable
fun CustomExpandRow(
    title: String,
    position: Position,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    checked: Boolean = false,
    editor: @Composable () -> Unit,
) {
    Column(modifier) {
        GroupedRow(
            title = title,
            summary = summary,
            position = if (expanded) Position.Top else position,
            onClick = { onExpandedChange(!expanded) },
            checked = checked,
        )
        AnimatedVisibility(
            visible = expanded,
            enter = expandEnter(),
            exit = collapseExit(),
        ) {
            editor()
        }
    }
}

/**
 * Muted supporting text outside the cards — under a [GroupedSectionHeader], or
 * above a picker's rows — inset to [GroupedListInset] so it shares their edge.
 * [style] and [verticalPadding] cover the denser variants (`bodySmall`, 8dp under
 * a picker title).
 */
@Composable
fun GroupedHint(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    verticalPadding: Dp = 4.dp,
) {
    Text(
        text = text,
        style = style,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = GroupedListInset, vertical = verticalPadding),
    )
}

/**
 * The open/shut chevron for a row that folds content beneath it; turns over as
 * [expanded] changes. Decorative — the row carries the semantics.
 */
@Composable
fun ExpandIcon(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val turn by animateFloatAsState(if (expanded) 180f else 0f, reducibleSpec(spring()), label = "expand-icon")
    Icon(
        imageVector = Icons.Rounded.KeyboardArrowDown,
        contentDescription = null,
        tint = tint,
        modifier = modifier.rotate(turn),
    )
}
