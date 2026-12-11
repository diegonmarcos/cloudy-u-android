package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.MattermostPoll
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The last post of a channel as the chat list previews it. */
data class LastPost(val sender: String, val text: String, val atMs: Long)

/** A message of a topic's (or the DM's) thread. */
data class TopicMessage(val id: String, val channelId: String, val sender: String, val text: String, val atMs: Long, val mine: Boolean, val poll: MattermostPoll? = null)

/** The c3-bot direct chat: [channelId] is null until the DM channel exists. */
data class DmChat(val channelId: String?, val label: String)

/** Everything the Topics screen draws, as plain data (the live source fills it; tests build it by hand). */
data class TopicsData(
    val decl: TopicsDecl,
    val dm: DmChat?,
    val groups: List<ChatGroup>,
    val last: Map<String, LastPost> = emptyMap(),
    val unread: Map<String, Int> = emptyMap(),
    val messages: Map<String, List<TopicMessage>> = emptyMap(),
    /** Total posts per channel when the server says (else the loaded messages are counted). */
    val totals: Map<String, Int> = emptyMap(),
    /** A one-line state of the connection ("" = fine), shown above the list. */
    val note: String = "",
    /** #2087 my username (a poll lists its voters by username; "" until connected). */
    val meName: String = "",
)

/** One row of the chat list. [openId] is the group id, or the DM's key. */
data class ChatRow(
    val key: String, val isGroup: Boolean, val name: String, val avatar: String,
    val topicLine: String, val sender: String, val preview: String, val atMs: Long, val unread: Int, val folders: Set<String>,
    /** A group none of whose topics is bound to a server channel yet. */
    val waiting: Boolean = false,
)

/** #2083 Pure: the chat list and its folder tabs (Telegram's), from [TopicsData]. */
object TopicsView {
    const val FOLDER_ALL = "all"
    const val FOLDER_UNREAD = "unread"
    const val FOLDER_DM = "dm"
    const val DM_KEY = "direct"

    /** The rows, newest activity first; a chat with no post yet sorts last. */
    fun rows(d: TopicsData): List<ChatRow> {
        val out = ArrayList<ChatRow>()
        d.dm?.let { dm ->
            val last = dm.channelId?.let { d.last[it] }
            out += ChatRow(DM_KEY, false, dm.label, initial(dm.label), "", last?.sender.orEmpty(), last?.text.orEmpty(), last?.atMs ?: 0L,
                dm.channelId?.let { d.unread[it] }.orZero(), setOf(FOLDER_DM) + d.decl.dmFolders)
        }
        for (g in d.groups) {
            val bound = g.topics.filter { it.bound }
            val latest = bound.mapNotNull { t -> d.last[t.channelId]?.let { t to it } }.maxByOrNull { it.second.atMs }
            val declared = d.decl.groups.firstOrNull { it.g == g.g }?.folders.orEmpty()
            out += ChatRow(g.g, true, g.gn, initial(g.gn), latest?.first?.marker?.let { topicTag(it) }.orEmpty(), latest?.second?.sender.orEmpty(), latest?.second?.text.orEmpty(),
                latest?.second?.atMs ?: 0L, bound.sumOf { t -> d.unread[t.channelId].orZero() }, declared.toSet(), g.waiting)
        }
        return out.sortedByDescending { it.atMs }
    }

    /** The rows of one folder: All every chat, Unread the chats with unread posts, DM the direct chats, any other the rows that declare it. */
    fun inFolder(rows: List<ChatRow>, folder: String): List<ChatRow> = when (folder) {
        FOLDER_ALL -> rows
        FOLDER_UNREAD -> rows.filter { it.unread > 0 }
        FOLDER_DM -> rows.filter { !it.isGroup }
        else -> rows.filter { folder in it.folders }
    }

    /** The badge of a folder tab: how many of its chats are unread (0 = none drawn; All never has one). */
    fun tabBadge(rows: List<ChatRow>, folder: String): Int = if (folder == FOLDER_ALL) 0 else inFolder(rows, folder).count { it.unread > 0 }

    /** `# Summary`: a topic as the list's second line writes it (the default bubble's topics carry their initial). */
    fun topicTag(m: TopicMarker): String = (m.i.ifEmpty { "#" }) + " " + m.l

    /** The text of an avatar bubble: the first letter, upper case. */
    fun initial(name: String): String = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "#"

    /** A stable colour (ARGB) for a name's avatar. */
    fun avatarColor(name: String): Long {
        val palette = longArrayOf(0xFFE5576E, 0xFF3FA9F5, 0xFF6C63D9, 0xFF2FB387, 0xFFE59A3A, 0xFF9B59B6, 0xFF3AB0C4)
        return palette[Math.floorMod(name.hashCode(), palette.size)]
    }

    /** The time a row shows: HH:mm today, "MMM d" this year, "d MMM yyyy" before; blank for 0. */
    fun timeLabel(atMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.ENGLISH): String {
        if (atMs <= 0L) return ""
        val at = Instant.ofEpochMilli(atMs).atZone(zone); val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        return when {
            at.toLocalDate() == now.toLocalDate() -> DateTimeFormatter.ofPattern("HH:mm", locale).format(at)
            at.year == now.year -> DateTimeFormatter.ofPattern("MMM d", locale).format(at)
            else -> DateTimeFormatter.ofPattern("d MMM yyyy", locale).format(at)
        }
    }

    /** The date chip over a day's messages: "Today", or "December 9" (with the year when not this one). */
    fun dayLabel(atMs: Long, nowMs: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.ENGLISH, today: String = "Today"): String {
        val at = Instant.ofEpochMilli(atMs).atZone(zone); val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        return when {
            at.toLocalDate() == now.toLocalDate() -> today
            at.year == now.year -> DateTimeFormatter.ofPattern("MMMM d", locale).format(at)
            else -> DateTimeFormatter.ofPattern("MMMM d, yyyy", locale).format(at)
        }
    }

    /** The messages of a topic, or of the virtual All (every bound topic's, oldest first). */
    fun thread(d: TopicsData, g: ChatGroup, topic: String?): List<TopicMessage> {
        val ts = if (topic == null) g.topics else g.topics.filter { it.marker.t == topic }
        return ts.mapNotNull { it.channelId }.flatMap { d.messages[it].orEmpty() }.sortedBy { it.atMs }
    }

    /** "N messages" under the header: the server's total when known, else the loaded count; singular for one. */
    fun countLabel(d: TopicsData, g: ChatGroup, topic: String?): String {
        val ts = if (topic == null) g.topics else g.topics.filter { it.marker.t == topic }
        val n = ts.mapNotNull { it.channelId }.sumOf { d.totals[it] ?: d.messages[it].orEmpty().size }
        return if (n == 1) "1 message" else "$n messages"
    }

    private fun Int?.orZero() = this ?: 0
}
