package app.sterna.ui.sync

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.sterna.container
import app.sterna.core.data.mail.LocalDbStatus
import app.sterna.core.data.mail.QueueItemView
import app.sterna.core.data.mail.SyncMonitorState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** #2077 backs the Sync page: the monitor's state, the queue, the local database status (re-read each second) and the controls. */
class SyncViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = application.container.mailRepository

    val monitor: StateFlow<SyncMonitorState> = repo.monitor.state
    val queue: StateFlow<List<QueueItemView>> =
        repo.observeQueueItems().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _db = MutableStateFlow<LocalDbStatus?>(null)
    val db: StateFlow<LocalDbStatus?> = _db.asStateFlow()

    init {
        // Local reads only: never waits on a fetch (the page opens offline).
        viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                runCatching { _db.value = repo.localDbStatus() }
                delay(REREAD_MS)
            }
        }
    }

    fun checkNow() = repo.monitor.requestCheckNow()
    fun startFetch() = repo.monitor.requestFetch()
    fun pause() = repo.monitor.pause()
    fun resume() = repo.monitor.resume()

    private companion object { const val REREAD_MS = 1_000L }
}
