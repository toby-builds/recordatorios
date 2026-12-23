package de.jeanlucmakiola.floret.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * An [IconInfoCard] titled [title] over a row of segmented buttons, one per
 * entry of [options] (value to label) — an edit form's short either/or field,
 * such as busy/free. [showCheckIcon] keeps the selected segment's check mark;
 * it defaults off past two options, where its reserved width truncates labels
 * on a compact screen and the segment's fill already shows the selection.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> SegmentedChoiceCard(
    icon: ImageVector,
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    showCheckIcon: Boolean = options.size <= 2,
) {
    IconInfoCard(
        icon = icon,
        iconContentDescription = null,
        modifier = modifier,
        header = { Text(text = title, style = MaterialTheme.typography.titleMedium) },
    ) {
        Spacer(Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = value == selected,
                    onClick = { onSelect(value) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    icon = if (showCheckIcon) {
                        { SegmentedButtonDefaults.Icon(active = value == selected) }
                    } else {
                        {}
                    },
                    label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
    }
}
