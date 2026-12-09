package app.sterna.core.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * #2064 step 3 (v37): one user action on the phone that the server has not acknowledged yet. The visible change and this
 * row are written in ONE transaction ([app.sterna.core.data.mail.PendingOps]); the network is only a replayer of the log.
 * A row outlives the message it names (no foreign key): an action on a message deleted elsewhere is answered, not lost.
 *
 * [kind] is one of [app.sterna.core.data.mail.PendingOps.Kind], [state] one of [app.sterna.core.data.mail.PendingOps.State].
 * [baseJson] is what the row looked like before (keyword value, mailbox set): used to revert the touched properties on a
 * permanent refusal and for undo, never for conflict detection by equality.
 */
@Entity(
    tableName = "pending_ops",
    indices = [
        Index(value = ["accountId", "state", "id"]),
        Index(value = ["accountId", "emailId"]),
    ],
)
data class PendingOpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: String,
    val kind: String,
    val emailId: String?,
    val mailboxId: String?,
    val argsJson: String,
    val baseJson: String?,
    val createdMs: Long,
    val state: String,
    val attempts: Int,
    val notBeforeMs: Long,
    val lastError: String?,
    val undoGroup: String?,
)

/**
 * #2064 step 3 (v37, design B.2/B.3): the core -> Room projection cursor of one mailbox, written in the SAME Room
 * transaction as the rows of the feed page it ends ([EmailDao.applyProjectionAt]), so the cursor can never be ahead of
 * the rows. Replaces the SharedPreferences cursor, which is read once as a fallback when no row exists yet.
 */
@Entity(tableName = "projection_cursor", primaryKeys = ["accountId", "mailboxId"])
data class ProjectionCursorEntity(
    val accountId: String,
    val mailboxId: String,
    val seq: Long,
    val lastId: String,
)

@Dao
interface PendingOpDao {
    /** The actions the server refused for good (Outbox screen: Retry / Discard). */
    @Query("SELECT * FROM pending_ops WHERE state = 'FAILED' ORDER BY id")
    fun observeFailed(): Flow<List<PendingOpEntity>>

    /** Queued or in flight, per account: the Outbox screen's "actions waiting for a connection". */
    @Query("SELECT COUNT(*) FROM pending_ops WHERE state IN ('QUEUED', 'SENDING')")
    fun observeWaitingCount(): Flow<Int>

    @Query("SELECT * FROM projection_cursor WHERE accountId = :accountId AND mailboxId = :mailboxId")
    suspend fun cursor(accountId: String, mailboxId: String): ProjectionCursorEntity?

    @Query("DELETE FROM projection_cursor WHERE accountId = :accountId")
    suspend fun dropCursors(accountId: String)
}

/** The v37 tables, shared by [MIGRATION_36_37] and the tests (the same strings Room generates for the entities above). */
val PENDING_OPS_CREATE_SQL: List<String> = listOf(
    "CREATE TABLE IF NOT EXISTS `pending_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `accountId` TEXT NOT NULL, " +
        "`kind` TEXT NOT NULL, `emailId` TEXT, `mailboxId` TEXT, `argsJson` TEXT NOT NULL, `baseJson` TEXT, " +
        "`createdMs` INTEGER NOT NULL, `state` TEXT NOT NULL, `attempts` INTEGER NOT NULL, `notBeforeMs` INTEGER NOT NULL, " +
        "`lastError` TEXT, `undoGroup` TEXT)",
    "CREATE INDEX IF NOT EXISTS `index_pending_ops_accountId_state_id` ON `pending_ops` (`accountId`, `state`, `id`)",
    "CREATE INDEX IF NOT EXISTS `index_pending_ops_accountId_emailId` ON `pending_ops` (`accountId`, `emailId`)",
    "CREATE TABLE IF NOT EXISTS `projection_cursor` (`accountId` TEXT NOT NULL, `mailboxId` TEXT NOT NULL, " +
        "`seq` INTEGER NOT NULL, `lastId` TEXT NOT NULL, PRIMARY KEY(`accountId`, `mailboxId`))",
)
