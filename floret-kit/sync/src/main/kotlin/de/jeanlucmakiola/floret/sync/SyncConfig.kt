package de.jeanlucmakiola.floret.sync

import android.content.Context
import android.content.Intent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import de.jeanlucmakiola.caldav.CalendarComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What differs between the apps that sync through the kit. */
data class SyncConfig(
    /**
     * Sent with every request, and the app password's name in Nextcloud's
     * Settings → Security → Devices & sessions, e.g. `"Calendula (Android)"`.
     */
    val userAgent: String,
    /** What the app syncs, e.g. [CalendarComponent.EVENTS]. */
    val components: Set<CalendarComponent>,
    /** The account type the app's `authenticator.xml` declares. */
    val accountType: String,
    /** The authority the app's `sync_adapter.xml` declares. */
    val authority: String,
    /** The Keystore alias app passwords are encrypted under; never changed once in use. */
    val keyAlias: String,
    val notifications: SyncNotifications,
    /**
     * WebDAV-Push over UnifiedPush. The app then depends on the UnifiedPush
     * connector itself and declares a [de.jeanlucmakiola.floret.sync.push.SyncPushService]
     * subclass in its manifest.
     */
    val push: Boolean = false,
    /** The intervals the accounts screen offers, in minutes; 0 is manual only. */
    val syncIntervalPresets: List<Int> = listOf(15, 30, 60, 120, 240, 720, 1_440, 0),
    val workers: SyncWorkers = SyncWorkers(),
)

/** How the kit's notifications look and where they lead. */
interface SyncNotifications {
    val smallIcon: Int

    /** Where a sync report leads. */
    fun openApp(context: Context): Intent

    /** Where "sign in again" leads, for [accountId]. */
    fun signIn(context: Context, accountId: Long): Intent = openApp(context)
}

/** The user's sync settings, which the app may keep with its other settings. */
interface SyncSettings {
    /** Minutes between background syncs; 0 = manual only. */
    val syncIntervalMinutes: Flow<Int>

    suspend fun setSyncIntervalMinutes(minutes: Int)

    val pushEnabled: Flow<Boolean>

    suspend fun setPushEnabled(enabled: Boolean)
}

/** [SyncSettings] in a preferences [DataStore]. */
class DataStoreSyncSettings(
    private val dataStore: DataStore<Preferences>,
    private val defaultIntervalMinutes: Int = 240,
) : SyncSettings {

    override val syncIntervalMinutes: Flow<Int> = dataStore.data
        .map { prefs -> prefs[INTERVAL]?.takeIf { it == 0 || it >= MIN_INTERVAL } ?: defaultIntervalMinutes }
        .distinctUntilChanged()

    override suspend fun setSyncIntervalMinutes(minutes: Int) {
        dataStore.edit { it[INTERVAL] = minutes }
    }

    override val pushEnabled: Flow<Boolean> = dataStore.data.map { it[PUSH] ?: true }.distinctUntilChanged()

    override suspend fun setPushEnabled(enabled: Boolean) {
        dataStore.edit { it[PUSH] = enabled }
    }

    private companion object {
        val INTERVAL = intPreferencesKey("sync_interval_minutes")
        val PUSH = booleanPreferencesKey("sync_push_enabled")

        /** WorkManager's floor for periodic work. */
        const val MIN_INTERVAL = 15
    }
}
