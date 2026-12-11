package app.sterna.core.data.mail

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import java.util.concurrent.ConcurrentHashMap

/**
 * #2078 the account's mailbox list (the reader's tag chips, the label sheet, the drawer, the move picker) from ONE place:
 *
 *  - one shared flow per account ([SharingStarted.WhileSubscribed] for [KEEP_MS], replay 1), so the three subscribers of a reader
 *    page, the pager's neighbours and the drawer share one collection instead of running one each;
 *  - ROWS FIRST: the unread aggregate is started with an empty map, so the names, roles and the server's own unread counts emit after
 *    one indexed read, and the live counts follow when the aggregate has run (the "absent is not zero" rule of
 *    [MailRepository.observeMailboxes]: a folder missing from the map keeps the server's count);
 *  - ONE aggregate for the process, shared by every account and subscriber ([unreadAll] is subscribed once, however many collect).
 *
 * Generic over the row and the answer so a JVM test drives it with plain values.
 */
class MailboxDirectory<R, M>(
    private val scope: CoroutineScope,
    private val rows: (String) -> Flow<List<R>>,
    /** account id to (mailbox id to unread), the ONE aggregate of the process. */
    unreadAll: Flow<Map<String, Map<String, Int>>>,
    private val merge: (List<R>, Map<String, Int>) -> List<M>,
    /** Per account, before the first emission (#2076: the folder list refilled from the offline store). */
    private val seed: suspend (String) -> Unit = {},
) {
    private val unread = unreadAll.catch { if (it is kotlinx.coroutines.CancellationException) throw it; emit(emptyMap()) }.shareIn(scope, SharingStarted.WhileSubscribed(KEEP_MS, replayExpirationMillis = 0), replay = 1)
    private val perAccount = ConcurrentHashMap<String, Flow<List<M>>>()

    fun observe(accountId: String): Flow<List<M>> = perAccount.getOrPut(accountId) {
        combine(rows(accountId), unread.onStart { emit(emptyMap()) }) { r, all -> merge(r, all[accountId].orEmpty()) }
            // The seed reads the offline store; whatever it meets (a network seam failing included) never keeps the list from emitting.
            .onStart { try { seed(accountId) } catch (c: kotlinx.coroutines.CancellationException) { throw c } catch (_: Throwable) {} }
            .shareIn(scope, SharingStarted.WhileSubscribed(KEEP_MS, replayExpirationMillis = 0), replay = 1)
    }

    companion object {
        const val KEEP_MS = 60_000L
    }
}
