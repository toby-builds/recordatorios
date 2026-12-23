package de.jeanlucmakiola.floret.sync

import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.accounts.AccountManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder

/**
 * The account authenticator.
 *
 * The app holds no auth tokens — a CalDAV account is a username and an app
 * password, and the password lives in [CredentialStore], not here.
 * `AccountManager` stores passwords as plain `TEXT`; there is no encryption or
 * hashing anywhere in AOSP, so nothing secret is handed to it.
 *
 * It is **not** required by any
 * provider — that argument was circular. The real reasons: a stable account
 * identity a third-party engine could address, presence in system Settings, and
 * the sync framework as a change trigger.
 */
open class SyncAuthenticator(private val context: Context) : AbstractAccountAuthenticator(context) {

    private val appName: String
        get() = context.applicationInfo.loadLabel(context.packageManager).toString()

    /**
     * ⚠️ Refuses unless the app overrides it with an intent to its account-add
     * screen.
     *
     * The authenticator service is exported and registered, so Settings →
     * Accounts → Add account lists the app. Handing back an intent to a screen
     * that does not handle it would open the ordinary home screen while Settings
     * waits forever on a response nothing answers. A refusal the user can read
     * is strictly better than a hang.
     */
    override fun addAccount(
        response: AccountAuthenticatorResponse?,
        accountType: String?,
        authTokenType: String?,
        requiredFeatures: Array<out String>?,
        options: Bundle?,
    ): Bundle = unsupported("Add a CalDAV account from inside $appName, under Settings")

    override fun editProperties(
        response: AccountAuthenticatorResponse?,
        accountType: String?,
    ): Bundle = Bundle()

    /**
     * ⚠️ Never `null`. `AbstractAccountAuthenticator.Transport` reads a null
     * return as "I will answer asynchronously via the response", and nothing here
     * ever does — the caller's `AccountManagerFuture` would never complete.
     */
    override fun confirmCredentials(
        response: AccountAuthenticatorResponse?,
        account: Account?,
        options: Bundle?,
    ): Bundle = unsupported("$appName does not confirm credentials from the system UI")

    /** No token type: this is Basic/Digest against a CalDAV server. */
    override fun getAuthToken(
        response: AccountAuthenticatorResponse?,
        account: Account?,
        authTokenType: String?,
        options: Bundle?,
    ): Bundle = unsupported("$appName accounts do not use auth tokens")

    override fun getAuthTokenLabel(authTokenType: String?): String? = null

    /** Never `null`, for the reason given on [confirmCredentials]. */
    override fun updateCredentials(
        response: AccountAuthenticatorResponse?,
        account: Account?,
        authTokenType: String?,
        options: Bundle?,
    ): Bundle = unsupported("Re-authenticate from inside $appName, under Settings")

    override fun hasFeatures(
        response: AccountAuthenticatorResponse?,
        account: Account?,
        features: Array<out String>?,
    ): Bundle = Bundle().apply { putBoolean(AccountManager.KEY_BOOLEAN_RESULT, false) }

    protected fun unsupported(message: String) = Bundle().apply {
        putInt(AccountManager.KEY_ERROR_CODE, AccountManager.ERROR_CODE_UNSUPPORTED_OPERATION)
        putString(AccountManager.KEY_ERROR_MESSAGE, message)
    }

}

/**
 * Binds [SyncAuthenticator] for the system.
 *
 * Exported and guarded by `android.permission.ACCOUNT_MANAGER` — note that
 * `android.permission.ACCOUNT_AUTHENTICATOR`, which the obvious guess would
 * reach for, **does not exist**.
 *
 * The app declares a subclass in its manifest, with its own `authenticator.xml`.
 */
open class AuthenticatorService : Service() {

    protected open fun createAuthenticator(): SyncAuthenticator = SyncAuthenticator(this)

    private val authenticator by lazy { createAuthenticator() }

    override fun onBind(intent: Intent?): IBinder? = authenticator.iBinder
}
