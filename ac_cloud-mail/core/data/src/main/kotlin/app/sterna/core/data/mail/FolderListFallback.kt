package app.sterna.core.data.mail

import app.sterna.core.data.db.MailboxEntity

/**
 * #2076 the drawer's folder rows rebuilt from the offline store when Room holds none: the Rust core's mailbox table (names,
 * roles, the server's counts) first, then any mailbox id the cached emails sit in that the core does not know (named by its
 * id until the next sync lists it). Pure: no network, no Room, so a JVM test runs it.
 */
object FolderListFallback {
    private val ROLE_ORDER = listOf("inbox", "drafts", "sent", "archive", "junk", "trash")

    fun rows(accountId: String, core: Map<String, CoreMailboxCount>, emailMailboxIds: Collection<String>): List<MailboxEntity> {
        val fromCore = core.filter { (_, c) -> !c.name.isNullOrBlank() }.map { (id, c) ->
            val rank = ROLE_ORDER.indexOf(c.role?.lowercase())
            MailboxEntity(
                accountId = accountId,
                id = id,
                name = c.name!!,
                role = c.role,
                parentId = null,
                sortOrder = if (rank >= 0) rank else ROLE_ORDER.size,
                totalEmails = c.serverTotal,
                unreadEmails = c.serverUnread,
            )
        }
        val known = fromCore.mapTo(HashSet()) { it.id }
        val fromEmails = emailMailboxIds.filter { it.isNotBlank() && it !in known }.distinct().map { id ->
            MailboxEntity(
                accountId = accountId, id = id, name = id, role = null, parentId = null,
                sortOrder = ROLE_ORDER.size + 1, totalEmails = 0, unreadEmails = 0,
            )
        }
        return fromCore + fromEmails
    }
}
