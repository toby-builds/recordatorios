package de.jeanlucmakiola.floret.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A free-standing info card: a tonal container with [icon] in a 24dp gutter on
 * the left and [content] beside it — a detail screen's "where / when / repeats"
 * cards, or the same fields on an edit form.
 *
 * [onClick] makes the whole card tappable. [iconAlignment] Top with an
 * [iconTopPadding] lines the icon up with a multi-line field's first line. A
 * tall card passes its first line as [header]: the icon centres on that, and
 * [content] continues below it on the same text column.
 */
@Composable
fun IconInfoCard(
    icon: ImageVector,
    iconContentDescription: String?,
    modifier: Modifier = Modifier,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null,
    iconAlignment: Alignment.Vertical = Alignment.CenterVertically,
    iconTopPadding: Dp = 0.dp,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    val inner: @Composable () -> Unit = {
        if (header != null) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CardIcon(icon, iconContentDescription, iconTint, Modifier)
                    Spacer(Modifier.width(IconGap))
                    Column(Modifier.weight(1f), content = header)
                }
                Column(Modifier.padding(start = IconSize + IconGap), content = content)
            }
        } else {
            Row(Modifier.padding(16.dp), verticalAlignment = iconAlignment) {
                CardIcon(icon, iconContentDescription, iconTint, Modifier.padding(top = iconTopPadding))
                Spacer(Modifier.width(IconGap))
                Column(Modifier.weight(1f), content = content)
            }
        }
    }
    if (onClick != null) {
        Surface(onClick = onClick, color = color, shape = shape, modifier = modifier.fillMaxWidth()) { inner() }
    } else {
        Surface(color = color, shape = shape, modifier = modifier.fillMaxWidth()) { inner() }
    }
}

@Composable
private fun CardIcon(icon: ImageVector, contentDescription: String?, tint: Color, modifier: Modifier) {
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(IconSize),
    )
}

private val IconSize = 24.dp
private val IconGap = 16.dp
