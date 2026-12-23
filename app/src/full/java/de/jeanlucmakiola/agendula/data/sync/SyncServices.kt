package de.jeanlucmakiola.agendula.data.sync

import de.jeanlucmakiola.floret.sync.AuthenticatorService as KitAuthenticatorService
import de.jeanlucmakiola.floret.sync.SyncAdapterService as KitSyncAdapterService
import de.jeanlucmakiola.floret.sync.SyncStubProvider as KitSyncStubProvider

// The manifest names these; the kit's base classes do the work.

class AuthenticatorService : KitAuthenticatorService()

class SyncAdapterService : KitSyncAdapterService()

/** Gives the sync adapter an authority to register against; Agendula publishes no real provider. */
class SyncStubProvider : KitSyncStubProvider()
