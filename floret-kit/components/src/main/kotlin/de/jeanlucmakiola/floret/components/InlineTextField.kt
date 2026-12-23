package de.jeanlucmakiola.floret.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

/**
 * The family's borderless text input: no underline, no outline, just the tonal
 * card behind it. Sit it inside a tonal [androidx.compose.material3.Surface] so
 * anything that takes text reads as one family rather than a boxed Material
 * field. [capitalization] is a parameter so each app picks its convention
 * (sentence-case by default).
 *
 * A multi-line field keeps its caret line in view while focused, once the
 * keyboard has opened and whenever the caret moves. Revealing only the whole
 * field is not enough for one taller than the viewport: it either stays put or
 * aligns its nearer edge, either way possibly leaving the line being edited
 * under the keyboard.
 */
@Composable
fun InlineTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 4.dp),
    textStyle: TextStyle = MaterialTheme.typography.titleMedium,
    singleLine: Boolean = true,
    minLines: Int = 1,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    imeAction: ImeAction = ImeAction.Default,
    /** Invoked when the IME action key (e.g. Done) is pressed. */
    onImeAction: (() -> Unit)? = null,
    /**
     * How the value is rendered, as opposed to stored.
     *
     * Exists so a password can be masked. [KeyboardType.Password] alone does
     * not mask anything — it only tells the IME to drop suggestions — so a
     * borderless field without this renders the secret in the clear.
     */
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    // The same String bridge BasicTextField's String overload keeps internally,
    // used for single-line fields too so one node serves both and toggling
    // singleLine keeps focus; only multi-line fields track the caret.
    var fieldValueState by remember { mutableStateOf(TextFieldValue(text = value)) }
    val fieldValue = fieldValueState.copy(text = value)
    SideEffect {
        if (fieldValue.selection != fieldValueState.selection ||
            fieldValue.composition != fieldValueState.composition
        ) {
            fieldValueState = fieldValue
        }
    }
    var lastText by remember(value) { mutableStateOf(value) }
    InlineTextField(
        value = fieldValue,
        onValueChange = { next ->
            fieldValueState = next
            val changed = lastText != next.text
            lastText = next.text
            if (changed) onValueChange(next.text)
        },
        placeholder = placeholder,
        modifier = modifier,
        textStyle = textStyle,
        singleLine = singleLine,
        minLines = minLines,
        enabled = enabled,
        keyboardType = keyboardType,
        capitalization = capitalization,
        imeAction = imeAction,
        onImeAction = onImeAction,
        visualTransformation = visualTransformation,
    )
}

/**
 * [InlineTextField] for callers that hold a [TextFieldValue] (selection,
 * composition). A multi-line field keeps its caret line in view, as described
 * on the String overload.
 */
@Composable
internal fun InlineTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 4.dp),
    textStyle: TextStyle = MaterialTheme.typography.titleMedium,
    singleLine: Boolean = true,
    minLines: Int = 1,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    imeAction: ImeAction = ImeAction.Default,
    /** Invoked when the IME action key (e.g. Done) is pressed. */
    onImeAction: (() -> Unit)? = null,
    /** How the value is rendered, as opposed to stored; see the String overload. */
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    val resolvedStyle = textStyle.copy(
        color = when {
            // A disabled field reads as dimmed, like a locked value.
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
            textStyle.color.isSpecified -> textStyle.color
            else -> MaterialTheme.colorScheme.onSurface
        },
    )
    // Single-line fields always fit, so only multi-line ones track the caret.
    val caret = if (singleLine) null else rememberCaretTracker(value, visualTransformation)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        textStyle = resolvedStyle,
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            capitalization = capitalization,
            imeAction = imeAction,
        ),
        keyboardActions = onImeAction?.let { action ->
            KeyboardActions(onAny = { action() })
        } ?: KeyboardActions.Default,
        visualTransformation = visualTransformation,
        onTextLayout = { layout -> caret?.layout = layout },
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { innerTextField ->
            Box {
                if (value.text.isEmpty()) {
                    // Clearly fainter than typed text, so a hint never reads as
                    // prefilled content.
                    Text(
                        text = placeholder,
                        style = resolvedStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    )
                }
                Box(
                    if (caret != null) Modifier.onPlaced { caret.textPlaced.coordinates = it } else Modifier,
                ) { innerTextField() }
            }
        },
        modifier = modifier.revealOnFocus(focusRect = caret?.lineRect),
    )
}

@Composable
private fun rememberCaretTracker(value: TextFieldValue, visualTransformation: VisualTransformation): CaretTracker {
    val transformed = remember(value.text, visualTransformation) {
        if (visualTransformation == VisualTransformation.None) {
            null
        } else {
            visualTransformation.filter(AnnotatedString(value.text))
        }
    }
    val tracker = remember { CaretTracker() }
    SideEffect { tracker.update(value, transformed) }
    return tracker
}

/** The caret of a multi-line field, as snapshot state [revealOnFocus] can observe. */
private class CaretTracker {
    var layout by mutableStateOf<TextLayoutResult?>(null)
    val textPlaced = CoordinatesRef()

    /** The text as laid out, and how to map into it; null for no transformation. */
    private var shown by mutableStateOf("")
    private var mapping: OffsetMapping? = null
    private var selection: TextRange? = null

    /** The selection end that last moved, so dragging the start handle follows it. */
    private var activeOffset by mutableIntStateOf(0)

    fun update(value: TextFieldValue, transformed: TransformedText?) {
        val previous = selection
        val next = value.selection
        if (previous != next) {
            activeOffset = if (previous != null && next.start != previous.start && next.end == previous.end) {
                next.start
            } else {
                next.end
            }
            selection = next
        }
        mapping = transformed?.offsetMapping
        shown = transformed?.text?.text ?: value.text
    }

    /** The active caret's whole line, in [field]'s coordinates. */
    val lineRect: (LayoutCoordinates) -> Rect? = { field -> lineIn(field) }

    private fun lineIn(field: LayoutCoordinates): Rect? {
        val layout = layout ?: return null
        val text = textPlaced.attached ?: return null
        // Until the new text is laid out, the offset would land on a stale line.
        // String equality short-circuits on identity and length.
        if (layout.layoutInput.text.text != shown) return null
        val origin = field.localPositionOf(text, Offset.Zero)
        // Taller than its box, the text scrolls inside the field, by an offset
        // that isn't exposed; the field keeps its caret visible within the box,
        // so the box is what has to be shown.
        if (layout.size.height > text.size.height) {
            return Rect(origin, Size(text.size.width.toFloat(), text.size.height.toFloat()))
        }
        val offset = mapping?.originalToTransformed(activeOffset) ?: activeOffset
        val line = layout.getLineForOffset(offset)
        return Rect(0f, layout.getLineTop(line), layout.size.width.toFloat(), layout.getLineBottom(line))
            .translate(origin)
    }
}
