package de.jeanlucmakiola.agendula.ui.accounts

import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import de.jeanlucmakiola.agendula.data.di.ApplicationScope
import de.jeanlucmakiola.floret.accounts.AccountCreator
import de.jeanlucmakiola.floret.accounts.AccountsBackend
import de.jeanlucmakiola.floret.accounts.AccountsViewModel
import de.jeanlucmakiola.floret.accounts.CalDavGateway
import de.jeanlucmakiola.floret.accounts.LoginFlowRecord
import de.jeanlucmakiola.floret.accounts.add.AddAccountViewModel
import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject

@HiltViewModel
class AgendulaAccountsViewModel @Inject constructor(backend: AccountsBackend) : AccountsViewModel(backend)

@HiltViewModel
class AgendulaAddAccountViewModel @Inject constructor(
    repository: AccountCreator,
    gateway: CalDavGateway,
    pendingFlow: LoginFlowRecord,
    handle: SavedStateHandle,
    @ApplicationScope appScope: CoroutineScope,
) : AddAccountViewModel(repository, gateway, pendingFlow, handle, appScope)
