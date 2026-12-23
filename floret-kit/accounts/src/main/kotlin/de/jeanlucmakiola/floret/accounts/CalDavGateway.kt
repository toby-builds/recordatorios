package de.jeanlucmakiola.floret.accounts

import de.jeanlucmakiola.floret.accounts.add.AddAccountLog
import de.jeanlucmakiola.caldav.AppPassword
import de.jeanlucmakiola.caldav.CalDavDiscovery
import de.jeanlucmakiola.caldav.CalDavHttp
import de.jeanlucmakiola.caldav.CalendarComponent
import de.jeanlucmakiola.caldav.NextcloudLoginFlow
import de.jeanlucmakiola.caldav.ServerTrust
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import java.util.concurrent.TimeUnit

/**
 * The network side of adding an account, behind one interface.
 *
 * It exists so the sign-in state machine can be tested. That machine decides
 * which of five outcomes leads where, when a one-shot app password is spent, and
 * which host a credential is scoped to — all of which are exactly the sort of
 * thing that goes wrong quietly, and none of which should require a server to
 * exercise.
 */
interface CalDavGateway {

    /** Discovery against [target], optionally carrying credentials. */
    suspend fun discover(
        target: String,
        credentials: Credentials? = null,
        trust: ServerTrust = ServerTrust.DEFAULT,
    ): CalDavDiscovery.Outcome

    /** Starts Nextcloud Login Flow v2, or returns null if this is not a Nextcloud. */
    suspend fun startLoginFlow(
        server: HttpUrl,
        trust: ServerTrust = ServerTrust.DEFAULT,
    ): NextcloudLoginFlow.Flow?

    suspend fun pollLoginFlow(
        flow: NextcloudLoginFlow.Flow,
        trust: ServerTrust = ServerTrust.DEFAULT,
    ): NextcloudLoginFlow.PollResult

    /**
     * Hands an app password back to the server, best effort.
     *
     * Without it, uninstalling never revokes anything — the credential we minted
     * outlives the app in the user's device list.
     */
    suspend fun revokeAppPassword(
        credentials: Credentials,
        trust: ServerTrust = ServerTrust.DEFAULT,
    ): Boolean

    /**
     * The same, for a password the login flow just minted.
     *
     * ⚠️ Separate because [Credentials.origin] means something different here:
     * the *server root* the flow reported, not a principal URL. Sending it
     * through [revokeAppPassword] would derive the OCS root as though it were a
     * principal, and a subpath install's `https://host/nextcloud/` would collapse
     * to `https://host/` — a DELETE that 404s on every one of them.
     */
    suspend fun revokeIssuedAppPassword(
        credentials: Credentials,
        trust: ServerTrust = ServerTrust.DEFAULT,
    ): Boolean

    /** Credentials, and the origin whose registrable domain they are scoped to. */
    data class Credentials(val username: String, val password: String, val origin: HttpUrl)
}

/**
 * The gateway on floret-core's CalDAV client.
 *
 * @param userAgent becomes the app password's **name** in Nextcloud's Settings →
 *   Security → Devices & sessions, so it should name the app, e.g.
 *   `"Agendula (Android)"`. OkHttp's default would leave the user unable to tell
 *   what to revoke.
 * @param components what the app syncs, e.g. [CalendarComponent.EVENTS]:
 *   discovery keeps only collections that accept one of them.
 */
class OkHttpCalDavGateway(
    private val userAgent: String,
    private val components: Set<CalendarComponent>,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : CalDavGateway {

    override suspend fun discover(
        target: String,
        credentials: CalDavGateway.Credentials?,
        trust: ServerTrust,
    ): CalDavDiscovery.Outcome = withContext(io) {
        val client = credentials?.let {
            CalDavHttp.authenticated(userAgent, it.username, it.password, it.origin, trust)
        } ?: CalDavHttp.anonymous(userAgent, trust)
        val job = coroutineContext.job
        CalDavDiscovery(client, components, SystemDnsResolver { !job.isActive }, allowCleartext = trust.allowCleartext)
            .discover(target)
    }

    override suspend fun startLoginFlow(server: HttpUrl, trust: ServerTrust): NextcloudLoginFlow.Flow? =
        withContext(io) {
            NextcloudLoginFlow(CalDavHttp.anonymous(userAgent, trust), userAgent)
                .start(server, now())
                .onFailure { AddAccountLog.failure("login flow unavailable", server.host, it.message ?: it.toString()) }
                .getOrNull()
        }

    /**
     * ⚠️ The budget lives on the request, as it does for the revocation.
     * `execute()` parks on a socket read that no cancellation can break, so the
     * four places that cancel the poll job only stop the *next* request — and
     * the shared client's ceiling is sized for a multiget, not for a two-second
     * poll loop against a server that answered a moment ago.
     */
    override suspend fun pollLoginFlow(
        flow: NextcloudLoginFlow.Flow,
        trust: ServerTrust,
    ): NextcloudLoginFlow.PollResult =
        withContext(io) {
            val client = CalDavHttp.anonymous(userAgent, trust).newBuilder()
                .callTimeout(POLL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()
            NextcloudLoginFlow(client, userAgent).poll(flow, now())
        }

    override suspend fun revokeAppPassword(
        credentials: CalDavGateway.Credentials,
        trust: ServerTrust,
    ): Boolean = withContext(io) {
        val client = CalDavHttp.authenticated(
            userAgent, credentials.username, credentials.password, credentials.origin, trust,
        )
        AppPassword.revoke(client, credentials.origin)
    }

    override suspend fun revokeIssuedAppPassword(
        credentials: CalDavGateway.Credentials,
        trust: ServerTrust,
    ): Boolean = withContext(io) {
        val client = CalDavHttp.authenticated(
            userAgent, credentials.username, credentials.password, credentials.origin, trust,
        )
        AppPassword.revokeAt(client, credentials.origin)
    }

    private fun now() = System.currentTimeMillis() / 1000

    private companion object {
        /** One poll of a 2s loop. Long enough for a homelab, short enough to cancel. */
        const val POLL_TIMEOUT_SECONDS = 15L
    }
}
