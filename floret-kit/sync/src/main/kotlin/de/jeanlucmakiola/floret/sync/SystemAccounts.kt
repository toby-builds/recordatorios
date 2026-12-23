package de.jeanlucmakiola.floret.sync

import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.os.Bundle

/**
 * The app's CalDAV accounts, as the system sees them.
 *
 * [AccountStore] is the source of truth for everything about an account; this
 * is only the system-visible half — the entry in Settings, and the handle the
 * sync framework needs to trigger us.
 *
 * @param accountType and [authority] as the app's `authenticator.xml` and
 *   `sync_adapter.xml` declare them.
 */
class SystemAccounts(
    private val context: Context,
    val accountType: String,
    val authority: String,
) {

    private val accountManager get() = AccountManager.get(context)

    fun all(): List<Account> =
        accountManager.getAccountsByType(accountType).toList()

    fun find(name: String): Account? = all().firstOrNull { it.name == name }

    /**
     * Registers [name] with the system and turns sync on for it.
     *
     * No password is handed to `AccountManager`: it stores them as plain `TEXT`.
     * The app password goes to [CredentialStore], keyed by the account id.
     *
     * @return false if an account with this name already exists
     */
    fun add(name: String, accountId: Long): Boolean {
        val account = Account(name, accountType)
        val userData = Bundle().apply { putString(KEY_ACCOUNT_ID, accountId.toString()) }
        if (!accountManager.addAccountExplicitly(account, null, userData)) return false

        // All three are among the calls that return silently with no registered
        // sync adapter — see SyncAdapterService. They work because we register one.
        ContentResolver.setIsSyncable(account, authority, 1)
        ContentResolver.setSyncAutomatically(account, authority, true)
        return true
    }

    /**
     * The [AccountStore] id for [account], or null.
     *
     * ⚠️ `getUserData` returns null while the device is locked, so a
     * boot-triggered sync has to wait for unlock rather than treat this as
     * "account gone".
     */
    fun accountId(account: Account): Long? =
        accountManager.getUserData(account, KEY_ACCOUNT_ID)?.toLongOrNull()

    /**
     * Removes the system-visible account.
     *
     * `removeAccountExplicitly` works because we own the account type. The stored
     * account and the credential are removed by [SyncAccounts]; pruning must be
     * driven by this call and by `AccountManager`'s account-removed broadcast,
     * never by "absent from the visible set" — `getAccountsByType` returns
     * nothing while the device is locked, and treating that as removal is how a
     * restore silently deletes the user's lists.
     */
    fun remove(account: Account): Boolean = accountManager.removeAccountExplicitly(account)

    fun requestSync(account: Account) {
        ContentResolver.requestSync(
            account,
            authority,
            Bundle().apply {
                putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
                putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
            },
        )
    }

    private companion object {
        /** The key Agendula registered its accounts with, kept so they still resolve. */
        const val KEY_ACCOUNT_ID = "roomAccountId"
    }
}
