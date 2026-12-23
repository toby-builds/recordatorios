package de.jeanlucmakiola.floret.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.floret.identity.rememberReduceMotion

/** The band a snack chip is meant to sit in: the FAB's height, and its margin. */
val SnackChipHeight: Dp = 56.dp
val SnackChipMargin: Dp = 16.dp

/**
 * The family's compact confirmation: a rounded pill sized to its content,
 * springing open at the bottom, with an optional trailing action ("Undo").
 *
 * Preferred over a full-width snackbar wherever the surface behind it *is* the
 * confirmation — a task list that just lost a row, a calendar that just moved an
 * event: a bar across the bottom hides the very change it reports, while a pill
 * on the FAB's own band leaves it visible.
 *
 * Placement stays with the caller, because the bottom inset to clear differs per
 * screen (a scaffold's own padding, the navigation bar, a bottom bar). Anchor it
 * bottom-start in a [SnackChipHeight] band with [SnackChipMargin] around it, and
 * pass [maxWidth] where a bottom-end FAB shares that band — the message then
 * ellipsises instead of running into it.
 *
 * With [onClick] the whole chip is tappable, e.g. to go to what it reports on.
 *
 * The chip carries no timer: how long a confirmation stands, and what expiry
 * commits, belongs to the caller's own undo window.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SnackChip(
    visible: Boolean,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    maxWidth: Dp = Dp.Unspecified,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor: Color = contentColorFor(color),
    onClick: (() -> Unit)? = null,
) {
    // The expressive *fast* springs: a chip is a receipt, not a transition. It
    // springs open from its anchored corner rather than sliding in — a slide is
    // clipped to the animating bounds, so the pill appears to be painted on from
    // one edge, which at this size reads as a glitch rather than as motion.
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val corner = TransformOrigin(0f, 1f)
    val reduced = rememberReduceMotion()
    AnimatedVisibility(
        visible = visible,
        enter = scaleIn(spatial, initialScale = 0.8f, transformOrigin = corner) +
            fadeIn(effects),
        exit = if (reduced) {
            fadeOut(effects)
        } else {
            scaleOut(effects, targetScale = 0.9f, transformOrigin = corner) + fadeOut(effects)
        },
        // While it fades, the chip is drawn through an offscreen layer the size
        // of its bounds, which would cut the shadow off square; the layer is
        // grown by the shadow's reach, and the caller still measures the pill.
        modifier = modifier.outset(ShadowReach),
    ) {
        val action = if (actionLabel != null && onAction != null) actionLabel else null
        val pill: @Composable (@Composable () -> Unit) -> Unit = { content ->
            if (onClick != null) {
                Surface(
                    onClick = onClick,
                    color = color,
                    contentColor = contentColor,
                    shape = RoundedCornerShape(50),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .padding(ShadowReach)
                        .widthIn(max = maxWidth),
                    content = content,
                )
            } else {
                Surface(
                    color = color,
                    contentColor = contentColor,
                    shape = RoundedCornerShape(50),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .padding(ShadowReach)
                        .widthIn(max = maxWidth),
                    content = content,
                )
            }
        }
        pill {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    // A chip whose message is replaced in place — "Moved" answered
                    // by "Move undone" — grows or shrinks into the new width
                    // instead of snapping, so the swap reads as one chip changing
                    // its mind. Inside the Surface, not on it: the size animation
                    // clips to its bounds, which outside would cut the shadow too.
                    .animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec())
                    .padding(
                        start = 20.dp,
                        end = if (action != null) 8.dp else 20.dp,
                        top = 6.dp,
                        bottom = 6.dp,
                    ),
            ) {
                AnimatedContent(
                    targetState = message,
                    transitionSpec = { fadeIn(effects) togetherWith fadeOut(effects) },
                    label = "snack-chip-message",
                    modifier = Modifier.weight(1f, fill = false),
                ) { text ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        // A chip that appears without being focused is announced
                        // only if it says it is worth announcing.
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (action != null) {
                    TextButton(
                        onClick = { onAction?.invoke() },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(text = action, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

/** How far the chip's shadow falls outside the pill. */
private val ShadowReach: Dp = 12.dp

/**
 * Lays the content out [by] larger on every side and reports it [by] smaller,
 * so whatever draws in that margin — a shadow — sits inside the content's own
 * layers without the margin taking up room in the caller's layout.
 */
private fun Modifier.outset(by: Dp): Modifier = layout { measurable, constraints ->
    val px = by.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = 2 * px, vertical = 2 * px))
    layout(
        constraints.constrainWidth(placeable.width - 2 * px),
        constraints.constrainHeight(placeable.height - 2 * px),
    ) { placeable.place(-px, -px) }
}
