package de.jeanlucmakiola.floret.components

import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.floret.identity.LocalCompactLayout
import de.jeanlucmakiola.floret.identity.FloretDensity
import de.jeanlucmakiola.floret.identity.reducibleSpec

/**
 * Position of a row within a grouped list (the Android-15 settings pattern): a
 * run of rows shares one rounded container, full corners at the group's outer
 * edges and small corners between, separated by small gaps. The family's
 * canonical grouped-row primitive.
 */
enum class Position { Top, Middle, Bottom, Alone }

fun positionOf(index: Int, count: Int): Position = when {
    count <= 1 -> Position.Alone
    index == 0 -> Position.Top
    index == count - 1 -> Position.Bottom
    else -> Position.Middle
}

/**
 * The inset a grouped list keeps from the screen edge.
 *
 * Exported because it is a *shared* line, not a private detail of [GroupedRow]:
 * everything that sits outside the cards but belongs to them — section headers,
 * hints, picker descriptions — has to start on the same edge, or the page reads
 * as two ragged columns. Take this value rather than writing 16.dp again.
 */
val GroupedListInset = 16.dp

/**
 * The label above a run of [GroupedRow]s, for a page whose groups are named
 * rather than merely spaced apart — a settings hub that separates how the app
 * behaves from what it is.
 *
 * Small, `primary`, and inset to [GroupedListInset] so it shares the left
 * margin of the cards it names. Converged from Calendula's settings hub, where
 * the recipe was written; a caller separates one group from the next with its
 * own 8dp spacer, since a hub's first header follows the About card rather than
 * another group.
 */
@Composable
fun GroupedSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(
            start = GroupedListInset,
            end = GroupedListInset,
            top = 16.dp,
            bottom = 4.dp,
        ),
    )
}

/** Corner radii for a grouped segment: full at the group's outer edges, small between. */
fun groupedShape(position: Position, full: Dp, small: Dp): Shape = when (position) {
    Position.Alone -> RoundedCornerShape(full)
    Position.Top -> RoundedCornerShape(topStart = full, topEnd = full, bottomStart = small, bottomEnd = small)
    Position.Middle -> RoundedCornerShape(small)
    Position.Bottom -> RoundedCornerShape(topStart = small, topEnd = small, bottomStart = full, bottomEnd = full)
}

/**
 * One segment of a grouped list: a tonal [Surface] whose corner radii come from
 * [position] (so a run reads as a single rounded card), with a small gap below
 * all but the last. Corners morph rounder on press — the expressive shape play.
 * The caller supplies [content] and any horizontal inset via [modifier], so the
 * same primitive serves both the 16dp-inset lists and full-width detail cards.
 *
 * Set [gapBelow] to false to suppress that 2dp separation — for a caller that
 * owns uniform spacing itself, e.g. [ReorderableColumn], where every slot must
 * share the same pitch for the drag maths to line up.
 *
 * [onLongClick] adds a long-press to the same surface (with the platform's
 * long-press haptic), for lists that enter a selection mode from a row.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun GroupedSurface(
    position: Position,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    gapBelow: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val cornerSpec = reducibleSpec(spring(visibilityThreshold = Dp.VisibilityThreshold))
    val full by animateDpAsState(if (pressed) 36.dp else 22.dp, cornerSpec, label = "fullCorner")
    val small by animateDpAsState(if (pressed) 36.dp else 6.dp, cornerSpec, label = "smallCorner")
    val shape = groupedShape(position, full, small)
    val gap = when {
        !gapBelow -> Modifier
        position == Position.Top || position == Position.Middle -> Modifier.padding(bottom = 2.dp)
        else -> Modifier
    }
    val base = modifier.fillMaxWidth().then(gap).revealOnFocus()
    val haptics = LocalHapticFeedback.current
    when {
        onLongClick != null -> Surface(
            color = color,
            shape = shape,
            modifier = base.combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = { onClick?.invoke() },
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            ),
        ) { content() }
        onClick != null ->
            Surface(onClick = onClick, color = color, shape = shape, interactionSource = interaction, modifier = base) { content() }
        else -> Surface(color = color, shape = shape, modifier = base) { content() }
    }
}

/**
 * One row in a grouped list: an M3 [ListItem] over a [GroupedSurface] (the
 * tonal, position-shaped, press-morphing family container). Insets 16dp like
 * the lists overview.
 *
 * In the compact density the row is laid out by hand with the same paddings,
 * colours and type, because [ListItem] holds a two-line row at 72dp whatever
 * [minHeight] says; [minHeight] then defaults to [FloretDensity.rowHeight]'s 56dp.
 *
 * [selected] highlights the row in the secondary container and tells a screen
 * reader it is the selected one, which the colour alone never did. [dimmed] fades the
 * headline and summary to the M3 disabled emphasis while leaving the [trailing]
 * control at full opacity — for rows that are present but switched off.
 * [container] overrides the row's tonal colour (e.g. a category tint); ignored
 * when [selected]. [contentColor] is its pair — the `on*` role for that
 * container, so a tinted row keeps its contrast in both themes instead of
 * leaving the text on `onSurface`. [gapBelow] (see [GroupedSurface]) suppresses
 * the inter-row gap for a caller that owns its own uniform spacing, e.g.
 * [ReorderableColumn]. [onLongClick] (see [GroupedSurface]) adds a long-press to
 * the row.
 *
 * [checked] marks a picker row as the chosen one: it implies [selected] and puts
 * [SelectedCheck] in the trailing slot when [trailing] is null — the single-select
 * picker row without the `if (selected) { { SelectedCheck() } } else null` dance.
 */
@Composable
fun GroupedRow(
    title: String,
    position: Position,
    modifier: Modifier = Modifier,
    summary: String? = null,
    selected: Boolean = false,
    dimmed: Boolean = false,
    container: Color? = null,
    contentColor: Color? = null,
    minHeight: Dp = FloretDensity.rowHeight,
    gapBelow: Boolean = true,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    checked: Boolean = false,
) = GroupedRow(
    title = AnnotatedString(title),
    position = position,
    modifier = modifier,
    summary = summary?.let { AnnotatedString(it) },
    selected = selected,
    dimmed = dimmed,
    container = container,
    contentColor = contentColor,
    minHeight = minHeight,
    gapBelow = gapBelow,
    leading = leading,
    trailing = trailing,
    onClick = onClick,
    onLongClick = onLongClick,
    checked = checked,
)

/**
 * [GroupedRow] with styled text, for a row whose title or summary carries its own
 * emphasis — a search hit marking the run that matched, say. Identical otherwise;
 * the plain-[String] overload delegates here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupedRow(
    title: AnnotatedString,
    position: Position,
    modifier: Modifier = Modifier,
    summary: AnnotatedString? = null,
    selected: Boolean = false,
    dimmed: Boolean = false,
    container: Color? = null,
    contentColor: Color? = null,
    minHeight: Dp = FloretDensity.rowHeight,
    gapBelow: Boolean = true,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    checked: Boolean = false,
) {
    val highlighted = selected || checked
    val trailingContent = trailing ?: if (checked) {
        { SelectedCheck() }
    } else {
        null
    }
    val scheme = MaterialTheme.colorScheme
    // M3 disabled emphasis (0.38α) on the text/leading when dimmed; the trailing
    // control stays full-opacity so a toggle reads as live even on a faded row.
    val muted = scheme.onSurface.copy(alpha = 0.38f)
    val headlineColor = when {
        highlighted -> scheme.onSecondaryContainer
        dimmed -> muted
        contentColor != null -> contentColor
        else -> scheme.onSurface
    }
    val supportingColor = when {
        highlighted -> scheme.onSecondaryContainer
        dimmed -> muted
        contentColor != null -> contentColor
        else -> scheme.onSurfaceVariant
    }
    val trailingColor = when {
        highlighted -> scheme.onSecondaryContainer
        !dimmed && contentColor != null -> contentColor
        else -> scheme.onSurfaceVariant
    }
    val containerColor = when {
        highlighted -> scheme.secondaryContainer
        container != null -> container
        else -> scheme.surfaceContainerHigh
    }
    GroupedSurface(
        position = position,
        modifier = modifier
            .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
            .padding(horizontal = GroupedListInset),
        onClick = onClick,
        onLongClick = onLongClick,
        color = containerColor,
        gapBelow = gapBelow,
    ) {
        if (LocalCompactLayout.current) {
            CompactRowContent(
                title = title,
                summary = summary,
                headlineColor = headlineColor,
                supportingColor = supportingColor,
                leadingColor = supportingColor,
                trailingColor = trailingColor,
                minHeight = minHeight,
                leading = leading,
                trailing = trailingContent,
            )
        } else {
            ListItem(
                headlineContent = { Text(title) },
                supportingContent = summary?.let { text -> { Text(text) } },
                leadingContent = leading,
                trailingContent = trailingContent,
                colors = ListItemDefaults.colors(
                    containerColor = Color.Transparent,
                    headlineColor = headlineColor,
                    leadingIconColor = supportingColor,
                    supportingColor = supportingColor,
                    trailingIconColor = trailingColor,
                ),
                modifier = Modifier.heightIn(min = minHeight),
            )
        }
    }
}

/** [GroupedRow]'s compact body: [ListItem]'s paddings and type with a 4dp vertical inset and no line-count floor. */
@Composable
private fun CompactRowContent(
    title: AnnotatedString,
    summary: AnnotatedString?,
    headlineColor: Color,
    supportingColor: Color,
    leadingColor: Color,
    trailingColor: Color,
    minHeight: Dp,
    leading: @Composable (() -> Unit)?,
    trailing: @Composable (() -> Unit)?,
) {
    Row(
        // Read as one item, as ListItem is.
        modifier = Modifier
            .semantics(mergeDescendants = true) {}
            .heightIn(min = minHeight)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            CompositionLocalProvider(LocalContentColor provides leadingColor) { leading() }
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = headlineColor)
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = supportingColor)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(16.dp))
            CompositionLocalProvider(
                LocalContentColor provides trailingColor,
                LocalTextStyle provides MaterialTheme.typography.labelSmall,
            ) { trailing() }
        }
    }
}
