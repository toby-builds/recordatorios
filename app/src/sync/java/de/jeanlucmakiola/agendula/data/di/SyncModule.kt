package de.jeanlucmakiola.agendula.data.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import de.jeanlucmakiola.agendula.data.sync.AvisoPostpone
import de.jeanlucmakiola.agendula.data.sync.ManualSync
import de.jeanlucmakiola.agendula.data.sync.RecordatoriosSync
import de.jeanlucmakiola.agendula.data.sync.RemoteLists
import de.jeanlucmakiola.agendula.data.sync.RemoteLists.Outcome
import de.jeanlucmakiola.agendula.data.sync.SyncRequests
import de.jeanlucmakiola.agendula.data.tasks.room.AccountEntity
import de.jeanlucmakiola.agendula.data.tasks.room.LocalWriteListener

/**
 * The `sync` flavor: the same device-only store and CalDAV-free seams as
 * `offline`, with the Worker client attached to local writes so an edit reaches
 * the server without waiting for the next pass.
 */
@Module
@InstallIn(SingletonComponent::class)
object SyncModule {

    @Provides
    fun provideLocalWriteListener(sync: RecordatoriosSync): LocalWriteListener =
        LocalWriteListener { sync.onLocalWrite() }

    @Provides
    fun provideSyncRequests(sync: RecordatoriosSync): SyncRequests = SyncRequests { sync.onLocalWrite() }

    @Provides
    fun provideAvisoPostpone(sync: RecordatoriosSync): AvisoPostpone =
        object : AvisoPostpone {
            override suspend fun postpone(uid: String, dueAt: Long): Boolean = sync.postpone(uid, dueAt)
        }

    @Provides
    fun provideRemoteLists(): RemoteLists = NoRemoteLists

    @Provides
    fun provideManualSync(): ManualSync = ManualSync.None
}

private object NoRemoteLists : RemoteLists {
    override suspend fun creatableAccounts(): List<AccountEntity> = emptyList()
    override suspend fun create(accountId: Long, name: String, color: Int): Outcome = Outcome.NoAccount
    override suspend fun rename(listId: Long, name: String, color: Int): Outcome = Outcome.NoAccount
    override suspend fun delete(listId: Long): Outcome = Outcome.NoAccount
}
