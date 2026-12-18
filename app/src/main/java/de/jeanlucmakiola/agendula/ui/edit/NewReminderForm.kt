package de.jeanlucmakiola.agendula.ui.edit

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.TaskEnd
import de.jeanlucmakiola.agendula.domain.TaskList
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject

/**
 * The five categories of the app this one replaces, with the list each chip
 * means. One table on purpose: the only thing that changes when the list names
 * are settled is [listName] here.
 */
enum class ReminderKind(
    val label: String,
    val emoji: String,
    val listName: String,
    val color: Int,
) {
    // Colours are the calendar app's own (helpers/Categorias.kt), so an event and a
    // reminder of the same kind are the same colour; only the icon tells them apart.
    PERSONAL("Personal", "\uD83D\uDE0E", "Personal", 0xFF4DA3FF.toInt()),
    FUTBOL("Fútbol", "\u26BD", "Fútbol", 0xFFC2414F.toInt()),
    SALUD("Salud", "\u2764\uFE0F", "Salud", 0xFF7E57C2.toInt()),
    EVENTOS("Eventos", "\uD83C\uDF89", "Eventos", 0xFF4CD964.toInt()),
    FINANZAS("Finanzas", "\uD83D\uDCB3", "Finanzas", 0xFFFF7F5C.toInt()),
}

/** The repeat choices the old sheet offered, in its order and with its words. */
private val REPEATS: List<Pair<String, String?>> = listOf(
    "Una sola vez" to null,
    "Todos los días" to "FREQ=DAILY",
    "Lunes a viernes" to "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR",
    "Cada semana (mismo día)" to "FREQ=WEEKLY",
    "Cada mes (mismo día)" to "FREQ=MONTHLY",
)

/** Finds the list a kind names, creating it with the old app's colour only when it is missing. */
@HiltViewModel
class ReminderKindsViewModel @Inject constructor(
    private val repository: TasksRepository,
) : ViewModel() {

    val lists: StateFlow<List<TaskList>> = repository.taskLists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun listIdFor(kind: ReminderKind): Long {
        val existing = lists.value.firstOrNull { it.name.equals(kind.listName, ignoreCase = true) }
            ?: repository.taskLists().first().firstOrNull { it.name.equals(kind.listName, ignoreCase = true) }
        if (existing != null) return existing.id
        return repository.createLocalList(kind.listName, kind.color)
    }
}

/**
 * The create sheet of the app this one replaces, field for field: title, the
 * five kind chips, date and time, repeat, note, Cancel and Save.
 */
@Composable
fun NewReminderForm(
    state: TaskEditUiState,
    viewModel: TaskEditViewModel,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    kindsViewModel: ReminderKindsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lists by kindsViewModel.lists.collectAsStateWithLifecycle()
    val local = state.localValueOf(TaskEnd.DUE)
    val date = local?.toLocalDate() ?: LocalDate.now()
    val time = local?.toLocalTime()
    val currentKind = remember(lists, state.listId) {
        lists.firstOrNull { it.id == state.listId }?.let { list ->
            ReminderKind.entries.firstOrNull { it.listName.equals(list.name, ignoreCase = true) }
        } ?: ReminderKind.PERSONAL
    }

    // The old sheet opened with its first chip already chosen, so the task always has a list.
    LaunchedEffect(Unit) {
        if (state.listId == null) viewModel.onListChange(kindsViewModel.listIdFor(ReminderKind.PERSONAL))
    }

    Column(modifier = modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Nuevo recordatorio", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)

        Text("Título", style = MaterialTheme.typography.labelMedium)
        OutlinedTextField(
            value = state.title,
            onValueChange = viewModel::onTitleChange,
            placeholder = { Text("Ej: Tomar agua") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text("Tipo", style = MaterialTheme.typography.labelMedium)
        // Two rows, the way the old sheet wrapped them: emoji and word, one chosen.
        ReminderKind.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { kind ->
                    val selected = kind == currentKind
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (selected) Color(kind.color) else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                scope.launch { viewModel.onListChange(kindsViewModel.listIdFor(kind)) }
                            }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${kind.emoji} ${kind.label}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                repeat(3 - row.size) { Box(modifier = Modifier.weight(1f)) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Fecha", style = MaterialTheme.typography.labelMedium)
                TextButton(
                    onClick = {
                        DatePickerDialog(
                            context,
                            { _, year, month, day ->
                                viewModel.onWhenChange(TaskEnd.DUE, LocalDate.of(year, month + 1, day), time)
                            },
                            date.year,
                            date.monthValue - 1,
                            date.dayOfMonth,
                        ).show()
                    },
                ) { Text(date.toString()) }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Hora", style = MaterialTheme.typography.labelMedium)
                TextButton(
                    onClick = {
                        val base = time ?: LocalTime.now()
                        TimePickerDialog(
                            context,
                            { _, hour, minute -> viewModel.onWhenChange(TaskEnd.DUE, date, LocalTime.of(hour, minute)) },
                            base.hour,
                            base.minute,
                            true,
                        ).show()
                    },
                ) { Text(time?.toString() ?: "Sin hora") }
            }
        }

        Text("Repetición", style = MaterialTheme.typography.labelMedium)
        Column {
            REPEATS.forEach { (label, rule) ->
                val selected = (state.rrule ?: null) == rule
                Text(
                    text = if (selected) "• $label" else "   $label",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.onRecurrenceChange(rule) }
                        .padding(vertical = 6.dp),
                )
            }
        }

        Text("Nota (opcional)", style = MaterialTheme.typography.labelMedium)
        OutlinedTextField(
            value = state.description,
            onValueChange = viewModel::onDescriptionChange,
            placeholder = { Text("Detalle para acordarte de qué es") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onCancel) { Text("Cancelar") }
            Button(onClick = { viewModel.save() }, modifier = Modifier.padding(start = 8.dp)) { Text("Guardar") }
        }
    }
}
