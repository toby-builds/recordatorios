package de.jeanlucmakiola.floret.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * Tonal 3-digit number input shared by the custom reminder/recurrence steps and
 * the pickers — the family's [InlineTextField] over a tonal surface, so it
 * matches the card/grouped-row design language (not Material's outlined field).
 * Non-digit input and anything past three digits is ignored.
 */
@Composable
fun DialogAmountField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
) {
    // surfaceContainerHighest — the picker/dialog sits on surfaceContainerHigh,
    // so anything lower vanishes.
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RoundedCornerShape(12.dp),
    ) {
        InlineTextField(
            value = value,
            onValueChange = { text ->
                if (text.length <= 3 && text.all(Char::isDigit)) onValueChange(text)
            },
            placeholder = placeholder,
            textStyle = MaterialTheme.typography.titleMedium,
            keyboardType = KeyboardType.Number,
            modifier = Modifier
                .width(72.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}

/**
 * The expanded "Custom" editor card shared by the family's presets-plus-custom
 * pickers (reminder lead time, agenda range, snooze delay). A tonal surface with
 * the connected-shape that meets the "Custom" row above it (tight top corners,
 * full bottom), holding — top to bottom — an optional single-choice unit toggle,
 * then a row of [DialogAmountField] + a live [preview] of what the amount
 * resolves to + a tonal confirm.
 *
 * Purely presentational: the caller owns the amount/unit state and computes
 * [preview] and [confirmEnabled] from its own domain, so this component carries
 * no units, ranges, or strings of its own. Pass [unitLabels] empty for an
 * amount-only editor (no toggle row). [onConfirm] fires on the confirm button.
 */
@Composable
fun CustomAmountEditor(
    amountText: String,
    onAmountChange: (String) -> Unit,
    preview: String,
    setLabel: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "10",
    unitLabels: List<String> = emptyList(),
    selectedUnit: Int = 0,
    onUnitChange: (Int) -> Unit = {},
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        // A Position.Bottom shape: tight top corners meeting the row, full bottom.
        shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 22.dp, bottomEnd = 22.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Unit toggle first (when present) so it stays visible above the
            // keyboard once the amount field below it is focused and scrolled in.
            if (unitLabels.isNotEmpty()) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    unitLabels.forEachIndexed { index, label ->
                        SegmentedButton(
                            selected = index == selectedUnit,
                            onClick = { onUnitChange(index) },
                            shape = SegmentedButtonDefaults.itemShape(index, unitLabels.size),
                            label = { Text(label) },
                        )
                    }
                }
            }
            // Amount, a live preview of what it resolves to, and confirm — all on
            // one row, sitting just above the keyboard.
            Row(verticalAlignment = Alignment.CenterVertically) {
                DialogAmountField(
                    value = amountText,
                    onValueChange = onAmountChange,
                    placeholder = placeholder,
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(16.dp))
                FilledTonalButton(onClick = onConfirm, enabled = confirmEnabled) {
                    Text(setLabel)
                }
            }
        }
    }
}

/** Tonal dropdown trigger + menu shared by the custom reminder/recurrence steps and pickers. */
@Composable
fun DialogUnitDropdown(
    label: String,
    entries: List<String>,
    onPick: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shape = RoundedCornerShape(12.dp),
            onClick = { open = true },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            ) {
                Text(text = label, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(4.dp))
                Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null)
            }
        }
        FloretMenu(
            expanded = open,
            onDismissRequest = { open = false },
            groups = listOf(entries.mapIndexed { index, entry -> FloretMenuItem(entry, onClick = { onPick(index) }) }),
        )
    }
}
