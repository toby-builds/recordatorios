package de.jeanlucmakiola.agendula.ui.views

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import de.jeanlucmakiola.agendula.domain.neighbour
import de.jeanlucmakiola.floret.identity.rememberReduceMotion
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.floret.components.FloretMenu
import de.jeanlucmakiola.floret.components.FloretMenuItem

/**
 * The view's name in the home top bar, which opens the view menu: every view,
 * the shown one checked, then *Lists & filters…* and *Manage views*. Swiping
 * the bar ([swipeBetweenViews]) steps to the view either side; the list below
 * keeps its own row swipes (#59). [shift] is how far that swipe has drawn the
 * name along.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ViewSwitcher(
    title: String,
    views: List<View>,
    activeViewId: Long?,
    onSwitchView: (Long) -> Unit,
    onListsAndFilters: () -> Unit,
    onManageViews: () -> Unit,
    modifier: Modifier = Modifier,
    shift: () -> Float = { 0f },
) {
    var open by remember { mutableStateOf(false) }
    val switcherLabel = stringResource(R.string.view_switch)
    // With two views, previous and next are the same one: offer it once.
    val stepActions = listOf(-1 to R.string.view_previous, 1 to R.string.view_next)
        .mapNotNull { (step, label) -> views.neighbour(activeViewId, step)?.let { it to label } }
        .distinctBy { (view, _) -> view.id }
        .map { (view, label) ->
            CustomAccessibilityAction(stringResource(label, viewName(view.name, view.id))) { onSwitchView(view.id); true }
        }
    val reduced = rememberReduceMotion()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    Box(modifier) {
        Surface(
            onClick = { open = true },
            shape = CircleShape,
            color = if (open) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
            modifier = Modifier
                .graphicsLayer { translationX = shift() }
                .semantics {
                    role = Role.DropdownList
                    customActions = stepActions
                },
        ) {
            Row(
                modifier = Modifier.heightIn(min = 48.dp).padding(start = 12.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedContent(
                    targetState = activeViewId to title,
                    contentKey = { it.first },
                    transitionSpec = {
                        if (reduced) {
                            fadeIn(effects) togetherWith fadeOut(effects)
                        } else {
                            val from = views.indexOfFirst { it.id == initialState.first }
                            val to = views.indexOfFirst { it.id == targetState.first }
                            // A swipe still drawn says which way it went, also when it wrapped around.
                            val dragged = shift()
                            val ahead = if (dragged != 0f) (dragged < 0) != rtl else to >= from
                            // The new name comes in from the side the finger left, mirrored right to left.
                            val forward = (if (ahead) 1 else -1) * (if (rtl) -1 else 1)
                            (slideInHorizontally(spatial) { forward * it / 3 } + fadeIn(effects)) togetherWith
                                (slideOutHorizontally(spatial) { -forward * it / 3 } + fadeOut(effects))
                        }
                    },
                    modifier = Modifier.weight(1f, fill = false),
                    label = "view title",
                ) { (_, shownTitle) ->
                    Text(
                        shownTitle,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(Icons.Rounded.ExpandMore, contentDescription = switcherLabel)
            }
        }
        FloretMenu(
            expanded = open,
            onDismissRequest = { open = false },
            groups = listOf(
                views.map { view ->
                    FloretMenuItem(
                        text = viewName(view.name, view.id),
                        icon = view.icon.vector,
                        selected = view.id == activeViewId,
                        onClick = { onSwitchView(view.id) },
                    )
                },
                listOf(
                    FloretMenuItem(stringResource(R.string.view_lists_and_filters_menu), Icons.Rounded.Checklist, onClick = onListsAndFilters),
                    FloretMenuItem(stringResource(R.string.view_manage), Icons.Rounded.Dashboard, onClick = onManageViews),
                ),
            ),
        )
    }
}

/**
 * Steps to the view before or after [activeViewId] in [views]' order when the
 * element is swiped sideways: towards the start for the next one, as a pager
 * would, wrapping from the last view to the first and back. While dragging, [shift] follows the finger (not under
 * reduced motion) for [ViewSwitcher] to draw the name along with it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Modifier.swipeBetweenViews(
    views: List<View>,
    activeViewId: Long?,
    onSwitchView: (Long) -> Unit,
    shift: Animatable<Float, AnimationVector1D>,
    enabled: Boolean = true,
): Modifier {
    val reduced = rememberReduceMotion()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val settle = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val currentViews by rememberUpdatedState(views)
    val currentActive by rememberUpdatedState(activeViewId)
    val currentSwitch by rememberUpdatedState(onSwitchView)
    val (distance, flingSpeed, maxShift) = with(LocalDensity.current) {
        Triple(SwipeDistance.toPx(), SwipeFlingSpeed.toPx(), SwipeMaxShift.toPx())
    }
    if (!enabled) return this
    return pointerInput(reduced, rtl, distance) {
        var total = 0f
        var armed = false
        val velocity = VelocityTracker()
        // A swipe towards the start goes forward; right to left that is a swipe to the right.
        fun target(dx: Float) = currentViews.neighbour(currentActive, if ((dx < 0) != rtl) 1 else -1)
        detectHorizontalDragGestures(
            onDragStart = {
                total = 0f
                armed = false
                velocity.resetTracking()
            },
            onDragEnd = {
                val speed = velocity.calculateVelocity().x
                val flung = abs(speed) >= flingSpeed && (speed < 0) == (total < 0)
                val view = if (armed || flung) target(total) else null
                if (view != null) currentSwitch(view.id)
                scope.launch { shift.animateTo(0f, settle) }
            },
            onDragCancel = { scope.launch { shift.animateTo(0f, settle) } },
        ) { change, amount ->
            change.consume()
            velocity.addPosition(change.uptimeMillis, change.position)
            total += amount
            val reachable = target(total) != null
            val past = reachable && abs(total) >= distance
            if (past && !armed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            armed = past
            if (!reduced) {
                val drawn = (total * if (reachable) 0.4f else 0.12f).coerceIn(-maxShift, maxShift)
                scope.launch { shift.snapTo(drawn) }
            }
        }
    }
}

private val SwipeDistance = 56.dp
private val SwipeFlingSpeed = 600.dp
private val SwipeMaxShift = 32.dp
