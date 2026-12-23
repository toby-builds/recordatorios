package de.jeanlucmakiola.agendula.data.sync

import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.tasks.ProviderResolver
import de.jeanlucmakiola.agendula.data.tasks.StorageMode
import de.jeanlucmakiola.floret.sync.SyncAvailability
import de.jeanlucmakiola.floret.sync.SyncSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** The sync interval and push switch, kept with the rest of Agendula's settings. */
@Singleton
class SettingsSyncSettings @Inject constructor(private val prefs: SettingsPrefs) : SyncSettings {

    override val syncIntervalMinutes: Flow<Int> =
        prefs.settings.map { it.syncIntervalMinutes }.distinctUntilChanged()

    override suspend fun setSyncIntervalMinutes(minutes: Int) {
        prefs.setSyncIntervalMinutes(minutes)
    }

    override val pushEnabled: Flow<Boolean> = prefs.settings.map { it.pushEnabled }.distinctUntilChanged()

    override suspend fun setPushEnabled(enabled: Boolean) {
        prefs.setPushEnabled(enabled)
    }
}

/**
 * Sync writes into Agendula's own store. In External mode the screens read a
 * third-party provider instead, so an account would sync into rows nobody sees.
 * Read from the stored preference rather than [ProviderResolver.mode], which is
 * only current once `StorageModeHolder` has mirrored it — and a worker can start
 * before that.
 */
@Singleton
class StorageSyncAvailability @Inject constructor(
    private val prefs: SettingsPrefs,
    private val resolver: ProviderResolver,
) : SyncAvailability {

    override fun observe(): Flow<Boolean> = prefs.storageMode.map { stored ->
        (stored ?: resolver.autoMode()) == StorageMode.OWN
    }
}
