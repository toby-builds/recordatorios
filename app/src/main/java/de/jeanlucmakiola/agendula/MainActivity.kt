package de.jeanlucmakiola.agendula

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import de.jeanlucmakiola.agendula.data.prefs.Settings
import de.jeanlucmakiola.agendula.data.prefs.SettingsPrefs
import de.jeanlucmakiola.agendula.data.prefs.is24Hour
import de.jeanlucmakiola.agendula.ui.common.LocalFirstDayOfWeek
import de.jeanlucmakiola.agendula.ui.common.LocalUse24HourFormat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import de.jeanlucmakiola.agendula.data.di.LaunchHook
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TaskFilter
import de.jeanlucmakiola.agendula.domain.smartListNamed
import de.jeanlucmakiola.agendula.ui.imports.importIntentUri
import de.jeanlucmakiola.agendula.ui.navigation.AppShortcuts
import de.jeanlucmakiola.agendula.ui.RootScreen
import de.jeanlucmakiola.agendula.ui.crash.CrashReportActivity
import de.jeanlucmakiola.agendula.ui.navigation.NavRequest
import de.jeanlucmakiola.agendula.ui.theme.AgendulaTheme
import de.jeanlucmakiola.agendula.ui.theme.SystemTheme
import de.jeanlucmakiola.agendula.ui.views.ViewSession
import de.jeanlucmakiola.floret.crash.CrashReportDialog
import de.jeanlucmakiola.floret.crash.CrashReporter
import de.jeanlucmakiola.floret.crash.submitCrashReport
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Single activity. The theme follows the stored [Settings]; [RootScreen] is the
 * (replaceable) functional scaffold over the real data layer. Notification taps
 * arrive as a [NavRequest] (see [navRequestOf]).
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var launchHooks: Set<@JvmSuppressWildcards LaunchHook>

    @Inject lateinit var settingsPrefs: SettingsPrefs

    @Inject lateinit var viewSession: ViewSession

    // A captured crash report awaiting the user's decision, surfaced as a dialog
    // over the app on the next launch (the single-crash path). A startup
    // crash-loop is handled out of band, before setContent — see below.
    private var pendingCrashReport by mutableStateOf<String?>(null)

    // A notification tap's destination, handed to the nav host and cleared once taken.
    private var navRequest by mutableStateOf<NavRequest?>(null)

    // A request arrived after launch, so the start destination mustn't land on top of it.
    private var navigatedSinceLaunch = false

    // Set once the stored settings reach the composition; see [holdFirstFrameForAppearance].
    private var appearanceReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // If the app keeps crashing as it starts, the main UI can't be trusted
        // to come up. Route to the standalone report screen instead of
        // re-entering the crashing graph.
        if (CrashReporter.isCrashLoop(this)) {
            startActivity(Intent(this, CrashReportActivity::class.java))
            finish()
            return
        }

        enableEdgeToEdge()
        // Every view is a launcher shortcut, kept up with the views as they change.
        lifecycleScope.launch {
            combine(settingsPrefs.views, settingsPrefs.storedViewIds) { views, stored -> views to stored }
                .distinctUntilChanged { a, b ->
                    a.second == b.second && a.first.map { Triple(it.id, it.name, it.icon) } == b.first.map { Triple(it.id, it.name, it.icon) }
                }
                .collect { (views, stored) ->
                    withContext(Dispatchers.Default) { AppShortcuts.publish(this@MainActivity, views, stored) }
                }
        }

        // The stored setting, never the view model's placeholder: a night mode
        // that flips back and forth would recreate the activity each time.
        lifecycleScope.launch {
            settingsPrefs.settings.map { it.themeMode to it.dynamicColor }.distinctUntilChanged()
                .collect { (mode, dynamicColor) -> SystemTheme.apply(this@MainActivity, mode, dynamicColor) }
        }

        // Only on a fresh launch: after a rotation or process restore the intent
        // is the same old one and the back stack already holds its destination.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) {
            navRequest = navRequestOf(intent)?.also(::switchViewFor)
            // A plain launch opens the start destination (#141); anything else opens what it asked for.
            if (navRequest == null) {
                viewSession.beginStart()
            }
        }
        // Collected on every creation: a start destination worked out across a rotation still opens.
        lifecycleScope.launch {
            viewSession.startPush.collect { filter ->
                val push = when (filter) {
                    is TaskFilter.OfList -> NavRequest.OpenList(filter.listId, overHomeOnly = true)
                    is TaskFilter.Saved -> NavRequest.OpenFilter(filter.id, overHomeOnly = true)
                    else -> return@collect
                }
                viewSession.takeStartPush()
                // Not over something another intent opened meanwhile; the nav host checks the user's own steps.
                if (!navigatedSinceLaunch) navRequest = push
            }
        }

        // Surface a single captured crash as a dialog on the next launch.
        if (CrashReporter.shouldPrompt(this)) pendingCrashReport = CrashReporter.pendingReport(this)

        // Each hook on its own, so one waiting on the network holds up no other.
        if (savedInstanceState == null) {
            launchHooks.forEach { hook -> lifecycleScope.launch { runCatching { hook.onLaunch(intent) } } }
        }
        holdFirstFrameForAppearance()
        setContent {
            // The stored settings, not a placeholder: until they're read the first
            // frame is held, so a compact or shaped layout never opens on the defaults.
            val stored by remember { settingsPrefs.settings }.collectAsStateWithLifecycle(initialValue = null)
            if (stored != null) SideEffect { appearanceReady = true }
            val settings = stored ?: Settings()
            val context = LocalContext.current
            val use24Hour = settings.timeFormat.is24Hour(DateFormat.is24HourFormat(context))
            val firstDayOfWeek = settings.effectiveWeekStart
            AgendulaTheme(settings) {
                CompositionLocalProvider(
                    LocalUse24HourFormat provides use24Hour,
                    LocalFirstDayOfWeek provides firstDayOfWeek,
                ) {
                    RootScreen(
                        modifier = Modifier.fillMaxSize(),
                        navRequest = navRequest,
                        onNavRequestConsumed = { navRequest = null },
                        onReturnHome = ::finish,
                    )
                    pendingCrashReport?.let { report ->
                        CrashReportDialog(
                            report = report,
                            onSend = {
                                submitCrashReport(this@MainActivity, report)
                                CrashReporter.clearReport(this@MainActivity)
                                pendingCrashReport = null
                            },
                            onDismiss = {
                                CrashReporter.dismissPrompt(this@MainActivity)
                                pendingCrashReport = null
                            },
                        )
                    }
                }
            }
        }
    }

    /**
     * Keeps the launch window up until the stored appearance is in the first
     * composition, at most [APPEARANCE_WAIT_MS], so a slow read can't hold the launch.
     */
    private fun holdFirstFrameForAppearance() {
        val content = findViewById<View>(android.R.id.content)
        val since = SystemClock.uptimeMillis()
        content.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    val draw = appearanceReady || SystemClock.uptimeMillis() - since > APPEARANCE_WAIT_MS
                    if (draw) content.viewTreeObserver.removeOnPreDrawListener(this)
                    return draw
                }
            },
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        navRequestOf(intent)?.let {
            navigatedSinceLaunch = true
            switchViewFor(it)
            navRequest = it
        }
    }

    /** A view's shortcut switches to it at once, so home never shows the one before. */
    private fun switchViewFor(request: NavRequest) {
        if (request !is NavRequest.OpenView) return
        viewSession.switchTo(request.viewId)
        AppShortcuts.reportUsed(this, request.viewId)
    }

    override fun onResume() {
        super.onResume()
        // A successful start breaks any loop; reset the timing trail so a later
        // ordinary crash isn't mistaken for a loop.
        CrashReporter.markHealthy(this)
    }

    companion object {
        const val EXTRA_TASK_ID = "de.jeanlucmakiola.agendula.extra.TASK_ID"
        const val EXTRA_OCCURRENCE_START = "de.jeanlucmakiola.agendula.extra.OCCURRENCE_START"
        private const val EXTRA_OPEN_ACCOUNTS = "de.jeanlucmakiola.agendula.extra.OPEN_ACCOUNTS"
        private const val ACTION_OPEN_BACKUP = "de.jeanlucmakiola.agendula.action.OPEN_BACKUP"

        /** The account a sign-in notification is about, on the intent it opens. */
        const val EXTRA_SIGN_IN_ACCOUNT_ID = "de.jeanlucmakiola.agendula.extra.SIGN_IN_ACCOUNT_ID"
        const val ACTION_NEW_TASK = "de.jeanlucmakiola.agendula.action.NEW_TASK"
        const val ACTION_TODAY = "de.jeanlucmakiola.agendula.action.TODAY"
        private const val ACTION_OPEN_SMART = "de.jeanlucmakiola.agendula.action.OPEN_SMART"
        private const val ACTION_OPEN_LIST = "de.jeanlucmakiola.agendula.action.OPEN_LIST"
        private const val ACTION_OPEN_FILTER = "de.jeanlucmakiola.agendula.action.OPEN_FILTER"
        private const val ACTION_OPEN_VIEW = "de.jeanlucmakiola.agendula.action.OPEN_VIEW"
        private const val EXTRA_VIEW_ID = "de.jeanlucmakiola.agendula.extra.VIEW_ID"
        private const val EXTRA_FILTER_ID = "de.jeanlucmakiola.agendula.extra.FILTER_ID"
        private const val EXTRA_SMART_LIST = "de.jeanlucmakiola.agendula.extra.SMART_LIST"
        private const val EXTRA_LIST_ID = "de.jeanlucmakiola.agendula.extra.LIST_ID"
        private const val EXTRA_RETURN_HOME = "de.jeanlucmakiola.agendula.extra.RETURN_HOME"
        private const val EXTRA_PRESET_LIST_ID = "de.jeanlucmakiola.agendula.extra.PRESET_LIST_ID"
        private const val EXTRA_DUE_TODAY = "de.jeanlucmakiola.agendula.extra.DUE_TODAY"
        private const val SHARED_TITLE_LIMIT = 500
        private const val NO_OCCURRENCE = -1L

        /**
         * Opens a task's detail (reminder taps). [occurrenceStart] (epoch millis)
         * picks the occurrence of a recurring task.
         */
        fun taskIntent(
            context: Context,
            taskId: Long,
            occurrenceStart: Long? = null,
            returnHome: Boolean = false,
        ): Intent =
            Intent(context, MainActivity::class.java).apply {
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_OCCURRENCE_START, occurrenceStart ?: NO_OCCURRENCE)
                putExtra(EXTRA_RETURN_HOME, returnHome)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

        /** Opens Settings → Accounts, where the sync notice's detail lives. */
        fun openIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_ACCOUNTS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Opens Settings → Backup & restore, where a failing automatic backup is fixed. */
        fun backupIntent(context: Context): Intent =
            Intent(ACTION_OPEN_BACKUP, null, context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /**
         * The launcher shortcut's, Quick Settings tile's and a widget's "New
         * task". [listId] preset the list when it names exactly one, [filterId]
         * or [smartList] what a widget showing one fills in; the data URI keeps
         * each widget's PendingIntent apart from the others.
         */
        fun newTaskIntent(
            context: Context,
            listId: Long? = null,
            smartList: SmartList? = null,
            filterId: Long? = null,
        ): Intent {
            val path = listOfNotNull(
                listId?.toString(),
                smartList?.name?.lowercase(),
                filterId?.let { "filter$it" },
            ).joinToString("/")
            return Intent(ACTION_NEW_TASK, path.ifEmpty { null }?.let { "agendula://newtask/$it".toUri() }, context, MainActivity::class.java)
                .putExtra(EXTRA_PRESET_LIST_ID, listId ?: -1L)
                .putExtra(EXTRA_SMART_LIST, smartList?.name)
                .putExtra(EXTRA_FILTER_ID, filterId ?: -1L)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        fun todayIntent(context: Context): Intent =
            Intent(ACTION_TODAY, null, context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Opens one smart list; the data URI keeps each widget's PendingIntent apart. */
        fun smartListIntent(context: Context, list: SmartList): Intent =
            Intent(ACTION_OPEN_SMART, "agendula://smart/${list.name}".toUri(), context, MainActivity::class.java)
                .putExtra(EXTRA_SMART_LIST, list.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Opens one real list. */
        fun listIntent(context: Context, listId: Long): Intent =
            Intent(ACTION_OPEN_LIST, "agendula://list/$listId".toUri(), context, MainActivity::class.java)
                .putExtra(EXTRA_LIST_ID, listId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Opens one saved filter. */
        fun filterIntent(context: Context, filterId: Long): Intent =
            Intent(ACTION_OPEN_FILTER, "agendula://filter/$filterId".toUri(), context, MainActivity::class.java)
                .putExtra(EXTRA_FILTER_ID, filterId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Opens one view — its launcher shortcut. */
        fun viewIntent(context: Context, viewId: Long): Intent =
            Intent(ACTION_OPEN_VIEW, "agendula://view/$viewId".toUri(), context, MainActivity::class.java)
                .putExtra(EXTRA_VIEW_ID, viewId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        internal fun navRequestOf(intent: Intent?): NavRequest? {
            if (intent == null) return null
            if (BuildConfig.SYNC_ENABLED) {
                intent.getLongExtra(EXTRA_SIGN_IN_ACCOUNT_ID, -1L).takeIf { it > 0L }
                    ?.let { return NavRequest.OpenAccount(it) }
                if (intent.getBooleanExtra(EXTRA_OPEN_ACCOUNTS, false)) return NavRequest.OpenAccounts
            }
            when (intent.action) {
                ACTION_NEW_TASK -> return NavRequest.NewTask(
                    listId = intent.getLongExtra(EXTRA_PRESET_LIST_ID, -1L).takeIf { it > 0L },
                    filterId = intent.getLongExtra(EXTRA_FILTER_ID, -1L).takeIf { it > 0L },
                    // Widgets placed before 1.4 still carry the old flag.
                    smartList = smartListNamed(intent.getStringExtra(EXTRA_SMART_LIST))
                        ?: SmartList.TODAY.takeIf { intent.getBooleanExtra(EXTRA_DUE_TODAY, false) },
                    returnHome = true,
                )
                ACTION_TODAY -> return NavRequest.OpenSmart(SmartList.TODAY)
                ACTION_OPEN_BACKUP -> return NavRequest.OpenBackup
                ACTION_OPEN_SMART -> smartListNamed(intent.getStringExtra(EXTRA_SMART_LIST))
                    ?.let { return NavRequest.OpenSmart(it) }
                ACTION_OPEN_LIST -> intent.getLongExtra(EXTRA_LIST_ID, -1L).takeIf { it > 0L }
                    ?.let { return NavRequest.OpenList(it) }
                ACTION_OPEN_FILTER -> intent.getLongExtra(EXTRA_FILTER_ID, -1L).takeIf { it > 0L }
                    ?.let { return NavRequest.OpenFilter(it) }
                ACTION_OPEN_VIEW -> intent.getLongExtra(EXTRA_VIEW_ID, -1L).takeIf { it > 0L }
                    ?.let { return NavRequest.OpenView(it) }
            }
            importIntentUri(intent)?.let { return NavRequest.Import(it) }
            if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/plain") == true) {
                val shared = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() }
                    ?: intent.getStringExtra(Intent.EXTRA_TEXT)
                return NavRequest.NewTask(shared?.trim()?.take(SHARED_TITLE_LIMIT), returnHome = true)
            }
            val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L).takeIf { it > 0L } ?: return null
            val occurrence = intent.getLongExtra(EXTRA_OCCURRENCE_START, NO_OCCURRENCE)
                .takeIf { it != NO_OCCURRENCE }
            return NavRequest.OpenTask(taskId, occurrence, intent.getBooleanExtra(EXTRA_RETURN_HOME, false))
        }
    }
}

/** The longest the first frame waits for the stored appearance. */
private const val APPEARANCE_WAIT_MS = 600L
