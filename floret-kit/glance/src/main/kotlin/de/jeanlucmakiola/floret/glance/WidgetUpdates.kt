package de.jeanlucmakiola.floret.glance

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.state.GlanceState
import androidx.glance.state.PreferencesGlanceStateDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

private val RefreshStampKey = longPreferencesKey("floret_refresh_stamp")

/**
 * Redraws every placed instance of this widget, resolving the ids through
 * [AppWidgetManager] rather than Glance's own provider-name map. `updateAll`
 * reads that map, and in a process that hasn't hosted a widget session yet (one
 * woken by a tap after a reboot, or the app right after a save) it comes back
 * empty, so the redraw is silently dropped.
 *
 * With [bumpRefreshStamp], each instance's [currentRefreshStamp] moves first.
 * An `update` on a running session only recomposes and never re-runs
 * `provideGlance`, so a widget that keys its data load on the stamp reloads
 * there too. Needs a `PreferencesGlanceStateDefinition` widget.
 */
suspend fun GlanceAppWidget.updatePlaced(
    context: Context,
    receiverClass: Class<*>,
    bumpRefreshStamp: Boolean = false,
) {
    val appContext = context.applicationContext
    val appWidgetManager = AppWidgetManager.getInstance(appContext) ?: return
    val ids = appWidgetManager.getAppWidgetIds(ComponentName(appContext, receiverClass))
    if (ids.isEmpty()) return
    val glanceManager = GlanceAppWidgetManager(appContext)
    ids.forEach { appWidgetId ->
        val glanceId = glanceManager.getGlanceIdBy(appWidgetId)
        if (bumpRefreshStamp) updateWithRefresh(appContext, glanceId) else update(appContext, glanceId)
    }
}

/**
 * Moves one instance's [currentRefreshStamp], then redraws it, so a running
 * session reloads too. [edit] runs in the same state transaction, for a caller
 * that changes the instance's own state along with it.
 */
suspend fun GlanceAppWidget.updateWithRefresh(
    context: Context,
    glanceId: GlanceId,
    edit: (MutablePreferences) -> Unit = {},
) {
    updateAppWidgetState(context, glanceId) {
        edit(it)
        it[RefreshStampKey] = nextRefreshStamp(it[RefreshStampKey])
    }
    update(context, glanceId)
}

/**
 * A receiver's `onRestored`: moves each restored instance's Glance state from
 * its old id to the one the host gave it, which Glance doesn't do itself, so
 * per-instance settings survive a backup restore or device transfer.
 *
 * Reads the stores through Glance's restricted [GlanceState]: the public state
 * calls need a GlanceId, which Glance only gives out for ids still bound, and
 * opening the files directly would race Glance's own DataStore on them.
 */
@SuppressLint("RestrictedApi")
fun GlanceAppWidgetReceiver.restoreState(context: Context, oldIds: IntArray, newIds: IntArray) {
    val appContext = context.applicationContext
    val pending = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        try {
            oldIds.zip(newIds).forEach { (old, new) ->
                val stored = GlanceState.getValue(appContext, PreferencesGlanceStateDefinition, stateKey(old))
                GlanceState.updateValue(appContext, PreferencesGlanceStateDefinition, stateKey(new)) {
                    stored.toMutablePreferences()
                }
                GlanceState.deleteStore(appContext, PreferencesGlanceStateDefinition, stateKey(old))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Widget state restore failed", e)
        } finally {
            pending?.finish()
        }
    }
}

/** Glance's own name for an app widget's state store. */
private fun stateKey(appWidgetId: Int) = "appWidget-$appWidgetId"

/**
 * A receiver's `onUpdate`, in place of `super.onUpdate`: the system's periodic
 * update also reloads each instance's data, rather than only recomposing a
 * running session. Never after `super`, which has already taken the
 * broadcast's [goAsync] handle.
 */
fun GlanceAppWidgetReceiver.reloadOnUpdate(context: Context, appWidgetIds: IntArray) {
    val appContext = context.applicationContext
    val pending = goAsync()
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        try {
            val glanceManager = GlanceAppWidgetManager(appContext)
            appWidgetIds.forEach { glanceAppWidget.updateWithRefresh(appContext, glanceManager.getGlanceIdBy(it)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Widget update failed", e)
        } finally {
            pending?.finish()
        }
    }
}

private const val TAG = "FloretGlance"

internal fun nextRefreshStamp(current: Long?): Long = (current ?: 0L) + 1

/** This instance's refresh stamp, moved by [updateWithRefresh]; a key for [WidgetData.current]. */
@Composable
fun currentRefreshStamp(): Long = currentState(RefreshStampKey) ?: 0L

/** [currentRefreshStamp] outside the composition, for `provideGlance` to read before its first load. */
suspend fun refreshStamp(context: Context, glanceId: GlanceId): Long =
    getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)[RefreshStampKey] ?: 0L

/**
 * A widget's data, created in `provideGlance` with what it loaded there and
 * the keys it loaded under (typically [refreshStamp] plus whatever the load
 * depends on). One instance is shared by every size a `SizeMode.Exact` or
 * `Responsive` widget composes, so a resize doesn't start a size from stale
 * data and a redraw loads once, not once per size.
 */
class WidgetData<T>(initial: T, vararg loadedUnder: Any?) {
    private val value = mutableStateOf(initial)
    private var loadedKeys: List<Any?> = loadedUnder.toList()
    private val mutex = Mutex()

    /**
     * The data for [keys], running [load] whenever they differ from the last
     * successful load's. The last value stays on screen while a load runs or
     * after one fails; the next key change tries again.
     */
    @Composable
    fun current(vararg keys: Any?, load: suspend () -> T): T {
        val wanted = keys.toList()
        LaunchedEffect(wanted) {
            mutex.withLock {
                if (wanted == loadedKeys) return@withLock
                try {
                    value.value = load()
                    loadedKeys = wanted
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Widget data load failed", e)
                }
            }
        }
        return value.value
    }
}

/**
 * Collapses bursts of "the data changed" into one [redraw] per [debounce]
 * window, on [scope]. For an app's own writes, which shouldn't wait for (or
 * may never get) a system broadcast. A failing redraw is logged and dropped;
 * the next request tries again.
 */
@OptIn(FlowPreview::class)
class WidgetRefresher(
    scope: CoroutineScope,
    debounce: Duration = 300.milliseconds,
    private val redraw: suspend () -> Unit,
) {
    private val requests = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            requests.receiveAsFlow().debounce(debounce).collect {
                try {
                    redraw()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Widget redraw failed", e)
                }
            }
        }
    }

    /** Redraw soon. */
    fun request() {
        requests.trySend(Unit)
    }
}
