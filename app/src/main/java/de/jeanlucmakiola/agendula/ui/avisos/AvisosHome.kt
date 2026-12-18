package de.jeanlucmakiola.agendula.ui.avisos

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.jeanlucmakiola.agendula.ui.common.TimePickerAlert
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle as TextStyleDia
import java.util.Locale

/**
 * El inicio aprobado el 13 dic 2026, tal como está en las cinco capturas:
 * tres botones (HOY, MAÑANA, PRÓXIMO) que tiñen la pantalla entera, la tarjeta
 * grande con la próxima de ese día y sus tres renglones (+10 min, +30 min y
 * Reprogramar), el resto en tarjetas pequeñas, el menú de cinco al tocar una
 * tarjeta, el panel de reprogramar con Eliminar dentro, y la barra de abajo.
 */
@Composable
internal fun AvisosHome(
    onOpenSettings: () -> Unit,
    onEditar: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: AvisosViewModel = hiltViewModel(),
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    var dia by rememberSaveable { mutableStateOf(0) }
    var menu by remember { mutableStateOf<AvisoRow?>(null) }
    var panel by remember { mutableStateOf<AvisoRow?>(null) }
    var editando by remember { mutableStateOf<AvisoRow?>(null) }
    var buscando by rememberSaveable { mutableStateOf(false) }
    var consulta by rememberSaveable { mutableStateOf("") }
    var nuevo by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.prepararListas() }

    val paleta = paletaDeDia(dia, isSystemInDarkTheme())
    val hoy = LocalDate.now()
    val zona = ZoneId.systemDefault()

    fun fechaDe(fila: AvisoRow): LocalDate? =
        fila.dueMillis?.let { Instant.ofEpochMilli(it).atZone(zona).toLocalDate() }

    val pendientes = when (dia) {
        0 -> ui.sonaron + ui.hoy
        1 -> ui.proximo.filter { fechaDe(it) == hoy.plusDays(1) }
        else -> ui.proximo.filter { fechaDe(it)?.isAfter(hoy.plusDays(1)) == true }
    }
    val hechas = ui.hechas.filter { fila ->
        val f = fechaDe(fila)
        when (dia) {
            0 -> f == hoy || fila.hechoMillis?.let { Instant.ofEpochMilli(it).atZone(zona).toLocalDate() } == hoy
            1 -> f == hoy.plusDays(1)
            else -> f?.isAfter(hoy.plusDays(1)) == true
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(paleta.fondo),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars),
        ) {
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Recordatorios Toby",
                    color = paleta.tinta,
                    fontSize = 31.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.weight(1f),
                )
                BotonRedondo(
                    icono = Icons.Outlined.Search,
                    paleta = paleta,
                    descripcion = "Buscar",
                    relleno = buscando,
                ) {
                    buscando = !buscando
                    if (!buscando) consulta = ""
                }
                Spacer(Modifier.width(8.dp))
                BotonRedondo(
                    icono = Icons.Outlined.Add,
                    paleta = paleta,
                    descripcion = "Nuevo recordatorio",
                    relleno = true,
                ) { nuevo = true }
            }
            Spacer(Modifier.height(14.dp))
            if (buscando) {
                CampoBusqueda(consulta, paleta) { consulta = it }
                Spacer(Modifier.height(12.dp))
            }
            FilaDias(elegido = dia, paleta = paleta) { dia = it }
            Spacer(Modifier.height(18.dp))
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(start = 22.dp, end = 22.dp, bottom = 22.dp),
            ) {
                if (buscando && consulta.isNotBlank()) {
                    val resultados = (ui.sonaron + ui.hoy + ui.proximo).filter { coincide(it, consulta) }
                    if (resultados.isEmpty()) {
                        item { Vacio(paleta) }
                    }
                    items(resultados, key = { "r${it.taskId}" }) { fila ->
                        TarjetaPequena(fila = fila, paleta = paleta) { menu = fila }
                    }
                } else if (pendientes.isEmpty()) {
                    item { Vacio(paleta) }
                } else {
                    if (dia == 0 && ui.hoyTotalMinutos > 0) {
                        item { TotalDelDia(ui.hoyTotalMinutos, paleta) }
                    }
                    val ahora = System.currentTimeMillis()
                    val grande = pendientes.firstOrNull { (it.dueMillis ?: 0L) >= ahora } ?: pendientes.first()
                    item {
                        TarjetaGrande(
                            fila = grande,
                            paleta = paleta,
                            insignia = insigniaDia(grande, dia, hoy),
                            onListo = { viewModel.listo(grande.taskId) },
                            onPosponer = { minutos -> viewModel.posponer(grande.taskId, minutos) },
                            onReprogramar = { panel = grande },
                        )
                    }
                    items(pendientes.filter { it.taskId != grande.taskId }, key = { "p${it.taskId}" }) { fila ->
                        TarjetaPequena(fila = fila, paleta = paleta) { menu = fila }
                    }
                }
                items(hechas, key = { "h${it.taskId}" }) { fila ->
                    FilaHecha(fila = fila, paleta = paleta)
                }
            }
            BarraAbajo(
                elegido = dia,
                paleta = paleta,
                onDia = { dia = it },
                onAjustes = onOpenSettings,
            )
        }

        menu?.let { fila ->
            MenuTarjeta(
                fila = fila,
                paleta = paleta,
                onCerrar = { menu = null },
                onPosponer = { minutos ->
                    viewModel.posponer(fila.taskId, minutos)
                    menu = null
                },
                onReprogramar = {
                    menu = null
                    panel = fila
                },
                onEditar = {
                    menu = null
                    editando = fila
                },
                onListo = {
                    viewModel.listo(fila.taskId)
                    menu = null
                },
            )
        }

        if (nuevo) {
            NuevoRecordatorioSheet(
                onDismiss = { nuevo = false },
                onGuardar = { titulo, kind, fecha, hora, nota, repeticion, minutos ->
                    viewModel.crear(titulo, kind, fecha, hora, nota, repeticion, minutos)
                    nuevo = false
                },
            )
        }

        editando?.let { fila ->
            NuevoRecordatorioSheet(
                onDismiss = { editando = null },
                inicial = fila,
                onGuardar = { titulo, kind, fecha, hora, nota, repeticion, minutos ->
                    viewModel.editar(fila.taskId, titulo, kind, fecha, hora, nota, repeticion, minutos)
                    editando = null
                },
            )
        }

        panel?.let { fila ->
            PanelReprogramar(
                fila = fila,
                paleta = paleta,
                onCerrar = { panel = null },
                onGuardar = { fecha, hora ->
                    viewModel.reprogramar(fila.taskId, fecha, hora)
                    panel = null
                },
                onEliminar = {
                    viewModel.eliminar(fila.taskId)
                    panel = null
                },
            )
        }
    }
}

/** La paleta del botón elegido: HOY salmón, MAÑANA azul, PRÓXIMO verde, en claro o de noche. */
private fun paletaDeDia(dia: Int, oscuro: Boolean): AvisoDia = when (dia) {
    0 -> if (oscuro) AvisoDiaHoyOscuro else AvisoDiaHoy
    1 -> if (oscuro) AvisoDiaMananaOscuro else AvisoDiaManana
    else -> if (oscuro) AvisoDiaProximoOscuro else AvisoDiaProximo
}

/** Los tres botones de arriba: el elegido va lleno con su acento. */
@Composable
private fun FilaDias(elegido: Int, paleta: AvisoDia, onDia: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        listOf("HOY", "MAÑANA", "PRÓXIMO").forEachIndexed { indice, texto ->
            val activo = indice == elegido
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (activo) paleta.acento else paleta.tarjeta)
                    .clickable { onDia(indice) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = texto,
                    color = if (activo) Color.White else paleta.tinta,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                )
            }
        }
    }
}

/** El total del día: la suma de las duraciones de los recordatorios de HOY. */
@Composable
private fun TotalDelDia(minutos: Int, paleta: AvisoDia) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Schedule,
            contentDescription = null,
            tint = paleta.tinta.copy(alpha = 0.55f),
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = "Total del día: " + duracionTexto(minutos),
            color = paleta.tinta.copy(alpha = 0.55f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** La tarjeta grande: la próxima de ese día, con Listo y los tres renglones. */
@Composable
private fun TarjetaGrande(
    fila: AvisoRow,
    paleta: AvisoDia,
    insignia: String,
    onListo: () -> Unit,
    onPosponer: (Int) -> Unit,
    onReprogramar: () -> Unit,
) {
    val (grande, sufijo) = horaPartes(fila)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(paleta.tarjeta),
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            // La tira del color del día, pegada al borde izquierdo.
            Box(
                Modifier
                    .width(20.dp)
                    .fillMaxHeight()
                    .background(paleta.acento),
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 18.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(paleta.acento)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(insignia, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "PRÓXIMO",
                    color = paleta.tinta.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = grande,
                        color = paleta.tinta,
                        fontSize = 46.sp,
                        fontWeight = FontWeight.Black,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = sufijo,
                        color = paleta.tinta,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
                Text(
                    text = fila.title,
                    color = paleta.tinta,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(paleta.acento)
                        .clickable(onClick = onListo)
                        .padding(vertical = 15.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Listo", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(paleta.tinta.copy(alpha = 0.14f)),
                )
                Spacer(Modifier.height(6.dp))
                RenglonAccion(Icons.Outlined.Schedule, "+10 min", paleta.tinta) { onPosponer(10) }
                RenglonAccion(Icons.Outlined.Schedule, "+30 min", paleta.tinta) { onPosponer(30) }
                RenglonAccion(Icons.Outlined.CalendarToday, "Reprogramar", paleta.tinta) { onReprogramar() }
            }
        }
    }
}

/** Un renglón con su icono, como los tres de la tarjeta grande. */
@Composable
private fun RenglonAccion(icono: ImageVector, texto: String, tinta: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icono,
            contentDescription = null,
            tint = tinta.copy(alpha = 0.8f),
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(texto, color = tinta, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

/** Las demás del día: tira de color, icono y título. */
@Composable
private fun TarjetaPequena(fila: AvisoRow, paleta: AvisoDia, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(70.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(paleta.tarjeta)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(20.dp)
                .fillMaxHeight()
                .background(paleta.acento),
        )
        Spacer(Modifier.width(16.dp))
        Icon(
            imageVector = iconoDe(fila.kind),
            contentDescription = null,
            tint = paleta.tinta.copy(alpha = 0.75f),
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = fila.title,
            color = paleta.tinta,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = 16.dp),
        )
    }
}

/** Una hecha: al pie, en gris y tachada. */
@Composable
private fun FilaHecha(fila: AvisoRow, paleta: AvisoDia) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(paleta.tarjeta.copy(alpha = 0.6f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(20.dp)
                .fillMaxHeight()
                .background(paleta.acento.copy(alpha = 0.35f)),
        )
        Spacer(Modifier.width(16.dp))
        Text(
            text = fila.title,
            color = paleta.tinta.copy(alpha = 0.45f),
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            textDecoration = TextDecoration.LineThrough,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** El menú de cinco que abre tocar una tarjeta. */
@Composable
private fun MenuTarjeta(
    fila: AvisoRow,
    paleta: AvisoDia,
    onCerrar: () -> Unit,
    onPosponer: (Int) -> Unit,
    onReprogramar: () -> Unit,
    onEditar: () -> Unit,
    onListo: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x8C000000))
                .clickable(onClick = onCerrar),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(paleta.tarjeta)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 20.dp),
        ) {
            Asa(paleta)
            Spacer(Modifier.height(16.dp))
            Text(fila.title, color = paleta.tinta, fontSize = 21.sp, fontWeight = FontWeight.Black)
            Text(
                text = cuandoTexto(fila.dueMillis ?: 0L),
                color = paleta.tinta.copy(alpha = 0.55f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(10.dp))
            FilaMenu(Icons.Outlined.Schedule, "10 minutos", paleta.tinta) { onPosponer(10) }
            Linea(paleta)
            FilaMenu(Icons.Outlined.Schedule, "30 minutos", paleta.tinta) { onPosponer(30) }
            Linea(paleta)
            FilaMenu(Icons.Outlined.CalendarToday, "Reprogramar", paleta.tinta, flecha = true) { onReprogramar() }
            Linea(paleta)
            FilaMenu(Icons.Outlined.CalendarToday, "Editar", paleta.tinta, flecha = true) { onEditar() }
            Spacer(Modifier.height(16.dp))
            BotonLleno("Listo", paleta.acento, onListo)
        }
    }
}

/** El panel de reprogramar, con Eliminar recordatorio dentro del mismo panel. */
@Composable
private fun PanelReprogramar(
    fila: AvisoRow,
    paleta: AvisoDia,
    onCerrar: () -> Unit,
    onGuardar: (LocalDate, LocalTime) -> Unit,
    onEliminar: () -> Unit,
) {
    val contexto = LocalContext.current
    val zona = ZoneId.systemDefault()
    val momento = fila.dueMillis?.let { Instant.ofEpochMilli(it).atZone(zona) }
    var fecha by remember(fila.taskId) { mutableStateOf(momento?.toLocalDate() ?: LocalDate.now()) }
    var hora by remember(fila.taskId) { mutableStateOf(momento?.toLocalTime()?.withSecond(0)?.withNano(0) ?: LocalTime.now()) }
    var pidiendoHora by remember { mutableStateOf(false) }
    var pidiendoFecha by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x8C000000))
                .clickable(onClick = onCerrar),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(paleta.tarjeta)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 20.dp),
        ) {
            Asa(paleta)
            Spacer(Modifier.height(16.dp))
            Text("Reprogramar", color = paleta.tinta, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Text(fila.title, color = paleta.tinta.copy(alpha = 0.55f), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(paleta.fondo.copy(alpha = 0.55f))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Campo("HORA", hora12(hora), paleta.tinta, Modifier.weight(1f)) { pidiendoHora = true }
                Campo("FECHA", fechaCampo(fecha), paleta.tinta, Modifier.weight(1f)) { pidiendoFecha = true }
            }
            Spacer(Modifier.height(16.dp))
            BotonLleno("Guardar", paleta.acento) { onGuardar(fecha, hora) }
            Spacer(Modifier.height(14.dp))
            Linea(paleta)
            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.5.dp, AvisoEliminar, RoundedCornerShape(14.dp))
                    .clickable(onClick = onEliminar)
                    .padding(vertical = 15.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Eliminar recordatorio", color = AvisoEliminar, fontSize = 16.sp, fontWeight = FontWeight.Black)
            }
        }
    }

    if (pidiendoHora) {
        TimePickerAlert(
            initial = hora,
            onConfirm = { elegida ->
                hora = elegida
                pidiendoHora = false
            },
            onDismiss = { pidiendoHora = false },
        )
    }

    if (pidiendoFecha) {
        DatePickerDialog(
            contexto,
            { _, anio, mes, diaDelMes ->
                fecha = LocalDate.of(anio, mes + 1, diaDelMes)
                pidiendoFecha = false
            },
            fecha.year,
            fecha.monthValue - 1,
            fecha.dayOfMonth,
        ).apply {
            setOnCancelListener { pidiendoFecha = false }
            show()
        }
    }
}

@Composable
private fun Campo(etiqueta: String, valor: String, tinta: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier = modifier.clickable(onClick = onClick)) {
        Text(
            text = etiqueta,
            color = tinta.copy(alpha = 0.5f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
        )
        Spacer(Modifier.height(3.dp))
        Text(valor, color = tinta, fontSize = 20.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun FilaMenu(
    icono: ImageVector,
    texto: String,
    tinta: Color,
    flecha: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icono, contentDescription = null, tint = tinta.copy(alpha = 0.8f), modifier = Modifier.size(23.dp))
        Spacer(Modifier.width(16.dp))
        Text(texto, color = tinta, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (flecha) {
            Icon(
                Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = tinta.copy(alpha = 0.5f),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun BotonLleno(texto: String, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(color)
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(texto, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun Linea(paleta: AvisoDia) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(paleta.tinta.copy(alpha = 0.12f)),
    )
}

@Composable
private fun Asa(paleta: AvisoDia) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .width(44.dp)
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(paleta.tinta.copy(alpha = 0.18f)),
        )
    }
}

/** La barra de abajo, como en la captura: Hoy / Próximo / Ajustes. */
@Composable
private fun BarraAbajo(elegido: Int, paleta: AvisoDia, onDia: (Int) -> Unit, onAjustes: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .background(paleta.tarjeta)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ItemBarra(Icons.Outlined.Menu, "Hoy", activo = elegido == 0, paleta = paleta, modifier = Modifier.weight(1f)) {
            onDia(0)
        }
        ItemBarra(Icons.Outlined.CalendarToday, "Próximo", activo = elegido == 2, paleta = paleta, modifier = Modifier.weight(1f)) {
            onDia(2)
        }
        ItemBarra(Icons.Outlined.WbSunny, "Ajustes", activo = false, paleta = paleta, modifier = Modifier.weight(1f)) {
            onAjustes()
        }
    }
}

@Composable
private fun ItemBarra(
    icono: ImageVector,
    texto: String,
    activo: Boolean,
    paleta: AvisoDia,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val color = if (activo) paleta.acento else paleta.tinta.copy(alpha = 0.55f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icono, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            text = texto,
            color = color,
            fontSize = 13.sp,
            fontWeight = if (activo) FontWeight.Black else FontWeight.Bold,
        )
    }
}

@Composable
private fun Vacio(paleta: AvisoDia) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(paleta.tarjeta)
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(paleta.acento.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.Schedule,
                contentDescription = null,
                tint = paleta.acento,
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Nada para este día.",
            color = paleta.tinta,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

/** El icono de cada tipo, como el de la app vieja. */
private fun iconoDe(kind: AvisoKind): ImageVector = when (kind) {
    AvisoKind.PERSONAL -> Icons.Outlined.Home
    AvisoKind.ARBITRAL -> Icons.Outlined.SportsSoccer
    AvisoKind.SALUD -> Icons.Outlined.FavoriteBorder
    AvisoKind.EVENTOS -> Icons.Outlined.Celebration
    AvisoKind.FINANZAS -> Icons.Outlined.CreditCard
}

/** "8:00" y "p. m." por separado, para la hora grande de la tarjeta. */
private fun horaPartes(fila: AvisoRow): Pair<String, String> {
    val momento = fila.dueMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalTime() }
        ?: return "" to ""
    val h = if (momento.hour % 12 == 0) 12 else momento.hour % 12
    val sufijo = if (momento.hour < 12) "a. m." else "p. m."
    return "$h:${String.format(Locale.US, "%02d", momento.minute)}" to sufijo
}

/** La insignia de la tarjeta grande: HOY, MAÑANA o el día de la semana. */
private fun insigniaDia(fila: AvisoRow, dia: Int, hoy: LocalDate): String {
    if (dia == 0) return "HOY"
    if (dia == 1) return "MAÑANA"
    val fecha = fila.dueMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() }
        ?: return "PRÓXIMO"
    return fecha.dayOfWeek.getDisplayName(TextStyleDia.FULL, Locale.forLanguageTag("es")).uppercase(Locale.forLanguageTag("es"))
}

/** "Hoy, dom 13", como el campo de fecha del panel. */
private fun fechaCampo(fecha: LocalDate, hoy: LocalDate = LocalDate.now()): String {
    val corto = fecha.dayOfWeek.getDisplayName(TextStyleDia.SHORT, Locale.forLanguageTag("es")).removeSuffix(".")
    val cabeza = when (fecha) {
        hoy -> "Hoy"
        hoy.plusDays(1) -> "Mañana"
        else -> corto.replaceFirstChar { it.uppercase(Locale.forLanguageTag("es")) }
    }
    return "$cabeza, ${corto.lowercase(Locale.forLanguageTag("es"))} ${fecha.dayOfMonth}"
}

/** Un botón redondo de la fila del título: la lupa y el crear. */
@Composable
private fun BotonRedondo(
    icono: ImageVector,
    paleta: AvisoDia,
    descripcion: String,
    relleno: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (relleno) paleta.acento else paleta.tarjeta)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icono,
            contentDescription = descripcion,
            tint = if (relleno) Color.White else paleta.tinta.copy(alpha = 0.7f),
            modifier = Modifier.size(21.dp),
        )
    }
}

/** El buscador, cuando se abre con la lupa. */
@Composable
private fun CampoBusqueda(valor: String, paleta: AvisoDia, onValor: (String) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(paleta.tarjeta)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        if (valor.isEmpty()) {
            Text(
                text = "Buscar en todo…",
                color = paleta.tinta.copy(alpha = 0.45f),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        BasicTextField(
            value = valor,
            onValueChange = onValor,
            singleLine = true,
            textStyle = TextStyle(color = paleta.tinta, fontSize = 15.sp, fontWeight = FontWeight.Bold),
            cursorBrush = SolidColor(paleta.acento),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** ¿Este recordatorio coincide con lo buscado? Título o nota, sin mayúsculas. */
private fun coincide(fila: AvisoRow, consulta: String): Boolean {
    val c = consulta.lowercase()
    return fila.title.lowercase().contains(c) || (fila.note?.lowercase()?.contains(c) == true)
}