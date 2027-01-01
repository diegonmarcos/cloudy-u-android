package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.MattermostPoll
import com.diegonmarcos.superapp.chat.json.*

/** #2092 OFFLINE CACHE: what [TopicsModel] last loaded, saved as one JSON string and read back at start, so the chats open with no network. */
data class TopicsSnapshot(
    val me: String, val meName: String, val channels: List<ChatChannel>, val dm: ChatChannel?, val others: List<ChatChannel>,
    val posts: Map<String, List<ChatPost>>, val names: Map<String, String>, val reads: Map<String, Long>, val totals: Map<String, Long>, val savedAt: Long,
)

/** Where the snapshot lives (a file in the app's private storage in the app, memory in the JVM tests). */
interface TopicsCache {
    fun read(): String?
    fun write(json: String)
}

object TopicsSnapshots {
    const val VERSION = 1
    /** Per chat, how many of the newest posts are kept (the cache stays small). */
    const val KEEP = 40

    fun encode(s: TopicsSnapshot): String = JSONObject().put("v", VERSION).put("me", s.me).put("meName", s.meName).put("savedAt", s.savedAt)
        .put("channels", jsonArray(s.channels.map { channel(it) })).put("dm", s.dm?.let { channel(it) } ?: jsonNull).put("others", jsonArray(s.others.map { channel(it) }))
        .put("posts", JSONObject().also { o -> s.posts.forEach { (c, ps) -> o.put(c, jsonArray(ps.takeLast(KEEP).map { post(it) })) } })
        .put("names", obj(s.names)).put("reads", obj(s.reads)).put("totals", obj(s.totals)).toString()

    /** null for anything unreadable or of another version: a bad cache is never an error, the app just starts without it. */
    fun decode(json: String?): TopicsSnapshot? = runCatching {
        val o = JSONObject(json ?: return null)
        if (o.optInt("v") != VERSION) return null
        fun map(k: String): JSONObject = o.optJSONObject(k) ?: JSONObject()
        TopicsSnapshot(
            o.getString("me"), o.optString("meName"), o.getJSONArray("channels").objs().map { channel(it) }, o.optJSONObject("dm")?.let { channel(it) },
            o.optJSONArray("others")?.objs().orEmpty().map { channel(it) },
            map("posts").let { p -> p.keys().asSequence().associateWith { k -> p.getJSONArray(k).objs().map { post(it) } } },
            map("names").let { n -> n.keys().asSequence().associateWith { n.getString(it) } },
            map("reads").let { n -> n.keys().asSequence().associateWith { n.getLong(it) } },
            map("totals").let { n -> n.keys().asSequence().associateWith { n.getLong(it) } }, o.optLong("savedAt"),
        )
    }.getOrNull()

    private fun obj(m: Map<String, Any>) = JSONObject().also { o -> m.forEach { (k, v) -> o.put(k, v) } }

    private fun JSONArray.objs(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private fun channel(c: ChatChannel) = JSONObject().put("id", c.id).put("name", c.name).put("purpose", c.purpose).put("total", c.total).put("source", c.source).put("kind", c.kind).put("title", c.title)
    private fun channel(o: JSONObject) = ChatChannel(o.getString("id"), o.optString("name"), o.optString("purpose"), o.optLong("total"), o.optString("source", Sources.CHAT), o.optString("kind", "channel"), o.optString("title"))

    private fun post(p: ChatPost) = JSONObject().put("id", p.id).put("c", p.channelId).put("u", p.userId).put("m", p.message).put("at", p.atMs).put("sys", p.system).put("re", p.replyTo)
        .put("rx", jsonArray(p.reactions.map { JSONObject().put("e", it.emoji).put("n", it.count).put("me", it.mine) }))
        .put("fl", jsonArray(p.files.map { JSONObject().put("id", it.id).put("n", it.name).put("s", it.size).put("t", it.mime).put("x", it.expired) }))
        .also { o -> p.poll?.let { o.put("poll", poll(it)) } }
    private fun post(o: JSONObject) = ChatPost(
        o.getString("id"), o.getString("c"), o.optString("u"), o.optString("m"), o.optLong("at"), o.optBoolean("sys"), o.optJSONObject("poll")?.let { poll(it) }, o.optString("re"),
        o.optJSONArray("rx")?.objs().orEmpty().map { ChatReaction(it.getString("e"), it.optInt("n", 1), it.optBoolean("me")) },
        o.optJSONArray("fl")?.objs().orEmpty().map { ChatFile(it.getString("id"), it.optString("n"), it.optLong("s"), it.optString("t"), it.optBoolean("x")) },
    )

    private fun poll(p: MattermostPoll) = JSONObject().put("id", p.pollId).put("tg", p.telegramPollId ?: jsonNull).put("q", p.question).put("o", jsonArray(p.options)).put("mu", p.multiple).put("cl", p.closed)
        .put("v", JSONObject().also { o -> p.votes.forEach { (i, us) -> o.put(i.toString(), jsonArray(us)) } }).put("a", jsonArray(p.actionIds))
    private fun poll(o: JSONObject) = MattermostPoll(
        o.optString("id"), if (o.isNull("tg")) null else o.optString("tg").ifEmpty { null }, o.optString("q"), o.getJSONArray("o").let { a -> (0 until a.length()).map { a.getString(it) } },
        o.optBoolean("mu"), o.optBoolean("cl"),
        o.optJSONObject("v")?.let { v -> v.keys().asSequence().mapNotNull { k -> k.toIntOrNull()?.let { i -> i to v.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } } } }.toMap() }.orEmpty(),
        o.optJSONArray("a")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty(),
    )
}
