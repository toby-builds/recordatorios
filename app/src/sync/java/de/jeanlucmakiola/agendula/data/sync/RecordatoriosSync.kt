package de.jeanlucmakiola.agendula.data.sync

import de.jeanlucmakiola.agendula.ui.avisos.AvisoKind
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import de.jeanlucmakiola.agendula.BuildConfig
import de.jeanlucmakiola.agendula.data.reminders.ReminderScheduler
import de.jeanlucmakiola.agendula.data.reminders.ScheduledReminderStore
import de.jeanlucmakiola.agendula.data.sync.push.ReminderSyncWorker
import de.jeanlucmakiola.agendula.domain.TaskStatus
import de.jeanlucmakiola.agendula.data.sync.push.AvisosFcm
import de.jeanlucmakiola.agendula.data.tasks.room.TaskEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TaskListEntity
import de.jeanlucmakiola.agendula.data.tasks.room.TasksDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant as JavaInstant
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Two-way sync between this device's store and the Worker's change feed.
 *
 * Local writes stay the authority on this device: nothing here replaces the
 * Room store or the alarms built from it. Pull applies the server's changes to
 * Room (which is what re-arms the reminders), and push reports this device's
 * live tasks back, using the revision the last exchange left behind.
 *
 * Conflict policy is the server's: a stale revision is refused with 409 and the
 * server's copy is adopted, so one device never silently overwrites another.
 * Deletions travel as tombstones, so a task deleted here is not resurrected by
 * the next pull.
 */
@Singleton
class RecordatoriosSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: TasksDatabase,
    private val armados: ScheduledReminderStore,
    private val scheduler: ReminderScheduler,
) {

    private data class Rev(val rev: Int, val title: String, val due: Long, val rule: String)

    private class Response(val code: Int, val body: String)

    private val prefs = context.getSharedPreferences("recordatorios_sync", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    /**
     * La prueba del emulador apunta a su propia base, para no escribir en los
     * recordatorios de verdad. Puede llegar de dos maneras: por el intento con el
     * que arranca la app, o por un archivo en su carpeta externa. El telefono no
     * tiene ninguna de las dos, asi que usa lo que trae la compilacion.
     */
    private fun overrideDePruebas(): String? {
        val dePrefs = prefs.getString("base_url_override", null)?.trim().orEmpty()
        if (dePrefs.startsWith("https://")) return dePrefs.trimEnd('/')
        return runCatching {
            val archivo = java.io.File(context.getExternalFilesDir(null), "sync_override.txt")
            if (!archivo.isFile) return null
            val url = archivo.readLines().firstOrNull()?.trim().orEmpty()
            if (!url.startsWith("https://")) return null
            url.trimEnd('/')
        }.getOrNull()
    }

    private val baseUrl: String get() = overrideDePruebas() ?: BuildConfig.SYNC_BASE_URL.trim().trimEnd('/')
    private val token: String get() = BuildConfig.SYNC_TOKEN.trim()

    /** Nothing configured means nothing runs, which is what a build without the settings gets. */
    private val configured: Boolean
        get() = baseUrl.startsWith("https://") && token.isNotEmpty()

    @Volatile
    private var started = false

    @Volatile
    private var lastPassAt = 0L

    /**
     * La pasada del aviso urgente va con topes cortos: el servicio del aviso vive
     * unos segundos y lo que vence en cinco minutos no puede esperar.
     */
    @Volatile
    private var apurado = false

    /**
     * Called once per process, from [SyncBootstrap].
     *
     * Una sola pasada al abrir, otra al volver a primer plano, la comprobacion de
     * fondo cada quince minutos y el aviso de Google cuando el servidor tiene algo
     * nuevo: esa es la regla. Antes habia un servicio en primer plano con su
     * notificacion fija pidiendo cada cuarenta y cinco segundos.
     */
    fun start() {
        if (started) return
        started = true
        BackgroundCheck.schedule(context, INTERVAL_MS)
        // El despertador de Google: pide el token y se apunta al tema. Si el telefono no
        // tiene los servicios de Google, no hace nada y quedan la comprobacion de cada
        // quince minutos y la alarma propia.
        runCatching { AvisosFcm.registrar(context) }.onFailure { Log.w(TAG, "sin avisos de Google", it) }
        // El respaldo: una alarma exacta del propio Android, por si el sistema
        // se lleva el servicio por delante.
        runCatching { armBackgroundAlarm() }.onFailure { Log.w(TAG, "no se pudo armar la alarma", it) }
        observeForeground()
        scope.launch {
            esperarCarpetaExterna()
            if (!configured) return@launch
            Log.i(TAG, "sync base " + baseUrl.substringAfter("//").substringBefore("/"))
            runCatching { recolorKnownLists() }
            runCatching { syncOnce() }.onFailure { Log.w(TAG, "sync pass failed", it) }
        }
    }

    /** Volver a primer plano cuenta como abrir: una pasada, sin bucle. */
    private fun observeForeground() {
        runCatching {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onStart(owner: LifecycleOwner) {
                        if (!configured) return
                        // Cada vuelta a primer plano es otra oportunidad de conseguir el token
                        // de Google si la primera fallo (sin red, por ejemplo).
                        runCatching { AvisosFcm.registrar(context) }
                        scope.launch {
                            runCatching { syncOnce() }.onFailure { Log.w(TAG, "resume sync failed", it) }
                        }
                    }
                },
            )
        }.onFailure { Log.w(TAG, "no process lifecycle", it) }
    }

    /**
     * Un arranque en frio llega antes de que exista la carpeta externa, y entonces
     * el archivo que apunta a la base de pruebas se lee como si no estuviera. Se
     * espera a que la carpeta exista (en el telefono ya existe y no se espera nada)
     * para no confundir "todavia no hay carpeta" con "no hay archivo".
     */
    private suspend fun esperarCarpetaExterna() {
        repeat(20) {
            if (context.getExternalFilesDir(null) != null) return
            delay(250)
        }
    }

    /**
     * The calendar app's colours for the lists that name one of its categories, so a
     * reminder and an event of the same kind look the same. Names are never touched.
     */
    private fun recolorKnownLists() {
        val known = mapOf(
            "personal" to 0xFF4DA3FF.toInt(),
            "fútbol" to 0xFFC2414F.toInt(),
            "futbol" to 0xFFC2414F.toInt(),
            "salud" to 0xFF7E57C2.toInt(),
            "eventos" to 0xFF4CD964.toInt(),
            "finanzas" to 0xFFFF7F5C.toInt(),
            "festivos" to 0xFFF5D06B.toInt(),
        )
        val lists = database.taskLists()
        for (row in lists.lists()) {
            val wanted = known[row.list.name.trim().lowercase()] ?: continue
            if (row.list.color != wanted) lists.update(row.list.copy(color = wanted))
        }
    }

    /**
     * Escribe en el servidor la hora nueva de un aplazo, antes de que el telefono
     * la muestre. Devuelve true solo cuando el servidor la acepto; el llamador
     * mueve la copia local despues. Si el servidor todavia no conoce el
     * recordatorio, no hay nada que escribir: el siguiente push lo crea con esta
     * hora y tambien devuelve true.
     */
    suspend fun postpone(uid: String, dueAt: Long): Boolean = mutex.withLock {
        if (!configured) return@withLock true
        val snapshot = readSnapshot()
        val known = snapshot[uid] ?: return@withLock true
        val row = database.tasks().live().firstOrNull { it.uid == uid } ?: return@withLock false
        val title = row.title?.trim().orEmpty()
        if (title.isEmpty()) return@withLock false
        val rule = ruleOf(row)
        val body = JSONObject()
            .put("rev", known.rev)
            .put("title", title)
            .put("dueAt", dueAt)
            .put("notes", row.description.orEmpty())
            .put("kind", kindOf(row.listId))
            .put("rule", rule)
            .toString()
        val response = request("PATCH", "/recordatorios/$uid", body) ?: return@withLock false
        when (response.code) {
            200 -> {
                snapshot[uid] = revOf(response.body, uid, title, dueAt, rule)
                writeSnapshot(snapshot)
                true
            }
            // Otra copia mando: se toma su rev y el siguiente push reintenta la
            // hora del telefono. Nunca se le devuelve al usuario la hora vieja.
            409 -> {
                adoptRevision(snapshot, response.body, uid)
                writeSnapshot(snapshot)
                false
            }
            else -> false
        }
    }

    /** A local write happened: push it now rather than at the next pass. */
    fun onLocalWrite() {
        if (!configured) return
        scope.launch { runCatching { mutex.withLock { push() } }.onFailure { Log.w(TAG, "push failed", it) } }
    }

    /**
     * Una pasada sin el freno de [MIN_GAP_MS], para la llave: su ritmo son
     * cuarenta y cinco segundos y el freno dejaria una de cada dos sin hacer.
     */
    suspend fun syncNow() {
        if (!configured) return
        mutex.withLock {
            val cursor = pull()
            push()
            cursor?.let { reportar(JSONObject().put("origen", "a mano").put("cursor", it)) }
        }
        armar()
    }

    /**
     * Una pasada. El freno de [MIN_GAP_MS] evita dos peticiones seguidas cuando el
     * mismo arranque dispara dos avisos (el proceso que nace y la pantalla que
     * vuelve a primer plano), y deja una sola linea de registro por pasada para
     * poder contarlas en la prueba.
     */
    suspend fun syncOnce() {
        if (!configured) return
        if (System.currentTimeMillis() - lastPassAt < MIN_GAP_MS) return
        mutex.withLock {
            lastPassAt = System.currentTimeMillis()
            Log.i(TAG, "pasada de sincronizacion")
            val cursor = pull()
            push()
            cursor?.let { reportar(JSONObject().put("origen", "pasada").put("cursor", it)) }
        }
        armar()
    }

    /**
     * La pasada que pide un aviso urgente: sin el freno de [MIN_GAP_MS] (un aviso que
     * llega poco despues de otra pasada se descartaba en silencio) y con topes cortos.
     * Devuelve si el feed se pudo leer; quien llama reprograma la alarma y redibuja el
     * widget, porque el servicio del aviso puede morir antes de que el observador del
     * almacen haga su pasada con su retraso.
     */
    suspend fun syncUrgente(): Boolean {
        if (!configured) return false
        apurado = true
        return try {
            mutex.withLock {
                lastPassAt = System.currentTimeMillis()
                Log.i(TAG, "pasada urgente")
                val cursor = pull()
                push()
                cursor?.let { reportar(JSONObject().put("origen", "urgente").put("cursor", it)) }
                cursor != null
            }
        } finally {
            apurado = false
        }
    }

    /**
     * Arma la proxima alarma de consulta, [ALARM_MINUTES] minutos desde ahora.
     * Exacta cuando el telefono lo permite (que es lo que despierta en reposo),
     * y si no, la version que el sistema deja. Se rearma sola en cada disparo.
     */
    /**
     * Arma las alarmas al terminar una pasada. La pasada solo escribe filas; armar
     * es este paso, y antes se dejaba al observador del almacen, que hace su pasada
     * un segundo despues: si el telefono cierra la app antes, el recordatorio queda
     * escrito y sin alarma, que es lo que le paso a la oracion de las 21:30.
     */
    private suspend fun armar() {
        val armado = runCatching { scheduler.syncOrDefer() }.getOrDefault(false)
        if (!armado) runCatching { ReminderSyncWorker.enqueue(context) }
    }

    fun armBackgroundAlarm() {
        val alarmas = context.getSystemService(AlarmManager::class.java) ?: return
        val disparo = System.currentTimeMillis() + ALARM_MINUTES * 60_000L
        val intencion = Intent(context, SyncAlarmReceiver::class.java).setAction(ACTION_SYNC_ALARM)
        val pendiente = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST,
            intencion,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val exacta = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmas.canScheduleExactAlarms()
        try {
            if (exacta) {
                alarmas.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, disparo, pendiente)
            } else {
                alarmas.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, disparo, pendiente)
            }
            Log.i(TAG, "proxima consulta en " + ALARM_MINUTES + " min")
        } catch (_: SecurityException) {
            alarmas.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, disparo, pendiente)
        }
    }

    // --- pull -----------------------------------------------------------------

    /** @return el cursor con el que quedo el feed, o null si no se pudo leer. */
    private suspend fun pull(): Long? {
        var cursor = prefs.getLong(KEY_CURSOR, 0L)
        var rounds = 0
        while (rounds++ < MAX_ROUNDS) {
            val response = request("GET", "/recordatorios?desde=$cursor", null) ?: return null
            if (response.code != 200) {
                Log.w(TAG, "pull refused with ${response.code}")
                return null
            }
            val body = runCatching { JSONObject(response.body) }.getOrNull() ?: return null
            val changes = body.optJSONArray("cambios") ?: return null
            for (index in 0 until changes.length()) {
                val item = changes.optJSONObject(index)?.optJSONObject("item") ?: continue
                runCatching { applyRemote(item) }.onFailure { Log.w(TAG, "could not apply a change", it) }
            }
            cursor = body.optLong("cursor", cursor)
            prefs.edit().putLong(KEY_CURSOR, cursor).apply()
            if (!body.optBoolean("hayMas", false)) return cursor
        }
        return cursor
    }

    private fun applyRemote(item: JSONObject) {
        val uid = item.optString("id")
        if (uid.isEmpty()) return
        val rev = item.optInt("rev", 1)
        val title = item.optString("title")
        val dueAt = item.optLong("dueAt", 0L)
        val notes = item.optString("notes")
        val kind = item.optString("kind", "personal")
        val rule = item.optString("rule", "none").trim().let { if (it.isEmpty() || it == "none") null else it }
        val deleted = !item.isNull("deletedAt")

        val dao = database.tasks()
        val row = dao.live().firstOrNull { it.uid == uid }

        if (deleted) {
            // Tombstone rather than a hard delete: the row keeps its identity, the
            // list stops showing it, and the reminder scheduler drops its alarm.
            if (row != null) {
                dao.update(row.copy(isDeleted = true, isDirty = false, lastModified = Clock.System.now()))
            }
            snapshotEdit { it.remove(uid) }
            return
        }

        val due = Instant.fromEpochMilliseconds(dueAt)
        val text = notes.ifEmpty { null }
        if (row == null) {
            dao.insert(
                TaskEntity(
                    listId = listForKind(kind),
                    uid = uid,
                    title = title,
                    description = text,
                    due = due,
                    rrule = rule,
                    createdAt = Clock.System.now(),
                    lastModified = Clock.System.now(),
                ),
            )
        } else {
            // Un cambio del servidor que mueve la hora a un momento posterior al
            // cierre reabre el recordatorio: si no, seguiria cerrado y no volveria
            // a sonar (ReminderPlanner descarta los avisos de una tarea cerrada).
            val zone = ZoneId.systemDefault()
            val dueLocalDate = JavaInstant.ofEpochMilli(dueAt).atZone(zone).toLocalDate()
            val completedLocalDate = row.completedAt?.let { JavaInstant.ofEpochMilli(it.toEpochMilliseconds()).atZone(zone).toLocalDate() }
            val isDueFuture = dueAt > System.currentTimeMillis()
            val isCompletedPreviousDay = completedLocalDate != null && completedLocalDate.isBefore(dueLocalDate)

            val shouldReopen = (row.completedAt != null && dueAt > row.completedAt.toEpochMilliseconds()) ||
                    (isDueFuture && row.completedAt != null && isCompletedPreviousDay)
            val newCompletedAt = if (shouldReopen) null else row.completedAt
            // Reabrir de verdad es devolver tambien el estado: la lista y el planificador
            // miran el estado (COMPLETED/CANCELLED), no solo la fecha de cierre.
            val newStatus = if (shouldReopen) TaskStatus.NEEDS_ACTION else row.status
            val newPercentComplete = if (shouldReopen) null else row.percentComplete

            // El sello de descarte del VALARM tambien se limpia, o el planificador
            // seguiria dando el aviso por atendido.
            if (shouldReopen) {
                database.alarms().clearAcknowledgedForTask(row.id)
            }

            if (
                row.title != title ||
                row.due?.toEpochMilliseconds() != dueAt ||
                row.listId != listForKind(kind) ||
                row.rrule != rule ||
                row.completedAt != newCompletedAt ||
                row.status != newStatus ||
                row.percentComplete != newPercentComplete
            ) {
                dao.update(
                    row.copy(
                        listId = listForKind(kind),
                        title = title,
                        description = text,
                        due = due,
                        rrule = rule,
                        completedAt = newCompletedAt,
                        status = newStatus,
                        percentComplete = newPercentComplete,
                        isDirty = false,
                        lastModified = Clock.System.now(),
                    ),
                )
            }
        }
        snapshotEdit { it[uid] = Rev(rev, title, dueAt, rule ?: NONE_RULE) }
    }

    /** La lista del tipo que trae el servidor: asi el recordatorio conserva el suyo. */
    private fun listForKind(kind: String): Long {
        val destino = when (kind) {
            "arbitral" -> AvisoKind.ARBITRAL
            "salud" -> AvisoKind.SALUD
            "eventos" -> AvisoKind.EVENTOS
            "finanzas" -> AvisoKind.FINANZAS
            else -> AvisoKind.PERSONAL
        }
        val lists = database.taskLists()
        lists.lists().firstOrNull { it.list.color == destino.color }?.let { return it.list.id }
        return lists.insert(TaskListEntity(name = destino.etiqueta, color = destino.color))
    }

    /** El tipo de la lista en la que vive la tarea, con el nombre que usa el servidor. */
    private fun kindOf(listId: Long): String {
        val lista = database.taskLists().lists().firstOrNull { it.list.id == listId } ?: return "personal"
        return when (AvisoKind.ofListColor(lista.list.color)) {
            AvisoKind.ARBITRAL -> "arbitral"
            AvisoKind.SALUD -> "salud"
            AvisoKind.EVENTOS -> "eventos"
            AvisoKind.FINANZAS -> "finanzas"
            else -> "personal"
        }
    }

    /** Where a task created on the server lands: the first list, or one made for it. */
    private fun syncListId(): Long {
        val lists = database.taskLists()
        lists.lists().firstOrNull()?.let { return it.list.id }
        return lists.insert(TaskListEntity(name = SYNC_LIST_NAME, color = SYNC_LIST_COLOR))
    }

    // --- push -----------------------------------------------------------------

    private suspend fun push() {
        val dao = database.tasks()
        val live = dao.live().filter { it.masterId == null }
        val byUid = live.filter { it.uid.isNotEmpty() }.associateBy { it.uid }
        val snapshot = readSnapshot()

        for ((uid, row) in byUid) {
            val title = row.title?.trim().orEmpty()
            val due = row.due?.toEpochMilliseconds() ?: row.dtstart?.toEpochMilliseconds() ?: continue
            if (title.isEmpty()) continue
            val notes = row.description.orEmpty()
            val known = snapshot[uid]
            val rule = ruleOf(row)
            if (known == null) {
                val body = JSONObject()
                    .put("id", uid)
                    .put("title", title)
                    .put("dueAt", due)
                    .put("notes", notes)
                    .put("kind", kindOf(row.listId))
                    .put("rule", rule)
                    .toString()
                val response = request("POST", "/recordatorios", body) ?: continue
                when (response.code) {
                    201, 200 -> snapshot[uid] = revOf(response.body, uid, title, due, rule)
                    // Already on the server under this id: adopt what it holds.
                    409 -> adoptInto(snapshot, response.body, uid)
                }
            } else if (known.title != title || known.due != due || known.rule != rule) {
                val body = JSONObject()
                    .put("rev", known.rev)
                    .put("title", title)
                    .put("dueAt", due)
                    .put("notes", notes)
                    .put("kind", kindOf(row.listId))
                    .put("rule", rule)
                    .toString()
                val response = request("PATCH", "/recordatorios/$uid", body) ?: continue
                when (response.code) {
                    200 -> snapshot[uid] = revOf(response.body, uid, title, due, rule)
                    409 -> adoptInto(snapshot, response.body, uid)
                }
            }
        }

        for ((uid, known) in snapshot.toList()) {
            if (byUid.containsKey(uid)) continue
            val body = JSONObject().put("rev", known.rev).toString()
            val response = request("DELETE", "/recordatorios/$uid", body) ?: continue
            when (response.code) {
                200 -> snapshot.remove(uid)
                409 -> adoptInto(snapshot, response.body, uid)
            }
        }

        writeSnapshot(snapshot)
    }

    private fun revOf(body: String, uid: String, title: String, due: Long, rule: String): Rev {
        val item = runCatching { JSONObject(body).optJSONObject("item") }.getOrNull()
        return Rev(item?.optInt("rev", 1) ?: 1, title, due, rule)
    }

    /** Toma solo la rev del servidor tras un 409: la hora del telefono sigue siendo la que vale. */
    private fun adoptRevision(snapshot: MutableMap<String, Rev>, body: String, uid: String) {
        val actual = runCatching { JSONObject(body).optJSONObject("current") }.getOrNull() ?: return
        val conocido = snapshot[uid] ?: return
        snapshot[uid] = conocido.copy(rev = actual.optInt("rev", conocido.rev))
    }

    /** La regla de repeticion como la guarda la app: RRULE sin prefijo, o "none". */
    private fun ruleOf(row: TaskEntity): String = row.rrule?.trim()?.takeIf { it.isNotEmpty() } ?: NONE_RULE

    /** Takes the server's copy after a 409, so the next write starts from its revision. */
    private fun adoptInto(snapshot: MutableMap<String, Rev>, body: String, uid: String) {
        val current = runCatching { JSONObject(body).optJSONObject("current") }.getOrNull() ?: return
        snapshot[uid] = Rev(
            rev = current.optInt("rev", 1),
            title = current.optString("title"),
            due = current.optLong("dueAt", 0L),
            rule = current.optString("rule", NONE_RULE),
        )
        // The server's title and due are the ones that won; reflect them here too.
        val dao = database.tasks()
        dao.live().firstOrNull { it.uid == uid }?.let { row ->
            dao.update(
                row.copy(
                    title = current.optString("title"),
                    due = Instant.fromEpochMilliseconds(current.optLong("dueAt", 0L)),
                    rrule = current.optString("rule", NONE_RULE).let { if (it == NONE_RULE) null else it },
                    isDirty = false,
                    lastModified = Clock.System.now(),
                ),
            )
        }
    }

    // --- lo que el telefono cuenta de vuelta ---------------------------------

    /**
     * La fila local de [uid]: su id y la hora que la app tiene ahora mismo, o null si
     * esta copia no conoce ese recordatorio. Es lo que se informa al servidor tras un
     * aviso urgente, para poder comprobar la bajada sin mirar el telefono.
     */
    fun local(uid: String): Pair<Long, Long?>? {
        if (uid.isEmpty()) return null
        val row = database.tasks().live().firstOrNull { it.uid == uid } ?: return null
        return row.id to row.due?.toEpochMilliseconds()
    }

    /** La proxima alarma armada para el recordatorio [uid], o null si no hay ninguna. */
    suspend fun alarmaArmada(uid: String): Long? {
        val id = local(uid)?.first ?: return null
        return runCatching { armados.all().filter { it.taskId == id }.minOfOrNull { it.triggerAt } }.getOrNull()
    }

    /** Deja constancia en el servidor. Nunca tumba la pasada que lo llama. */
    fun reportar(cuerpo: JSONObject) {
        runCatching {
            val respuesta = request("POST", "/aplicado", cuerpo.toString()) ?: return
            if (respuesta.code !in 200..299) Log.w(TAG, "el servidor no acepto el reporte: ${respuesta.code}")
        }.onFailure { Log.w(TAG, "no se pudo reportar", it) }
    }

    // --- transport ------------------------------------------------------------

    private fun request(method: String, path: String, body: String?): Response? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(baseUrl + path).openConnection() as HttpURLConnection)
            connection.requestMethod = method
            connection.connectTimeout = if (apurado) URGENTE_CONNECT_TIMEOUT_MS else CONNECT_TIMEOUT_MS
            connection.readTimeout = if (apurado) URGENTE_READ_TIMEOUT_MS else READ_TIMEOUT_MS
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Idempotency-Key", UUID.randomUUID().toString())
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            Response(code, text)
        } catch (error: Exception) {
            Log.w(TAG, "$method $path failed", error)
            null
        } finally {
            connection?.disconnect()
        }
    }

    // --- bookkeeping ----------------------------------------------------------

    private fun readSnapshot(): MutableMap<String, Rev> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return mutableMapOf()
        val stored = runCatching { JSONObject(raw) }.getOrNull() ?: return mutableMapOf()
        val snapshot = mutableMapOf<String, Rev>()
        for (uid in stored.keys()) {
            val entry = stored.optJSONObject(uid) ?: continue
            snapshot[uid] = Rev(entry.optInt("rev", 1), entry.optString("title"), entry.optLong("due", 0L), entry.optString("rule", NONE_RULE))
        }
        return snapshot
    }

    private fun writeSnapshot(snapshot: Map<String, Rev>) {
        val stored = JSONObject()
        for ((uid, rev) in snapshot) {
            stored.put(
                uid,
                JSONObject().put("rev", rev.rev).put("title", rev.title).put("due", rev.due).put("rule", rev.rule),
            )
        }
        prefs.edit().putString(KEY_ITEMS, stored.toString()).apply()
    }

    private fun snapshotEdit(block: (MutableMap<String, Rev>) -> Unit) {
        val snapshot = readSnapshot()
        block(snapshot)
        writeSnapshot(snapshot)
    }

    companion object {
        const val TAG = "RecordatoriosSync"

        /** La accion de la alarma propia; la prueba en emulador la usa tal cual. */
        const val ACTION_SYNC_ALARM = "de.jeanlucmakiola.agendula.action.SYNC_ALARM"

        private const val ALARM_REQUEST = 0x5A1A

        /** Quince en el telefono; la prueba en emulador la baja para no esperar. */
        val ALARM_MINUTES: Long = BuildConfig.SYNC_ALARM_MINUTES
        const val KEY_CURSOR = "cursor"
        const val KEY_ITEMS = "items"
        /** La comprobacion de fondo: quince minutos, la regla de Toby. */
        const val INTERVAL_MS = 900_000L
        /** Dos avisos del mismo arranque no valen dos peticiones. */
        const val MIN_GAP_MS = 60_000L
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 20_000
        /** El aviso urgente vive segundos: topes cortos para que la bajada quepa entera. */
        const val URGENTE_CONNECT_TIMEOUT_MS = 5_000
        const val URGENTE_READ_TIMEOUT_MS = 6_000
        const val MAX_ROUNDS = 50
        /** Sin repeticion: es lo que entiende el servidor y lo que manda la app. */
        const val NONE_RULE = "none"
        const val SYNC_LIST_NAME = "Recordatorios"
        val SYNC_LIST_COLOR = 0xFF4A90D9.toInt()
    }
}
