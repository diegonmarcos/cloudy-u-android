package app.sterna.core.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import app.sterna.core.data.mail.mailboxEvictions
import kotlinx.coroutines.flow.Flow

@Dao
interface MailboxDao {

    @Query("SELECT * FROM mailboxes WHERE accountId = :accountId ORDER BY sortOrder, name")
    fun observeAll(accountId: String): Flow<List<MailboxEntity>>

    /**
     * #2093 the fleet unread report: EVERY cached folder of every account with its name, the server's own unread counter and the unread rows cached
     * here (exact, no window), plus the newest unread's time. The caller picks, per folder, the cached count when the folder has cached unread rows and the
     * server's counter otherwise, the same rule the folder list uses ([MailRepository] mailboxDirectory merge).
     */
    @Query(
        "SELECT m.accountId AS accountId, m.id AS mailboxId, m.name AS name, COALESCE(m.role, '') AS role, m.unreadEmails AS serverUnread, " +
            "(SELECT COUNT(*) FROM emails e WHERE e.accountId = m.accountId AND e.mailboxId = m.id AND e.seen = 0) AS cachedUnread, " +
            "COALESCE((SELECT MAX(e.sortKey) FROM emails e WHERE e.accountId = m.accountId AND e.mailboxId = m.id AND e.seen = 0), 0) AS newest " +
            "FROM mailboxes m ORDER BY m.accountId, m.sortOrder, m.name",
    )
    suspend fun unreadFolders(): List<UnreadFolderRow>

    @Upsert
    suspend fun upsertAll(mailboxes: List<MailboxEntity>)

    @Query("DELETE FROM mailboxes")
    suspend fun deleteAll()

    /** Drop one account's folder rows (sign-out / clear-account-cache). */
    @Query("DELETE FROM mailboxes WHERE accountId = :accountId")
    suspend fun deleteForAccount(accountId: String)

    /** Every account id with a folder row here, for the orphan sweep
     *  ([app.sterna.core.data.storage.StorageRepository.purgeOrphanedAccounts]). */
    @Query("SELECT DISTINCT accountId FROM mailboxes")
    suspend fun accountIds(): List<String>

    /** The id (IMAP path) of the account's first mailbox with the given role, if any. */
    @Query("SELECT id FROM mailboxes WHERE accountId = :accountId AND role = :role LIMIT 1")
    suspend fun idForRole(accountId: String, role: String): String?

    /** Each account's cached Sent-role folder, reactively — seen as soon as it first syncs. */
    @Query("SELECT accountId, id FROM mailboxes WHERE accountId IN (:accountIds) AND role = 'sent' ORDER BY accountId, id")
    fun observeSentMailboxes(accountIds: List<String>): Flow<List<AccountMailboxId>>

    /** Every cached (account, folder) → role of the given accounts, reactively — needed for unfolded conversations
     *  spanning other folders (#115). */
    @Query("SELECT accountId, id, role FROM mailboxes WHERE accountId IN (:accountIds) AND role IS NOT NULL")
    fun observeRoles(accountIds: List<String>): Flow<List<AccountMailboxRole>>

    /** Id of the account's folder whose lowercased name is one of [names] — finds an archive folder when the server set
     *  no `archive` role. */
    @Query(
        "SELECT id FROM mailboxes WHERE accountId = :accountId AND LOWER(name) IN (:names) " +
            "ORDER BY (parentId IS NULL) DESC LIMIT 1",
    )
    suspend fun idForAnyName(accountId: String, names: List<String>): String?

    /** Every cached folder of one account, ordered inbox-first (Junk/Trash last) since IMAP can only search one
     *  SELECTed folder at a time. */
    @Query(
        "SELECT id, role FROM mailboxes WHERE accountId = :accountId ORDER BY " +
            "CASE role WHEN 'inbox' THEN 0 WHEN 'archive' THEN 1 WHEN 'sent' THEN 2 " +
            "WHEN 'drafts' THEN 3 WHEN 'junk' THEN 5 WHEN 'trash' THEN 6 ELSE 4 END, id",
    )
    suspend fun searchOrder(accountId: String): List<MailboxIdRole>

    /** The role of an account's mailbox by id (e.g. to tell if a message is in Junk). */
    @Query("SELECT role FROM mailboxes WHERE accountId = :accountId AND id = :id LIMIT 1")
    suspend fun roleForId(accountId: String, id: String): String?

    /** Nudge a folder's cached counters after a local move; the next sync corrects drift. */
    @Query(
        "UPDATE mailboxes SET totalEmails = MAX(0, totalEmails + :totalDelta), " +
            "unreadEmails = MAX(0, unreadEmails + :unreadDelta) WHERE accountId = :accountId AND id = :id",
    )
    suspend fun adjustCounts(accountId: String, id: String, totalDelta: Int, unreadDelta: Int)

    /** Every cached folder id of one account, input to [replaceAll]'s purge; binds ONE variable whatever the list size
     *  (#142). */
    @Query("SELECT id FROM mailboxes WHERE accountId = :accountId")
    suspend fun idsForAccount(accountId: String): List<String>

    /** #2064 step 2: one account's stored folder tree, read once (the persisted session's role map and mailboxes). */
    @Query("SELECT * FROM mailboxes WHERE accountId = :accountId ORDER BY sortOrder, name")
    suspend fun allForAccount(accountId: String): List<MailboxEntity>

    /** Drop folders from the cache (drawer) — e.g. while a folder delete awaits its undo window. */
    @Query("DELETE FROM mailboxes WHERE accountId = :accountId AND id IN (:ids)")
    suspend fun deleteByIds(accountId: String, ids: List<String>)

    /** Replaces ONE account's folder rows; purges BY ID in batches, not `id NOT IN (:keepIds)` (#142); upsert BEFORE
     *  purge. */
    @Transaction
    suspend fun replaceAll(accountId: String, mailboxes: List<MailboxEntity>) {
        upsertAll(mailboxes)
        val keepIds = mailboxes.mapTo(HashSet()) { it.id }
        // #2064: a folder created on the phone is not on the server's list until its queued create is sent; it stays.
        val existing = idsForAccount(accountId).filterNot { app.sterna.core.data.mail.PendingOps.isLocalMailbox(it) }
        for (batch in mailboxEvictions(existing, keepIds)) {
            deleteByIds(accountId, batch)
        }
    }
}

data class AccountMailboxId(
    val accountId: String,
    val id: String,
)

data class AccountMailboxRole(
    val accountId: String,
    val id: String,
    val role: String?,
)

data class MailboxIdRole(
    val id: String,
    val role: String?,
)
