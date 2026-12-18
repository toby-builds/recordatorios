package de.jeanlucmakiola.agendula.data.sync.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import de.jeanlucmakiola.agendula.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

/**
 * El boton "mandar un aviso de prueba" de Ajustes: pide al servidor que mande un aviso al tema
 * y deja escrito lo que respondio Google. Sirve para saber, sin consola y sin depender de nadie,
 * si el tramo del servidor a Google funciona desde ese telefono.
 */
class PruebaAvisoReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACCION) return
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val resultado = try {
                pedirAviso(app)
            } catch (t: Throwable) {
                "sin conexion: " + t.message.orEmpty().take(80)
            }
            try {
                app.getSharedPreferences(AvisosFcm.ESTADO, Context.MODE_PRIVATE).edit()
                    .putString("prueba", resultado.take(300))
                    .apply()
            } catch (t: Throwable) {
                Log.w(TAG, "no se pudo anotar la prueba", t)
            }
            Log.i(TAG, "aviso de prueba: $resultado")
        }
    }

    /** Pide el aviso al servidor con el mismo token que usa la app para sincronizar. */
    private fun pedirAviso(context: Context): String {
        val base = BuildConfig.SYNC_BASE_URL.trimEnd('/')
        val token = BuildConfig.SYNC_TOKEN
        if (base.isBlank() || token.isBlank()) {
            return "la app no tiene servidor configurado"
        }
        val conexion = (URL("$base/aviso").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 20_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
        }
        return try {
            // Con el token del telefono, para que el mensaje vaya directo al aparato.
            val tokenAparato = AvisosFcm.tokenGuardado(context)
            val peticion = if (tokenAparato.isBlank()) "{}" else "{\"token\":\"" + tokenAparato + "\"}"
            conexion.outputStream.use { it.write(peticion.toByteArray()) }
            val codigo = conexion.responseCode
            val cuerpo = (if (codigo in 200..299) conexion.inputStream else conexion.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            "HTTP $codigo " + cuerpo.replace("\n", " ").take(220)
        } finally {
            conexion.disconnect()
        }
    }

    private companion object {
        const val TAG = "PruebaAviso"
        const val ACCION = "de.jeanlucmakiola.agendula.PRUEBA_AVISO"
    }
}
