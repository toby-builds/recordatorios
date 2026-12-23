package de.jeanlucmakiola.agendula

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import de.jeanlucmakiola.floret.sync.FloretSync
import de.jeanlucmakiola.floret.sync.FloretSyncHost

/** The `full` flavor's application: [AgendulaApp], plus the sync the kit's workers and services reach. */
class AgendulaSyncApp : AgendulaApp(), FloretSyncHost {

    override val floretSync: FloretSync by lazy {
        EntryPointAccessors.fromApplication(this, SyncEntryPoint::class.java).floretSync()
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SyncEntryPoint {
        fun floretSync(): FloretSync
    }
}
