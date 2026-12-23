package de.jeanlucmakiola.agendula.ui.views

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.DefaultStartDestination
import de.jeanlucmakiola.agendula.domain.SavedFilter
import de.jeanlucmakiola.agendula.domain.StartDestination
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.ui.common.ListColorChip
import de.jeanlucmakiola.agendula.ui.settings.CategoryIcon
import de.jeanlucmakiola.agendula.ui.settings.ChipAccent
import de.jeanlucmakiola.floret.components.FullScreenPicker
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.GroupedSectionHeader
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.positionOf
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the start destination can be, and what it is. */
data class StartChoices(
    val selected: StartDestination = DefaultStartDestination,
    val views: List<View> = emptyList(),
    val lists: List<TaskList> = emptyList(),
    val filters: List<SavedFilter> = emptyList(),
)

@HiltViewModel
class StartDestinationViewModel @Inject constructor(
    private val settingsPrefs: SettingsPrefs,
    repository: TasksRepository,
) : ViewModel() {

    val choices: StateFlow<StartChoices> = combine(
        settingsPrefs.startDestination,
        settingsPrefs.views,
        repository.taskLists().catch { emit(emptyList()) },
        settingsPrefs.savedFilters,
        ::StartChoices,
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StartChoices())

    fun select(destination: StartDestination) = viewModelScope.launch { settingsPrefs.setStartDestination(destination) }
}

/**
 * The settings row for where the app opens (#141), and its full-screen picker:
 * *Last used view*, then the views, lists and saved filters.
 */
@Composable
fun StartDestinationRow(position: Position, viewModel: StartDestinationViewModel = hiltViewModel()) {
    val choices by viewModel.choices.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf(false) }
    GroupedRow(
        title = stringResource(R.string.start_destination),
        summary = startLabel(choices.selected, choices),
        position = position,
        leading = { CategoryIcon(Icons.Rounded.RocketLaunch, ChipAccent.Tertiary) },
        onClick = { picking = true },
    )
    if (picking) {
        StartDestinationPicker(choices, onSelect = viewModel::select, onDismiss = { picking = false })
    }
}

@Composable
private fun StartDestinationPicker(
    choices: StartChoices,
    onSelect: (StartDestination) -> Unit,
    onDismiss: () -> Unit,
) {
    val pick = { destination: StartDestination ->
        onSelect(destination)
        onDismiss()
    }
    FullScreenPicker(title = stringResource(R.string.start_destination), onDismiss = onDismiss) {
        GroupedRow(
            title = stringResource(R.string.start_last_used),
            summary = stringResource(R.string.start_last_used_hint),
            position = Position.Alone,
            leading = { Icon(Icons.Rounded.History, contentDescription = null) },
            checked = choices.selected == StartDestination.LastUsed,
            onClick = { pick(StartDestination.LastUsed) },
        )
        GroupedSectionHeader(stringResource(R.string.start_section_views))
        choices.views.forEachIndexed { index, view ->
            val destination = StartDestination.View(view.id)
            GroupedRow(
                title = viewName(view.name, view.id),
                position = positionOf(index, choices.views.size),
                leading = { Icon(view.icon.vector, contentDescription = null) },
                checked = choices.selected == destination,
                onClick = { pick(destination) },
            )
        }
        if (choices.lists.isNotEmpty()) {
            GroupedSectionHeader(stringResource(R.string.start_section_lists))
            val showAccount = choices.lists.mapTo(HashSet()) { it.accountName }.size > 1
            choices.lists.forEachIndexed { index, list ->
                val destination = StartDestination.List(list.id)
                GroupedRow(
                    title = list.name,
                    summary = list.accountName.takeIf { showAccount },
                    position = positionOf(index, choices.lists.size),
                    leading = { ListColorChip(list.color) },
                    checked = choices.selected == destination,
                    onClick = { pick(destination) },
                )
            }
        }
        if (choices.filters.isNotEmpty()) {
            GroupedSectionHeader(stringResource(R.string.start_section_filters))
            choices.filters.forEachIndexed { index, filter ->
                val destination = StartDestination.Filter(filter.id)
                GroupedRow(
                    title = filter.name,
                    position = positionOf(index, choices.filters.size),
                    leading = { Icon(Icons.Rounded.FilterList, contentDescription = null) },
                    checked = choices.selected == destination,
                    onClick = { pick(destination) },
                )
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** What [destination] is called; one since deleted reads as Home, where the app then opens. */
@Composable
private fun startLabel(destination: StartDestination, choices: StartChoices): String? {
    val home = choices.views.firstOrNull()?.let { viewName(it.name, it.id) } ?: stringResource(R.string.view_home)
    return when (destination) {
        StartDestination.LastUsed -> stringResource(R.string.start_last_used)
        is StartDestination.View -> choices.views.firstOrNull { it.id == destination.id }?.let { viewName(it.name, it.id) } ?: home
        // Lists may not have loaded, or may not read: no name rather than a wrong one.
        is StartDestination.List -> choices.lists.firstOrNull { it.id == destination.id }?.name
            ?: home.takeIf { choices.lists.isNotEmpty() }
        is StartDestination.Filter -> choices.filters.firstOrNull { it.id == destination.id }?.name ?: home
    }
}
