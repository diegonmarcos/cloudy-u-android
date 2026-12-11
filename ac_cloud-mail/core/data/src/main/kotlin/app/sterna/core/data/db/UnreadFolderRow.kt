package app.sterna.core.data.db

/** #2093 one folder of the fleet unread report (see [MailboxDao.unreadFolders]). */
data class UnreadFolderRow(
    val accountId: String,
    val mailboxId: String,
    val name: String,
    val role: String,
    val serverUnread: Int,
    val cachedUnread: Int,
    val newest: Long,
)
