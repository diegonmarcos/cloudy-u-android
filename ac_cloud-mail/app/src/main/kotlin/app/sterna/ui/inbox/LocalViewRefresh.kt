package app.sterna.ui.inbox

/**
 * #2077 the list's local view refresh: the store the phone holds is re-read into the list rows at least once a second, with no
 * network ([app.sterna.core.data.mail.MailRepository.projectLocal]). Which (account, folders) it re-reads is decided here, pure.
 */
internal object LocalViewRefresh {
    const val INTERVAL_MS = 1_000L

    data class Target(val accountId: String, val mailboxIds: List<String>)

    /** The viewed folder(s) and the Sent folders of the scope, per account: every account when the list spans several. */
    fun targets(accountIds: List<String>, scope: ListScope): List<Target> =
        accountIds.distinct().map { id ->
            Target(id, (scope.viewedMailboxIds + scope.sentMailboxes.filter { it.first == id }.map { it.second }).distinct())
        }.filter { it.mailboxIds.isNotEmpty() }
}
