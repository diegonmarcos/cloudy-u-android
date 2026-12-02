package com.diegonmarcos.superapp.boards

/**
 * #2017 The Inboxes board's default view: a REPORT of unread messages, application > account > folder, a count at every level
 * and the age of the newest unread. Pure: it only groups the items the real sources returned ([BoardsSource.mailWindow], the
 * newest messages Cloud Mail shares with their account and mailbox ids, and [BoardsSource.activeNotifications], what is still in
 * the shade). An item whose source does not name an account or a folder lands under a blank name ([Account.named] /
 * [Folder.named] false) and the page says the source does not give it. A source that answered only a window of its messages
 * ([build]'s `windowed`) is marked [App.atLeast]: its count is a lower bound and the page says so; no count is ever invented.
 */
object UnreadReport {
    data class Folder(val name: String, val unread: Int, val newestUnreadTs: Long) { val named get() = name.isNotBlank() }
    data class Account(val name: String, val unread: Int, val newestUnreadTs: Long, val folders: List<Folder>) {
        val named get() = name.isNotBlank()
        /** True when at least one folder of this account is named by the source. */
        val foldersKnown get() = folders.any { it.named }
    }
    data class App(val pkg: String, val label: String, val fleet: Boolean, val unread: Int, val newestUnreadTs: Long, val accounts: List<Account>,
                   /** The source answered only its newest messages: [unread] is a lower bound. */
                   val atLeast: Boolean = false) {
        val accountsKnown get() = accounts.any { it.named }
    }
    data class Report(val apps: List<App>, val totalUnread: Int, val newestUnreadTs: Long) {
        val atLeast get() = apps.any { it.atLeast }
    }

    /** True when a source that was asked for [limit] messages answered that many: older ones were not seen. */
    fun windowed(answered: Int, limit: Int): Boolean = limit > 0 && answered >= limit

    /** [items] -> the tree. Only unread items count; apps with none unread are kept at 0 so the report lists every source that answered. [windowed] = the packages whose source answered only a window. */
    fun build(items: List<InboxItem>, windowed: Set<String> = emptySet()): Report {
        val apps = items.groupBy { it.pkg }.map { (pkg, its) ->
            val accounts = its.groupBy { it.account }.map { (acc, ai) ->
                val folders = ai.groupBy { it.folder }.map { (f, fi) -> fi.filter { it.unread }.let { u -> Folder(f, u.size, u.maxOfOrNull { it.ts } ?: 0L) } }
                    .sortedWith(compareByDescending<Folder> { it.unread }.thenBy { it.name })
                Account(acc, folders.sumOf { it.unread }, folders.maxOfOrNull { it.newestUnreadTs } ?: 0L, folders)
            }.sortedWith(compareByDescending<Account> { it.unread }.thenBy { it.name })
            App(pkg, its.first().appLabel, its.any { it.fleet }, accounts.sumOf { it.unread }, accounts.maxOfOrNull { it.newestUnreadTs } ?: 0L, accounts, pkg in windowed)
        }.sortedWith(compareByDescending<App> { it.fleet }.thenByDescending { it.unread }.thenBy { it.label })
        return Report(apps, apps.sumOf { it.unread }, apps.maxOfOrNull { it.newestUnreadTs } ?: 0L)
    }
}
