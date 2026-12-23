package de.jeanlucmakiola.agendula.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import de.jeanlucmakiola.agendula.R
import de.jeanlucmakiola.agendula.ui.accounts.AgendulaAccountsViewModel
import de.jeanlucmakiola.agendula.ui.accounts.AgendulaAddAccountViewModel
import de.jeanlucmakiola.floret.accounts.AccountDetailScreen
import de.jeanlucmakiola.floret.accounts.AccountsScreen
import de.jeanlucmakiola.floret.accounts.SyncedAccount
import de.jeanlucmakiola.floret.accounts.add.AddAccountScreen
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.HortulaNotice
import de.jeanlucmakiola.floret.components.Position

/** Settings → Accounts and the screens under it, layered over the hub. */
@Composable
internal fun AccountSections(
    section: SettingsSection?,
    initialAccountId: Long?,
    onSection: (SettingsSection?) -> Unit,
) {
    // Hoisted so the add flow can refresh the list it returns to.
    val accountsViewModel: AgendulaAccountsViewModel = hiltViewModel()
    // Shared with the add flow's own lookup, so "sign in again" can prefill it.
    val addAccountViewModel: AgendulaAddAccountViewModel = hiltViewModel()
    val signInAgain: (SyncedAccount) -> Unit = { account ->
        addAccountViewModel.startReauthentication(account.id, account.principalUrl, account.username)
        onSection(SettingsSection.AddAccount)
    }
    val appName = stringResource(R.string.app_name)
    val unavailableNotice = @Composable { ExternalStorageNotice(onOpenStorage = { onSection(SettingsSection.Storage) }) }
    // Which account the detail screen is showing; the section alone cannot say.
    var openAccount by rememberSaveable(initialAccountId) { mutableStateOf(initialAccountId) }

    // Accounts stays composed under Add account, for the same reason Backup
    // stays composed under export and import: the deeper screen slides over it.
    val accountsOpen = section == SettingsSection.Accounts ||
        section?.parent == SettingsSection.Accounts
    SlideInSection(visible = accountsOpen) {
        AccountsScreen(
            viewModel = accountsViewModel,
            appName = appName,
            onAddAccount = {
                // A sign-in abandoned half-way must not turn this into one.
                if (addAccountViewModel.state.value.reauthenticating) addAccountViewModel.onStartOver()
                onSection(SettingsSection.AddAccount)
            },
            onSignInAgain = signInAgain,
            onOpenAccount = {
                openAccount = it
                onSection(SettingsSection.Account)
            },
            onBack = { onSection(null) },
            visible = accountsOpen,
            unavailableNotice = unavailableNotice,
        )
    }
    val accountOpen = section == SettingsSection.Account
    SlideInSection(visible = accountOpen) {
        openAccount?.let { id ->
            AccountDetailScreen(
                viewModel = accountsViewModel,
                appName = appName,
                accountId = id,
                onBack = { onSection(SettingsSection.Accounts) },
                onRemoved = { onSection(SettingsSection.Accounts) },
                onSignInAgain = signInAgain,
                visible = accountOpen,
                unavailableNotice = unavailableNotice,
            )
        }
    }
    SlideInSection(visible = section == SettingsSection.AddAccount) {
        AddAccountScreen(
            viewModel = addAccountViewModel,
            appName = appName,
            // The list stays composed underneath, so nothing re-runs its
            // init and OnResume never fires on a section change. It no longer
            // needs to: the accounts come from an observed query, so a new
            // account — and every later sync — arrives on its own.
            onDone = { onSection(SettingsSection.Accounts) },
            onBack = { onSection(SettingsSection.Accounts) },
            noServerNotice = { HortulaNotice(appName = appName, onClick = { onSection(SettingsSection.Hortula) }) },
        )
    }
}

/** In External mode accounts stay, but sync into a store nothing is showing. */
@Composable
private fun ExternalStorageNotice(onOpenStorage: () -> Unit) {
    GroupedRow(
        title = stringResource(R.string.accounts_external_storage_title),
        summary = stringResource(R.string.accounts_external_storage),
        position = Position.Alone,
        leading = { Icon(Icons.Rounded.Storage, contentDescription = null) },
        onClick = onOpenStorage,
    )
}
