package de.jeanlucmakiola.agendula.ui.avisos

/**
 * La ilustración de fondo de cada recordatorio, elegida por palabras del título
 * o de la nota, con la misma lista y el mismo orden que la app vieja. Si ninguna
 * coincide, va la ilustración de su tipo, así que ninguna tarjeta queda con el
 * cuadro genérico.
 */
private data class Escena(val palabras: List<String>, val archivo: String)

private val ESCENAS = listOf(
        Escena(listOf("gollum"), "afiche_hunt_for_gollum"),
        Escena(listOf("rohirrim"), "afiche_war_of_rohirrim"),
        Escena(listOf("alien romulus", "alien: romulus"), "afiche_alien_romulus"),
        Escena(listOf("avengers"), "afiche_avengers_doomsday"),
        Escena(listOf("ebenezer"), "afiche_ebenezer"),
        Escena(listOf("edgerunners"), "afiche_edgerunners"),
        Escena(listOf("harry potter"), "afiche_harry_potter_tv"),
        Escena(listOf("lords of war"), "afiche_lords_of_war"),
        Escena(listOf("momia"), "afiche_mummy_botd"),
        Escena(listOf("perspectiva"), "afiche_perspectiva"),
        Escena(listOf("voltron"), "afiche_voltron"),
        Escena(listOf("año cero", "ano cero"), "afiche_zero_a_d"),
        Escena(listOf("batman", "knightfall"), "batman_knightfall"),
        Escena(listOf("era de hielo", "ice age"), "afiche_ice_age_bp"),
        Escena(listOf("the chosen"), "afiche_chosen"),
        Escena(listOf("witchbrook"), "game_witchbrook"),
        Escena(listOf("defilade"), "game_defilade"),
        Escena(listOf("ninth legion", "novena legión", "novena legion"), "game_ninth_legion"),
        Escena(listOf("god of war"), "game_gow_laufey"),
        Escena(listOf("concierto", "recital"), "concierto"),
        Escena(listOf("juego de video", "juegos de video", "videojuego", "steam", "playstation", "xbox"), "game"),
        Escena(listOf("película", "pelicula", "estreno", "en cines", "netflix", "hbo", "prime video", "disney"), "cine"),
        Escena(listOf("lulo"), "lulo_bank"),
        Escena(listOf("pago", "pagar", "cuota", "banco", "deuda", "saldo", "factura"), "dinero"),
        Escena(listOf("navidad"), "fiesta_navidad"),
        Escena(listOf("negros y blancos"), "carnaval_nb"),
        Escena(listOf("liprefuca", "futsal", "fútbol sala", "futbol sala", "futsal"), "futsal_1"),
        Escena(listOf("iglesia", "culto", "biblia", "oración", "oracion"), "biblia"),
        Escena(listOf("captura", "borraron"), "capturas"),
        Escena(listOf("marcador"), "nota"),
        Escena(listOf("cédula", "cedula", "claro"), "cedula"),
        Escena(listOf("bañar", "banar", "ducha"), "banar"),
        Escena(listOf("orac", "rezar", "devoci"), "oracion"),
        Escena(listOf("wifi", "internet"), "wifi"),
        Escena(listOf("movistar", "línea nueva", "linea nueva", "teléfono", "telefono"), "phone_pay"),
        Escena(listOf("temu", "pedido", "paquete"), "temu"),
        Escena(listOf("cumple"), "cake"),
        Escena(listOf("respald", "dropbox", "backup"), "backup"),
        Escena(listOf("partido", "árbitr", "arbitr", "pitar", "liga"), "estadio_neutro"),
        Escena(listOf("flores"), "flores"),
        Escena(listOf("carnaval"), "carnaval_bq"),
        Escena(listOf("vallenat"), "vallenata"),
        Escena(listOf("trofeo", "campe", "premio", "awards"), "trophy"),
        Escena(listOf("barber", "peluquer", "corte de pelo"), "barber"),
        Escena(listOf("batería", "bateria", "cargar"), "battery"),
        Escena(listOf("aire acond"), "ac"),
        Escena(listOf("playa"), "mar"),
        Escena(listOf("correo", "mail", "carta"), "letter"),
        Escena(listOf("café", "cafe"), "cafe_n"),
        Escena(listOf("presión", "presion", "tensión", "tension"), "presion_n"),
        Escena(listOf("pastilla", "medicin", "pill", "tomar el"), "pill"),
        Escena(listOf("audit"), "audit"),
        Escena(listOf("papelera", "basura"), "trash_cloud"),
)

private val POR_TIPO = mapOf(
    AvisoKind.PERSONAL to "cat_personal",
    AvisoKind.ARBITRAL to "cat_arbitral",
    AvisoKind.SALUD to "cat_salud",
    AvisoKind.EVENTOS to "cat_eventos",
    AvisoKind.FINANZAS to "cat_finanzas",
)

/** El nombre del archivo, sin extensión, de la ilustración de este recordatorio. */
internal fun escenaDe(titulo: String, nota: String?, kind: AvisoKind): String {
    val texto = (titulo + " " + (nota ?: "")).lowercase()
    ESCENAS.firstOrNull { escena -> escena.palabras.any { texto.contains(it) } }
        ?.let { return it.archivo }
    return POR_TIPO[kind] ?: "cat_personal"
}
