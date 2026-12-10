package app.sterna.mail

import android.app.Application
import app.sterna.AppContainer
import app.sterna.core.data.account.AccountCredentials
import app.sterna.core.data.mail.CheckOutcome
import app.sterna.core.data.mail.OneSecondChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * #2077 the process-wide driver of the 1 s check for new mail and of the persisted download queue. Started once in
 * Application.onCreate; the foreground services that keep the process alive in the background are PushService (the JMAP
 * EventSource) and the WorkManager jobs, so the check keeps its clock wherever the process lives. The check never waits for a
 * download: the queue drains in its own coroutine, one pass at a time ([app.sterna.core.data.mail.MailRepository.drainQueueAll]).
 */
object MailCheckLoop {
    private val started = AtomicBoolean(false)

    @Volatile private var cached: List<AccountCredentials> = emptyList()
    @Volatile private var cachedAt = 0L

    /** The accounts' credentials, decrypted at most once a minute (the keystore is never asked once a second). */
    private fun accounts(container: AppContainer): List<AccountCredentials> {
        val now = System.currentTimeMillis()
        if (now - cachedAt > CREDENTIALS_TTL_MS || cached.isEmpty()) {
            cached = runCatching { container.accountStore.allCredentials() }.getOrDefault(cached)
            cachedAt = now
        }
        return cached
    }

    fun start(app: Application, container: AppContainer) {
        if (!started.compareAndSet(false, true)) return
        val repo = container.mailRepository
        repo.localDbFiles = {
            listOf(
                "mail.db (Rust mail core)" to File(File(app.filesDir, "mail-core"), "mail.db"),
                "sterna.db (list rows, accounts, settings)" to app.getDatabasePath("sterna.db"),
            )
        }
        val scope = container.appScope
        scope.launch(Dispatchers.IO) {
            OneSecondChecker(scope, repo.monitor) {
                val creds = accounts(container)
                val outcome = repo.checkNewMail(creds)
                // The queue drains beside the check, never inside it.
                if (outcome !is CheckOutcome.Offline) scope.launch(Dispatchers.IO) { runCatching { repo.drainQueueAll(creds) } }
                outcome
            }.start()
        }
        scope.launch(Dispatchers.IO) {
            repo.monitor.fetchRequests.collect {
                runCatching { MailCoreSyncWorker.runNow(app) }
                runCatching { repo.startFetch(accounts(container)) }.onFailure { repo.monitor.error("fetch", it.message ?: it.javaClass.simpleName) }
            }
        }
        scope.launch(Dispatchers.IO) {
            while (true) { // the speed decays to zero when nothing finishes
                delay(1_000)
                repo.monitor.refreshSpeed()
            }
        }
    }

    private const val CREDENTIALS_TTL_MS = 60_000L
}
