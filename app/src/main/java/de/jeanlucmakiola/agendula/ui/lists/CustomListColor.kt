package de.jeanlucmakiola.agendula.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.data.prefs.RecentColors
import de.jeanlucmakiola.floret.components.ColorPicker
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSurface
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.formatHexColor
import de.jeanlucmakiola.agendula.ui.common.listFill
import de.jeanlucmakiola.agendula.ui.common.listInk
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The recently picked custom list colours, for the list editor. */
@HiltViewModel
class RecentColorsViewModel @Inject constructor(private val recents: RecentColors) : ViewModel() {
    val colors: StateFlow<List<Int>> =
        recents.colors.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun add(argb: Int) {
        viewModelScope.launch { recents.add(argb) }
    }
}

/**
 * The entry that opens [CustomColorPicker]. When the list's colour is a custom
 * one ([customColor] non-null) the row is the selection and shows its hex code.
 */
@Composable
internal fun CustomColorRow(customColor: Int?, onClick: () -> Unit) {
    GroupedRow(
        title = stringResource(R.string.list_color_custom),
        summary = customColor?.let(::formatHexColor),
        position = Position.Alone,
        selected = customColor != null,
        leading = {
            if (customColor != null) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(listFill(customColor, isSystemInDarkTheme())),
                )
            } else {
                Icon(Icons.Rounded.Palette, contentDescription = null)
            }
        },
        onClick = onClick,
    )
}

/**
 * Full-screen custom colour: a preview drawn the way the app draws list
 * colours, over floret's hue/saturation/brightness picker and hex field. Select
 * in the title bar commits it.
 */
@Composable
internal fun CustomColorPicker(initial: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    var color by rememberSaveable { mutableIntStateOf(initial or (0xFF shl 24)) }
    FullScreenPicker(
        title = stringResource(R.string.list_color_custom),
        onDismiss = onDismiss,
        predictiveBack = true,
        actions = {
            Button(onClick = { onPick(color) }, modifier = Modifier.padding(end = 12.dp)) {
                Text(stringResource(R.string.list_color_custom_select))
            }
        },
    ) {
        val fill = listFill(color, isSystemInDarkTheme())
        Box(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .fillMaxWidth()
                .height(72.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(fill)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = stringResource(R.string.list_color_custom_preview),
                style = MaterialTheme.typography.titleMedium,
                color = listInk(color, isSystemInDarkTheme()),
            )
        }
        Spacer(Modifier.height(16.dp))
        GroupedSurface(position = Position.Alone, modifier = Modifier.padding(horizontal = 16.dp)) {
            ColorPicker(
                color = color,
                onColorChange = { color = it },
                hueLabel = stringResource(R.string.list_color_custom_hue),
                saturationLabel = stringResource(R.string.list_color_custom_saturation),
                brightnessLabel = stringResource(R.string.list_color_custom_brightness),
                hexLabel = stringResource(R.string.list_color_custom_hex),
                hexError = stringResource(R.string.list_color_custom_hex_error),
                modifier = Modifier.padding(20.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
