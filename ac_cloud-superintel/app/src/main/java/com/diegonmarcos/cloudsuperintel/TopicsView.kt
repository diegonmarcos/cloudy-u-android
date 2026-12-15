package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.MattermostPoll
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The last post of a channel as the chat list previews it. */
data class LastPost(val sender: String, val text: String, val atMs: Long)

/** A message of a topic's (or the DM's) thread. */
data class TopicMessage(
    val id: String, val channelId: String, val sender: String, val text: String, val atMs: Long, val mine: Boolean, val poll: MattermostPoll? = null,
    /** #2092 the id of the message this one answers ("" = none), its reactions and its attachments. */
    val replyTo: String = "", val reactions: List<ChatReaction> = emptyList(), val files: List<ChatFile> = emptyList(),
    /** #2103 P3 an outbox message not yet taken by its server: [TopicsOutbox.SENDING] or [TopicsOutbox.FAILED] ("" = delivered). */
    val pending: String = "",
    /** #2103 P6 edited after sending: the bubble says so. */
    val edited: Boolean = false,
    /** #2103 P9 arrived end-to-end encrypted: the bubble shows a lock. */
    val encrypted: Boolean = false,
)

/** #2092 A conversation of Cloud Chat that is no topic of a group: a direct chat, a group DM, a private or public channel. */
data class OtherChat(val channelId: String, val title: String, val kind: String, val source: String)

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
    /** #2092 every other conversation of Cloud Chat (plain chats in the list). */
    val others: List<OtherChat> = emptyList(),
    /** #2092 one line per source that is down, keyed by [Sources]: shown on that source's entries only. */
    val sourceNotes: Map<String, String> = emptyMap(),
    /** #2092 true while the data is the saved copy (offline cache) and not yet confirmed by a source. */
    val offline: Boolean = false,
    /** #2103 P3 the chats whose loaded messages may not be all of them (a "Load older" row is drawn at the top of their thread). */
    val older: Set<String> = emptySet(),
)

/** One row of the chat list. [openId] is the group id, or the DM's key. */
data class ChatRow(
    val key: String, val isGroup: Boolean, val name: String, val avatar: String,
    val topicLine: String, val sender: String, val preview: String, val atMs: Long, val unread: Int, val folders: Set<String>,
    /** A group none of whose topics is bound to a server channel yet. */
    val waiting: Boolean = false,
    /** #2092 [Sources] of the conversation ("" = the declared default) and its kind: `dm`, `group` (topics), `chat` (a plain Cloud Chat conversation). */
    val source: String = "",
    val kind: String = "",
)

/** #2092 A message found by the list's search: [rowKey] opens its chat, [chat] is that chat's name. */
data class MessageHit(val rowKey: String, val chat: String, val message: TopicMessage)

/** #2083 Pure: the chat list and its folder tabs (Telegram's), from [TopicsData]. */
object TopicsView {
    const val FOLDER_ALL = "all"
    const val FOLDER_UNREAD = "unread"
    const val FOLDER_DM = "dm"
    const val DM_KEY = "direct"
    /** #2092 the row key of a plain Cloud Chat conversation: this prefix + its channel id. */
    const val OTHER_PREFIX = "chat:"

    /** The rows, newest activity first; a chat with no post yet sorts last. */
    fun rows(d: TopicsData): List<ChatRow> {
        val out = ArrayList<ChatRow>()
        d.dm?.let { dm ->
            val last = dm.channelId?.let { d.last[it] }
            out += ChatRow(DM_KEY, false, dm.label, initial(dm.label), "", last?.sender.orEmpty(), last?.text.orEmpty(), last?.atMs ?: 0L,
                dm.channelId?.let { d.unread[it] }.orZero(), setOf(FOLDER_DM) + d.decl.dmFolders, source = dm.channelId?.let { sourceOf(it) }.orEmpty(), kind = "dm")
        }
        for (g in d.groups) {
            val bound = g.topics.filter { it.bound }
            val latest = bound.mapNotNull { t -> d.last[t.channelId]?.let { t to it } }.maxByOrNull { it.second.atMs }
            val declared = d.decl.groups.firstOrNull { it.g == g.g }?.folders.orEmpty()
            out += ChatRow(g.g, true, g.gn, initial(g.gn), latest?.first?.marker?.let { topicTag(it) }.orEmpty(), latest?.second?.sender.orEmpty(), latest?.second?.text.orEmpty(),
                latest?.second?.atMs ?: 0L, bound.sumOf { t -> d.unread[t.channelId].orZero() }, declared.toSet(), g.waiting,
                source = bound.firstOrNull()?.channelId?.let { sourceOf(it) }.orEmpty(), kind = "group")
        }
        for (o in d.others) {
            val last = d.last[o.channelId]
            out += ChatRow(OTHER_PREFIX + o.channelId, false, o.title, initial(o.title), "", last?.sender.orEmpty(), last?.text.orEmpty(), last?.atMs ?: 0L,
                d.unread[o.channelId].orZero(), if (o.kind == "dm") setOf(FOLDER_DM) else emptySet(), source = o.source, kind = if (o.kind == "dm") "dm" else "chat")
        }
        return out.sortedByDescending { it.atMs }
    }

    /** #2092 The source a channel id belongs to: the feed's ids carry its prefix, everything else is Cloud Chat. */
    fun sourceOf(channelId: String): String = if (channelId.startsWith(FeedBackend.FEED_PREFIX)) Sources.FEED else Sources.CHAT

    /** #2092 The row (chat) a channel's messages are shown in: the DM, the group of a topic, or the plain chat. */
    fun rowKeyOf(d: TopicsData, channelId: String): String? = when {
        d.dm?.channelId == channelId -> DM_KEY
        else -> d.groups.firstOrNull { g -> g.topics.any { it.channelId == channelId } }?.g ?: d.others.firstOrNull { it.channelId == channelId }?.let { OTHER_PREFIX + it.channelId }
    }

    /**
     * #2092 Message search: every message whose text (or attachment name) contains [query] (case-insensitive, at least 2 characters), newest first,
     * with the chat it is in. The chat-name filter of the list stays as it was; this adds the messages.
     */
    fun searchMessages(d: TopicsData, query: String, limit: Int = 50): List<MessageHit> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val name = { key: String -> if (key == DM_KEY) d.dm?.label.orEmpty() else d.groups.firstOrNull { it.g == key }?.gn ?: d.others.firstOrNull { OTHER_PREFIX + it.channelId == key }?.title.orEmpty() }
        return d.messages.flatMap { (c, ms) -> val key = rowKeyOf(d, c); if (key == null) emptyList() else ms.filter { m -> m.text.contains(q, true) || m.files.any { it.name.contains(q, true) } }.map { MessageHit(key, name(key), it) } }
            .sortedByDescending { it.message.atMs }.take(limit)
    }

    /** #2092 The message [m] answers, if it is loaded (the quoted line above a reply). */
    fun repliedTo(d: TopicsData, m: TopicMessage): TopicMessage? =
        if (m.replyTo.isEmpty()) null else d.messages[m.channelId]?.firstOrNull { it.id == m.replyTo }

    /** #2103 P6 The top of the reply chain [m] belongs to (itself when it answers nothing or its parent is not loaded). Loop-proof. */
    fun threadRoot(d: TopicsData, m: TopicMessage): TopicMessage {
        val all = d.messages[m.channelId].orEmpty().associateBy { it.id }
        var cur = m; val seen = hashSetOf(m.id)
        while (cur.replyTo.isNotEmpty()) { val up = all[cur.replyTo] ?: break; if (!seen.add(up.id)) break; cur = up }
        return cur
    }

    /** #2103 P6 The thread view of [m]: its root first, then every message that answers it, directly or through another reply, oldest first. */
    fun replyThread(d: TopicsData, m: TopicMessage): List<TopicMessage> {
        val root = threadRoot(d, m)
        val all = d.messages[m.channelId].orEmpty()
        val ids = hashSetOf(root.id); var grew = true
        while (grew) { grew = false; for (x in all) if (x.replyTo in ids && ids.add(x.id)) grew = true }
        return listOf(root) + all.filter { it.id in ids && it.id != root.id }.sortedBy { it.atMs }
    }

    /** #2103 P6 How many messages answer [m], directly or through another reply (the "N replies" chip of a bubble; 0 = no chip). */
    fun replyCount(d: TopicsData, m: TopicMessage): Int {
        val all = d.messages[m.channelId].orEmpty()
        val ids = hashSetOf(m.id); var grew = true
        while (grew) { grew = false; for (x in all) if (x.replyTo in ids && ids.add(x.id)) grew = true }
        return ids.size - 1
    }

    /** #2092 The quick emoji of the reaction row, as the server's emoji names with the character they draw. */
    val QUICK_REACTIONS: List<Pair<String, String>> = listOf("thumbsup" to "\uD83D\uDC4D", "heart" to "\u2764\uFE0F", "joy" to "\uD83D\uDE02", "tada" to "\uD83C\uDF89", "eyes" to "\uD83D\uDC40", "white_check_mark" to "\u2705")

    /** The character of an emoji name (the quick ones; any other name shows as `:name:`). */
    fun emojiChar(name: String): String = QUICK_REACTIONS.firstOrNull { it.first == name }?.second ?: ":$name:"

    /** The rows of one folder: All every chat, Unread the chats with unread posts, DM the direct chats, any other the rows that declare it. */
    fun inFolder(rows: List<ChatRow>, folder: String): List<ChatRow> = when (folder) {
        FOLDER_ALL -> rows
        FOLDER_UNREAD -> rows.filter { it.unread > 0 }
        FOLDER_DM -> rows.filter { it.kind == "dm" }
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
