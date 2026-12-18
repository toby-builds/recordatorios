package de.jeanlucmakiola.agendula.data.reminders

import de.jeanlucmakiola.agendula.data.sync.AvisoPostpone
import de.jeanlucmakiola.agendula.data.tasks.room.TasksDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Pospone un aviso desde su notificacion.
 *
 * El telefono va primero: mueve la hora, deja armada la alarma que vuelve a
 * mostrar el aviso y cierra la notificacion. Asi el aplazo nunca depende de la
 * red, que es lo que Toby ya tiene funcionando.
 *
 * El servidor va detras: se manda la hora nueva con la rev que toca. Si falla,
 * no se deshace nada: la copia del telefono ya tiene la hora nueva y el
 * siguiente push la reintenta, porque la rev guardada sigue siendo la vieja.
 * Lo que no puede pasar es que la lista vuelva a mostrar la hora original.
 */
@Singleton
class AplazarAviso @Inject constructor(
    private val database: TasksDatabase,
    private val postpone: AvisoPostpone,
    private val notifier: TaskNotifier,
    private val snoozeScheduler: ReminderSnoozeScheduler,
) {

    enum class Resultado {
        /** La hora nueva ya esta en el telefono y la alarma movida. */
        APLAZADO,

        /** El aviso ya no existe en el telefono. */
        SIN_TAREA,
    }

    suspend fun aplazar(taskId: Long, occurrence: Long, minutos: Int): Resultado =
        withContext(Dispatchers.IO) {
            val dao = database.tasks()
            val fila = dao.live().firstOrNull { it.id == taskId } ?: return@withContext Resultado.SIN_TAREA
            val nuevaHora = System.currentTimeMillis() + minutos * 60_000L

            // 1. El telefono: hora nueva en la lista y la alarma que lo vuelve a mostrar.
            dao.update(
                fila.copy(
                    due = Instant.fromEpochMilliseconds(nuevaHora),
                    isDirty = true,
                    lastModified = Clock.System.now(),
                ),
            )
            runCatching { snoozeScheduler.schedule(taskId, occurrence, nuevaHora) }
            notifier.dismiss(taskId)

            // 2. El servidor, detras y sin condicionar nada.
            if (fila.uid.isNotEmpty()) {
                runCatching { postpone.postpone(fila.uid, nuevaHora) }
            }
            Resultado.APLAZADO
        }
}
