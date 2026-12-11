package com.diegonmarcos.superapp.boards

import java.net.URLEncoder

/**
 * #2017 (owner order 2026-12-11) Notify > Boards > Inboxes is a REPORT of unread counts for the communication apps ONLY, one
 * dense table per app. No cards, and no other app: every non-communication app was removed from this board on the owner's order.
 *
 * The five apps ([APPS]) are the fleet's communication apps, by their `ui.external_apps` id: Cloud Mail, Cloud Chat, Messenger,
 * Cloud Dialer and Cloud SI (which carries the C3-bot channels and group, #2083). Per app: a header row with the app's total
 * unread, then one row per child (a mail folder, a chat channel, a messenger room, a dialer conversation, an SI group and
 * topic) with its own unread. A tap on the header opens the app (`extapp:<id>`); a tap on a child opens the app at that child
 * (`extapp:<id>#page:<kind>/<child>`, the fleet's deep-link grammar: the part after `#` reaches the app as its
 * `shortcut_action`). Pure: it only groups the items the real sources returned (Cloud Mail's provider window, the notifications
 * still in the shade); a count is never invented, and a source that answered only a window marks its counts as minimums.
 */
object InboxesBoard {
    /** One communication app: its `ui.external_apps` id, its label, the packages it posts as, and what its children are. */
    data class App(val extId: String, val label: String, val packages: List<String>, val childKind: String) {
        val root: String get() = "extapp:$extId"
    }

    /** The five, in the board's order. Pinned against ui.external_apps by InboxesBoard2017Test (no package drifts). */
    val APPS: List<App> = listOf(
        App("cloud-mail", "Cloud Mail", listOf(Boards.MAIL_PKG), "folder"),
        App("cloud-chat", "Cloud Chat", listOf("com.diegonmarcos.comms.chat"), "channel"),
        App("cloud-matrix", "Messenger", listOf("com.diegonmarcos.comms.matrix", "io.element.android.x"), "room"),
        App("cloud-dialer", "Cloud Dialer", listOf("com.diegonmarcos.comms.dialer"), "conversation"),
        App("cloud-superintel", "Cloud SI", listOf("com.diegonmarcos.cloudsuperintel"), "group"),
    )

    /** The app [pkg] belongs to, or null: a package of no communication app is not on this board. */
    fun appOf(pkg: String): App? = APPS.firstOrNull { pkg in it.packages }

    /** One child row: its label (account / folder, group / topic), its unread, the newest unread's time and its deep link. */
    data class Row(val label: String, val account: String, val folder: String, val unread: Int, val newestUnreadTs: Long, val target: String)

    /** One app's table: the header (total unread, newest unread, the app's root link) and its child rows. */
    data class Table(val app: App, val unread: Int, val newestUnreadTs: Long, val atLeast: Boolean, val rows: List<Row>) {
        val target: String get() = app.root
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** The deep link of one child: `extapp:<id>#page:<kind>/<account>/<folder>` (the account left out when the source names none). */
    fun childTarget(app: App, account: String, folder: String): String =
        app.root + "#page:" + app.childKind + "/" + listOf(account, folder).filter { it.isNotBlank() }.joinToString("/") { enc(it) }

    /**
     * [items] -> one table per communication app, always all five (an app with nothing unread, or that did not answer, shows 0
     * and no rows). Items of any other package are dropped. A child is the item's account and folder (conversation, channel,
     * group / topic); only unread items count; children are ordered by unread, then name. [windowed] = packages whose source
     * answered only a window. [noChild] labels a child the source does not name (it links to the app's root).
     */
    fun tables(items: List<InboxItem>, windowed: Set<String> = emptySet(), noChild: String = "No folder"): List<Table> = APPS.map { app ->
        val mine = items.filter { it.pkg in app.packages && it.unread }
        val rows = mine.groupBy { it.account to it.folder }.map { (k, its) ->
            val (acc, folder) = k
            val named = acc.isNotBlank() || folder.isNotBlank()
            Row(
                label = if (named) listOf(acc, folder).filter { it.isNotBlank() }.joinToString(" / ") else noChild,
                account = acc, folder = folder, unread = its.size, newestUnreadTs = its.maxOf { it.ts },
                target = if (named) childTarget(app, acc, folder) else app.root,
            )
        }.sortedWith(compareByDescending<Row> { it.unread }.thenBy { it.label })
        Table(app, rows.sumOf { it.unread }, rows.maxOfOrNull { it.newestUnreadTs } ?: 0L, app.packages.any { it in windowed }, rows)
    }
}
