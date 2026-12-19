package app.sterna.core.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * #2064 step 8 (design B.3 "Emails, membership, threads, keywords"; v41): reads that used to need the server answer from
 * the phone.
 *
 * - [EmailKeywordEntity] `email_keywords`: every keyword of a message except `$seen` / `$flagged` (those stay columns for
 *   the list's covering index): `$answered`, `$forwarded`, `$draft`, the user's own tags. Derived from `emails.keywords`
 *   (written by every path that maps a server object, [EmailKeywords.encode]) in the same transaction as the row
 *   ([EmailDao.upsertAll]); a deleted row takes its keywords with it (trigger).
 * - [ThreadEntity] `threads`: a summary per conversation (members, unread, flagged, newest, participants), kept by SQLite
 *   triggers on `emails` in the transaction of EVERY write, including the one-column updates (mark read, star), so it can
 *   never disagree with the rows. Rebuildable from `emails` at any time ([THREADS_REBUILD_SQL]). The whole conversation is
 *   `SELECT * FROM emails WHERE accountId = ? AND threadId = ? ORDER BY sortKey` (index `accountId, threadId, sortKey`),
 *   with no `Thread/get`.
 * - [FetchQueueEntity] `fetch_queue`: what the user asked for while the link could not bring it: a message body
 *   ("Downloading when a connection allows") or an attachment ("Queued"); drained by the pending-ops job when a network is
 *   back, the bytes landing where an open reads them first.
 */
@Entity(
    tableName = "email_keywords",
    primaryKeys = ["accountId", "emailId", "keyword"],
    indices = [Index(value = ["accountId", "keyword", "emailId"])],
)
data class EmailKeywordEntity(val accountId: String, val emailId: String, val keyword: String)

@Entity(tableName = "threads", primaryKeys = ["accountId", "threadId"])
data class ThreadEntity(
    val accountId: String,
    val threadId: String,
    val messageCount: Int,
    val unreadCount: Int,
    val flaggedCount: Int,
    val latestSortKey: Long,
    val latestEmailId: String?,
    val hasAttachment: Boolean,
    /** The distinct sender addresses of the conversation, comma separated (SQLite group_concat). */
    val participants: String?,
)

@Entity(
    tableName = "fetch_queue",
    primaryKeys = ["accountId", "emailId", "partKey"],
    // #2078 (v42): the drain reads the queue by priority, then age.
    indices = [Index(value = ["priority", "createdMs"])],
)
data class FetchQueueEntity(
    val accountId: String,
    val emailId: String,
    /** "" for the message body ([KIND_BODY]); the part's blobId (else partId) for an attachment. */
    val partKey: String,
    val kind: String,
    val blobId: String?,
    val partId: String?,
    val name: String?,
    val type: String?,
    val size: Long,
    val createdMs: Long,
    val attempts: Int,
    val lastError: String?,
    /** #2078 (v42): what the user asked for goes first ([PRIORITY_OPEN] a message being opened, [PRIORITY_ATTACHMENT] an attachment tap); the bulk prefetch is [PRIORITY_BULK]. */
    @ColumnInfo(defaultValue = "0")
    val priority: Int = PRIORITY_BULK,
) {
    companion object {
        const val KIND_BODY = "BODY"
        const val KIND_ATTACHMENT = "ATTACHMENT"
        const val PRIORITY_BULK = 0
        const val PRIORITY_ATTACHMENT = 90
        const val PRIORITY_OPEN = 100
    }
}

/** #2078 the drain's order: the user's requests first, then oldest first. */
const val FETCH_QUEUE_ORDER = "priority DESC, createdMs ASC"

/** #2078 re-enqueueing a row never demotes it: its priority becomes the higher of the two. Its age and attempts stay. */
const val FETCH_QUEUE_RAISE_SQL = "UPDATE fetch_queue SET priority = MAX(priority, :priority) WHERE accountId = :accountId AND emailId = :emailId AND partKey = :partKey"

/** The v42 column and index on `fetch_queue` ([FetchQueueEntity.priority]). */
val FETCH_QUEUE_V42_SQL: List<String> = listOf(
    "ALTER TABLE fetch_queue ADD COLUMN priority INTEGER NOT NULL DEFAULT 0",
    "CREATE INDEX IF NOT EXISTS `index_fetch_queue_priority_createdMs` ON `fetch_queue` (`priority`, `createdMs`)",
)

/** The `emails.keywords` text: the keywords other than `$seen` / `$flagged`, sorted, space separated, with a space at each end. */
object EmailKeywords {
    private val COLUMNS = setOf("\$seen", "\$flagged")

    /** Null when [keywords] is null (a path that does not know the set: the stored set is left alone). */
    fun encode(keywords: Map<String, Boolean>?): String? {
        if (keywords == null) return null
        val k = keywords.filter { it.value && it.key !in COLUMNS && it.key.isNotBlank() && it.key.none(Char::isWhitespace) }.keys.sorted()
        return if (k.isEmpty()) "" else k.joinToString(" ", prefix = " ", postfix = " ")
    }

    fun decode(text: String?): List<String> = text?.split(' ')?.filter { it.isNotEmpty() }.orEmpty()

    /** [text] with [keyword] set to [value]. */
    fun with(text: String?, keyword: String, value: Boolean): String {
        val now = decode(text).toMutableSet()
        if (value) now += keyword else now -= keyword
        return encode(now.associateWith { true }) ?: ""
    }
}

private const val THREAD_SUMMARY_SELECT =
    "SELECT accountId, threadId, COUNT(*), SUM(CASE WHEN seen = 0 THEN 1 ELSE 0 END), SUM(CASE WHEN flagged <> 0 THEN 1 ELSE 0 END), " +
        "MAX(sortKey), (SELECT e2.id FROM emails e2 WHERE e2.accountId = emails.accountId AND e2.threadId = emails.threadId " +
        "ORDER BY e2.sortKey DESC, e2.id DESC LIMIT 1), MAX(hasAttachment), group_concat(DISTINCT fromEmail) FROM emails"

private const val THREAD_COLUMNS =
    "accountId, threadId, messageCount, unreadCount, flaggedCount, latestSortKey, latestEmailId, hasAttachment, participants"

/** One conversation's summary rewritten from its rows ([acc] and [thr] are trigger row references, e.g. `new.accountId`). */
private fun threadRecompute(acc: String, thr: String) =
    "DELETE FROM threads WHERE accountId = $acc AND threadId = $thr; " +
        "INSERT INTO threads ($THREAD_COLUMNS) $THREAD_SUMMARY_SELECT WHERE accountId = $acc AND threadId = $thr GROUP BY accountId, threadId;"

/** The triggers that keep `threads` and `email_keywords` in step with `emails` (created by the v41 step and on a fresh file). */
val LOCAL_READS_TRIGGERS_SQL: List<String> = listOf(
    "CREATE TRIGGER IF NOT EXISTS emails_threads_insert AFTER INSERT ON emails WHEN new.threadId IS NOT NULL BEGIN " +
        threadRecompute("new.accountId", "new.threadId") + " END",
    "CREATE TRIGGER IF NOT EXISTS emails_threads_update AFTER UPDATE OF threadId, seen, flagged, sortKey, hasAttachment, fromEmail ON emails BEGIN " +
        threadRecompute("old.accountId", "old.threadId") + " " + threadRecompute("new.accountId", "new.threadId") + " END",
    "CREATE TRIGGER IF NOT EXISTS emails_threads_delete AFTER DELETE ON emails BEGIN " +
        threadRecompute("old.accountId", "old.threadId") +
        " DELETE FROM email_keywords WHERE accountId = old.accountId AND emailId = old.id; END",
)

/** Every conversation summary rebuilt from `emails` (the v41 backfill; the integrity job's repair). */
val THREADS_REBUILD_SQL: List<String> = listOf(
    "DELETE FROM threads",
    "INSERT INTO threads ($THREAD_COLUMNS) $THREAD_SUMMARY_SELECT WHERE threadId IS NOT NULL GROUP BY accountId, threadId",
)

/** The v41 tables exactly as Room declares them ([EmailKeywordEntity], [ThreadEntity], [FetchQueueEntity]). */
val LOCAL_READS_CREATE_SQL: List<String> = listOf(
    "CREATE TABLE IF NOT EXISTS `email_keywords` (`accountId` TEXT NOT NULL, `emailId` TEXT NOT NULL, `keyword` TEXT NOT NULL, " +
        "PRIMARY KEY(`accountId`, `emailId`, `keyword`))",
    "CREATE INDEX IF NOT EXISTS `index_email_keywords_accountId_keyword_emailId` ON `email_keywords` (`accountId`, `keyword`, `emailId`)",
    "CREATE TABLE IF NOT EXISTS `threads` (`accountId` TEXT NOT NULL, `threadId` TEXT NOT NULL, `messageCount` INTEGER NOT NULL, " +
        "`unreadCount` INTEGER NOT NULL, `flaggedCount` INTEGER NOT NULL, `latestSortKey` INTEGER NOT NULL, `latestEmailId` TEXT, " +
        "`hasAttachment` INTEGER NOT NULL, `participants` TEXT, PRIMARY KEY(`accountId`, `threadId`))",
    "CREATE TABLE IF NOT EXISTS `fetch_queue` (`accountId` TEXT NOT NULL, `emailId` TEXT NOT NULL, `partKey` TEXT NOT NULL, " +
        "`kind` TEXT NOT NULL, `blobId` TEXT, `partId` TEXT, `name` TEXT, `type` TEXT, `size` INTEGER NOT NULL, `createdMs` INTEGER NOT NULL, " +
        "`attempts` INTEGER NOT NULL, `lastError` TEXT, PRIMARY KEY(`accountId`, `emailId`, `partKey`))",
)

/** The v41 column and index on `emails` ([EmailEntity.keywords], the conversation index). */
val EMAILS_V41_SQL: List<String> = listOf(
    "ALTER TABLE emails ADD COLUMN keywords TEXT",
    "CREATE INDEX IF NOT EXISTS `index_emails_accountId_threadId_sortKey` ON `emails` (`accountId`, `threadId`, `sortKey`)",
)

/** The v43 index on `emails` ([EmailEntity] `indices`, fifth): `seen` first, so the unread aggregates scan the unread rows only. */
val EMAILS_UNREAD_INDEX_SQL: List<String> = listOf(
    "CREATE INDEX IF NOT EXISTS `index_emails_seen_accountId_mailboxId_threadId_id` ON `emails` (`seen`, `accountId`, `mailboxId`, `threadId`, `id`)",
)

/** The v44 index on `emails` ([EmailEntity] `indices`, sixth): (accountId, id, mailboxId) answers "which mailbox is this message in" from the index alone. */
val EMAILS_EXTRA_SCOPES_INDEX_SQL: List<String> = listOf(
    "CREATE INDEX IF NOT EXISTS `index_emails_accountId_id_mailboxId` ON `emails` (`accountId`, `id`, `mailboxId`)",
)

@Dao
interface LocalReadsDao {
    /** The messages of one keyword, newest first ("Answered", a user tag), from the phone. */
    @Query(
        "SELECT e.* FROM email_keywords k JOIN emails e ON e.accountId = k.accountId AND e.id = k.emailId " +
            "WHERE k.accountId = :accountId AND k.keyword = :keyword ORDER BY e.sortKey DESC LIMIT :limit",
    )
    suspend fun withKeyword(accountId: String, keyword: String, limit: Int = 500): List<EmailEntity>

    @Query("SELECT keyword FROM email_keywords WHERE accountId = :accountId AND emailId = :emailId ORDER BY keyword")
    fun observeKeywords(accountId: String, emailId: String): Flow<List<String>>

    @Query("SELECT * FROM threads WHERE accountId = :accountId AND threadId = :threadId")
    suspend fun thread(accountId: String, threadId: String): ThreadEntity?

    /** The whole conversation from the phone, oldest first (no Thread/get). */
    @Query("SELECT * FROM emails WHERE accountId = :accountId AND threadId = :threadId ORDER BY sortKey ASC, id ASC")
    suspend fun threadMembers(accountId: String, threadId: String): List<EmailEntity>

    /** #2078 inserts a row, keeping the one already queued (its age and attempts); [raiseFetchPriority] then lifts its priority. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFetchIgnoring(row: FetchQueueEntity): Long

    @Query(FETCH_QUEUE_RAISE_SQL)
    suspend fun raiseFetchPriority(accountId: String, emailId: String, partKey: String, priority: Int)

    @Query("SELECT * FROM fetch_queue ORDER BY $FETCH_QUEUE_ORDER LIMIT :limit")
    suspend fun queuedFetches(limit: Int = 50): List<FetchQueueEntity>

    @Query("SELECT * FROM fetch_queue WHERE accountId = :accountId AND emailId = :emailId")
    fun observeQueued(accountId: String, emailId: String): Flow<List<FetchQueueEntity>>

    @Query("SELECT COUNT(*) FROM fetch_queue")
    fun observeQueueDepth(): Flow<Int>

    /** #2077 the whole persisted queue, oldest first, for the Sync page (capped: the page lists the head, the depth counts all). */
    @Query("SELECT * FROM fetch_queue ORDER BY $FETCH_QUEUE_ORDER LIMIT :limit")
    fun observeQueue(limit: Int = 200): Flow<List<FetchQueueEntity>>

    @Query("DELETE FROM fetch_queue WHERE accountId = :accountId AND emailId = :emailId AND partKey = :partKey")
    suspend fun fetched(accountId: String, emailId: String, partKey: String)

    @Query("UPDATE fetch_queue SET attempts = attempts + 1, lastError = :error WHERE accountId = :accountId AND emailId = :emailId AND partKey = :partKey")
    suspend fun fetchFailed(accountId: String, emailId: String, partKey: String, error: String?)

    @Query("DELETE FROM fetch_queue WHERE accountId = :accountId")
    suspend fun dropAccount(accountId: String)
}

/**
 * #2078 queue a fetch: a row already queued keeps its age and its attempts and only ever gains priority (the old `@Upsert` reset
 * both and moved a re-asked row to the tail, behind the bulk prefetch).
 */
suspend fun LocalReadsDao.enqueueFetch(row: FetchQueueEntity) {
    if (insertFetchIgnoring(row) == -1L) raiseFetchPriority(row.accountId, row.emailId, row.partKey, row.priority)
}
