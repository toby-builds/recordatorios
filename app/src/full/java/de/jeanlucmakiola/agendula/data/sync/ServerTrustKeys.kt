package de.jeanlucmakiola.agendula.data.sync

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.lifecycle.SavedStateHandle
import de.jeanlucmakiola.caldav.ServerTrust

/**
 * The one mapping between a [ServerTrust] and the key-value stores it is kept
 * in, so a field added to it cannot be dropped by one of them.
 */
class ServerTrustKeys(private val certificatesName: String, private val cleartextName: String) {

    private val certificates = stringSetPreferencesKey(certificatesName)
    private val cleartext = booleanPreferencesKey(cleartextName)

    fun read(prefs: Preferences) = ServerTrust(
        pinnedCertificates = prefs[certificates].orEmpty(),
        allowCleartext = prefs[cleartext] ?: false,
    )

    fun write(prefs: MutablePreferences, trust: ServerTrust) {
        if (trust.pinnedCertificates.isEmpty()) {
            prefs.remove(certificates)
        } else {
            prefs[certificates] = trust.pinnedCertificates
        }
        if (trust.allowCleartext) prefs[cleartext] = true else prefs.remove(cleartext)
    }

    fun remove(prefs: MutablePreferences) = write(prefs, ServerTrust.DEFAULT)

    fun read(handle: SavedStateHandle) = ServerTrust(
        pinnedCertificates = handle.get<ArrayList<String>>(certificatesName).orEmpty().toSet(),
        allowCleartext = handle[cleartextName] ?: false,
    )

    fun write(handle: SavedStateHandle, trust: ServerTrust) {
        handle[certificatesName] = ArrayList(trust.pinnedCertificates)
        handle[cleartextName] = trust.allowCleartext
    }
}
