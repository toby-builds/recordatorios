package de.jeanlucmakiola.agendula.ui.avisos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.data.tasks.TasksRepository
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.Task
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.TaskForm
import de.jeanlucmakiola.agendula.domain.TaskList
import de.jeanlucmakiola.agendula.domain.TaskReminder
import de.jeanlucmakiola.agendula.domain.isClosed
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import kotlin.time.Instant as KInstant

/** Una fila del inicio: lo que la app vieja pinta como tarjeta. */
data class AvisoRow(
    val taskId: Long,
    val title: String,
    val kind: AvisoKind,
    val dueMillis: Long?,
    val note: String?,
    val allDay: Boolean,
    /** La duración en minutos, si la tiene. */
    val minutos: Int? = null,
    /** La regla de repetición tal como la guarda la tarea, para precargar el editor. */
    val rrule: String? = null,
    /** Cuándo se marcó como hecha, para la pestaña Terminadas. */
    val hechoMillis: Long? = null,
)

data class AvisosUi(
    val sonaron: List<AvisoRow> = emptyList(),
    val hoy: List<AvisoRow> = emptyList(),
    val proximo: List<AvisoRow> = emptyList(),
    val hechas: List<AvisoRow> = emptyList(),
    /** Suma de las duraciones de HOY, en minutos; 0 cuando ninguna tiene. */
    val hoyTotalMinutos: Int = 0,
    val lists: List<TaskList> = emptyList(),
)

/**
 * El inicio de la app vieja sobre el motor de ésta: qué sonó hoy y sigue
 * pendiente, qué queda para hoy y qué viene después. Nada de esto toca el
 * motor de alarmas: sólo lee las tareas y las escribe como lo haría el editor.
 */
@HiltViewModel
class AvisosViewModel @Inject constructor(
    private val repository: TasksRepository,
) : ViewModel() {

    private val tasks: StateFlow<List<Task>> = repository.tasks(TaskFilter.Smart(SmartList.ALL))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val lists: StateFlow<List<TaskList>> = repository.writableTaskLists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val state: StateFlow<AvisosUi> = combine(tasks, lists) { t, l -> repartir(t, l) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AvisosUi())

    private fun repartir(all: List<Task>, writable: List<TaskList>): AvisosUi {
        val zona = ZoneId.systemDefault()
        val hoy = LocalDate.now()
        val ahora = System.currentTimeMillis()
        val abiertas = all.filter { !it.status.isClosed && it.parentId == null }

        fun fila(task: Task): AvisoRow {
            val millis = task.due?.toEpochMilliseconds()
            return AvisoRow(
                taskId = task.taskId,
                title = task.title,
                kind = AvisoKind.ofListColor(task.listColor),
                dueMillis = millis,
                note = task.description,
                allDay = task.isAllDay,
                minutos = task.estimatedMinutes,
                rrule = task.recurrenceRule,
            )
        }

        fun diaDe(millis: Long?): LocalDate? = millis?.let {
            Instant.ofEpochMilli(it).atZone(zona).toLocalDate()
        }

        val sonaron = mutableListOf<AvisoRow>()
        val deHoy = mutableListOf<AvisoRow>()
        val despues = mutableListOf<AvisoRow>()
        for (task in abiertas) {
            val millis = task.due?.toEpochMilliseconds()
            val dia = diaDe(millis)
            when {
                millis == null -> Unit
                dia == hoy && millis <= ahora -> sonaron += fila(task)
                dia == hoy -> deHoy += fila(task)
                dia != null && dia.isAfter(hoy) -> despues += fila(task)
            }
        }
        fun orden(rows: List<AvisoRow>) = rows.sortedBy { it.dueMillis ?: Long.MAX_VALUE }
        // Terminadas: lo último que se marcó, con la fecha en la que se marcó.
        val hechas = all
            .filter { it.status.isClosed && it.parentId == null }
            .sortedByDescending { it.completedAt?.toEpochMilliseconds() ?: 0L }
            .take(80)
            .map { task ->
                fila(task).copy(
                    hechoMillis = task.completedAt?.toEpochMilliseconds() ?: task.due?.toEpochMilliseconds(),
                )
            }
        return AvisosUi(
            sonaron = orden(sonaron),
            hoy = orden(deHoy),
            proximo = orden(despues),
            hechas = hechas,
            hoyTotalMinutos = (sonaron + deHoy).sumOf { it.minutos ?: 0 },
            lists = writable,
        )
    }

    /**
     * ✓ Listo: completa la tarea, como el botón de la app vieja.
     *
     * Si el recordatorio repite, se cierra la ocurrencia que se está viendo y la
     * serie avanza sola a la siguiente fecha (el motor ya sabe hacerlo cuando le
     * dicen cuál ocurrencia se cerró). Antes se cerraba la fila entera y la serie
     * se quedaba parada: el aviso de las 6:00 no volvía a sonar.
     */
    fun listo(taskId: Long) {
        viewModelScope.launch {
            runCatching {
                val task = tasks.value.firstOrNull { it.taskId == taskId }
                val ocurrencia = if (task?.recurrenceRule.isNullOrBlank()) null else task?.due
                repository.setCompleted(taskId, ocurrencia, true)
            }
        }
    }

    /**
     * +10 min / +30 min: mueve el aviso y nada más. Si la hora ya pasó, cuenta
     * desde ahora: aplazar un aviso que sonó hace dos horas no puede dejarlo en
     * el pasado. Guardar la hora nueva en la tarea es lo que hace que el motor
     * de alarmas vuelva a armar la alarma exacta con el mismo identificador.
     */
    fun posponer(taskId: Long, minutos: Int) {
        viewModelScope.launch {
            val task = tasks.value.firstOrNull { it.taskId == taskId } ?: return@launch
            val due = task.due?.toEpochMilliseconds() ?: System.currentTimeMillis()
            val base = maxOf(due, System.currentTimeMillis())
            val nuevo = base + minutos * 60_000L
            runCatching { repository.updateTask(taskId, task.comoForm(KInstant.fromEpochMilliseconds(nuevo))) }
        }
    }

    /** Reprogramar: la misma tarea, en la fecha y la hora que se elijan. */
    fun reprogramar(taskId: Long, fecha: LocalDate, hora: LocalTime) {
        viewModelScope.launch {
            val task = tasks.value.firstOrNull { it.taskId == taskId } ?: return@launch
            val millis = fecha.atTime(hora).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            runCatching { repository.updateTask(taskId, task.comoForm(KInstant.fromEpochMilliseconds(millis))) }
        }
    }

    /** Eliminar recordatorio: la tarea se va de la base y su alarma con ella. */
    fun eliminar(taskId: Long) {
        viewModelScope.launch { runCatching { repository.deleteTask(taskId) } }
    }

    /**
     * Una instalación nueva abre sin listas, y un recordatorio necesita una.
     * Se crean las cinco de la app vieja, con su color, sólo si no hay ninguna.
     */
    fun prepararListas() {
        viewModelScope.launch {
            val actuales = repository.taskLists().first()
            if (actuales.isNotEmpty()) return@launch
            AvisoKind.entries.forEach { kind ->
                runCatching { repository.createLocalList(kind.etiqueta, kind.color) }
            }
        }
    }

    /** Guardar del formulario: crea el recordatorio con su tipo y su repetición. */
    fun crear(
        titulo: String,
        kind: AvisoKind,
        fecha: LocalDate,
        hora: LocalTime?,
        nota: String?,
        repeat: AvisoRepeat,
        minutos: Int?,
    ) {
        viewModelScope.launch {
            val lista = lists.value.firstOrNull { it.color == kind.color }
                ?: lists.value.firstOrNull()
                ?: return@launch
            val due = hora?.let { fecha.atTime(it).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
            val form = TaskForm(
                title = titulo.trim(),
                listId = lista.id,
                description = nota?.takeIf { it.isNotBlank() },
                due = due?.let { KInstant.fromEpochMilliseconds(it) },
                isAllDay = hora == null,
                reminders = listOf(TaskReminder(0, fromStart = false)),
                remindersChosen = true,
                rrule = repeat.rrule,
                estimatedMinutes = minutos,
            )
            runCatching { repository.createTask(form) }
        }
    }

    /**
     * La repetición que la hoja de edición muestra para [task]: la de su regla, o
     * "una sola vez" cuando la regla no es ninguna de las cinco de la app (una
     * tarea que vino de otro cliente).
     */
    private fun repeticionMostrada(task: Task): AvisoRepeat =
        AvisoRepeat.entries.firstOrNull { it.rrule == task.recurrenceRule } ?: AvisoRepeat.UNA_VEZ

    /** Guardar del editor abierto desde una tarjeta: cambia lo que se tocó. */
    fun editar(
        taskId: Long,
        titulo: String,
        kind: AvisoKind,
        fecha: LocalDate,
        hora: LocalTime?,
        nota: String?,
        repeat: AvisoRepeat,
        minutos: Int?,
    ) {
        viewModelScope.launch {
            val task = tasks.value.firstOrNull { it.taskId == taskId } ?: return@launch
            val lista = lists.value.firstOrNull { it.color == kind.color }
            val millis = hora?.let { fecha.atTime(it).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
                ?: task.due?.toEpochMilliseconds()
                ?: return@launch
            val form = task.comoForm(KInstant.fromEpochMilliseconds(millis)).copy(
                title = titulo.trim(),
                listId = lista?.id ?: task.listId,
                description = nota?.takeIf { it.isNotBlank() },
                isAllDay = hora == null,
                // La hoja sólo conoce las cinco repeticiones de la app: si la tarea
                // trae otra regla y no se tocó la repetición, se deja la suya en vez
                // de borrarla.
                rrule = if (repeat == repeticionMostrada(task)) task.recurrenceRule else repeat.rrule,
                estimatedMinutes = minutos,
            )
            runCatching { repository.updateTask(taskId, form) }
        }
    }

    /** La tarea como formulario, para reescribirla cambiando sólo su hora. */
    private fun Task.comoForm(nuevoDue: KInstant): TaskForm = TaskForm(
        title = title,
        listId = listId,
        description = description,
        start = start,
        due = nuevoDue,
        isAllDay = isAllDay,
        priority = priority,
        location = location,
        url = url,
        tags = tags,
        rrule = recurrenceRule,
        repeatFromCompletion = repeatFromCompletion,
        untimed = untimed,
        estimatedMinutes = estimatedMinutes,
    )
}