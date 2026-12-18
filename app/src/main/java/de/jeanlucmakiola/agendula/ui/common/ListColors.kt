package de.jeanlucmakiola.agendula.ui.common

/**
 * The colours offered when creating or editing a task list.
 *
 * Raw ARGB, the way a CalDAV server sends one — every surface that draws a list
 * colour runs it through
 * [de.jeanlucmakiola.floret.components.pastelize] first, so these are hues
 * rather than final fills, chosen to stay distinguishable after that pass. A
 * list can still carry any colour a server gives it; this is only the set the
 * app hands out.
 */
val ListPalette: List<Int> = listOf(
    // The calendar app's own category colours, so both apps read the same.
    0xFF4DA3FF.toInt(), // personal
    0xFFC2414F.toInt(), // arbitral (its "Fútbol")
    0xFF7E57C2.toInt(), // salud
    0xFF4CD964.toInt(), // eventos
    0xFFFF7F5C.toInt(), // finanzas
    0xFFF5D06B.toInt(), // festivos
    0xFF19938C.toInt(), // teal
    0xFF2A9BC4.toInt(), // cyan
    0xFF6A5CC0.toInt(), // indigo
    0xFF9455B8.toInt(), // purple
    0xFFC94F8E.toInt(), // pink
)

/** What a new list gets before the user picks anything. */
val DefaultListColor: Int = ListPalette.first()
