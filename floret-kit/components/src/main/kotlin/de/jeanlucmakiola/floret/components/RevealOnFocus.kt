package de.jeanlucmakiola.floret.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * Scrolls this whole element into view while anything inside it has focus — once
 * the keyboard has finished opening, and again whenever the element resizes.
 *
 * A text field on its own only brings its text line into view, so a card's
 * padding, its label and whatever appears below the field (suggestions, chips)
 * stay under the keyboard. [InlineTextField], [GroupedSurface] and
 * [OptionalFormSection] apply it already; add it to an app's own card or row
 * that holds an input. Needs a scrolling parent whose viewport shrinks with the
 * keyboard (`imePadding`).
 *
 * An element taller than its scroll viewport is never requested whole: the
 * scroll container would align its nearer edge, which can push the line being
 * edited out of view. A wrapper around a long field therefore leaves the
 * reveal to the field.
 *
 * [focusRect] names the part that must stay visible when the whole element
 * doesn't fit, in this element's coordinates (e.g. the caret line of a long
 * multi-line field); null means it isn't known yet, and nothing is revealed
 * until it is. Snapshot state read by [focusRect] is observed: when only the
 * rect moves while focused (the caret dragged or moved by keys), just the rect
 * is revealed again, so the element doesn't shift under the finger.
 *
 * The keyboard is only read while focused, so an unfocused element never
 * recomposes as the keyboard animates.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
fun Modifier.revealOnFocus(
    focusRect: ((LayoutCoordinates) -> Rect?)? = null,
): Modifier = composed {
    val requester = remember { BringIntoViewRequester() }
    val placed = remember { CoordinatesRef() }
    val currentFocusRect by rememberUpdatedState(focusRect)
    val followsRect = focusRect != null
    var focused by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val imeTarget = WindowInsets.imeAnimationTarget
    LaunchedEffect(focused, followsRect) {
        if (!focused) return@LaunchedEffect
        // Reveal against the final viewport, not one frame of the keyboard sliding in.
        val reveals = snapshotFlow {
            val now = ime.getBottom(density)
            if (now != imeTarget.getBottom(density)) return@snapshotFlow null
            val rectOf = currentFocusRect ?: return@snapshotFlow Reveal(now, size, null)
            // A rect that isn't ready (text not laid out yet) waits rather than
            // falling back to the whole element.
            placed.attached?.let(rectOf)?.let { Reveal(now, size, it) }
        }
            .filterNotNull()
            .distinctUntilChanged()
        var last: Reveal? = null
        val reveal: suspend (Reveal) -> Unit = { next ->
            val rectOnly = last?.let { it.imeBottom == next.imeBottom && it.size == next.size } == true
            // Recorded up front: a reveal cancelled by a newer caret position
            // still counts for the keyboard and size it was made for.
            last = next
            val whole = !rectOnly && placed.attached?.fitsInViewport() != false
            coroutineScope {
                if (whole) launch { requester.bringIntoView() }
                next.inner?.let { launch { requester.bringIntoView(it) } }
            }
        }
        // A newer caret position supersedes a reveal still scrolling.
        if (followsRect) reveals.collectLatest(reveal) else reveals.collect(reveal)
    }
    this
        .bringIntoViewRequester(requester)
        .onPlaced { placed.coordinates = it }
        .onSizeChanged { size = it }
        .onFocusChanged { focused = it.hasFocus }
}

private data class Reveal(val imeBottom: Int, val size: IntSize, val inner: Rect?)

/**
 * Whether this element fits the nearest ancestor that is shorter than its
 * content, i.e. the viewport of the scroll container (or clip) it sits in.
 */
private fun LayoutCoordinates.fitsInViewport(): Boolean {
    var child = this
    var parent = child.parentCoordinates
    while (parent != null) {
        if (parent.size.height < child.size.height) return size.height <= parent.size.height
        child = parent
        parent = child.parentCoordinates
    }
    return true
}

/** Last placed coordinates of a node, kept out of snapshot state. */
internal class CoordinatesRef {
    var coordinates: LayoutCoordinates? = null
    val attached: LayoutCoordinates? get() = coordinates?.takeIf { it.isAttached }
}
