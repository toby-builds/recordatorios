package de.jeanlucmakiola.agendula.data.sync.push

import android.content.Context
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import de.jeanlucmakiola.agendula.BuildConfig
import de.jeanlucmakiola.agendula.data.reminders.ReminderScheduler
import de.jeanlucmakiola.agendula.data.sync.RecordatoriosSync
import de.jeanlucmakiola.agendula.widget.updateAllWidgets

/**
 * El despertador de Google: recibe el aviso con la app cerrada, sin servicio en primer plano.
 *
 * El aviso no trae texto ni pinta nada por su cuenta. Si viene marcado como **urgente**
 * (el recordatorio vence en los proximos 30 minutos) se aplica aqui mismo, en linea:
 * bajada, fila escrita, alarma reprogramada y widget redibujado antes de devolver, porque
 * el servicio del aviso solo vive unos segundos y en este telefono el trabajo de fondo de
 * WorkManager se aplaza. Si no es urgente no se toca nada: el cambio espera la consulta de
 * cada quince minutos, que es la regla para no gastar cuota.
 *
 * El aviso que suena en el telefono lo sigue pintando la app, con su canal y su tono.
 */
class AvisosFcm : FirebaseMessagingService() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface AvisoUrgenteEntryPoint {
        fun sync(): RecordatoriosSync
        fun reminderScheduler(): ReminderScheduler
    }

    override fun onNewToken(token: String) {
        try {
            guardarToken(this, token)
        } catch (t: Throwable) {
            Log.w(TAG, "no se pudo guardar el token", t)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val datos = message.data
        try {
            // Deja constancia de que el aviso llego, aunque no se vea nada en pantalla.
            anotarEstado(
                this,
                "",
                "",
                "",
                "",
                recibido = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()),
            )
        } catch (t: Throwable) {
            Log.w(TAG, "no se pudo anotar el aviso", t)
        }
        if (!urgente(datos)) {
            if (datos[REARMA] == "1") {
                // El vigilante pide rearmar: se baja, se aplica y se reprograman las alarmas.
                val rearmado = try {
                    rearmarAhora()
                } catch (t: Throwable) {
                    Log.w(TAG, "no se pudo rearmar", t)
                    false
                }
                Log.i(TAG, "aviso de rearme: " + if (rearmado) "alarmas reprogramadas" else "sin rearmar")
                return
            }
            // Sin urgencia no se toca nada: el cambio espera su turno de quince minutos.
            Log.i(TAG, "aviso sin urgencia: espera su turno")
            return
        }
        val aplicado = try {
            aplicarAhora(datos)
        } catch (t: Throwable) {
            Log.w(TAG, "no se pudo aplicar el aviso urgente", t)
            false
        }
        Log.i(TAG, "aviso urgente: " + if (aplicado) "aplicado y alarma puesta" else "sin aplicar")
    }

    /**
     * Aplica el cambio urgente en el mismo instante, sin encolar nada: la bajada, la
     * escritura de la fila, la alarma reprogramada y el widget redibujado. Despues deja
     * constancia en el servidor (que hora quedo en la fila y en la alarma) para poder
     * comprobarlo desde fuera, sin mirar el telefono.
     */
    private fun aplicarAhora(datos: Map<String, String>): Boolean {
        val app = applicationContext
        val punto = EntryPointAccessors.fromApplication(app, AvisoUrgenteEntryPoint::class.java)
        val sync = punto.sync()
        val programador = punto.reminderScheduler()
        val uid = datos["id"].orEmpty()
        var leido = false
        var armado = false
        var due: Long? = null
        var alarma: Long? = null
        runBlocking {
            // La bajada lleva su propio reloj: es lo unico que no se puede aplazar.
            withTimeoutOrNull(TOPE_MS) { leido = sync.syncUrgente() }
            // La alarma se rearma a mano y va aparte: el observador del almacen hace su
            // pasada con retraso y el servicio del aviso puede morir antes de que llegue.
            // Antes compartia el reloj de la bajada, y si esta se lo comia la alarma no se
            // armaba, sin rastro y sin reintento; ahora, si no alcanza, queda encolada.
            armado = runCatching { programador.syncOrDefer() }.getOrDefault(false)
            if (!armado) runCatching { ReminderSyncWorker.enqueue(app, uid) }
            runCatching { updateAllWidgets(app) }
            runCatching {
                due = sync.local(uid)?.second
                alarma = sync.alarmaArmada(uid)
            }
        }
        if (!armado) Log.w(TAG, "aviso urgente aplicado sin armar: queda encolado")
        runCatching {
            sync.reportar(
                JSONObject()
                    .put("id", uid.ifEmpty { "aviso" })
                    .put("origen", "urgente")
                    .put("seq", datos["seq"]?.toLongOrNull() ?: 0L)
                    .put("dueAt", due ?: 0L)
                    .put("alarma", alarma ?: 0L)
                    .put("aplicado", leido),
            )
        }
        return leido
    }

    /**
     * Aviso de rearme del vigilante: baja lo que cambio, aplica y reprograma todas las
     * alarmas, aunque el cambio no venga marcado como urgente. Despues deja constancia en
     * el servidor, igual que el camino urgente, para poder comprobarlo desde fuera.
     */
    private fun rearmarAhora(): Boolean {
        val app = applicationContext
        val punto = EntryPointAccessors.fromApplication(app, AvisoUrgenteEntryPoint::class.java)
        val sync = punto.sync()
        val programador = punto.reminderScheduler()
        var leido = false
        runBlocking {
            withTimeoutOrNull(TOPE_MS) { leido = sync.syncUrgente() }
            val armado = runCatching { programador.syncOrDefer(rearmAll = true) }.getOrDefault(false)
            if (!armado) runCatching { ReminderSyncWorker.enqueue(app, rearmAll = true) }
            runCatching { updateAllWidgets(app) }
        }
        runCatching {
            sync.reportar(
                JSONObject()
                    .put("id", "rearma")
                    .put("origen", "rearma")
                    .put("seq", 0L)
                    .put("dueAt", 0L)
                    .put("alarma", 0L)
                    .put("aplicado", leido),
            )
        }
        return leido
    }

    /** Solo lo que el servidor marca urgente se aplica en el momento. */
    private fun urgente(datos: Map<String, String>): Boolean =
        datos["urgente"] == "1" || datos["urgente"]?.equals("true", ignoreCase = true) == true

    companion object {
        private const val TAG = "AvisosFcm"

        /** Lo que se le da al aviso para aplicar el cambio: el servicio vive unos segundos. */
        private const val TOPE_MS = 9_000L
        /** Nombre de las preferencias donde se anota el estado, que lee Ajustes. */
        const val ESTADO = "fcm_estado"
        private const val PREFS = "fcm"
        private const val CLAVE_TOKEN = "token"

        /** El tema al que se apunta la app. El servidor manda los avisos a este tema. */
        const val TEMA = "recordatorios"

        /** Marca del aviso que pide rearmar todas las alarmas (lo manda el vigilante). */
        private const val REARMA = "rearma"

        /** Sin configuracion de Firebase en la compilacion no hay nada que pedir. */
        fun disponible(context: Context): Boolean = try {
            BuildConfig.FCM_ENABLED && FirebaseApp.getApps(context).isNotEmpty()
        } catch (t: Throwable) {
            false
        }

        /**
         * Pide el token y se apunta al tema. Se llama al arrancar la app.
         * Si el telefono no tiene los servicios de Google o la compilacion no lleva el
         * archivo de configuracion, no hace nada: la comprobacion de cada quince minutos
         * y la alarma propia siguen siendo la red de seguridad.
         */
        fun registrar(context: Context) {
            // Firebase lo enciende la libreria sola, desde el archivo de configuracion que
            // mete el plugin al compilar. Aqui solo se mira si quedo encendido.
            var firebase = "no encendido"
            var tema = "sin intentar"
            var tokenEstado = "sin intentar"
            var error = ""
            try {
                firebase = if (FirebaseApp.getApps(context).isNotEmpty()) "encendido" else "no encendido"
            } catch (t: Throwable) {
                firebase = "error"
                error = t.message.orEmpty().take(120)
                Log.w(TAG, "no se pudo mirar Firebase", t)
            }
            if (!disponible(context)) {
                tema = "no intentado"
                tokenEstado = "no intentado"
                anotarEstado(context, firebase, tema, tokenEstado, error.ifBlank { if (firebase != "encendido") firebase else "" })
                Log.i(TAG, "avisos de Google: Firebase $firebase; sin token")
                return
            }
            try {
                val app = context.applicationContext
                // Primero el token y despues el tema, en ese orden: suscribirse antes de
                // tener token deja la peticion en cola y a veces se pierde.
                FirebaseMessaging.getInstance().token.addOnCompleteListener { tarea ->
                    // Sin servicios de Google la tarea falla, y leer .result en una tarea
                    // fallida lanza: se mira primero si salio bien, y aun asi se protege.
                    if (!tarea.isSuccessful) {
                        val motivo = try {
                            tarea.exception?.message.orEmpty().take(120)
                        } catch (t: Throwable) {
                            ""
                        }
                        anotarEstado(app, firebase, tema, "sin token", motivo)
                        Log.w(TAG, "sin token de Google: " + motivo)
                        return@addOnCompleteListener
                    }
                    val token = try {
                        tarea.result
                    } catch (t: Throwable) {
                        null
                    }
                    if (token == null) {
                        anotarEstado(app, firebase, tema, "sin token", "la peticion no devolvio nada")
                        return@addOnCompleteListener
                    }
                    guardarToken(app, token)
                    enviarTokenAlServidor(app, token)
                    // Con el token en la mano, ahora si, el tema.
                    FirebaseMessaging.getInstance().subscribeToTopic(TEMA)
                        .addOnCompleteListener { suscripcion ->
                            val bien = suscripcion.isSuccessful
                            val motivo = try {
                                suscripcion.exception?.message.orEmpty().take(120)
                            } catch (t: Throwable) {
                                ""
                            }
                            anotarEstado(
                                app,
                                firebase,
                                if (bien) "apuntado a $TEMA" else "no se pudo apuntar a $TEMA",
                                recortar(token),
                                motivo,
                            )
                            Log.i(TAG, "suscripcion al tema $TEMA: " + if (bien) "ok" else "fallo " + motivo)
                        }
                    Log.i(TAG, "token de Google conseguido")
                }
            } catch (t: Throwable) {
                // sin servicios de Google no hay avisos: queda la red de seguridad
                Log.w(TAG, "sin avisos de Google", t)
                anotarEstado(context, firebase, tema, "sin token", t.message.orEmpty().take(120))
            }
        }

        /** Los cuatro primeros y los cuatro ultimos: alcanza para comparar sin exponerlo entero. */
        private fun recortar(token: String): String =
            if (token.length <= 12) "corto" else token.take(4) + "..." + token.takeLast(4) + " (" + token.length + ")"

        /**
         * Deja escrito lo que se sabe del aviso, para poder mirarlo en Ajustes sin consola.
         * Es lo unico que la pantalla de Ajustes lee.
         */
        private fun anotarEstado(
            context: Context,
            firebase: String,
            tema: String,
            token: String,
            error: String,
            recibido: String? = null,
        ) {
            try {
                val editor = context.getSharedPreferences(ESTADO, Context.MODE_PRIVATE).edit()
                if (firebase.isNotBlank()) editor.putString("firebase", firebase)
                if (tema.isNotBlank()) editor.putString("tema", tema)
                if (token.isNotBlank()) editor.putString("token", token)
                if (error.isNotBlank()) editor.putString("error", error) else editor.remove("error")
                if (recibido != null) {
                    editor.putString("recibido", recibido)
                } else {
                    editor.putString("cuando", SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
                }
                editor.apply()
            } catch (t: Throwable) {
                Log.w(TAG, "no se pudo anotar el estado", t)
            }
        }

        /**
         * Apunta el token en el servidor, para poder mandarle un aviso directo al aparato.
         * Si falla no pasa nada: el tema sigue funcionando como hasta ahora.
         */
        private fun enviarTokenAlServidor(context: Context, token: String) {
            try {
                val base = BuildConfig.SYNC_BASE_URL.trimEnd('/')
                val clave = BuildConfig.SYNC_TOKEN
                if (base.isBlank() || clave.isBlank()) return
                CoroutineScope(Dispatchers.IO).launch {
                    val resultado = try {
                        val conexion = (URL("$base/token").openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            connectTimeout = 15_000
                            readTimeout = 20_000
                            doOutput = true
                            setRequestProperty("Authorization", "Bearer $clave")
                            setRequestProperty("Content-Type", "application/json")
                        }
                        try {
                            conexion.outputStream.use { it.write(JSONObject().put("token", token).toString().toByteArray()) }
                            val codigo = conexion.responseCode
                            if (codigo in 200..299) "apuntado en el servidor" else "el servidor dijo $codigo"
                        } finally {
                            conexion.disconnect()
                        }
                    } catch (t: Throwable) {
                        "sin conexion: " + t.message.orEmpty().take(80)
                    }
                    try {
                        context.getSharedPreferences(ESTADO, Context.MODE_PRIVATE).edit()
                            .putString("registro", resultado.take(160))
                            .apply()
                    } catch (t: Throwable) {
                        Log.w(TAG, "no se pudo anotar el registro del token", t)
                    }
                    Log.i(TAG, "token en el servidor: $resultado")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "no se pudo apuntar el token", t)
            }
        }

        fun guardarToken(context: Context, token: String) {
            if (token.isBlank()) {
                return
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(CLAVE_TOKEN, token)
                .apply()
        }

        /** El token de este telefono, para poder mirarlo cuando algo no llega. */
        fun tokenGuardado(context: Context): String =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLAVE_TOKEN, "") ?: ""

        /**
         * Si conviene volver a pedir token y tema. Un arranque sin red, o un telefono que
         * todavia no tenia los servicios de Google, deja la app sin apuntar al tema y
         * entonces ningun aviso llega: la consulta de cada quince minutos lo reintenta.
         */
        fun necesitaRegistro(context: Context): Boolean {
            if (tokenGuardado(context).isBlank()) return true
            val tema = context.getSharedPreferences(ESTADO, Context.MODE_PRIVATE).getString("tema", "").orEmpty()
            return !tema.startsWith("apuntado")
        }
}
}
