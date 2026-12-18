package de.jeanlucmakiola.agendula.ui.month

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/** What the month grid draws: the month on screen and how many open tasks fall on each day. */
data class MonthState(
    val month: YearMonth = YearMonth.now(),
    val counts: Map<LocalDate, Int> = emptyMap(),
)

@HiltViewModel
class MonthViewModel @Inject constructor(
    repository: TasksRepository,
) : ViewModel() {

    private val month = MutableStateFlow(YearMonth.now())

    val state: StateFlow<MonthState> = combine(
        month,
        repository.tasks(TaskFilter.Smart(SmartList.ALL)),
    ) { shown, tasks ->
        val counts = mutableMapOf<LocalDate, Int>()
        for (task in tasks) {
            if (task.status == TaskStatus.COMPLETED || task.status == TaskStatus.CANCELLED) continue
            val due = task.due ?: continue
            // An all-day task's instant is UTC midnight; a timed one belongs to the phone's zone.
            val zone = if (task.isAllDay) ZoneOffset.UTC else ZoneId.systemDefault()
            val date = java.time.Instant.ofEpochMilli(due.toEpochMilliseconds()).atZone(zone).toLocalDate()
            counts[date] = (counts[date] ?: 0) + 1
        }
        MonthState(shown, counts)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MonthState())

    fun shift(months: Long) = month.update { it.plusMonths(months) }

    fun thisMonth() {
        month.value = YearMonth.now()
    }
}

/** The third tab: a month of days, each opening that day's tasks. */
@Composable
fun MonthScreen(
    onOpenDay: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MonthViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val firstOfMonth = state.month.atDay(1)
    val leadingBlanks = firstOfMonth.dayOfWeek.value - 1
    val days = state.month.lengthOfMonth()
    val cells = leadingBlanks + days
    val rows = (cells + 6) / 7
    val monthName = firstOfMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.forLanguageTag("es")))

    Column(modifier = modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = { viewModel.shift(-1) }) { Text("‹") }
            Text(
                text = monthName.replaceFirstChar { it.uppercase() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            TextButton(onClick = { viewModel.shift(1) }) { Text("›") }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            listOf("L", "M", "M", "J", "V", "S", "D").forEach { label ->
                Text(
                    text = label,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        repeat(rows) { row ->
            Row(modifier = Modifier.fillMaxWidth()) {
                repeat(7) { column ->
                    val index = row * 7 + column
                    val day = index - leadingBlanks + 1
                    if (day < 1 || day > days) {
                        Box(modifier = Modifier.weight(1f).aspectRatio(1f))
                    } else {
                        val date = state.month.atDay(day)
                        val count = state.counts[date] ?: 0
                        DayCell(
                            day = day,
                            count = count,
                            isToday = date == today,
                            modifier = Modifier.weight(1f).aspectRatio(1f),
                            onClick = { onOpenDay(date) },
                        )
                    }
                }
            }
        }
        TextButton(onClick = { viewModel.thisMonth() }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Hoy")
        }
    }
}

@Composable
private fun DayCell(
    day: Int,
    count: Int,
    isToday: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(modifier = modifier.padding(2.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (isToday) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                    )
                    .clickable(onClick = onClick)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = day.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                )
            }
            if (count > 0) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondary)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondary,
                    )
                }
            }
        }
    }
}
