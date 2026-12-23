package de.jeanlucmakiola.floret.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import de.jeanlucmakiola.floret.identity.FloretDensity
import de.jeanlucmakiola.floret.identity.reducibleSpec
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch

/** How much of a [ReorderableGrid] row an item takes. */
enum class GridSpan { Half, Full }

/**
 * The rows [spans] pack into, as indices in order: a full item alone, half items
 * two by two. A half item followed by a full one, or by nothing, sits alone in
 * its row, its other half left empty.
 *
 * Shared so a screen that lays the same items out lazily when it isn't
 * reordering packs them exactly as [ReorderableGrid] does.
 */
fun gridRows(spans: List<GridSpan>): List<List<Int>> {
    val rows = mutableListOf<List<Int>>()
    var pending: Int? = null
    spans.forEachIndexed { index, span ->
        val half = pending
        when {
            span == GridSpan.Full -> {
                if (half != null) rows += listOf(half)
                rows += listOf(index)
                pending = null
            }
            half == null -> pending = index
            else -> {
                rows += listOf(half, index)
                pending = null
            }
        }
    }
    pending?.let { rows += listOf(it) }
    return rows
}

/**
 * A two-column grid whose items are half or full width ([spanOf]), packed into
 * rows by [gridRows], and dragged into a new order.
 *
 * The grid counterpart of [ReorderableColumn], for items of different sizes —
 * a dashboard's tiles and sections being laid out. Like the column it is not
 * lazy: it is meant for an edit mode over a screen's handful of blocks, inside a
 * [androidx.compose.foundation.verticalScroll] column. Pass that column's
 * [scrollState] and a drag near the top or bottom edge of what's visible scrolls
 * it.
 *
 * A drag starts on the `dragHandle` [Modifier] [itemContent] attaches to its
 * handle, or, with [longPressToDrag], on a long press anywhere on the item. The
 * [itemContent] gets the column the item is packed into (0 for the first or a
 * full item, 1 for the second half), e.g. to inset it from its side of the
 * screen; it changes as the grid re-packs. The
 * held item follows the finger and the others re-pack around it as it passes
 * over them, sliding to their new places; on release [onReorder] is called once
 * with the new order and the held item eases into its slot. Under reduced motion
 * nothing slides: the others jump and the held item drops in place. Items for
 * which [canDrag] is false neither move nor take another's place.
 *
 * With [moveEarlierLabel] and [moveLaterLabel] an item's `dragHandle` also
 * offers moving it one place earlier or later as accessibility actions, so the
 * order can be changed without dragging; give the handle a content description. [spacing] is the gap between columns and rows; [dragShape]
 * is the outline the held item's shadow follows, given the item and its column;
 * [inset] it to match a card drawn inside its slot.
 */
@Composable
fun <T> ReorderableGrid(
    items: List<T>,
    keyOf: (T) -> Any,
    spanOf: (T) -> GridSpan,
    onReorder: (List<T>) -> Unit,
    modifier: Modifier = Modifier,
    canDrag: (T) -> Boolean = { true },
    longPressToDrag: Boolean = true,
    spacing: Dp = FloretDensity.tileGap,
    scrollState: ScrollState? = null,
    dragShape: (item: T, column: Int) -> Shape = { _, _ -> RoundedCornerShape(22.dp) },
    moveEarlierLabel: String? = null,
    moveLaterLabel: String? = null,
    itemContent: @Composable (item: T, column: Int, dragHandle: Modifier, isDragging: Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val shiftSpec by rememberUpdatedState(reducibleSpec<Offset>(spring(stiffness = Spring.StiffnessMediumLow)))
    val settleSpec by rememberUpdatedState(reducibleSpec<Offset>(tween(160)))
    // The gesture handlers outlive a composition, so everything they read is read through these.
    val currentItems by rememberUpdatedState(items)
    val currentKeyOf by rememberUpdatedState(keyOf)
    val currentCanDrag by rememberUpdatedState(canDrag)
    val currentOnReorder by rememberUpdatedState(onReorder)
    val state = remember { GridDragState() }

    fun keys(list: List<Any?>): List<Any> = list.map {
        @Suppress("UNCHECKED_CAST")
        currentKeyOf(it as T)
    }

    // The order shown: the incoming one, or the one a drag made until the incoming order
    // is it, with the incoming items themselves so a change to one shows at once. The
    // incoming order wins once a different set of items comes in.
    @Suppress("UNCHECKED_CAST")
    fun shownOrder(): List<T> {
        val working = state.working as List<T>? ?: return currentItems
        if (working.size != currentItems.size) return currentItems
        val byKey = currentItems.associateBy(currentKeyOf)
        return working.map { byKey[currentKeyOf(it)] ?: return currentItems }
    }

    // Keeps [order] shown until the incoming order is it, or for a moment at most: an
    // order the caller didn't take (its write failed) gives way to the one it has.
    fun awaitAdoption(order: List<T>) {
        val wanted = keys(order)
        state.adoption?.cancel()
        state.adoption = scope.launch {
            withTimeoutOrNull(AdoptionTimeoutMillis) {
                snapshotFlow { keys(currentItems) }.first { it == wanted }
            }
            if (state.draggedKey == null) state.working = null
        }
    }

    fun indexOfKey(order: List<T>, key: Any) = order.indexOfFirst { currentKeyOf(it) == key }

    // Moves the held item over the item under its centre, if there is one it may take the place of.
    fun retarget() {
        val key = state.draggedKey ?: return
        if (state.awaitingLayout || state.released) return
        val size = state.slots[key]?.size ?: return
        val center = (state.dragTopLeft + Offset(size.width / 2f, size.height / 2f)).round()
        state.blocked?.let { blocked -> if (state.slots[blocked]?.contains(center) != true) state.blocked = null }
        val order = shownOrder()
        val target = order.firstOrNull { other ->
            val otherKey = currentKeyOf(other)
            otherKey != key && otherKey != state.blocked && currentCanDrag(other) &&
                state.slots[otherKey]?.contains(center) == true
        } ?: return
        val from = indexOfKey(order, key)
        val to = order.indexOf(target)
        if (from < 0 || to < 0) return
        state.working = order.toMutableList().apply { add(to, removeAt(from)) }
        // The item just passed would sit under the finger again once re-packed; it waits
        // until the finger has left it, so the two don't trade places back and forth.
        state.blocked = currentKeyOf(target)
        state.awaitingLayout = true
    }

    // Moving one place earlier or later among the items that can move, for accessibility.
    fun moveActions(item: T): List<CustomAccessibilityAction> {
        val movable = shownOrder().filter(currentCanDrag)
        val at = movable.indexOfFirst { currentKeyOf(it) == currentKeyOf(item) }
        fun moveTo(other: T): Boolean {
            val order = shownOrder()
            val from = indexOfKey(order, currentKeyOf(item))
            val to = indexOfKey(order, currentKeyOf(other))
            if (from < 0 || to < 0) return false
            val moved = order.toMutableList().apply { add(to, removeAt(from)) }
            state.working = moved
            currentOnReorder(moved)
            awaitAdoption(moved)
            return true
        }
        return listOfNotNull(
            moveEarlierLabel?.takeIf { at > 0 }?.let { CustomAccessibilityAction(it) { moveTo(movable[at - 1]) } },
            moveLaterLabel?.takeIf { at in 0 until movable.lastIndex }?.let { CustomAccessibilityAction(it) { moveTo(movable[at + 1]) } },
        )
    }

    // The handle and the long press both detect a drag; the one that started it, or the
    // handle taking over from a long press on it, owns it, and the other's end is ignored.
    fun startDrag(key: Any, owner: DragOwner) {
        if (state.draggedKey == key && !state.released) {
            state.owner = owner
            return
        }
        state.settle?.cancel()
        state.adoption?.cancel()
        val slot = state.slots[key] ?: return
        state.working = shownOrder()
        state.draggedKey = key
        state.owner = owner
        state.released = false
        state.dragTopLeft = slot.topLeft.toOffset()
        state.blocked = null
    }

    fun drag(owner: DragOwner, amount: Offset) {
        if (state.released || owner != state.owner) return
        state.dragTopLeft += amount
        retarget()
    }

    // [commit] false puts the order back, for a gesture cancelled rather than finished.
    fun endDrag(owner: DragOwner, commit: Boolean) {
        val key = state.draggedKey ?: return
        if (state.released || owner != state.owner) return
        state.released = true
        @Suppress("UNCHECKED_CAST")
        val working = state.working as List<T>?
        if (!commit || working == null) {
            state.working = null
        } else if (keys(working) != keys(currentItems)) {
            currentOnReorder(working)
            awaitAdoption(working)
        } else {
            state.working = null
        }
        state.settle = scope.launch {
            // Laid out once more first, so a put-back order has its slots.
            withFrameNanos { }
            val target = state.slots[key]?.topLeft?.toOffset() ?: state.dragTopLeft
            Animatable(state.dragTopLeft, Offset.VectorConverter).animateTo(target, settleSpec) { state.dragTopLeft = value }
            state.draggedKey = null
        }
    }

    // Scrolls while the held item is near the visible edge, keeping it under the finger.
    val dragging = state.draggedKey != null
    LaunchedEffect(dragging, scrollState) {
        val scroll = scrollState ?: return@LaunchedEffect
        if (!dragging) return@LaunchedEffect
        val edge = with(density) { AutoScrollEdge.toPx() }
        val maxStep = with(density) { AutoScrollStep.toPx() }
        while (true) {
            withFrameNanos { }
            val key = state.draggedKey?.takeUnless { state.released } ?: break
            val coords = state.coordinates?.takeIf { it.isAttached } ?: continue
            val size = state.slots[key]?.size ?: continue
            val visible = coords.boundsInRoot()
            val center = coords.localToRoot(state.dragTopLeft + Offset(size.width / 2f, size.height / 2f))
            val step = when {
                center.y < visible.top + edge -> -maxStep * ((visible.top + edge - center.y) / edge).coerceAtMost(1f)
                center.y > visible.bottom - edge -> maxStep * ((center.y - (visible.bottom - edge)) / edge).coerceAtMost(1f)
                else -> 0f
            }
            if (step == 0f) continue
            val consumed = scroll.scrollBy(step)
            if (consumed != 0f) drag(state.owner, Offset(0f, consumed))
        }
    }

    val order = shownOrder()
    val spans = order.map(spanOf)
    Layout(
        modifier = modifier.onGloballyPositioned { state.coordinates = it },
        content = {
            val columns = IntArray(order.size).also { columns ->
                gridRows(spans).forEach { row -> row.forEachIndexed { column, i -> columns[i] = column } }
            }
            order.forEachIndexed { index, item ->
                val itemKey = keyOf(item)
                key(itemKey) {
                    val shift = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
                    SideEffect { state.shifts[itemKey] = shift }
                    val isDragged = itemKey == state.draggedKey
                    val draggable = canDrag(item)
                    val actions = if (draggable) moveActions(item) else emptyList()
                    val dragHandle = if (draggable) {
                        Modifier
                            .semantics { if (actions.isNotEmpty()) customActions = actions }
                            .pointerInput(itemKey) {
                                detectDragGestures(
                                    onDragStart = { startDrag(itemKey, DragOwner.Handle) },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        drag(DragOwner.Handle, amount)
                                    },
                                    onDragEnd = { endDrag(DragOwner.Handle, commit = true) },
                                    onDragCancel = { endDrag(DragOwner.Handle, commit = false) },
                                )
                            }
                    } else {
                        Modifier
                    }
                    val longPress = if (draggable && longPressToDrag) {
                        Modifier.pointerInput(itemKey) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    startDrag(itemKey, DragOwner.LongPress)
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    drag(DragOwner.LongPress, amount)
                                },
                                onDragEnd = { endDrag(DragOwner.LongPress, commit = true) },
                                onDragCancel = { endDrag(DragOwner.LongPress, commit = false) },
                            )
                        }
                    } else {
                        Modifier
                    }
                    Box(
                        Modifier
                            .zIndex(if (isDragged) 1f else 0f)
                            .graphicsLayer {
                                if (isDragged) {
                                    scaleX = 1.02f
                                    scaleY = 1.02f
                                    shadowElevation = 8.dp.toPx()
                                    shape = dragShape(item, columns[index])
                                    clip = false
                                }
                            }
                            .then(longPress),
                    ) {
                        itemContent(item, columns[index], dragHandle, isDragged)
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val gap = spacing.roundToPx()
        val half = ((width - gap) / 2).coerceAtLeast(0)
        val placeables = measurables.mapIndexed { i, measurable ->
            val w = if (spans[i] == GridSpan.Full) width else half
            measurable.measure(Constraints.fixedWidth(w).copy(maxHeight = Constraints.Infinity))
        }
        val slots = ArrayList<IntOffset>(placeables.size).apply { repeat(placeables.size) { add(IntOffset.Zero) } }
        var y = 0
        gridRows(spans).forEachIndexed { r, row ->
            if (r > 0) y += gap
            row.forEachIndexed { column, i -> slots[i] = IntOffset(if (column == 0) 0 else half + gap, y) }
            y += row.maxOf { placeables[it].height }
        }
        layout(width, y) {
            val held = state.draggedKey
            placeables.forEachIndexed { i, placeable ->
                val itemKey = keyOf(order[i])
                val slot = slots[i]
                val previous = state.slots[itemKey]?.topLeft
                state.slots[itemKey] = IntRect(slot, IntSize(placeable.width, placeable.height))
                if (itemKey == held) {
                    placeable.place(state.dragTopLeft.round(), zIndex = 1f)
                    return@forEachIndexed
                }
                val shift = state.shifts[itemKey]
                // Read here, so the item is placed again on every frame of its slide.
                var offset = state.pendingShifts[itemKey] ?: shift?.value ?: Offset.Zero
                if (held != null && previous != null && previous != slot && shift != null) {
                    // Slide from where the item was to its new slot while a drag re-packs the grid.
                    offset += (previous - slot).toOffset()
                    state.pendingShifts[itemKey] = offset
                    val from = offset
                    scope.launch {
                        shift.snapTo(from)
                        state.pendingShifts.remove(itemKey)
                        shift.animateTo(Offset.Zero, shiftSpec)
                    }
                }
                placeable.place(slot + offset.round())
            }
            state.awaitingLayout = false
        }
    }
}

/** A drag's state, held once, so the gesture handlers that outlive a composition read it current. */
private class GridDragState {
    /** The order a drag or an accessibility move made, until the incoming order is it. */
    var working by mutableStateOf<List<Any?>?>(null)

    var draggedKey by mutableStateOf<Any?>(null)

    /** The held item's top-left in the grid's own coordinates. */
    var dragTopLeft by mutableStateOf(Offset.Zero)

    /** Each item's slot as last placed, by key. */
    val slots = HashMap<Any, IntRect>()

    /** Each item's slide towards its slot. */
    val shifts = HashMap<Any, Animatable<Offset, AnimationVector2D>>()

    /** A slide's start, until its animation has taken it over. */
    val pendingShifts = HashMap<Any, Offset>()
    var coordinates: LayoutCoordinates? = null
    var blocked: Any? = null
    var awaitingLayout = false
    var settle: Job? = null
    var adoption: Job? = null
    var owner = DragOwner.Handle

    /** The finger has let go; the held item only settles from here. */
    var released = false
}

/** Which gesture moves the held item. */
private enum class DragOwner { Handle, LongPress }

/** How long an ended drag's order stays shown, waiting for the caller to take it. */
private const val AdoptionTimeoutMillis = 1_000L

private val AutoScrollEdge = 64.dp
private val AutoScrollStep = 16.dp
