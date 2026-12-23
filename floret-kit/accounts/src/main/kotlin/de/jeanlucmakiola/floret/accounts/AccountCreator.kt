package de.jeanlucmakiola.floret.accounts

import de.jeanlucmakiola.caldav.CalDavDiscovery
import de.jeanlucmakiola.caldav.CollectionInfo
import de.jeanlucmakiola.caldav.NextcloudLoginFlow
import de.jeanlucmakiola.caldav.ServerTrust

/**
 * What the add-account wizard needs from the app's account storage: turn a
 * finished sign-in into an account, and say what an existing one trusts.
 */
interface AccountCreator {
    suspend fun create(
        displayName: String,
        username: String,
        appPassword: String,
        found: CalDavDiscovery.Outcome.Found,
        selected: Set<CollectionInfo>,
        /** An existing account to sign in again, instead of creating one. */
        reauthenticating: Long? = null,
        /** What the user agreed to trust on the way here; saved with the account. */
        trust: ServerTrust = ServerTrust.DEFAULT,
    ): Outcome

    /** What [accountId] was set up trusting, so signing in again starts from it. */
    suspend fun trustFor(accountId: Long): ServerTrust

    sealed interface Outcome {
        data class Created(val accountId: Long) : Outcome
        data object AlreadyExists : Outcome

        /**
         * The app cannot take accounts right now (Agendula: external storage
         * mode). The wizard shows `add_account_error_unavailable`.
         */
        data object Unavailable : Outcome
        data class CredentialFailed(val cause: Cause, val detail: String = "") : Outcome

        /** ⚠️ The UI renders this, never [CredentialFailed.detail]. */
        enum class Cause {
            /** The Keystore refused to hold the password. */
            KEYSTORE_REFUSED,

            /** Anything else that stopped the write. */
            NOT_SAVED,
        }
    }
}

/**
 * Where a started login flow is written down, so it can outlive this process
 * and its app password can still be collected or revoked on the next launch.
 */
interface LoginFlowRecord {

    /** Called **before** the browser is handed the URL; [trust] is what reaching it took. */
    suspend fun remember(flow: NextcloudLoginFlow.Flow, trust: ServerTrust = ServerTrust.DEFAULT)

    /** The flow is over, however it ended. */
    suspend fun forget()
}
