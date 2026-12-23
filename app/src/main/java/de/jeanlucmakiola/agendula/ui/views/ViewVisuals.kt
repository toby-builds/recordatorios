package de.jeanlucmakiola.agendula.ui.views

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.ViewIcon

/** The glyph a [ViewIcon] stands for. */
val ViewIcon.vector: ImageVector
    get() = when (this) {
        ViewIcon.HOME -> Icons.Rounded.Home
        ViewIcon.DASHBOARD -> Icons.Rounded.Dashboard
        ViewIcon.WORK -> Icons.Rounded.Work
        ViewIcon.HEART -> Icons.Rounded.Favorite
        ViewIcon.BOLT -> Icons.Rounded.Bolt
        ViewIcon.CALENDAR -> Icons.Rounded.CalendarMonth
        ViewIcon.TODAY -> Icons.Rounded.Today
        ViewIcon.INBOX -> Icons.Rounded.Inbox
        ViewIcon.LIST -> Icons.Rounded.Checklist
        ViewIcon.DONE -> Icons.Rounded.TaskAlt
        ViewIcon.FLAG -> Icons.Rounded.Flag
        ViewIcon.PERSON -> Icons.Rounded.Person
        ViewIcon.GROUP -> Icons.Rounded.Group
        ViewIcon.STAR -> Icons.Rounded.Star
        ViewIcon.FILTER -> Icons.Rounded.FilterList
        ViewIcon.TAG -> Icons.Rounded.Sell
        ViewIcon.FOLDER -> Icons.Rounded.Folder
        ViewIcon.ARCHIVE -> Icons.Rounded.Archive
        ViewIcon.ALARM -> Icons.Rounded.Alarm
        ViewIcon.NOTIFICATIONS -> Icons.Rounded.Notifications
        ViewIcon.LIGHTBULB -> Icons.Rounded.Lightbulb
        ViewIcon.SCHOOL -> Icons.Rounded.School
        ViewIcon.BOOK -> Icons.AutoMirrored.Rounded.MenuBook
        ViewIcon.SHOPPING -> Icons.Rounded.ShoppingCart
        ViewIcon.MONEY -> Icons.Rounded.Payments
        ViewIcon.FITNESS -> Icons.Rounded.FitnessCenter
        ViewIcon.PETS -> Icons.Rounded.Pets
        ViewIcon.RESTAURANT -> Icons.Rounded.Restaurant
        ViewIcon.FLIGHT -> Icons.Rounded.Flight
        ViewIcon.PLACE -> Icons.Rounded.Place
        ViewIcon.GLOBE -> Icons.Rounded.Public
        ViewIcon.PALETTE -> Icons.Rounded.Palette
        ViewIcon.DEVICES -> Icons.Rounded.Devices
        ViewIcon.CODE -> Icons.Rounded.Code
        ViewIcon.BUG -> Icons.Rounded.BugReport
        ViewIcon.BUILD -> Icons.Rounded.Build
        ViewIcon.NOTE -> Icons.Rounded.Description
        ViewIcon.HISTORY -> Icons.Rounded.History
        ViewIcon.GRID -> Icons.Rounded.Apps
        ViewIcon.TREE -> Icons.Rounded.AccountTree
    }

/** What a [ViewIcon] is called, for the icon row and screen readers. */
@get:StringRes
val ViewIcon.label: Int
    get() = when (this) {
        ViewIcon.HOME -> R.string.view_icon_home
        ViewIcon.DASHBOARD -> R.string.view_icon_dashboard
        ViewIcon.WORK -> R.string.view_icon_work
        ViewIcon.HEART -> R.string.view_icon_heart
        ViewIcon.BOLT -> R.string.view_icon_bolt
        ViewIcon.CALENDAR -> R.string.view_icon_calendar
        ViewIcon.TODAY -> R.string.view_icon_today
        ViewIcon.INBOX -> R.string.view_icon_inbox
        ViewIcon.LIST -> R.string.view_icon_list
        ViewIcon.DONE -> R.string.view_icon_done
        ViewIcon.FLAG -> R.string.view_icon_flag
        ViewIcon.PERSON -> R.string.view_icon_person
        ViewIcon.GROUP -> R.string.view_icon_group
        ViewIcon.STAR -> R.string.view_icon_star
        ViewIcon.FILTER -> R.string.view_icon_filter
        ViewIcon.TAG -> R.string.view_icon_tag
        ViewIcon.FOLDER -> R.string.view_icon_folder
        ViewIcon.ARCHIVE -> R.string.view_icon_archive
        ViewIcon.ALARM -> R.string.view_icon_alarm
        ViewIcon.NOTIFICATIONS -> R.string.view_icon_notifications
        ViewIcon.LIGHTBULB -> R.string.view_icon_lightbulb
        ViewIcon.SCHOOL -> R.string.view_icon_school
        ViewIcon.BOOK -> R.string.view_icon_book
        ViewIcon.SHOPPING -> R.string.view_icon_shopping
        ViewIcon.MONEY -> R.string.view_icon_money
        ViewIcon.FITNESS -> R.string.view_icon_fitness
        ViewIcon.PETS -> R.string.view_icon_pets
        ViewIcon.RESTAURANT -> R.string.view_icon_restaurant
        ViewIcon.FLIGHT -> R.string.view_icon_flight
        ViewIcon.PLACE -> R.string.view_icon_place
        ViewIcon.GLOBE -> R.string.view_icon_globe
        ViewIcon.PALETTE -> R.string.view_icon_palette
        ViewIcon.DEVICES -> R.string.view_icon_devices
        ViewIcon.CODE -> R.string.view_icon_code
        ViewIcon.BUG -> R.string.view_icon_bug
        ViewIcon.BUILD -> R.string.view_icon_build
        ViewIcon.NOTE -> R.string.view_icon_note
        ViewIcon.HISTORY -> R.string.view_icon_history
        ViewIcon.GRID -> R.string.view_icon_grid
        ViewIcon.TREE -> R.string.view_icon_tree
    }

/**
 * A view's name as shown. Home's stored name is empty until the user renames it,
 * and shows the translated "Home"; another view left without a name shows "View".
 */
@Composable
fun viewName(name: String, viewId: Long): String = name.ifBlank { stringResource(unnamedViewLabel(viewId)) }

/** What a view left without a name is called: Home's translated name, or "View". */
@StringRes
fun unnamedViewLabel(viewId: Long): Int = if (viewId == View.HOME_ID) R.string.view_home else R.string.view_unnamed

/** [ScopeInputChip] on its own row, at the inset of the content below it. */
@Composable
fun ScopeChipRow(name: String, icon: ViewIcon, onDrop: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
        ScopeInputChip(name = name, icon = icon, onDrop = onDrop)
    }
}

/** The removable chip a scope shows as: the view's icon and name, ✕ to drop it. */
@Composable
fun ScopeInputChip(name: String, icon: ViewIcon, onDrop: () -> Unit, modifier: Modifier = Modifier) {
    InputChip(
        selected = true,
        onClick = onDrop,
        label = { Text(name) },
        avatar = { Icon(icon.vector, contentDescription = null, modifier = Modifier.size(InputChipDefaults.AvatarSize)) },
        trailingIcon = {
            Icon(
                Icons.Rounded.Close,
                contentDescription = stringResource(R.string.view_scope_drop),
                modifier = Modifier.size(InputChipDefaults.IconSize),
            )
        },
        modifier = modifier,
    )
}
