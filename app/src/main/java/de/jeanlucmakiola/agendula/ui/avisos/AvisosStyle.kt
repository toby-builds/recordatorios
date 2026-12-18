package de.jeanlucmakiola.agendula.ui.avisos

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** Los colores medidos en los fotogramas del vídeo, en claro y en oscuro. */
internal data class AvisosPalette(
    val fondo: Color,
    val tarjeta: Color,
    val borde: Color,
    val acento: Color,
    val tile: Color,
    val texto: Color,
    val textoSuave: Color,
    val sono: Color,
    val listo: Color,
    val reprogramar: Color,
)

/** Lo medido en el vídeo: fondo gris claro, tarjetas casi blancas, cabecera azul grisácea. */
internal val AvisosClaro = AvisosPalette(
    fondo = Color(0xFFEFF0F5),
    tarjeta = Color(0xFFF9FAFD),
    borde = Color(0xFFD8E0EA),
    acento = Color(0xFF86A4C4),
    tile = Color(0xFF9CB9D7),
    texto = Color(0xFF1C2026),
    textoSuave = Color(0xFF5C6B7A),
    sono = Color(0xFF4A7BA6),
    listo = Color(0xFF3E8E6E),
    reprogramar = Color(0xFFB0555C),
)

/** La misma app de noche: fondo oscuro de verdad, texto claro y los cinco tipos legibles. */
internal val AvisosOscuro = AvisosPalette(
    fondo = Color(0xFF11151A),
    tarjeta = Color(0xFF1A1F26),
    borde = Color(0xFF2E3742),
    acento = Color(0xFF6E8CAB),
    tile = Color(0xFF2B3B4E),
    texto = Color(0xFFE9EEF4),
    textoSuave = Color(0xFF9DAEBD),
    sono = Color(0xFF8FB6DA),
    listo = Color(0xFF6FBF9B),
    reprogramar = Color(0xFFD98A8F),
)

/** La que toca según el tema con el que está pintada la app: claro u oscuro. */
@Composable
internal fun paletaAvisos(): AvisosPalette =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) AvisosOscuro else AvisosClaro

/** Los nombres de siempre; cada uno sale del tema del momento. */
internal object AvisosColor {
    val Fondo: Color @Composable get() = paletaAvisos().fondo
    val Tarjeta: Color @Composable get() = paletaAvisos().tarjeta
    val Borde: Color @Composable get() = paletaAvisos().borde
    val Acento: Color @Composable get() = paletaAvisos().acento
    val Tile: Color @Composable get() = paletaAvisos().tile
    val Texto: Color @Composable get() = paletaAvisos().texto
    val TextoSuave: Color @Composable get() = paletaAvisos().textoSuave
    val Sono: Color @Composable get() = paletaAvisos().sono
    val Listo: Color @Composable get() = paletaAvisos().listo
    val Reprogramar: Color @Composable get() = paletaAvisos().reprogramar
}

/** Los cinco tipos de la app vieja, con su emoji y su color de lista. */
enum class AvisoKind(val etiqueta: String, val emoji: String, val color: Int) {
    PERSONAL("Personal", "\uD83C\uDFE0", 0xFF4DA3FF.toInt()),
    ARBITRAL("Arbitral", "\u26BD", 0xFFC2414F.toInt()),
    SALUD("Salud", "\u2764\uFE0F", 0xFF7E57C2.toInt()),
    EVENTOS("Eventos", "\uD83C\uDF89", 0xFF4CD964.toInt()),
    FINANZAS("Finanzas", "\uD83D\uDCB3", 0xFFFF7F5C.toInt()),
    ;

    companion object {
        fun ofListColor(color: Int): AvisoKind = entries.firstOrNull { it.color == color } ?: PERSONAL
    }
}

/** Las repeticiones de la app vieja, en su orden y con su texto. */
enum class AvisoRepeat(val etiqueta: String, val rrule: String?) {
    UNA_VEZ("Una sola vez", null),
    DIARIA("Todos los días", "FREQ=DAILY"),
    LABORABLES("Lunes a viernes", "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"),
    SEMANAL("Cada semana", "FREQ=WEEKLY"),
    MENSUAL("Cada mes", "FREQ=MONTHLY"),
}

/** "9:34 p. m.", como lo escribe la app vieja. */
internal fun hora12(hora: LocalTime): String {
    val h = if (hora.hour % 12 == 0) 12 else hora.hour % 12
    val sufijo = if (hora.hour < 12) "a. m." else "p. m."
    return "$h:${String.format(Locale.US, "%02d", hora.minute)} $sufijo"
}

/** "Hoy, 9:34 p. m." o "Mié 12, 9:34 p. m." — la línea que va bajo el título. */
internal fun cuandoTexto(millis: Long, hoy: LocalDate = LocalDate.now(), zona: ZoneId = ZoneId.systemDefault()): String {
    val momento = Instant.ofEpochMilli(millis).atZone(zona)
    val dia = momento.toLocalDate()
    val etiqueta = if (dia == hoy) {
        "Hoy"
    } else {
        val nombre = dia.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag("es"))
            .replaceFirstChar { it.uppercase(Locale.forLanguageTag("es")) }
            .removeSuffix(".")
        "$nombre ${dia.dayOfMonth}"
    }
    return "$etiqueta, ${hora12(momento.toLocalTime())}"
}

/**
 * La hora con la que abre el formulario: la próxima media decena de minutos
 * (12:05, 12:10…). Una hora redonda es la que uno quiere para un recordatorio,
 * y deja el aviso a unos minutos de distancia en vez de en el pasado.
 */
internal fun siguienteRedonda(ahora: LocalTime = LocalTime.now()): LocalTime {
    val minutos = ((ahora.minute / 5) + 1) * 5
    return if (minutos >= 60) LocalTime.of((ahora.hour + 1) % 24, 0) else LocalTime.of(ahora.hour, minutos)
}

/** Sólo la hora, en grande, para la tarjeta con ilustración: "1:00 p. m.". */
internal fun horaGrande(millis: Long?, zona: ZoneId = ZoneId.systemDefault()): String =
    millis?.let { hora12(Instant.ofEpochMilli(it).atZone(zona).toLocalTime()) } ?: ""

/** "12/12/2026", el formato de la fecha en el formulario. */
internal fun fechaTexto(dia: LocalDate): String =
    String.format(Locale.US, "%02d/%02d/%04d", dia.dayOfMonth, dia.monthValue, dia.year)

/** "HOY", "MAÑANA" o "jueves, 17 dic." — la píldora que separa los días en Próximo. */
internal fun etiquetaDia(dia: LocalDate, hoy: LocalDate = LocalDate.now()): String = when (dia) {
    hoy -> "HOY"
    hoy.plusDays(1) -> "MAÑANA"
    else -> {
        val nombre = dia.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.forLanguageTag("es"))
        val mes = dia.month.getDisplayName(TextStyle.SHORT, Locale.forLanguageTag("es")).removeSuffix(".")
        "$nombre, ${dia.dayOfMonth} $mes"
    }
}

/**
 * El diseño aprobado por Toby el 13 dic 2026: tres botones arriba (HOY, MAÑANA y
 * PRÓXIMO) y el color del botón elegido tiñe la pantalla entera. En oscuro manda
 * el mismo color del día, con el fondo oscuro y la letra clara.
 */
internal data class AvisoDia(
    val acento: Color,
    val fondo: Color,
    val tinta: Color,
    val tarjeta: Color,
)

/** HOY · salmón, en claro. */
internal val AvisoDiaHoy = AvisoDia(
    acento = Color(0xFFE98A73),
    fondo = Color(0xFFF0CEC6),
    tinta = Color(0xFF22120F),
    tarjeta = Color(0xFFFFEEDD),
)

/** MAÑANA · azul, en claro. */
internal val AvisoDiaManana = AvisoDia(
    acento = Color(0xFF7398BB),
    fondo = Color(0xFFD1DBE5),
    tinta = Color(0xFF0F1822),
    tarjeta = Color(0xFFFFEEDD),
)

/** PRÓXIMO · verde, en claro. */
internal val AvisoDiaProximo = AvisoDia(
    acento = Color(0xFF79A673),
    fondo = Color(0xFFD6E1D4),
    tinta = Color(0xFF11220F),
    tarjeta = Color(0xFFFFEEDD),
)

/** HOY · salmón, de noche: el mismo acento, fondo oscuro y letra clara. */
internal val AvisoDiaHoyOscuro = AvisoDia(
    acento = Color(0xFFE98A73),
    fondo = Color(0xFF2A1512),
    tinta = Color(0xFFFBE6DD),
    tarjeta = Color(0xFF3A1E19),
)

/** MAÑANA · azul, de noche. */
internal val AvisoDiaMananaOscuro = AvisoDia(
    acento = Color(0xFF7398BB),
    fondo = Color(0xFF0E1A26),
    tinta = Color(0xFFE4EDF5),
    tarjeta = Color(0xFF17242F),
)

/** PRÓXIMO · verde, de noche. */
internal val AvisoDiaProximoOscuro = AvisoDia(
    acento = Color(0xFF79A673),
    fondo = Color(0xFF101D12),
    tinta = Color(0xFFE6F1E3),
    tarjeta = Color(0xFF1B2A1C),
)

/** El rojo de Eliminar recordatorio. */
internal val AvisoEliminar = Color(0xFF9A4B3F)
