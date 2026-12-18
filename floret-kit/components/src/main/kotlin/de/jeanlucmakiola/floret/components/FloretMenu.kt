package de.jeanlucmakiola.floret.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import de.jeanlucmakiola.floret.identity.reduced
import de.jeanlucmakiola.floret.identity.rememberReduceMotion

/**
 * One entry of a [FloretMenu]: its [text], an optional leading [icon], and what
 * a tap does. A [selected] entry is filled and checked, for a menu that also
 * says which of its entries is the current one.
 */
class FloretMenuItem(
    val text: String,
    val icon: ImageVector? = null,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * The family's popover menu, for every ⋮ overflow and every small "pick one"
 * dropdown: M3 Expressive grouped menu, each of [groups] its own rounded card
 * with a gap between them, the items' corners following their place in the
 * group. Anchor it in a `Box` with the button that opens it.
 *
 * A tap on an entry closes the menu ([onDismissRequest]) and then runs it.
 * Under reduced motion it fades instead of growing out of its anchor. Empty
 * groups are skipped, so an entry that only sometimes applies can be left out
 * of its list.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun FloretMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    groups: List<List<FloretMenuItem>>,
    modifier: Modifier = Modifier,
) {
    val shown = groups.filter { it.isNotEmpty() }
    ReducibleMenuMotion {
        DropdownMenuPopup(expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier) {
            shown.forEachIndexed { g, items ->
                if (g > 0) Spacer(Modifier.height(MenuDefaults.GroupSpacing))
                DropdownMenuGroup(shapes = MenuDefaults.groupShape(g, shown.size)) {
                    items.forEachIndexed { i, item ->
                        val icon: (@Composable () -> Unit)? = item.icon?.let { { Icon(it, contentDescription = null) } }
                        SelectableDropdownMenuItem(
                            selected = item.selected,
                            onClick = {
                                onDismissRequest()
                                item.onClick()
                            },
                            text = { Text(item.text) },
                            shapes = MenuDefaults.itemShape(i, items.size),
                            leadingIcon = icon,
                            selectedLeadingIcon = icon,
                            trailingContent = if (item.selected) {
                                { Icon(Icons.Rounded.Check, contentDescription = null) }
                            } else {
                                null
                            },
                            enabled = item.enabled,
                        )
                    }
                }
            }
        }
    }
}

/** A [FloretMenu] of a single group. */
@Composable
fun FloretMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    vararg items: FloretMenuItem,
    modifier: Modifier = Modifier,
) = FloretMenu(expanded, onDismissRequest, listOf(items.toList()), modifier)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ReducibleMenuMotion(content: @Composable () -> Unit) {
    if (!rememberReduceMotion()) {
        content()
        return
    }
    // MaterialTheme also sets the text style and indication; the ones around the menu are kept.
    val textStyle = LocalTextStyle.current
    val indication = LocalIndication.current
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme,
        motionScheme = MaterialTheme.motionScheme.reduced(),
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
    ) {
        CompositionLocalProvider(LocalTextStyle provides textStyle, LocalIndication provides indication, content = content)
    }
}
