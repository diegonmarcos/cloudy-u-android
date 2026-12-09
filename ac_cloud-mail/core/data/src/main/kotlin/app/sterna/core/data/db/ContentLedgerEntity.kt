package app.sterna.core.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * #2064 step 5 (v39, design B.3 / B.6): ONE ledger of content bytes across every store (Room bodies, files, the core's
 * mail.db), so the 90-day / 3 GB rule is enforced on what the phone really holds. One row per piece of content:
 * [kind] in BODY, INLINE, ATTACHMENT, RAW, CORE_BODY, CORE_RAW, CORE_DOC; [store] in ROOM, FILE, CORE; [state] in
 * STORED, EVICTED. [bytes] are real bytes (UTF-8 for text), never characters.
 */
@Entity(
    tableName = "content_ledger",
    primaryKeys = ["accountId", "emailId", "kind", "partKey"],
    indices = [
        Index(value = ["accountId", "state", "receivedSortKey"]),
        Index(value = ["accountId", "kind", "state"]),
    ],
)
data class ContentLedgerEntity(
    val accountId: String,
    val emailId: String,
    val kind: String,
    val partKey: String,
    val bytes: Long,
    val haveBytes: Long,
    val state: String,
    val receivedSortKey: Long,
    val lastOpenedMs: Long,
    val pinned: Boolean,
    val store: String,
    val path: String?,
    val updatedMs: Long,
)

/** The running totals per account, adjusted in the same transaction as each ledger write: "how full is the 3 GB" is one row. */
@Entity(tableName = "account_usage")
data class AccountUsageEntity(
    @PrimaryKey val accountId: String,
    val bytesBody: Long,
    val bytesInline: Long,
    val bytesAttachment: Long,
    val bytesRaw: Long,
    val bytesCore: Long,
    val updatedMs: Long,
)

/** What was evicted, when and why (AGE, CAP, USER, SERVER_GONE, ACCOUNT_REMOVED); kept 90 days. */
@Entity(tableName = "eviction_log", indices = [Index(value = ["accountId", "emailId"])])
data class EvictionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: String,
    val emailId: String,
    val kind: String,
    val partKey: String,
    val bytes: Long,
    val reason: String,
    val receivedSortKey: Long,
    val evictedMs: Long,
)

/** The v39 tables, shared by [MIGRATION_38_39] and the tests (the same strings Room generates for the entities above). */
val CONTENT_LEDGER_CREATE_SQL: List<String> = listOf(
    "CREATE TABLE IF NOT EXISTS `content_ledger` (`accountId` TEXT NOT NULL, `emailId` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
        "`partKey` TEXT NOT NULL, `bytes` INTEGER NOT NULL, `haveBytes` INTEGER NOT NULL, `state` TEXT NOT NULL, " +
        "`receivedSortKey` INTEGER NOT NULL, `lastOpenedMs` INTEGER NOT NULL, `pinned` INTEGER NOT NULL, `store` TEXT NOT NULL, " +
        "`path` TEXT, `updatedMs` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `emailId`, `kind`, `partKey`))",
    "CREATE INDEX IF NOT EXISTS `index_content_ledger_accountId_state_receivedSortKey` ON `content_ledger` (`accountId`, `state`, `receivedSortKey`)",
    "CREATE INDEX IF NOT EXISTS `index_content_ledger_accountId_kind_state` ON `content_ledger` (`accountId`, `kind`, `state`)",
    "CREATE TABLE IF NOT EXISTS `account_usage` (`accountId` TEXT NOT NULL, `bytesBody` INTEGER NOT NULL, `bytesInline` INTEGER NOT NULL, " +
        "`bytesAttachment` INTEGER NOT NULL, `bytesRaw` INTEGER NOT NULL, `bytesCore` INTEGER NOT NULL, `updatedMs` INTEGER NOT NULL, " +
        "PRIMARY KEY(`accountId`))",
    "CREATE TABLE IF NOT EXISTS `eviction_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `accountId` TEXT NOT NULL, " +
        "`emailId` TEXT NOT NULL, `kind` TEXT NOT NULL, `partKey` TEXT NOT NULL, `bytes` INTEGER NOT NULL, `reason` TEXT NOT NULL, " +
        "`receivedSortKey` INTEGER NOT NULL, `evictedMs` INTEGER NOT NULL)",
    "CREATE INDEX IF NOT EXISTS `index_eviction_log_accountId_emailId` ON `eviction_log` (`accountId`, `emailId`)",
)
