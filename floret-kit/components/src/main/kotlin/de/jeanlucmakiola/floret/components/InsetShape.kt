package de.jeanlucmakiola.floret.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.translate
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/** This shape drawn [start] and [end] in from the sides of its bounds, e.g. a card's shadow inside a wider slot. */
fun Shape.inset(start: Dp, end: Dp): Shape = InsetShape(this, start, end)

private class InsetShape(private val base: Shape, private val start: Dp, private val end: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val (left, right) = with(density) {
            if (layoutDirection == LayoutDirection.Ltr) start.toPx() to end.toPx() else end.toPx() to start.toPx()
        }
        val inner = Size((size.width - left - right).coerceAtLeast(0f), size.height)
        return when (val outline = base.createOutline(inner, layoutDirection, density)) {
            is Outline.Rectangle -> Outline.Rectangle(outline.rect.translate(Offset(left, 0f)))
            is Outline.Rounded -> Outline.Rounded(outline.roundRect.translate(Offset(left, 0f)))
            is Outline.Generic -> Outline.Generic(Path().apply { addPath(outline.path, Offset(left, 0f)) })
        }
    }
}
