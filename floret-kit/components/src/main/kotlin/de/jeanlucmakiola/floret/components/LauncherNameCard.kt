package de.jeanlucmakiola.floret.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The body of an "App name" picker: [summary] over one [LauncherNameCard] per
 * name, side by side, so each option reads as it would on the home screen.
 */
@Composable
fun <T> LauncherNameChooser(
    summary: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    mark: @Composable () -> Unit,
) {
    Text(
        text = summary,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
    )
    Spacer(Modifier.height(24.dp))
    PreviewOptionRow(
        options = options,
        selected = selected,
        label = label,
        onSelect = onSelect,
        preview = { mark() },
        spacing = 16.dp,
    )
}

/** One launcher name as a preview: the app's [mark], the name under it, and a check when chosen. */
@Composable
fun LauncherNameCard(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    mark: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) = PreviewOptionCard(label = label, selected = selected, onClick = onClick, preview = mark, modifier = modifier)

/**
 * A choose-one row of [PreviewOptionCard]s, side by side with equal widths and
 * equal heights, inset to [GroupedListInset]. [preview] draws each option; the
 * row measures it intrinsically, so it must not hold a subcompose layout
 * (`BoxWithConstraints`, a lazy list).
 */
@Composable
fun <T> PreviewOptionRow(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    preview: @Composable (T) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = GroupedListInset)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(spacing),
    ) {
        options.forEach { option ->
            PreviewOptionCard(
                label = label(option),
                selected = option == selected,
                onClick = { onSelect(option) },
                preview = { preview(option) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

/**
 * One option of a side-by-side, choose-one row, shown as a [preview] of what it
 * does with its [label] under it and a check when chosen — for a choice that
 * reads better seen than named (a launcher name, a button style). Lay two or
 * three out with [PreviewOptionRow]. A long label wraps to a second line.
 */
@Composable
fun PreviewOptionCard(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    preview: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(24.dp)
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (selected) colors.primaryContainer.copy(alpha = 0.4f) else colors.surfaceContainerHigh)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) colors.primary else colors.outlineVariant,
                shape = shape,
            )
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 20.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        // The check sits at the foot, so it lines up across cards whose labels wrap differently.
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            preview()
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .padding(top = 12.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(if (selected) colors.primary else Color.Transparent)
                .then(if (selected) Modifier else Modifier.border(1.dp, colors.outlineVariant, CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

/** An adaptive launcher icon rebuilt as a squircle, so it renders the same on every launcher. */
@Composable
fun LauncherMark(background: Color, foreground: Painter, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(64.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(background),
    ) {
        Image(painter = foreground, contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}
