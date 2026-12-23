package de.jeanlucmakiola.floret.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.MenuGroupShapes
import androidx.compose.material3.MenuItemShapes
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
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
    ReducibleMenuMotion {
        DropdownMenuPopup(expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier) {
            FloretMenuGroups(groups, onDismissRequest)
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

/**
 * The groups of a [FloretMenu], without the popup around them.
 *
 * Each group is a frame of [MenuFrameInset] on all four sides with its entries
 * as fills inside it, and every fill's corners follow the frame: an entry's
 * corner on the frame's edge is the group's corner there minus the inset, so
 * the two curves run parallel; corners where two entries meet stay small.
 * M3's own item shapes don't do this (a selected item is a fixed 12dp all
 * round, whatever group corner it sits in), so the shapes are set here.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FloretMenuGroups(groups: List<List<FloretMenuItem>>, onDismissRequest: () -> Unit) {
    val shown = groups.filter { it.isNotEmpty() }
    shown.forEachIndexed { g, items ->
        if (g > 0) Spacer(Modifier.height(MenuGroupGap))
        val groupTop = if (g == 0) MenuOuterCorner else MenuGroupJoinCorner
        val groupBottom = if (g == shown.lastIndex) MenuOuterCorner else MenuGroupJoinCorner
        val groupShape = RoundedCornerShape(groupTop, groupTop, groupBottom, groupBottom)
        DropdownMenuGroup(
            shapes = MenuGroupShapes(shape = groupShape, inactiveShape = groupShape),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            // SelectableDropdownMenuItem insets its own fill by 4dp at the sides
            // (M3's DropdownMenuSelectableItemPadding; the popup adds nothing), so
            // the group adds the same at the top and bottom only: MenuFrameInset
            // all round.
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = MenuFrameInset),
        ) {
            items.forEachIndexed { i, item ->
                if (i > 0) Spacer(Modifier.height(MenuItemGap))
                val top = if (i == 0) groupTop - MenuFrameInset else MenuItemJoinCorner
                val bottom = if (i == items.lastIndex) groupBottom - MenuFrameInset else MenuItemJoinCorner
                val itemShape = RoundedCornerShape(top, top, bottom, bottom)
                val icon: (@Composable () -> Unit)? = item.icon?.let { { Icon(it, contentDescription = null) } }
                SelectableDropdownMenuItem(
                    selected = item.selected,
                    onClick = {
                        onDismissRequest()
                        item.onClick()
                    },
                    text = { Text(item.text) },
                    // The same shape selected or not, so selecting never pulls the
                    // corners away from the frame.
                    shapes = MenuItemShapes(shape = itemShape, selectedShape = itemShape),
                    leadingIcon = icon,
                    selectedLeadingIcon = icon,
                    trailingContent = if (item.selected) {
                        { Icon(Icons.Rounded.Check, contentDescription = null) }
                    } else {
                        null
                    },
                    enabled = item.enabled,
                    colors = MenuDefaults.selectableItemColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
                )
            }
        }
    }
}

// The frame between a group's edge and its entries' fills, the same on all four sides.
private val MenuFrameInset = 4.dp

// A group's corner on the menu's outer edge (M3 corner-large) and where it
// meets the next group (corner-small). Entries on the frame take these minus
// the inset: 12dp and 4dp.
private val MenuOuterCorner = 16.dp
private val MenuGroupJoinCorner = 8.dp

// Where two entries of a group meet (corner-extra-small). Equal to
// MenuGroupJoinCorner - MenuFrameInset, so every inner corner matches.
private val MenuItemJoinCorner = 4.dp
private val MenuItemGap = 2.dp
private val MenuGroupGap = 2.dp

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

@Preview(name = "FloretMenu: selected single entry + multi-entry group", showBackground = true)
@Composable
private fun FloretMenuPreview() {
    MaterialTheme {
        Column(Modifier.width(232.dp).padding(8.dp)) {
            FloretMenuGroups(
                groups = listOf(
                    listOf(FloretMenuItem("Home", Icons.Rounded.Home, selected = true, onClick = {})),
                    listOf(
                        FloretMenuItem("Lists & filters…", Icons.Rounded.Menu, onClick = {}),
                        FloretMenuItem("Manage views", Icons.Rounded.Settings, onClick = {}),
                        FloretMenuItem("Unavailable", enabled = false, onClick = {}),
                    ),
                ),
                onDismissRequest = {},
            )
        }
    }
}

@Preview(name = "FloretMenu: one group", showBackground = true)
@Composable
private fun FloretMenuOneGroupPreview() {
    MaterialTheme {
        Column(Modifier.width(232.dp).padding(8.dp)) {
            FloretMenuGroups(
                groups = listOf(
                    listOf(
                        FloretMenuItem("Edit layout", onClick = {}),
                        FloretMenuItem("Edit view", selected = true, onClick = {}),
                    ),
                ),
                onDismissRequest = {},
            )
        }
    }
}
