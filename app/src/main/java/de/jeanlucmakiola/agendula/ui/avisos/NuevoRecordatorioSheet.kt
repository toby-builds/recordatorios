package de.jeanlucmakiola.agendula.ui.avisos

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.jeanlucmakiola.agendula.ui.common.DatePickerAlert
import de.jeanlucmakiola.agendula.ui.common.TimePickerAlert
import java.time.LocalDate
import java.time.LocalTime

/**
 * El formulario "Nuevo recordatorio" del vídeo: Título, Tipo con sus cinco
 * chips, Fecha, Hora, Repetición, Nota, y Cancelar / Guardar abajo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NuevoRecordatorioSheet(
    onDismiss: () -> Unit,
    onGuardar: (String, AvisoKind, LocalDate, LocalTime?, String?, AvisoRepeat, Int?) -> Unit,
    inicial: AvisoRow? = null,
) {
    val hoja = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val zona = java.time.ZoneId.systemDefault()
    val momento = inicial?.dueMillis?.let { java.time.Instant.ofEpochMilli(it).atZone(zona) }
    var titulo by remember { mutableStateOf(inicial?.title.orEmpty()) }
    var kind by remember { mutableStateOf(inicial?.kind ?: AvisoKind.PERSONAL) }
    var fecha by remember { mutableStateOf(momento?.toLocalDate() ?: LocalDate.now()) }
    var hora by remember {
        mutableStateOf<LocalTime?>(
            if (inicial == null) siguienteRedonda()
            else if (inicial.allDay) null else momento?.toLocalTime()?.withSecond(0)?.withNano(0),
        )
    }
    var repeticion by remember {
        mutableStateOf(AvisoRepeat.entries.firstOrNull { it.rrule == inicial?.rrule } ?: AvisoRepeat.UNA_VEZ)
    }
    var nota by remember { mutableStateOf(inicial?.note.orEmpty()) }
    var pidiendoFecha by remember { mutableStateOf(false) }
    var pidiendoHora by remember { mutableStateOf(false) }
    var repeticionesAbiertas by remember { mutableStateOf(false) }
    var duracionesAbiertas by remember { mutableStateOf(false) }
    var minutos by remember { mutableStateOf(inicial?.minutos) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = hoja,
        containerColor = AvisosColor.Tarjeta,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
        ) {
            Text(
                text = if (inicial == null) "Nuevo recordatorio" else "Editar recordatorio",
                color = AvisosColor.Texto,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
            )
            Spacer(Modifier.height(10.dp))

            Etiqueta("Título")
            OutlinedTextField(
                value = titulo,
                onValueChange = { titulo = it },
                placeholder = { Text("Ej: Tomar agua", color = AvisosColor.TextoSuave) },
                singleLine = true,
                colors = coloresCampo(),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(10.dp))
            Etiqueta("Tipo")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AvisoKind.entries.forEach { opcion ->
                    val elegido = opcion == kind
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (elegido) AvisosColor.Acento else AvisosColor.Tarjeta)
                            .border(
                                3.dp,
                                if (elegido) AvisosColor.Acento else AvisosColor.Borde,
                                RoundedCornerShape(14.dp),
                            )
                            .clickable { kind = opcion }
                            .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(opcion.emoji, fontSize = 18.sp)
                        Text(
                            opcion.etiqueta,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (elegido) Color.White else AvisosColor.Texto,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Etiqueta("Fecha")
                    CajaValor(fechaTexto(fecha)) { pidiendoFecha = true }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Etiqueta("Hora")
                    CajaValor(hora?.let { hora12(it) } ?: "") { pidiendoHora = true }
                }
            }

            Spacer(Modifier.height(10.dp))
            Etiqueta("Duración")
            Box {
                CajaValor(duracionTexto(minutos)) { duracionesAbiertas = true }
                DropdownMenu(expanded = duracionesAbiertas, onDismissRequest = { duracionesAbiertas = false }) {
                    DURACIONES.forEach { opcion ->
                        DropdownMenuItem(
                            text = { Text(duracionTexto(opcion)) },
                            onClick = {
                                minutos = opcion
                                duracionesAbiertas = false
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Etiqueta("Repetición")
            Box {
                CajaValor(repeticion.etiqueta) { repeticionesAbiertas = true }
                DropdownMenu(expanded = repeticionesAbiertas, onDismissRequest = { repeticionesAbiertas = false }) {
                    AvisoRepeat.entries.forEach { opcion ->
                        DropdownMenuItem(
                            text = { Text(opcion.etiqueta) },
                            onClick = {
                                repeticion = opcion
                                repeticionesAbiertas = false
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Etiqueta("Nota (opcional)")
            OutlinedTextField(
                value = nota,
                onValueChange = { nota = it },
                placeholder = { Text("Detalle para acordarte de qué es", color = AvisosColor.TextoSuave) },
                minLines = 2,
                colors = coloresCampo(),
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BotonAncho("Cancelar", AvisosColor.TextoSuave, Modifier.weight(1f), onClick = onDismiss)
                BotonAncho(
                    texto = "Guardar",
                    color = AvisosColor.Acento,
                    modifier = Modifier.weight(1f),
                    relleno = true,
                ) {
                    if (titulo.isNotBlank()) onGuardar(titulo, kind, fecha, hora, nota, repeticion, minutos)
                }
            }
        }
    }

    if (pidiendoFecha) {
        DatePickerAlert(
            initial = fecha,
            onConfirm = {
                fecha = it
                pidiendoFecha = false
            },
            onDismiss = { pidiendoFecha = false },
        )
    }
    if (pidiendoHora) {
        TimePickerAlert(
            initial = hora ?: LocalTime.now().withSecond(0).withNano(0),
            onConfirm = {
                hora = it
                pidiendoHora = false
            },
            onDismiss = { pidiendoHora = false },
        )
    }
}

/**
 * El texto que se escribe, el cursor y el borde, con contraste en los dos
 * modos: oscuro sobre claro y claro sobre oscuro. No se deja al tema de
 * Material, que es lo que dejaba la letra casi invisible sobre la tarjeta.
 */
@Composable
private fun coloresCampo() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = AvisosColor.Texto,
    unfocusedTextColor = AvisosColor.Texto,
    focusedContainerColor = AvisosColor.Tarjeta,
    unfocusedContainerColor = AvisosColor.Tarjeta,
    cursorColor = AvisosColor.Acento,
    focusedBorderColor = AvisosColor.Acento,
    unfocusedBorderColor = AvisosColor.Borde,
    focusedPlaceholderColor = AvisosColor.TextoSuave,
    unfocusedPlaceholderColor = AvisosColor.TextoSuave,
)

@Composable
private fun Etiqueta(texto: String) {
    Text(
        texto,
        color = AvisosColor.TextoSuave,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(bottom = 4.dp),
    )
}

@Composable
private fun CajaValor(texto: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AvisosColor.Fondo)
            .border(2.dp, AvisosColor.Borde, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Text(texto, color = AvisosColor.Texto, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BotonAncho(
    texto: String,
    color: Color,
    modifier: Modifier = Modifier,
    relleno: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (relleno) color else AvisosColor.Tarjeta)
            .border(2.dp, color, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            texto,
            color = if (relleno) Color.White else color,
            fontSize = 15.sp,
            fontWeight = FontWeight.Black,
        )
    }
}

/** Las duraciones que ofrece el formulario, en minutos; `null` = ninguna. */
private val DURACIONES: List<Int?> = listOf(null, 5, 10, 15, 30, 45, 60, 90, 120)

/** "45 min", "1 h", "1 h 30 min" — cómo se muestra una duración. */
internal fun duracionTexto(minutos: Int?): String = when {
    minutos == null || minutos <= 0 -> "Sin duración"
    minutos < 60 -> "$minutos min"
    minutos % 60 == 0 -> "${minutos / 60} h"
    else -> "${minutos / 60} h ${minutos % 60} min"
}