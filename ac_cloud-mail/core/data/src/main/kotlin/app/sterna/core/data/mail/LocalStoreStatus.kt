package app.sterna.core.data.mail

import app.sterna.core.data.db.FetchQueueEntity
import app.sterna.core.data.db.MailboxEntity

/**
 * #2077 what the Sync page shows of the phone's own databases: file sizes, and per account and folder the message, unread and
 * body counts. Built from the two local stores only (the Rust core's counts, Room's folder rows); pure, so a JVM test runs it.
 */
data class FolderStatus(
    val id: String,
    val name: String,
    val role: String?,
    val messages: Int,
    val unread: Int,
    val bodies: Int,
    val serverTotal: Int,
    val complete: Boolean,
)

data class AccountStatus(
    val accountId: String,
    val label: String,
    val folders: List<FolderStatus>,
) {
    val folderCount: Int get() = folders.size
    val messages: Int get() = folders.sumOf { it.messages }
    val bodies: Int get() = folders.sumOf { it.bodies }
}

data class DbFileStatus(val name: String, val bytes: Long)

data class LocalDbStatus(val files: List<DbFileStatus>, val accounts: List<AccountStatus>)

/** One row of the queue as the page draws it: queued, downloading now (with its progress) or failed with its last error. */
data class QueueItemView(
    val accountId: String,
    val emailId: String,
    val kind: String,
    val name: String?,
    val sizeBytes: Long,
    val attempts: Int,
    val lastError: String?,
    val state: String,
    val progress: Float,
)

object LocalStoreStatus {
    /** Folders of one account: Room's rows (names, order) enriched by the core's counts; a folder only the core knows is listed too. */
    fun account(
        accountId: String,
        label: String,
        room: List<MailboxEntity>,
        core: Map<String, CoreMailboxCount>,
        bodies: Map<String, Int>,
        roomCount: (String) -> Int = { 0 },
    ): AccountStatus {
        val fromRoom = room.map { m ->
            val c = core[m.id]
            FolderStatus(
                id = m.id, name = m.name, role = m.role,
                messages = c?.local ?: roomCount(m.id),
                unread = c?.unread ?: m.unreadEmails,
                bodies = bodies[m.id] ?: 0,
                serverTotal = c?.serverTotal ?: m.totalEmails,
                complete = c?.complete ?: false,
            )
        }
        val known = fromRoom.mapTo(HashSet()) { it.id }
        val coreOnly = core.filter { (id, c) -> id !in known && !c.name.isNullOrBlank() }.map { (id, c) ->
            FolderStatus(id, c.name!!, c.role, c.local, c.unread, bodies[id] ?: 0, c.serverTotal, c.complete)
        }
        return AccountStatus(accountId, label, fromRoom + coreOnly)
    }

    fun queueItem(row: FetchQueueEntity, current: CurrentDownload?, currentKey: String?): QueueItemView {
        val key = "${row.accountId}/${row.emailId}/${row.partKey}"
        val downloading = currentKey != null && currentKey == key
        return QueueItemView(
            accountId = row.accountId, emailId = row.emailId, kind = row.kind, name = row.name, sizeBytes = row.size,
            attempts = row.attempts, lastError = row.lastError,
            state = when {
                downloading -> "DOWNLOADING"
                row.attempts > 0 && row.lastError != null -> "FAILED"
                else -> "QUEUED"
            },
            progress = if (downloading && current != null && current.totalBytes > 0) {
                (current.doneBytes.toFloat() / current.totalBytes).coerceIn(0f, 1f)
            } else 0f,
        )
    }

    fun queueKey(accountId: String, emailId: String, partKey: String) = "$accountId/$emailId/$partKey"
}
