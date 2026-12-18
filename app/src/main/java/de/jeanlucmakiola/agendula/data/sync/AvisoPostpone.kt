package de.jeanlucmakiola.agendula.data.sync

/**
 * Writes a reminder's new due time to the server before the phone acts on it,
 * so a postponement is never shown as accepted while the server still holds the
 * old time. A no-op in the flavors with no server of their own: there the local
 * write is the only copy, and the flavor's own sync carries it.
 */
interface AvisoPostpone {
    /**
     * @param uid the reminder's id on the server
     * @param dueAt the new due time, epoch milliseconds
     * @return true when the server took the new time, or when it holds no such
     *   reminder yet — then the next push creates it with this time.
     */
    suspend fun postpone(uid: String, dueAt: Long): Boolean

    /** Nothing to tell: the local write is the whole story. */
    object None : AvisoPostpone {
        override suspend fun postpone(uid: String, dueAt: Long): Boolean = true
    }
}
