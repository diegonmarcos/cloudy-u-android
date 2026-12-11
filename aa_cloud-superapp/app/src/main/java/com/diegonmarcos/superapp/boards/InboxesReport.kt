package com.diegonmarcos.superapp.boards

import com.diegonmarcos.superapp.devtools.UnreadReport as AppUnreadReport
import org.json.JSONObject

/**
 * #2093 Notify > Boards > Inboxes redone: the unread of each communication app comes from the APP, over the fleet IPC door
 * (`unread/report`, libs:devtools [UnreadReport]): by account / team / group and folder / channel / conversation, by NAME, with the
 * exact count the app itself holds. Nothing is counted from the notification shade and nothing is capped at a message window.
 * [fromRead] turns one app's answer into a [Table]; [rss] builds the fifth table (the RSS notify channels) from the channel results
 * the Notify page already polls. Pure: the Compose view draws what is here (InboxesReport2093Test).
 */
object InboxesReport {
    /** One row: a folder / channel / DM / conversation / topic. [target] is the deep link that opens it (the app's root when the app named none). */
    data class Row(val label: String, val unread: Int, val newestTs: Long, val kind: String, val target: String)
    /** One account / team / group: its rows and where a tap on its heading goes. */
    data class Group(val name: String, val kind: String, val rows: List<Row>, val target: String) {
        val unread: Int get() = rows.sumOf { it.unread }
        val newestTs: Long get() = rows.maxOfOrNull { it.newestTs } ?: 0L
    }
    /** One table. [available] false = the app did not answer (not installed, too old, refused): [note] says why and the header still opens the app. */
    data class Table(val id: String, val label: String, val root: String, val groups: List<Group>, val generated: Long, val note: String, val source: String, val available: Boolean) {
        val unread: Int get() = groups.sumOf { it.unread }
        val newestTs: Long get() = groups.maxOfOrNull { it.newestTs } ?: 0L
    }

    /** The five communication apps' door packages (the ones their `unread/report` is asked from), by `InboxesBoard.APPS` order. */
    val DOOR: Map<String, String> = mapOf(
        "cloud-mail" to Boards.MAIL_PKG,
        "cloud-chat" to "com.diegonmarcos.comms.chat",
        "cloud-matrix" to "com.diegonmarcos.comms.matrix",
        "cloud-dialer" to "com.diegonmarcos.comms.dialer",
        "cloud-superintel" to "com.diegonmarcos.cloudsuperintel",
    )
    const val NEWS_PKG = "com.diegonmarcos.cloudnews"
    const val RSS_ROOT = "page:communication/my-rss"

    /** The deep link of a row: `extapp:<id>#page:<target>` (the fleet's grammar), the app's root when the app gave no target. */
    fun link(root: String, target: String): String = if (target.isBlank()) root else "$root#page:${target.trimStart('/')}"

    private val UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val OPAQUE = Regex("^[A-Za-z0-9_-]{22,}$")
    /** A name that is really an id (a UUID, a long opaque token): never shown, a label for the kind is shown instead. */
    fun looksLikeId(s: String): Boolean = s.isNotBlank() && !s.contains(' ') && (UUID.matches(s) || (OPAQUE.matches(s) && s.any { it.isDigit() } && s.any { it.isLetter() }))
    fun displayName(name: String, kind: String, unnamed: String): String = when {
        name.isBlank() -> "$unnamed ${kind.ifBlank { "item" }}"
        looksLikeId(name) -> "$unnamed ${kind.ifBlank { "item" }}"
        else -> name
    }

    fun fromRead(id: String, label: String, root: String, r: Read<JSONObject>, unnamed: String = "Unnamed"): Table = when (r) {
        is Read.Unavailable -> Table(id, label, root, emptyList(), 0L, r.detail, "", false)
        is Read.Ok -> {
            val rep = AppUnreadReport.parse(r.value.toString())
            if (rep == null) Table(id, label, root, emptyList(), 0L, "$label answered something unreadable (not an unread report)", "", false)
            else Table(id, label, root, rep.groups.map { g ->
                Group(displayName(g.name, g.kind, unnamed), g.kind, g.rows.map { Row(displayName(it.name, it.kind.ifBlank { "folder" }, unnamed), it.unread, it.newest, it.kind, link(root, it.target)) }
                    .sortedWith(compareByDescending<Row> { it.unread }.thenBy { it.label }), if (g.target.isBlank()) root else link(root, g.target))
            }.sortedWith(compareByDescending<Group> { it.unread }.thenBy { it.name }), rep.generated, rep.note, rep.source, true)
        }
    }

    /** One notify channel as the Notify page polled it: [unread] null = the poll did not answer ([why] says why). */
    data class Channel(val topic: String, val label: String, val unread: Int?, val newestTs: Long, val why: String = "")

    /**
     * The fifth table: the RSS notify channels. Group 1 = the channels of the Notify page `communication/my-rss` (a row per channel, unread and newest);
     * then every group Cloud News publishes. A channel whose poll failed is a row with 0 unread and the reason in the note, never a guess.
     */
    fun rss(channels: List<Channel>, news: Read<JSONObject>, label: String, unnamed: String = "Unnamed"): Table {
        val rows = channels.filter { it.unread != null }.map { Row(displayName(it.label, "channel", unnamed), it.unread!!, it.newestTs, "channel", RSS_ROOT) }
            .sortedWith(compareByDescending<Row> { it.unread }.thenBy { it.label })
        val failed = channels.filter { it.unread == null }
        val groups = ArrayList<Group>()
        groups += Group("Notify channels (my-rss)", "feed", rows, RSS_ROOT)
        val n = fromRead("cloud-news", "Cloud News", "extapp:cloud-news", news, unnamed)
        groups += n.groups.map { it.copy(name = "Cloud News: ${it.name}") }
        val notes = ArrayList<String>()
        if (failed.isNotEmpty()) notes += "${failed.size} channel(s) did not answer: ${failed.map { it.why }.filter { it.isNotBlank() }.distinct().joinToString("; ").ifBlank { "no answer" }}"
        if (!n.available) notes += "Cloud News: ${n.note}" else if (n.note.isNotBlank()) notes += "Cloud News: ${n.note}"
        notes += "libs:feed fetches feeds on demand and keeps no unread state"
        return Table("rss", label, RSS_ROOT, groups, System.currentTimeMillis(), notes.joinToString(" · "), "ntfy channels polled by the Notify page; Cloud News report", true)
    }
}
