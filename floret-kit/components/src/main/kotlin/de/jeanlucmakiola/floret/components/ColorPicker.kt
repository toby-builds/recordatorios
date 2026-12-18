package de.jeanlucmakiola.floret.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * Picks an arbitrary colour: hue, saturation and brightness sliders, each
 * track painted with the range it spans, over a hex field that accepts a typed
 * code. Every change reports the opaque ARGB through [onColorChange]; [color]
 * is the current value, so an outside change (a recent swatch, say) moves the
 * sliders and the field with it. The caller supplies the labels and owns the
 * preview and the commit.
 */
@Composable
fun ColorPicker(
    color: Int,
    onColorChange: (Int) -> Unit,
    hueLabel: String,
    saturationLabel: String,
    brightnessLabel: String,
    hexLabel: String,
    hexError: String,
    modifier: Modifier = Modifier,
) {
    var hsv by remember { mutableStateOf(Hsv.of(color)) }
    LaunchedEffect(color) {
        if (hsv.toArgb() != (color or (0xFF shl 24))) {
            hsv = Hsv.of(color, fallbackHue = hsv.hue, fallbackSaturation = hsv.saturation)
        }
    }
    val update: (Hsv) -> Unit = {
        hsv = it
        onColorChange(it.toArgb())
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        GradientSlider(
            label = hueLabel,
            value = hsv.hue,
            range = 0f..360f,
            brush = Brush.horizontalGradient(
                (0..6).map { Color(Hsv(it * 60f, 1f, 1f).toArgb()) },
            ),
            onValueChange = { update(hsv.copy(hue = it)) },
        )
        GradientSlider(
            label = saturationLabel,
            value = hsv.saturation,
            range = 0f..1f,
            brush = Brush.horizontalGradient(
                listOf(
                    Color(hsv.copy(saturation = 0f).toArgb()),
                    Color(hsv.copy(saturation = 1f).toArgb()),
                ),
            ),
            onValueChange = { update(hsv.copy(saturation = it)) },
        )
        GradientSlider(
            label = brightnessLabel,
            value = hsv.value,
            range = 0f..1f,
            brush = Brush.horizontalGradient(
                listOf(Color.Black, Color(hsv.copy(value = 1f).toArgb())),
            ),
            onValueChange = { update(hsv.copy(value = it)) },
        )
        HexColorField(
            color = hsv.toArgb(),
            onColorChange = { update(Hsv.of(it, fallbackHue = hsv.hue, fallbackSaturation = hsv.saturation)) },
            label = hexLabel,
            error = hexError,
        )
    }
}

/**
 * A `#`-prefixed field for a six-digit hex code. Only hex digits get in; a
 * complete code reports through [onColorChange] as it is typed, and an
 * incomplete one shows [error] once the user presses Done or leaves the field.
 * The field follows [color] whenever its own text does not already spell it.
 */
@Composable
fun HexColorField(
    color: Int,
    onColorChange: (Int) -> Unit,
    label: String,
    error: String,
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf(hexDigitsOf(color)) }
    var showError by remember { mutableStateOf(false) }
    LaunchedEffect(color) {
        if (parseHexColor(text) != (color or (0xFF shl 24))) {
            text = hexDigitsOf(color)
            showError = false
        }
    }
    val invalid = parseHexColor(text) == null
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            text = sanitizeHexInput(input)
            showError = false
            parseHexColor(text)?.takeIf { text.length == 6 }?.let(onColorChange)
        },
        label = { Text(label) },
        prefix = { Text("#") },
        singleLine = true,
        isError = showError && invalid,
        supportingText = if (showError && invalid) {
            { Text(error) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = {
            showError = true
            parseHexColor(text)?.let(onColorChange)
        }),
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { if (!it.isFocused && text.isNotEmpty()) showError = true },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GradientSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    brush: Brush,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val state = remember(range) { SliderState(value, 0, range) }
        SideEffect { if (state.value != value) state.value = value }
        Slider(
            state = state,
            onValueChange = onValueChange,
            track = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(TRACK_HEIGHT)
                        .clip(CircleShape)
                        .background(brush),
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .semantics { contentDescription = label },
        )
    }
}

private val TRACK_HEIGHT = 16.dp
