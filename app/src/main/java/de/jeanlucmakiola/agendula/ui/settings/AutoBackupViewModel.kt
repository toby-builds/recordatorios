package de.jeanlucmakiola.agendula.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import de.jeanlucmakiola.agendula.data.backup.AutoBackupConfig
import de.jeanlucmakiola.agendula.data.backup.AutoBackupPrefs
import de.jeanlucmakiola.agendula.data.backup.AutoBackupScheduler
import de.jeanlucmakiola.agendula.data.backup.AutoBackupStatus
import de.jeanlucmakiola.agendula.data.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class AutoBackupUiState(
    val config: AutoBackupConfig = AutoBackupConfig(),
    val status: AutoBackupStatus = AutoBackupStatus(),
    val running: Boolean = false,
    /** The backup folder's display name; null while unknown or unreadable. */
    val folderName: String? = null,
    /** The last folder picked could not be kept for background writes. */
    val folderRejected: Boolean = false,
)

/** The automatic-backup block of Backup & restore. Scheduling follows the prefs on its own. */
@HiltViewModel
class AutoBackupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: AutoBackupPrefs,
    private val scheduler: AutoBackupScheduler,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ViewModel() {

    private val folderRejected = MutableStateFlow(false)

    // A provider query: off the main thread, and not holding up the rest of the state.
    private val folderName = prefs.config.map { it.folderUri }.distinctUntilChanged().map { uri ->
        uri?.let { withContext(io) { runCatching { DocumentFile.fromTreeUri(context, it.toUri())?.name }.getOrNull() } }
    }.onStart { emit(null) }

    val state: StateFlow<AutoBackupUiState> =
        combine(prefs.config, prefs.status, scheduler.running, folderName, folderRejected) {
                config, status, running, name, rejected ->
            AutoBackupUiState(config, status, running, name, rejected)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutoBackupUiState())

    /**
     * Turning it on without a folder is the screen's to handle: it asks for one
     * first. The scheduler takes the first backup once it is on.
     */
    fun setEnabled(enabled: Boolean) {
        if (!enabled) folderRejected.value = false
        viewModelScope.launch { prefs.setEnabled(enabled) }
    }

    /**
     * Keeps a persisted grant on [tree] so background runs can write to it, lets
     * go of the previous folder's and turns the backup on; the scheduler takes a
     * backup into the new folder right away.
     */
    fun chooseFolder(tree: Uri) {
        viewModelScope.launch {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val resolver = context.contentResolver
            val granted = runCatching { resolver.takePersistableUriPermission(tree, flags) }.isSuccess
            folderRejected.value = !granted
            if (!granted) return@launch
            val previous = prefs.config.first().folderUri?.toUri()
            prefs.setFolder(tree.toString())
            if (previous != null && previous != tree) {
                runCatching { resolver.releasePersistableUriPermission(previous, flags) }
            }
        }
    }

    fun setIntervalMinutes(minutes: Int) {
        viewModelScope.launch { prefs.setIntervalMinutes(minutes) }
    }

    fun setKeepCount(count: Int) {
        viewModelScope.launch { prefs.setKeepCount(count) }
    }

    fun backUpNow() = scheduler.runNow()
}
