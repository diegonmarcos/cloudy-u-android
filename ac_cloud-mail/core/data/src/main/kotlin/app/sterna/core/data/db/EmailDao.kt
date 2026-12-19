package app.sterna.core.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import app.sterna.core.data.getOrElseUnlessCancelled
import app.sterna.core.data.mail.evictableCachedIds
import app.sterna.core.data.mail.reconcileEvictions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/**
 * Hides messages snoozed into the future — the list's own predicate
 */
const val NOT_SNOOZED_EMAILS_SQL: String =
    "NOT EXISTS (SELECT 1 FROM snoozed WHERE snoozed.emailId = emails.id " +
        "AND snoozed.accountId = emails.accountId AND snoozed.until > " +
        "(CAST(strftime('%s','now') AS INTEGER) * 1000))"

/**
 * Which cached rows the per-sender screen speaks for — the one clause behind both
 */
const val SENDER_VOLUME_SCOPE_SQL: String =
    "accountId = :accountId AND fromEmail IS NOT NULL AND fromEmail != '' " +
        "AND mailboxId IN (SELECT id FROM mailboxes WHERE accountId = :accountId " +
        "AND (role IS NULL OR LOWER(role) NOT IN ('sent','drafts','trash','junk','spam'))) " +
        "AND " + NOT_SNOOZED_EMAILS_SQL

/**
 * Cached mail per sender, grouped on `LOWER(fromEmail)`: the address is authoritative, the display
 */
const val SENDER_VOLUMES_SQL: String =
    "SELECT fromEmail AS email, fromName AS name, COUNT(*) AS total, " +
        "SUM(CASE WHEN seen = 0 THEN 1 ELSE 0 END) AS unread, MAX(sortKey) AS latest " +
        "FROM emails WHERE " + SENDER_VOLUME_SCOPE_SQL +
        " GROUP BY LOWER(fromEmail) ORDER BY total DESC, latest DESC"

/** The ids behind one line of [SENDER_VOLUMES_SQL] — same rows, same clause text. */
const val SENDER_MESSAGE_IDS_SQL: String =
    "SELECT id FROM emails WHERE " + SENDER_VOLUME_SCOPE_SQL + " AND LOWER(fromEmail) = LOWER(:email)"

@Dao
interface EmailDao {

    /** Offline window: ids of an account's messages received at or after [cutoff] (epoch millis). */
    @Query("SELECT DISTINCT id FROM emails WHERE accountId = :accountId AND sortKey >= :cutoff")
    suspend fun idsSince(accountId: String, cutoff: Long): List<String>

    /** Background full sync (#1768): the oldest receive time cached in one folder, null when it holds nothing. */
    @Query("SELECT MIN(sortKey) FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId")
    suspend fun oldestSortKey(accountId: String, mailboxId: String): Long?

    /**
     * #1869 ids whose body is stored with NO inline image yet while the body names at least one Content-ID part (a
     * non-null `cid` is serialised as `"cid":"`), inside the window, newest first. The caller still checks the parts.
     */
    @Query(
        "SELECT e.id FROM emails e WHERE e.accountId = :accountId AND e.sortKey >= :cutoff " +
            "AND EXISTS (SELECT 1 FROM email_bodies b WHERE b.accountId = e.accountId AND b.id = e.id " +
            "AND b.inlineImagesJson = '{}' AND b.bodyJson LIKE '%\"cid\":\"%') " +
            "GROUP BY e.id ORDER BY MAX(e.sortKey) DESC, e.id DESC LIMIT :limit OFFSET :offset",
    )
    suspend fun idsMissingInlineImages(accountId: String, cutoff: Long, limit: Int, offset: Int): List<String>

    /** Background full sync (#1768): ids with attachments whose body is stored, inside the window, newest first. */
    @Query(
        "SELECT e.id FROM emails e WHERE e.accountId = :accountId AND e.hasAttachment = 1 AND e.sortKey >= :cutoff " +
            "AND EXISTS (SELECT 1 FROM email_bodies b WHERE b.accountId = e.accountId AND b.id = e.id) " +
            "ORDER BY e.sortKey DESC, e.id DESC LIMIT :limit OFFSET :offset",
    )
    suspend fun idsWithAttachmentAndBody(accountId: String, cutoff: Long, limit: Int, offset: Int): List<String>

    /** Offline window: ids of an account's messages received before [cutoff]. */
    @Query("SELECT DISTINCT id FROM emails WHERE accountId = :accountId AND sortKey < :cutoff")
    suspend fun idsBefore(accountId: String, cutoff: Long): List<String>

    /**
     * Paged source for the list; the query is built dynamically (MailRepository.pagingQuery)
     * because the ORDER BY and mailbox-id set vary per view.
     */
    @RawQuery(observedEntities = [EmailEntity::class, SnoozedEntity::class, EmailMailboxEntity::class])
    fun pagingSource(query: SupportSQLiteQuery): PagingSource<Int, EmailEntity>

    /** Paged source for the conversation (collapsed-thread) list, built dynamically by
     *  MailRepository.conversationQuery. */
    @RawQuery(observedEntities = [EmailEntity::class, SnoozedEntity::class, EmailMailboxEntity::class])
    fun conversationPagingSource(query: SupportSQLiteQuery): PagingSource<Int, ConversationRow>


    /** One live count of a list's rows, built by MailRepository.listCountSql from the list's own WHERE. */
    @RawQuery(observedEntities = [EmailEntity::class, SnoozedEntity::class, EmailMailboxEntity::class])
    fun observeCount(query: SupportSQLiteQuery): Flow<Int>

    /**
     * One-shot bounded read of the latest messages across every account's inbox, for the widget
     */
    @RawQuery
    suspend fun recentUnified(query: SupportSQLiteQuery): List<RecentEmailRow>

    /**
     * [recentUnified] as a Flow (#112). Both entities in [observedEntities]: the shared predicate
     */
    @RawQuery(observedEntities = [EmailEntity::class, SnoozedEntity::class])
    fun observeRecentUnified(query: SupportSQLiteQuery): Flow<List<RecentEmailRow>>

    /** Distinct recent senders matching [q] (for recipient autocomplete). */
    @Query(
        "SELECT fromEmail AS email, fromName AS name FROM emails " +
            "WHERE fromEmail IS NOT NULL AND fromEmail != '' " +
            "AND (fromEmail LIKE '%' || :q || '%' OR fromName LIKE '%' || :q || '%') " +
            "GROUP BY LOWER(fromEmail) ORDER BY MAX(sortKey) DESC LIMIT :limit",
    )
    suspend fun suggestSenders(q: String, limit: Int): List<ContactRow>

    /**
     * Cached mail per sender ([SENDER_VOLUMES_SQL]). `suspend`, not a `Flow`: Room invalidates on
     * every write to `emails`, so a reactive version would replay a full table scan per sync page.
     */
    @Query(SENDER_VOLUMES_SQL)
    suspend fun senderVolumes(accountId: String): List<SenderVolumeRow>

    /** The ids of one sender's counted messages ([SENDER_MESSAGE_IDS_SQL]). */
    @Query(SENDER_MESSAGE_IDS_SQL)
    suspend fun senderMessageIds(accountId: String, email: String): List<String>

    // The four per-folder reads below are scoped by accountId as well as mailboxId: servers
    // (e.g. Stalwart) number mailboxes per account, so two accounts' inboxes can share an id

    /** The newest [limit] ids in one folder — the bound is the statement's, not the caller's. */
    @Query(
        "SELECT id FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId " +
            "ORDER BY sortKey DESC, id DESC LIMIT :limit",
    )
    suspend fun newestIds(accountId: String, mailboxId: String, limit: Int): List<String>

    /** Body prefetch (#1763): the newest ids of one folder received at or after [cutoff] whose body is NOT
     *  cached yet, newest first. The bound is the statement's. */
    @Query(
        "SELECT e.id FROM emails e WHERE e.accountId = :accountId AND e.mailboxId = :mailboxId " +
            "AND e.sortKey >= :cutoff AND NOT EXISTS " +
            "(SELECT 1 FROM email_bodies b WHERE b.accountId = e.accountId AND b.id = e.id) " +
            "ORDER BY e.sortKey DESC, e.id DESC LIMIT :limit",
    )
    suspend fun newestWithoutBody(accountId: String, mailboxId: String, cutoff: Long, limit: Int): List<String>

    /** The receive time a cached row sorts by, for locating its neighbours. */
    @Query("SELECT sortKey FROM emails WHERE accountId = :accountId AND id = :id LIMIT 1")
    suspend fun sortKeyOf(accountId: String, id: String): Long?

    /** The [limit] rows just OLDER than [sortKey] in a folder, nearest first. */
    @Query(
        "SELECT id FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId AND sortKey < :sortKey " +
            "ORDER BY sortKey DESC, id DESC LIMIT :limit",
    )
    suspend fun olderIds(accountId: String, mailboxId: String, sortKey: Long, limit: Int): List<String>

    /** The [limit] rows just NEWER than [sortKey] in a folder, nearest first. */
    @Query(
        "SELECT id FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId AND sortKey > :sortKey " +
            "ORDER BY sortKey ASC, id ASC LIMIT :limit",
    )
    suspend fun newerIds(accountId: String, mailboxId: String, sortKey: Long, limit: Int): List<String>

    /**
     * The account-qualified keys of a folder's unread messages, newest first, at most [limit].
     */
    @Query(
        "SELECT accountId, id FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId " +
            "AND seen = 0 ORDER BY sortKey DESC, id DESC LIMIT :limit",
    )
    suspend fun unreadKeys(accountId: String, mailboxId: String, limit: Int): List<EmailKeyRow>

    /** #2076 every mailbox id the account's cached rows sit in: the last-resort source of a folder list that Room lost. */
    @Query("SELECT DISTINCT mailboxId FROM emails WHERE accountId = :accountId")
    suspend fun distinctMailboxIds(accountId: String): List<String>

    /**
     * A folder's rows received at or after [since], newest first, at most [limit] — the candidates
     */
    @Query(
        "SELECT * FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId " +
            "AND (sortKey >= :since OR sortKey = 0) ORDER BY sortKey DESC, id DESC LIMIT :limit",
    )
    suspend fun receivedSince(accountId: String, mailboxId: String, since: Long, limit: Int): List<EmailEntity>

    /**
     * The ids [receivedSince] selects from, without its row cap — what a notification pass writes
     */
    @Query(
        "SELECT id FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId " +
            "AND (sortKey >= :since OR sortKey = 0)",
    )
    suspend fun idsReceivedSince(accountId: String, mailboxId: String, since: Long): List<String>

    // The id-keyed reads/writes below are scoped by accountId as well: with the composite
    // (accountId, id) key (#31) an email id is not unique across accounts, and an unscoped
    // UPDATE/DELETE would hit a same-server sibling account's row.

    /** The cached mailbox an email lives in (used to advance that mailbox's sync cursor). */
    @Query("SELECT mailboxId FROM emails WHERE accountId = :accountId AND id = :id LIMIT 1")
    suspend fun mailboxOf(accountId: String, id: String): String?

    /**
     * The opening lines this account already holds for [ids] under the numbering [uidValidity] — id
     */
    @Query(
        "SELECT id, preview FROM emails WHERE accountId = :accountId AND id IN (:ids) " +
            "AND uidValidity IS :uidValidity AND preview IS NOT NULL",
    )
    suspend fun cachedPreviews(accountId: String, ids: List<String>, uidValidity: Long?): List<CachedPreview>

    @Query("SELECT seen FROM emails WHERE accountId = :accountId AND id = :id LIMIT 1")
    suspend fun seenOf(accountId: String, id: String): Boolean?

    /** Rows cached before the auth index existed (or before their preview arrived): the next batch to index. */
    @Query("SELECT accountId, id, subject, preview FROM emails WHERE authClass IS NULL AND preview IS NOT NULL LIMIT :limit")
    suspend fun unclassifiedAuth(limit: Int): List<AuthIndexRow>

    @Query("UPDATE emails SET authClass = :authClass WHERE accountId = :accountId AND id = :id")
    suspend fun setAuthClass(accountId: String, id: String, authClass: Int)

    /** All cached messages from one sender (lower-cased address) in [mailboxIds], newest first: the members of a sender group. */
    @Query(
        "SELECT * FROM emails WHERE accountId = :accountId AND (mailboxId IN (:mailboxIds) OR EXISTS (SELECT 1 FROM email_mailboxes m " +
            "WHERE m.accountId = emails.accountId AND m.emailId = emails.id AND m.mailboxId IN (:mailboxIds))) " +
            "AND LOWER(TRIM(fromEmail)) = :sender ORDER BY sortKey DESC",
    )
    fun cachedSenderEmails(accountId: String, mailboxIds: List<String>, sender: String): Flow<List<EmailEntity>>

    /** Rows cached before the domain index existed: the next batch to index ([app.sterna.core.data.mail.SenderDomain]). */
    @Query("SELECT accountId, id, fromEmail FROM emails WHERE fromDomain IS NULL LIMIT :limit")
    suspend fun unindexedDomains(limit: Int): List<DomainIndexRow>

    /** One batch of the domain backfill, in one transaction. */
    @Update(entity = EmailEntity::class)
    suspend fun setFromDomains(rows: List<FromDomainUpdate>)

    /** All cached messages from one sender DOMAIN ("" = no usable address) in [mailboxIds], newest first: a domain group. */
    @Query(
        "SELECT * FROM emails WHERE accountId = :accountId AND (mailboxId IN (:mailboxIds) OR EXISTS (SELECT 1 FROM email_mailboxes m " +
            "WHERE m.accountId = emails.accountId AND m.emailId = emails.id AND m.mailboxId IN (:mailboxIds))) " +
            "AND fromDomain = :domain ORDER BY sortKey DESC",
    )
    fun cachedDomainEmails(accountId: String, mailboxIds: List<String>, domain: String): Flow<List<EmailEntity>>

    @Upsert
    suspend fun upsertRows(emails: List<EmailEntity>)

    /**
     * Writes the rows. A row written here comes from a path that does not know the message's other mailboxes (a local move, the
     * Kotlin window sync), so its set of extra memberships ([EmailMailboxEntity]) is cleared; the core's projection writes it
     * again AFTER this ([applyDelta]'s memberships, [replaceMemberships]).
     */
    @Transaction
    suspend fun upsertAll(emails: List<EmailEntity>) {
        emails.groupBy { it.accountId }.forEach { (account, rows) ->
            // Only a row that changes mailbox loses its set (a local move, the window sync filing it elsewhere); a rewrite in place
            // (the domain / auth / preview backfills) keeps it, or the label would lose the message until the next online pass.
            val before = rows.map { it.id }.chunked(500).flatMap { mailboxesOf(account, it) }.associate { it.id to it.mailboxId }
            rows.filter { before[it.id] != null && before[it.id] != it.mailboxId }.map { it.id }
                .chunked(500).forEach { clearMemberships(account, it) }
        }
        upsertRows(emails)
        // #2064 step 8: the keyword index follows every row written with a known keyword set, in this transaction.
        emails.filter { it.keywords != null }.groupBy { it.accountId }.forEach { (account, rows) ->
            rows.map { it.id }.chunked(500).forEach { clearKeywords(account, it) }
            val keywords = rows.flatMap { r -> EmailKeywords.decode(r.keywords).map { EmailKeywordEntity(account, r.id, it) } }
            if (keywords.isNotEmpty()) insertKeywords(keywords)
        }
    }

    @Query("DELETE FROM email_keywords WHERE accountId = :accountId AND emailId IN (:ids)")
    suspend fun clearKeywords(accountId: String, ids: List<String>)

    @Upsert
    suspend fun insertKeywords(rows: List<EmailKeywordEntity>)

    @Query("SELECT id, mailboxId FROM emails WHERE accountId = :accountId AND id IN (:ids)")
    suspend fun mailboxesOf(accountId: String, ids: List<String>): List<EmailFiledRow>

    /** #1869 step 9: one message's mailbox set as the core's feed mirrored it, local only (the reader's label surface). */
    @Query("SELECT mailboxId FROM email_mailboxes WHERE accountId = :accountId AND emailId = :emailId")
    suspend fun membershipsOf(accountId: String, emailId: String): List<String>

    @Query("DELETE FROM email_mailboxes WHERE accountId = :accountId AND emailId IN (:ids)")
    suspend fun clearMemberships(accountId: String, ids: List<String>)

    /** The folders that hold messages filed under ANOTHER mailbox (#1837), live: the list queries add the membership term for these only. #2203: the join is pinned to the v44 covering index (accountId, id, mailboxId): the planner prefers the unique primary key plus a read of the wide row. */
    @Query(
        "SELECT DISTINCT m.accountId AS accountId, m.mailboxId AS mailboxId FROM email_mailboxes m " +
            "JOIN emails e INDEXED BY index_emails_accountId_id_mailboxId ON e.accountId = m.accountId AND e.id = m.emailId WHERE m.mailboxId <> e.mailboxId",
    )
    fun observeExtraScopes(): Flow<List<MailboxScopeRow>>

    @Upsert
    suspend fun upsertMemberships(rows: List<EmailMailboxEntity>)

    /** The messages [mailboxId] holds through the membership table (ids of cached rows only). */
    @Query(
        "SELECT m.emailId FROM email_mailboxes m JOIN emails e ON e.accountId = m.accountId AND e.id = m.emailId " +
            "WHERE m.accountId = :accountId AND m.mailboxId = :mailboxId",
    )
    suspend fun membershipIdsForMailbox(accountId: String, mailboxId: String): List<String>

    /** Each message's whole set of mailboxes replaced by [memberships] (message id -> mailbox ids), in the caller's transaction. */
    @Transaction
    suspend fun replaceMemberships(accountId: String, memberships: Map<String, Set<String>>) {
        memberships.keys.chunked(500).forEach { clearMemberships(accountId, it) }
        val rows = memberships.flatMap { (id, boxes) -> boxes.map { EmailMailboxEntity(accountId, id, it) } }
        if (rows.isNotEmpty()) upsertMemberships(rows)
    }

    /** #2064 step 3: the projection cursor of ([accountId], [mailboxId]) (design B.3 `projection_cursor`). */
    @Query("SELECT seq FROM projection_cursor WHERE accountId = :accountId AND mailboxId = :mailboxId")
    suspend fun projectionCursorSeq(accountId: String, mailboxId: String): Long?

    @Query("SELECT lastId FROM projection_cursor WHERE accountId = :accountId AND mailboxId = :mailboxId")
    suspend fun projectionCursorLastId(accountId: String, mailboxId: String): String?

    @Query("INSERT OR REPLACE INTO projection_cursor (accountId, mailboxId, seq, lastId) VALUES (:accountId, :mailboxId, :seq, :lastId)")
    suspend fun saveProjectionCursor(accountId: String, mailboxId: String, seq: Long, lastId: String)

    @Query("DELETE FROM projection_cursor WHERE accountId = :accountId")
    suspend fun dropProjectionCursors(accountId: String)

    /**
     * #2064 step 3: [applyProjection] AND the cursor the page ends at, in ONE transaction, so the cursor can never be
     * ahead of the rows (a crash between the two used to be survivable only because the feed is idempotent).
     */
    @Transaction
    suspend fun applyProjectionAt(
        accountId: String,
        mailboxId: String,
        deleteIds: List<String>,
        upserts: List<EmailEntity>,
        memberships: Map<String, Set<String>>,
        seq: Long,
        lastId: String,
    ) {
        applyProjection(accountId, deleteIds, upserts, memberships)
        saveProjectionCursor(accountId, mailboxId, seq, lastId)
    }

    /** The core's projection of one feed page as ONE transaction: [applyDelta] plus the memberships of the rows it wrote. */
    @Transaction
    suspend fun applyProjection(accountId: String, deleteIds: List<String>, upserts: List<EmailEntity>, memberships: Map<String, Set<String>>) {
        deleteIds.chunked(500).forEach { clearMemberships(accountId, it) }
        applyDelta(accountId, deleteIds, upserts)
        replaceMemberships(accountId, memberships)
        deleteOrphanMemberships(accountId)
    }

    /**
     * Prune a mailbox's cached page down to [keepIds] — window eviction, not removal: the messages
     */
    @Query("DELETE FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId AND id NOT IN (:keepIds)")
    suspend fun deleteNotIn(accountId: String, mailboxId: String, keepIds: List<String>)

    /**
     * #1837: the memberships ([EmailMailboxEntity]) of messages that no longer have a row in `emails` (a delete path that does not
     * know the table: user delete, window eviction, a prune). Swept after every core projection (which is also where they are written): per account with each page, over every account after each core pass.
     */
    @Query(
        "DELETE FROM email_mailboxes WHERE accountId = :accountId " +
            "AND emailId NOT IN (SELECT id FROM emails WHERE accountId = :accountId)",
    )
    suspend fun deleteOrphanMemberships(accountId: String)

    /** [deleteOrphanMemberships] over every account: what a removed account, a cache clear or a prune left behind (those delete paths do not know this table). */
    @Query(
        "DELETE FROM email_mailboxes WHERE NOT EXISTS " +
            "(SELECT 1 FROM emails e WHERE e.accountId = email_mailboxes.accountId AND e.id = email_mailboxes.emailId)",
    )
    suspend fun deleteAllOrphanMemberships()

    /**
     * Like [deleteNotIn] but never touches [spareIds] — ids just mutated locally, protected until
     * the server reflects the change, so a stale re-query page cannot clobber an optimistic Undo.
     */
    @Query(
        "DELETE FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId " +
            "AND id NOT IN (:keepIds) AND id NOT IN (:spareIds)",
    )
    suspend fun deleteNotInSparing(accountId: String, mailboxId: String, keepIds: List<String>, spareIds: List<String>)

    /**
     * Evict [ids] from the display cache and leave their index rows alone — [deleteNotIn]'s by-id
     */
    suspend fun evictFromCacheKeepingIndex(accountId: String, ids: List<String>) {
        if (ids.isEmpty()) return
        deleteRowsByIds(accountId, ids)
    }

    /** #2064 step 8: the account's starred messages, newest first (the offline Starred view). */
    @Query("SELECT * FROM emails WHERE accountId = :accountId AND flagged = 1 ORDER BY sortKey DESC LIMIT :limit")
    suspend fun flaggedRows(accountId: String, limit: Int): List<EmailEntity>

    @Query("UPDATE emails SET seen = :seen WHERE accountId = :accountId AND id = :id")
    suspend fun setSeen(accountId: String, id: String, seen: Boolean)

    @Query("UPDATE emails SET flagged = :flagged WHERE accountId = :accountId AND id = :id")
    suspend fun setFlagged(accountId: String, id: String, flagged: Boolean)

    /**
     * Take one message out of this place: cached row and search-index row dropped together in one
     */
    suspend fun deleteById(accountId: String, id: String) {
        try {
            deleteRowAndIndexById(accountId, id)
        } catch (e: CancellationException) {
            throw e // the caller went away: commit neither half, let the next attempt do both
        } catch (e: Exception) {
            android.util.Log.w("MailSync", "deleting $id with its index row failed", e)
            deleteRowById(accountId, id)
            runCatching { unindexById(accountId, id) }.getOrElseUnlessCancelled {
                android.util.Log.w("MailSync", "un-index of $id failed; its cached row is gone anyway", it)
            }
        }
    }

    /** #1752: one incremental sync's writes as ONE transaction: the rows the server reported gone from this folder
     *  and the rows it reported new or changed land together or not at all. The fetch happens BEFORE this. */
    @Transaction
    suspend fun applyDelta(accountId: String, deleteIds: List<String>, upserts: List<EmailEntity>) {
        deleteIds.chunked(500).forEach { deleteRowsAndIndexByIds(accountId, it) }
        if (upserts.isNotEmpty()) upsertAll(upserts)
    }

    /** [deleteById]'s two halves as one all-or-nothing statement pair — see its comment for why
     *  nothing is caught in here. */
    @Transaction
    suspend fun deleteRowAndIndexById(accountId: String, id: String) {
        deleteRowById(accountId, id)
        unindexById(accountId, id)
    }

    /**
     * [deleteById] for several ids of one account. Prefer it to a loop of [deleteById]: `email_fts`
     * is FTS4 with a `notindexed` `emailId`, so every un-index scans the whole index.
     */
    suspend fun deleteByIds(accountId: String, ids: List<String>) {
        if (ids.isEmpty()) return
        try {
            deleteRowsAndIndexByIds(accountId, ids)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("MailSync", "deleting ${ids.size} ids with their index rows failed", e)
            deleteRowsByIds(accountId, ids)
            runCatching { unindexByIds(accountId, ids) }.getOrElseUnlessCancelled {
                android.util.Log.w("MailSync", "un-index of ${ids.size} ids failed; cached rows gone anyway", it)
            }
        }
    }

    /** [deleteByIds]' two halves as one all-or-nothing statement pair — see [deleteById]. */
    @Transaction
    suspend fun deleteRowsAndIndexByIds(accountId: String, ids: List<String>) {
        deleteRowsByIds(accountId, ids)
        unindexByIds(accountId, ids)
    }

    // The two halves of [deleteRowAndIndexById] / [deleteRowsAndIndexByIds] — and, for the cache
    // half alone, [evictFromCacheKeepingIndex]. Call those, not these.
    @Query("DELETE FROM emails WHERE accountId = :accountId AND id = :id")
    suspend fun deleteRowById(accountId: String, id: String)

    @Query("DELETE FROM emails WHERE accountId = :accountId AND id IN (:ids)")
    suspend fun deleteRowsByIds(accountId: String, ids: List<String>)

    @Query("DELETE FROM email_fts WHERE accountId = :accountId AND emailId = :id")
    suspend fun unindexById(accountId: String, id: String)

    @Query("DELETE FROM email_fts WHERE accountId = :accountId AND emailId IN (:ids)")
    suspend fun unindexByIds(accountId: String, ids: List<String>)

    /** Cached message count for one account's mailbox (end-of-pagination check). */
    @Query("SELECT COUNT(*) FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId")
    suspend fun countForMailbox(accountId: String, mailboxId: String): Int

    /**
     * Oldest cached row that is its thread's newest within the mailbox (anchor for the next older
     * (#2203: ONE grouped pass over the mailbox's rows, not a correlated MAX per row, which was quadratic and ran 750 s over a 1.9 GB store;
     * the bare `id` is the row holding the group's MAX(sortKey)).
     */
    @Query(
        "SELECT id FROM (SELECT id, MAX(sortKey) AS sk FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId " +
            "GROUP BY COALESCE(threadId, id)) ORDER BY sk ASC LIMIT 1",
    )
    suspend fun oldestRepresentativeEmailId(accountId: String, mailboxId: String): String?

    /** Cached thread-representative row count for the mailbox (the collapsed list's length): one row per thread, one grouped pass (#2203). */
    @Query(
        "SELECT COUNT(*) FROM (SELECT 1 FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId " +
            "GROUP BY COALESCE(threadId, id))",
    )
    suspend fun representativeCountForMailbox(accountId: String, mailboxId: String): Int

    /** All cached ids in one account's mailbox, for cache eviction. NOT what "Select all" reads:
     *  the list on screen is filtered, and an unfiltered read of the folder is #126 — see
     *  [keysForSelection]. */
    @Query("SELECT id FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId")
    suspend fun idsForMailbox(accountId: String, mailboxId: String): List<String>

    /** The (account, id) keys "Select all" may take, built by MailRepository.selectionIdsQuery
     *  from the same WHERE clause the flat list pages with. */
    @RawQuery
    suspend fun keysForSelection(query: SupportSQLiteQuery): List<EmailKeyRow>

    /** Cached rows by id across accounts (unified-view selections; callers disambiguate
     *  by the returned rows' accountId). */
    @Query("SELECT * FROM emails WHERE id IN (:ids)")
    suspend fun emailsByIds(ids: List<String>): List<EmailEntity>

    /** Cached rows by id within one account (bulk actions running under its credentials). */
    @Query("SELECT * FROM emails WHERE accountId = :accountId AND id IN (:ids)")
    suspend fun emailsByIds(accountId: String, ids: List<String>): List<EmailEntity>

    /**
     * The IMAP numbering each of [ids] was read under, for a caller that freezes it and opposes it
     */
    @Query("SELECT id, uidValidity FROM emails WHERE accountId = :accountId AND id IN (:ids)")
    suspend fun numberingOfRows(accountId: String, ids: List<String>): List<RowNumbering>

    /** One account's cached members of the given threads filed under [mailboxId] (#50).
     *  Thread-less rows (NULL threadId) never match. */
    @Query("SELECT * FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId AND threadId IN (:threadIds)")
    suspend fun threadMembersInMailbox(accountId: String, mailboxId: String, threadIds: List<String>): List<EmailEntity>

    /**
     * All cached messages of one thread, newest first, scoped to one account and [mailboxIds] (the
     */
    @Query(
        "SELECT * FROM emails WHERE accountId = :accountId AND (mailboxId IN (:mailboxIds) OR EXISTS (SELECT 1 FROM email_mailboxes m " +
            "WHERE m.accountId = emails.accountId AND m.emailId = emails.id AND m.mailboxId IN (:mailboxIds))) " +
            "AND COALESCE(threadId, id) = :threadKey ORDER BY sortKey DESC",
    )
    fun cachedThreadEmails(accountId: String, mailboxIds: List<String>, threadKey: String): Flow<List<EmailEntity>>

    /**
     * Per-folder count of unread THREADS (the conversation-mode drawer badge). Mirrors the
     *
     * #2078 it reads only the UNREAD rows (the `index_emails_unread` index covers them): a conversation is unread when one of its
     * not-snoozed rows is, which is what `GROUP BY ..., tk HAVING MIN(seen) = 0` over every row computed;
     * `UnreadAggregate2078SqlTest` holds the two equal on a fixture. The flat count below reads the unread rows only as well.
     */
    @Query(
        "SELECT accountId, mailboxId, COUNT(DISTINCT COALESCE(threadId, id)) AS count FROM (" +
            "SELECT accountId, id, mailboxId, threadId FROM emails WHERE seen = 0 UNION ALL " +
            "SELECT e.accountId, e.id, m.mailboxId, e.threadId FROM email_mailboxes m " +
            "JOIN emails e ON e.accountId = m.accountId AND e.id = m.emailId WHERE e.seen = 0 AND m.mailboxId <> e.mailboxId) emails " +
            "WHERE NOT EXISTS (SELECT 1 FROM snoozed WHERE snoozed.emailId = emails.id " +
            "AND snoozed.accountId = emails.accountId AND snoozed.until > " +
            "(CAST(strftime('%s','now') AS INTEGER) * 1000)) " +
            "GROUP BY accountId, mailboxId",
    )
    fun observeThreadUnreadCounts(): Flow<List<MailboxUnread>>

    /**
     * Per-folder count of unread MESSAGES (the flat-mode drawer badge), with the flat list's
     * not-snoozed filter. Reactive, as [observeThreadUnreadCounts].
     */
    @Query(
        "SELECT accountId, mailboxId, COUNT(*) AS count FROM (SELECT accountId, id, mailboxId, threadId FROM emails WHERE seen = 0 UNION ALL " +
            "SELECT e.accountId, e.id, m.mailboxId, e.threadId FROM email_mailboxes m " +
            "JOIN emails e ON e.accountId = m.accountId AND e.id = m.emailId WHERE e.seen = 0 AND m.mailboxId <> e.mailboxId) emails " +
            "WHERE NOT EXISTS (SELECT 1 FROM snoozed WHERE snoozed.emailId = emails.id " +
            "AND snoozed.accountId = emails.accountId AND snoozed.until > " +
            "(CAST(strftime('%s','now') AS INTEGER) * 1000)) " +
            "GROUP BY accountId, mailboxId",
    )
    fun observeMessageUnreadCounts(): Flow<List<MailboxUnread>>

    /** Cached-message count per account, for the storage usage breakdown. */
    @Query("SELECT accountId, COUNT(*) AS messageCount FROM emails GROUP BY accountId")
    suspend fun countsByAccount(): List<AccountMessageCount>

    /**
     * What the Home page (#501) says about each account beyond the drawer's own numbers, from ONE
     * aggregate over the cache: starred, with-attachment, dated since [sinceMillis], and the oldest
     * dated message. `sortKey` 0 is "no parseable date" (EmailMapper.epochMillis), so it neither
     * counts as recent nor as the oldest. An account with no cached mail has no row at all.
     */
    @Query(
        "SELECT accountId, " +
            "SUM(CASE WHEN flagged = 1 THEN 1 ELSE 0 END) AS starred, " +
            "SUM(CASE WHEN hasAttachment = 1 THEN 1 ELSE 0 END) AS withAttachments, " +
            "SUM(CASE WHEN sortKey > 0 AND sortKey >= :sinceMillis THEN 1 ELSE 0 END) AS recent, " +
            "MIN(CASE WHEN sortKey > 0 THEN sortKey END) AS oldest " +
            "FROM emails GROUP BY accountId",
    )
    suspend fun homeCountsByAccount(sinceMillis: Long): List<AccountHomeCounts>

    @Query("SELECT COUNT(*) FROM emails WHERE accountId = :accountId")
    suspend fun countForAccount(accountId: String): Int

    @Query("DELETE FROM emails")
    suspend fun deleteAll()

    @Query("DELETE FROM emails WHERE accountId = :accountId")
    suspend fun deleteForAccount(accountId: String)

    /**
     * Age (and id) of every cached row in one account's mailbox — the input the retention prune
     */
    @Query("SELECT id, sortKey FROM emails WHERE accountId = :accountId AND mailboxId = :mailboxId")
    suspend fun retentionRows(accountId: String, mailboxId: String): List<EmailRetentionRow>

    /**
     * Replace one account's cached contents of a mailbox with a fresh snapshot. [spareIds] survive
     */
    @Transaction
    suspend fun replaceMailbox(
        accountId: String,
        mailboxId: String,
        emails: List<EmailEntity>,
        spareIds: List<String> = emptyList(),
    ) {
        upsertAll(emails)
        reconcileMailboxRows(accountId, mailboxId, emails.mapTo(HashSet()) { it.id }, spareIds, evictableIds = null)
    }

    /**
     * The second half of [replaceMailbox] alone: hold nothing beyond [keepIds] (and [spareIds])
     */
    @Transaction
    suspend fun reconcileMailbox(
        accountId: String,
        mailboxId: String,
        keepIds: Set<String>,
        spareIds: List<String> = emptyList(),
        evictableIds: Set<String>?,
    ) {
        reconcileMailboxRows(accountId, mailboxId, keepIds, spareIds, evictableIds)
    }

    /**
     * The reconcile itself — read the folder, decide the complement once against the whole [keepIds],
     */
    suspend fun reconcileMailboxRows(
        accountId: String,
        mailboxId: String,
        keepIds: Set<String>,
        spareIds: List<String>,
        evictableIds: Set<String>?,
    ) {
        reconcileEvictions(
            cachedIds = evictableCachedIds(idsForMailbox(accountId, mailboxId), evictableIds),
            keepIds = keepIds,
            spareIds = spareIds.toHashSet(),
        ).forEach { batch -> evictFromCacheKeepingIndex(accountId, batch) }
    }
}

/**
 * Projection for [EmailDao.retentionRows]. [sortKey] is epoch millis, and 0 on a message whose date
 * could not be parsed — undated, not ancient, and never evicted on age.
 */
data class EmailRetentionRow(
    val id: String,
    val sortKey: Long,
)

/**
 * Projection for [EmailDao.numberingOfRows]. [uidValidity] is null for a row cached before schema
 * v25 and for every JMAP row — "nothing to oppose", which destroys nothing.
 */
data class RowNumbering(
    val id: String,
    val uidValidity: Long?,
)

/**
 * Projection for [EmailDao.cachedPreviews]. [preview] is non-null because the query selects only
 * rows whose column is not null: "no opening line" is an absent entry here, never a blank one.
 */
data class CachedPreview(
    val id: String,
    val preview: String,
)

/** Projection for [EmailDao.keysForSelection]: the account-qualified key of one selectable row. */
data class EmailKeyRow(
    val accountId: String,
    val id: String,
)

/**
 * Projection for [EmailDao.senderVolumes]. [email] is the address as stored, [name] the display
 */
data class SenderVolumeRow(
    val email: String,
    val name: String?,
    val total: Int,
    val unread: Int,
    val latest: Long,
)

/** Projection for [EmailDao.countsByAccount]. */
data class AccountMessageCount(
    val accountId: String,
    val messageCount: Int,
)

/** Projection for [EmailDao.homeCountsByAccount]; [oldest] is null when no message has a date. */
data class AccountHomeCounts(
    val accountId: String,
    val starred: Int,
    val withAttachments: Int,
    val recent: Int,
    val oldest: Long?,
)

/** Per-(account, folder) unread aggregate for the drawer badge (see [EmailDao.observeThreadUnreadCounts]). */
data class MailboxUnread(
    val accountId: String,
    val mailboxId: String,
    val count: Int,
)

/** The columns [EmailDao.unclassifiedAuth] reads: what the classifier needs, nothing else. */
data class AuthIndexRow(val accountId: String, val id: String, val subject: String?, val preview: String)

/** The columns [EmailDao.unindexedDomains] reads: what the domain index needs, nothing else. */
data class DomainIndexRow(val accountId: String, val id: String, val fromEmail: String?)

/** A partial [EmailEntity] for [EmailDao.setFromDomains]: the key and the one column it writes. */
data class FromDomainUpdate(val accountId: String, val id: String, val fromDomain: String)

/** A cached message and the mailbox its row is filed under. */
data class EmailFiledRow(val id: String, val mailboxId: String)

/** One (account, mailbox) pair: a folder scope. */
data class MailboxScopeRow(val accountId: String, val mailboxId: String)
