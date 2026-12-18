package de.jeanlucmakiola.floret.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.toPath
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import de.jeanlucmakiola.floret.identity.LocalShapedActions
import de.jeanlucmakiola.floret.identity.rememberReduceMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState

/**
 * A header or top-bar action drawn in the app's button style: a plain
 * [IconButton] by default, or a [ShapedActionButton] on [shape] when
 * [LocalShapedActions] asks for expressive shapes. [size] is the button and
 * [iconSize] the glyph in both styles; [morphTo] and [spinIcon] only shape the
 * expressive press.
 *
 * [enabled] false disables it; [dimmed] draws the glyph at the disabled emphasis
 * while it stays clickable (an action that only explains why it can't act).
 * [badge] puts a small dot on the glyph, for an action whose state is narrowed.
 */
@Composable
fun ActionButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    shape: RoundedPolygon,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    dimmed: Boolean = false,
    badge: Boolean = false,
    morphTo: RoundedPolygon? = null,
    spinIcon: Boolean = false,
    size: Dp = 40.dp,
    iconSize: Dp = 24.dp,
) {
    if (LocalShapedActions.current) {
        ShapedActionButton(
            shape = shape,
            icon = icon,
            contentDescription = contentDescription,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            dimmed = dimmed,
            badge = badge,
            size = size,
            iconSize = iconSize,
            spinIcon = spinIcon,
            morphTo = morphTo,
        )
    } else {
        // IconButton keeps its 48dp touch target; only a larger size widens it.
        val sized = if (size > PlainActionSize) modifier.size(size) else modifier
        IconButton(onClick = onClick, enabled = enabled, modifier = sized) {
            ActionGlyph(icon, contentDescription, iconSize, dimmed, badge)
        }
    }
}

/** An action's icon at [iconSize], faded when [dimmed], with an optional [badge] dot. */
@Composable
private fun ActionGlyph(
    icon: ImageVector,
    contentDescription: String?,
    iconSize: Dp,
    dimmed: Boolean,
    badge: Boolean,
    modifier: Modifier = Modifier,
) {
    val tint = if (dimmed) LocalContentColor.current.copy(alpha = 0.38f) else LocalContentColor.current
    // The badge rides along with whatever turn or pop [modifier] gives the glyph.
    if (badge) {
        BadgedBox(badge = { Badge() }, modifier = modifier) {
            Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(iconSize))
        }
    } else {
        Icon(icon, contentDescription, tint = tint, modifier = modifier.size(iconSize))
    }
}

/**
 * A still, non-interactive picture of a row of actions in one button style —
 * the preview on a "Buttons" choice. [actions] pairs each icon with the shape it
 * takes when [shaped].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ActionStylePreview(
    actions: List<Pair<ImageVector, RoundedPolygon>>,
    shaped: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.height(36.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { (icon, shape) ->
            if (shaped) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(shape.toShape())
                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(4.dp).size(24.dp),
                )
            }
        }
    }
}

/**
 * A top-bar action whose icon sits in a tonal container clipped to one of the
 * M3 Expressive [MaterialShapes] (cookie, clover, sunny, …) — the family's playful
 * take on a plain [IconButton]. Most callers want [ActionButton], which picks
 * between the two by the app's button style. Each action passes
 * its own [shape] and [containerColor], so a row of them reads as a set of
 * distinct little tokens rather than identical grey glyphs.
 *
 * Pressing springs the whole shape down and gives it a turn — the scalloped
 * container is what dips and spins, while the glyph inside stays upright (a
 * spinning magnifier or list icon would just read as wrong). [spinIcon] opts a
 * glyph into turning too, for icons that read well mid-spin like the gear.
 *
 * With [morphTo] set the press is a different gesture altogether: no turn and no
 * dip — the container morphs into [morphTo] and pops slightly larger on a bouncy
 * spring, for an action that should not feel like its neighbours. A tap holds
 * the popped state for a beat before [onClick] fires, so the gesture is seen.
 *
 * Under reduced motion the press is plain: no turn, dip or pop, and [onClick]
 * fires at once. [enabled], [dimmed] and [badge] are as on [ActionButton].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShapedActionButton(
    shape: RoundedPolygon,
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.tertiaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onTertiaryContainer,
    enabled: Boolean = true,
    dimmed: Boolean = false,
    badge: Boolean = false,
    size: Dp = 40.dp,
    iconSize: Dp = 24.dp,
    spinIcon: Boolean = false,
    morphTo: RoundedPolygon? = null,
) {
    // Disabled, the token greys out like an M3 filled icon button.
    val container = if (enabled) containerColor else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val content = if (enabled) contentColor else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    val interaction = remember { MutableInteractionSource() }
    // Under reduced motion the press neither turns, dips nor pops.
    val pressed by interaction.collectIsPressedAsState()
    val reduced = rememberReduceMotion()
    val moving = pressed && !reduced
    if (morphTo != null) {
        MorphPopButton(
            shape, morphTo, icon, contentDescription, onClick, modifier, enabled, dimmed, badge,
            container, content, size, iconSize, interaction, moving, reduced,
        )
        return
    }
    // The shape (the scalloped cookie) turns and dips on press.
    val shapeRotation by animateFloatAsState(if (moving) 40f else 0f, label = "shapeRotation")
    val scale by animateFloatAsState(if (moving) 0.82f else 1f, label = "shapeScale")
    // The glyph's *net* turn: 0 keeps it upright, spinIcon gives it a quarter turn.
    val iconRotation by animateFloatAsState(
        if (moving && spinIcon) 90f else 0f,
        label = "iconRotation",
    )

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .size(size)
            .scale(scale)
            .rotate(shapeRotation),
        shape = shape.toShape(),
        color = container,
        contentColor = content,
        interactionSource = interaction,
    ) {
        Box(contentAlignment = Alignment.Center) {
            // Counter the container's turn so the glyph's net rotation is just
            // [iconRotation] — upright by default, a quarter turn for the gear.
            ActionGlyph(
                icon, contentDescription, iconSize, dimmed, badge,
                modifier = Modifier.rotate(iconRotation - shapeRotation),
            )
        }
    }
}

@Composable
private fun MorphPopButton(
    shape: RoundedPolygon,
    morphTo: RoundedPolygon,
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    dimmed: Boolean,
    badge: Boolean,
    containerColor: Color,
    contentColor: Color,
    size: Dp,
    iconSize: Dp,
    interaction: MutableInteractionSource,
    moving: Boolean,
    reduced: Boolean,
) {
    val morph = remember(shape, morphTo) { Morph(shape, morphTo) }
    val stillEnabled by rememberUpdatedState(enabled)
    val scope = rememberCoroutineScope()
    var firing by remember { mutableStateOf(false) }
    val popped = moving || firing
    val bouncy = spring<Float>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
    val progress by animateFloatAsState(if (popped) 1f else 0f, bouncy, label = "morphProgress")
    val scale by animateFloatAsState(if (popped) 1.12f else 1f, bouncy, label = "popScale")
    val iconScale by animateFloatAsState(if (popped) 1.2f else 1f, bouncy, label = "iconScale")

    Surface(
        onClick = {
            if (reduced) {
                onClick()
            } else if (!firing) {
                firing = true
                scope.launch {
                    delay(MorphClickDelayMs)
                    if (stillEnabled) onClick()
                    firing = false
                }
            }
        },
        modifier = modifier.size(size).scale(scale),
        enabled = enabled,
        shape = remember(morph, progress) { MorphShape(morph, progress) },
        color = containerColor,
        contentColor = contentColor,
        interactionSource = interaction,
    ) {
        Box(contentAlignment = Alignment.Center) {
            ActionGlyph(icon, contentDescription, iconSize, dimmed, badge, Modifier.scale(iconScale))
        }
    }
}

private const val MorphClickDelayMs = 160L

/** An [IconButton]'s own container size. */
private val PlainActionSize = 40.dp

/** [morph] at [progress], scaled from the shapes' unit square to the component. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress.coerceIn(0f, 1f), Path())
        path.transform(Matrix().apply { scale(size.width, size.height) })
        return Outline.Generic(path)
    }
}
