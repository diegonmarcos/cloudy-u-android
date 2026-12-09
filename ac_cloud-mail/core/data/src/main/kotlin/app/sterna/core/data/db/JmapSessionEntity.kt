package app.sterna.core.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

/**
 * #2064 step 2: the JMAP session of one account, kept on the phone so a process start or an account switch does not
 * pay the session, identities, linked-accounts and mailbox round trips before its first useful call. No credential and
 * no token is stored: [sessionJson] is the server's Session resource (URLs, capabilities, account names).
 * [sessionUrl] is the URL it was fetched from: a row fetched through another route (mesh vs public) is not reused.
 */
@Entity(tableName = "jmap_session")
data class JmapSessionEntity(
    @PrimaryKey val accountId: String,
    val sessionUrl: String,
    val jmapAccountId: String,
    val apiUrl: String,
    val sessionState: String?,
    val sessionJson: String,
    val fetchedAt: Long,
)

@Dao
interface JmapSessionDao {
    @Query("SELECT * FROM jmap_session WHERE accountId = :accountId")
    suspend fun get(accountId: String): JmapSessionEntity?

    @Upsert
    suspend fun upsert(row: JmapSessionEntity)

    @Query("DELETE FROM jmap_session WHERE accountId = :accountId")
    suspend fun delete(accountId: String)

    @Query("DELETE FROM jmap_session")
    suspend fun deleteAll()
}

/** The v36 table, shared by [MIGRATION_35_36] and its test. */
const val JMAP_SESSION_CREATE_SQL: String =
    "CREATE TABLE IF NOT EXISTS `jmap_session` (`accountId` TEXT NOT NULL, `sessionUrl` TEXT NOT NULL, " +
        "`jmapAccountId` TEXT NOT NULL, `apiUrl` TEXT NOT NULL, `sessionState` TEXT, `sessionJson` TEXT NOT NULL, " +
        "`fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`accountId`))"
