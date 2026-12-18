package de.jeanlucmakiola.agendula.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import javax.inject.Inject

/** The three numbers the old home led with. */
data class DashboardCounts(
    val done: Int = 0,
    val total: Int = 0,
    val overdue: Int = 0,
    val all: Int = 0,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    repository: TasksRepository,
) : ViewModel() {

    val counts: StateFlow<DashboardCounts> = repository.tasks(TaskFilter.Smart(SmartList.ALL))
        .map { tasks ->
            val today = LocalDate.now()
            var done = 0
            var total = 0
            var overdue = 0
            var all = 0
            for (task in tasks) {
                val due = task.due
                val zone = if (task.isAllDay) ZoneOffset.UTC else ZoneId.systemDefault()
                val date = due?.let { java.time.Instant.ofEpochMilli(it.toEpochMilliseconds()).atZone(zone).toLocalDate() }
                if (date == today) {
                    total++
                    if (task.status == TaskStatus.COMPLETED) done++
                }
                if (task.status == TaskStatus.COMPLETED || task.status == TaskStatus.CANCELLED) continue
                all++
                if (due != null && due.toEpochMilliseconds() < System.currentTimeMillis() && date != today) overdue++
            }
            DashboardCounts(done = done, total = total, overdue = overdue, all = all)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardCounts())
}

/** Accent colours of the old home: the progress ring, the overdue card and the total card. */
private val ProgressAccent = Color(0xFF2EA44F)
private val OverdueAccent = Color(0xFFC2414F)
private val TotalAccent = Color(0xFF4DA3FF)

/**
 * The home of the app this one replaces: what is done today, what is late, what
 * is left, then the lists and the filters.
 */
@Composable
internal fun HomeDashboard(
    groups: List<AccountGroup>,
    filters: List<FilterOverview>,
    actions: BlockActions,
    modifier: Modifier = Modifier,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val counts by viewModel.counts.collectAsStateWithLifecycle()

    Column(modifier = modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            CountCard(
                title = "¡Listo!",
                value = "${counts.done}/${counts.total}",
                accent = ProgressAccent,
                modifier = Modifier.weight(1f),
            )
            CountCard(
                title = "Vencidas",
                value = counts.overdue.toString(),
                accent = OverdueAccent,
                modifier = Modifier.weight(1f),
            )
            CountCard(
                title = "Todas",
                value = counts.all.toString(),
                accent = TotalAccent,
                modifier = Modifier.weight(1f),
            )
        }

        SectionTitle("Listas")
        groups.forEach { group ->
            Text(
                text = group.accountName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
            group.lists.forEach { overview ->
                RowItem(
                    label = overview.list.name,
                    trailing = overview.openCount.toString(),
                    dot = Color(overview.list.color),
                    onClick = { actions.openFilter(TaskFilter.OfList(overview.list.id), null) },
                )
            }
        }

        SectionTitle("Filtros")
        filters.forEach { overview ->
            RowItem(
                label = overview.filter.name,
                trailing = overview.openCount.toString(),
                dot = null,
                onClick = { actions.openFilter(TaskFilter.Saved(overview.filter.id), null) },
            )
        }
        RowItem(label = "Nuevo filtro", trailing = "+", dot = null, onClick = actions.newFilter)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun CountCard(title: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(accent)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.9f))
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

@Composable
private fun RowItem(label: String, trailing: String, dot: Color?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (dot != null) {
            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(dot))
        }
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(trailing, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
