package com.diegonmarcos.superapp.chat

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * #2092 THE C3 BOT FEED: the c3-bot's third, direct delivery path (beside Telegram and Cloud Chat). Every c3-bot message reaches the
 * c3bot-relay's feed with its DM / group / topic / thread ids and polls; c3-public-api serves it behind the fleet bearer, so a client
 * reads the C3 Bot with NO Mattermost account. This file is the pure part (items and their JSON) plus the small HTTP client.
 */
data class FeedFile(val name: String, val size: Long, val mime: String, val caption: String, val expired: Boolean = false)

/** #2103 P6 one emoji on an item and who reacted with it (`me` = the owner, a session tag, `c3-bot`), in first-reaction order. */
data class FeedReactor(val emoji: String, val by: List<String>)

/** #2103 P6 an earlier text of an edited or deleted item ([rev] it had, [atMs] when that text was written). */
data class FeedVersion(val rev: Int, val atMs: Long, val text: String)

data class FeedPoll(val pollId: String, val telegramPollId: String?, val question: String, val options: List<String>, val multiple: Boolean, val chosen: List<Int>)

/**
 * One feed item. [kind] is `text`, `poll`, `file` (an attachment) or `owner` (the owner wrote it in a client). [surface] is `dm` or
 * `group`; [topic] is the topic key of a group message (null in the DM). [seq] moves when the item changes (a poll vote), [id] never does.
 */
data class FeedItem(
    val seq: Long, val id: String, val atMs: Long, val rev: Int, val kind: String, val surface: String, val chatId: String,
    val threadId: Int?, val topic: String?, val topicLabel: String?, val from: String, val text: String,
    val replyTo: String? = null, val poll: FeedPoll? = null, val file: FeedFile? = null,
    /** The emoji names with at least one reactor (what an older relay sent: the owner's own reactions). */
    val reactions: List<String> = emptyList(),
    /** #2103 P6 every reactor per emoji; empty from an older relay, where [reactions] are the owner's. */
    val reactors: List<FeedReactor> = emptyList(),
    /** #2103 P6 when the item was last edited (null = never) and every earlier text, oldest first (the relay keeps them all). */
    val editedAtMs: Long? = null,
    val versions: List<FeedVersion> = emptyList(),
    /** #2103 P6 a tombstone: the author deleted it; the relay keeps it (text moved into [versions]) and every reader hides it. */
    val deleted: Boolean = false,
    val deletedAtMs: Long? = null,
    val deletedBy: String? = null,
) {
    /** #2103 P6 who reacted with [emoji]: the relay's reactors, else (an older relay) the owner when the name is listed. */
    fun reactorsOf(emoji: String): List<String> = reactors.firstOrNull { it.emoji == emoji }?.by ?: if (emoji in reactions) listOf(ME) else emptyList()
    /** Every emoji with its reactors, from either shape. */
    fun allReactors(): List<FeedReactor> = reactors.ifEmpty { reactions.map { FeedReactor(it, listOf(ME)) } }

    companion object {
        /** How the relay names the owner as author and as reactor. */
        const val ME = "me"
    }
}

data class FeedPage(val items: List<FeedItem>, val cursor: Long, val head: Long)

object C3BotFeedJson {
    fun item(o: JSONObject): FeedItem {
        val p = o.optJSONObject("poll")
        val f = o.optJSONObject("file")
        return FeedItem(
            seq = o.optLong("seq"), id = o.optString("id"), atMs = o.optLong("ts"), rev = o.optInt("rev", 1), kind = o.optString("kind", "text"),
            surface = o.optString("surface", "dm"), chatId = o.optString("chat_id"), threadId = if (o.isNull("thread_id") || !o.has("thread_id")) null else o.optInt("thread_id"),
            topic = o.optString("topic").ifEmpty { null }, topicLabel = o.optString("topic_label").ifEmpty { null },
            from = o.optString("from", "c3-bot"), text = o.optString("text"), replyTo = o.optString("reply_to").ifEmpty { null },
            poll = p?.let {
                FeedPoll(
                    it.optString("poll_id"), it.optString("telegram_poll_id").ifEmpty { null }, it.optString("question"),
                    it.optJSONArray("options").strings(), it.optBoolean("multiple"), it.optJSONArray("chosen").ints(),
                )
            },
            file = f?.let { FeedFile(it.optString("name"), it.optLong("size"), it.optString("mime"), it.optString("caption"), it.optBoolean("expired")) },
            reactions = o.optJSONArray("reactions").strings(),
            reactors = o.optJSONArray("reactors").let { a -> if (a == null) emptyList() else (0 until a.length()).mapNotNull { k -> a.optJSONObject(k)?.let { r -> FeedReactor(r.optString("emoji"), r.optJSONArray("by").strings()) } }.filter { it.emoji.isNotEmpty() } },
            editedAtMs = if (o.isNull("edited_at") || !o.has("edited_at")) null else o.optLong("edited_at"),
            versions = o.optJSONArray("versions").let { a -> if (a == null) emptyList() else (0 until a.length()).mapNotNull { k -> a.optJSONObject(k)?.let { v -> FeedVersion(v.optInt("rev"), v.optLong("ts"), v.optString("text")) } } },
            deleted = o.optBoolean("deleted"),
            deletedAtMs = if (o.isNull("deleted_at") || !o.has("deleted_at")) null else o.optLong("deleted_at"),
            deletedBy = o.optString("deleted_by").ifEmpty { null },
        )
    }

    /** #2103 The item as the feed writes it ([item] reads it back unchanged): the app's durable copy of the feed is stored in this shape. */
    fun toJson(i: FeedItem): JSONObject {
        val o = JSONObject().put("seq", i.seq).put("id", i.id).put("ts", i.atMs).put("rev", i.rev).put("kind", i.kind).put("surface", i.surface)
            .put("chat_id", i.chatId).put("thread_id", i.threadId ?: JSONObject.NULL).put("from", i.from).put("text", i.text)
        i.topic?.let { o.put("topic", it) }; i.topicLabel?.let { o.put("topic_label", it) }; i.replyTo?.let { o.put("reply_to", it) }
        i.poll?.let { p ->
            o.put("poll", JSONObject().put("poll_id", p.pollId).put("telegram_poll_id", p.telegramPollId ?: "").put("question", p.question)
                .put("options", JSONArray(p.options)).put("multiple", p.multiple).put("chosen", JSONArray(p.chosen)))
        }
        i.file?.let { f -> o.put("file", JSONObject().put("name", f.name).put("size", f.size).put("mime", f.mime).put("caption", f.caption).put("expired", f.expired)) }
        if (i.reactions.isNotEmpty()) o.put("reactions", JSONArray(i.reactions))
        if (i.reactors.isNotEmpty()) o.put("reactors", JSONArray(i.reactors.map { JSONObject().put("emoji", it.emoji).put("by", JSONArray(it.by)) }))
        i.editedAtMs?.let { o.put("edited_at", it) }
        if (i.versions.isNotEmpty()) o.put("versions", JSONArray(i.versions.map { JSONObject().put("rev", it.rev).put("ts", it.atMs).put("text", it.text) }))
        if (i.deleted) o.put("deleted", true)
        i.deletedAtMs?.let { o.put("deleted_at", it) }
        i.deletedBy?.let { o.put("deleted_by", it) }
        return o
    }

    /** `{ok, head, cursor, items:[...]}`; a malformed item is skipped, never an exception for the rest. */
    fun page(json: String): FeedPage {
        val o = JSONObject(json)
        val a = o.optJSONArray("items") ?: JSONArray()
        return FeedPage((0 until a.length()).mapNotNull { runCatching { item(a.getJSONObject(it)) }.getOrNull() }.filter { it.id.isNotEmpty() }, o.optLong("cursor"), o.optLong("head"))
    }

    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }
    private fun JSONArray?.ints(): List<Int> = if (this == null) emptyList() else (0 until length()).map { optInt(it) }
}

/** What a reader needs from the feed (the HTTP client in the app, a fake in the JVM tests). Every call BLOCKS. */
interface C3BotFeedApi {
    fun read(after: Long, waitS: Int = 0, limit: Int = 200): FeedPage
    fun answer(pollId: String, optionIds: List<Int>)
    /** The owner writes: the DM when [topic] is null, else that group topic (its key); returns the stored item's id. */
    fun send(text: String, topic: String?, replyTo: String?, id: String): String
    fun file(id: String): ByteArray
    /** The owner sends an attachment ([bytes] as [name], [caption] under it): the DM when [topic] is null, else that group topic; returns the stored item's id. */
    fun sendFile(name: String, mime: String, bytes: ByteArray, caption: String, topic: String?, replyTo: String?, id: String): String
    /** My reaction [emoji] (a name) on item [id], on or off. */
    fun react(id: String, emoji: String, on: Boolean)
    /** #2103 P3 the page of history just older than [before] (oldest first); `cursor` is the oldest seq returned. */
    fun older(before: Long, limit: Int = 100): FeedPage = throw FeedException(0, "Older history is not available")
    /** #2103 P8 the server's search over the whole stored feed, newest first. */
    fun search(q: String, limit: Int = 50): List<FeedItem> = emptyList()
    /** #2103 P4 my read mark of one chat on the server ([chatId] null = the DM, [threadId] null = General); it never moves back. */
    fun markRead(chatId: String?, threadId: Int?, seq: Long) {}
    /** #2103 P6 edit my own item [id] to [text] (the relay keeps every earlier text). */
    fun edit(id: String, text: String): Unit = throw FeedException(0, "Editing is not available on this feed")
    /** #2103 P6 delete my own item [id]: the relay keeps a tombstone, every reader hides it. */
    fun delete(id: String): Unit = throw FeedException(0, "Deleting is not available on this feed")
}

/**
 * The error of a feed call: [code] is the HTTP status, 0 for "no base answered". [body] is the start of the server's own answer (its error
 * shape names who refused: the edge, c3-public-api or the relay; never a credential, the servers return none) and [location] the target
 * of a redirect that was not followed (the edge's sign-in page when the bearer is missing or not accepted).
 */
class FeedException(
    val code: Int, message: String, val body: String = "", val location: String = "",
    /** #2103 the bearer is not on the phone: no request was made (the delivery state, never a server refusal). */
    val missingBearer: Boolean = false,
) : IOException(message) {
    /** #2103 A 3xx: the edge sent the sign-in page instead of the feed (no bearer, or one it does not accept). Never followed. */
    val signIn: Boolean get() = code in 300..399
}

/** #2103 One feed exchange as the transport answered it: a redirect is never followed, so a 3xx arrives here with its [location]. */
class FeedReply(val code: Int, val body: ByteArray, val location: String = "")

/**
 * #2103 How the feed client reaches one base. The app hands the fleet's shared transport (libs:fleet-endpoints `FleetHttp.routed`: mesh
 * first through `EndpointRouter`, the public leg as fallback); [PlainFeedTransport] is one direct leg. Either way the caller's headers (the
 * bearer) go on every leg and a redirect is NEVER followed. BLOCKS; an [IOException] when nothing answered.
 */
fun interface FeedTransport {
    fun exchange(method: String, url: String, headers: Map<String, String>, body: ByteArray?, contentType: String?, readTimeoutMs: Int): FeedReply
}

/** #2103 One direct leg over HttpURLConnection, redirects off (HttpURLConnection follows them by default and would read a sign-in page). */
object PlainFeedTransport : FeedTransport {
    override fun exchange(method: String, url: String, headers: Map<String, String>, body: ByteArray?, contentType: String?, readTimeoutMs: Int): FeedReply {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.instanceFollowRedirects = false
            c.requestMethod = method; c.connectTimeout = 8_000; c.readTimeout = readTimeoutMs
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) {
                c.doOutput = true; c.setFixedLengthStreamingMode(body.size)
                if (contentType != null) c.setRequestProperty("Content-Type", contentType)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val bytes = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            return FeedReply(code, bytes, c.getHeaderField("Location").orEmpty())
        } finally { c.disconnect() }
    }
}

/**
 * BLOCKS. [bases] are the feed endpoints in order (`.../c3bot/feed` without the trailing path): the fleet catalogue's c3-public-api
 * address first (the [transport] takes it mesh first, public second), then any further edge route. A network failure, a 5xx, and a 3xx
 * or 4xx of any base but the last move to the next one; the last base's answer is final (and when the last base did not answer at all,
 * the earlier base's HTTP refusal is the error, since it names the fault). [bearer] is read per call and sent as `Authorization: Bearer`
 * on every base and every leg when there is one (#2200 the mesh leg needs none: blank = no header); nothing here stores or logs it. No redirect is ever followed.
 */
class C3BotFeedClient(
    private val bases: List<String>,
    private val transport: FeedTransport = PlainFeedTransport,
    private val bearer: () -> String,
) : C3BotFeedApi {
    private fun <T> over(path: String, f: (String) -> T): T {
        val list = bases.map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }
        if (list.isEmpty()) throw FeedException(0, "No feed address is declared")
        var refusal: FeedException? = null
        var last: Throwable? = null
        for ((i, b) in list.withIndex()) {
            val isLast = i == list.lastIndex
            try { return f(b + path) } catch (e: FeedException) {
                if (isLast) throw e
                if (e.code !in 500..599 && e.code != 0) refusal = e
                last = e
            } catch (e: IOException) { last = e }
        }
        throw refusal ?: (last as? FeedException) ?: FeedException(0, "The feed did not answer")
    }

    /** GET feed?after=&wait=: items changed after [after] (long-poll [waitS] seconds when none). */
    override fun read(after: Long, waitS: Int, limit: Int): FeedPage =
        C3BotFeedJson.page(over("?after=$after&wait=$waitS&limit=$limit") { get(it, (waitS + 15) * 1000).toString(Charsets.UTF_8) })

    /** POST feed/answer: my vote on a feed poll (option indexes; empty retracts). */
    override fun answer(pollId: String, optionIds: List<Int>) {
        over("/answer") { post(it, JSONObject().put("poll_id", pollId).put("option_ids", JSONArray(optionIds)).toString()) }
    }

    /** POST feed/send: the owner writes (the DM when [topic] is null, else that group topic by key); returns the stored item's id. */
    override fun send(text: String, topic: String?, replyTo: String?, id: String): String {
        val b = JSONObject().put("text", text).put("id", id)
        if (topic != null) b.put("topic", topic)
        if (replyTo != null) b.put("reply_to", replyTo)
        return over("/send") { post(it, b.toString()) }.let { JSONObject(it).optString("id", id) }
    }

    /** POST feed/send/file: the raw bytes with the item fields in the query (the caption is base64, so any text survives the URL). */
    override fun sendFile(name: String, mime: String, bytes: ByteArray, caption: String, topic: String?, replyTo: String?, id: String): String {
        fun e(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
        val q = StringBuilder("?id=${e(id)}&filename=${e(name)}&mime=${e(mime)}")
        if (topic != null) q.append("&topic=${e(topic)}")
        if (replyTo != null) q.append("&reply_to=${e(replyTo)}")
        if (caption.isNotEmpty()) q.append("&caption=${e(java.util.Base64.getEncoder().encodeToString(caption.toByteArray(Charsets.UTF_8)))}")
        return over("/send/file$q") { exec(it, "POST", null, 60_000, bytes).toString(Charsets.UTF_8) }.let { JSONObject(it).optString("id", id) }
    }

    override fun react(id: String, emoji: String, on: Boolean) {
        over("/react") { post(it, JSONObject().put("id", id).put("emoji", emoji).put("on", on).toString()) }
    }

    /** #2103 P3 GET feed?before=: the history just older than [before] (no wait); same bases, bearer and no-redirect rule as every call. */
    override fun older(before: Long, limit: Int): FeedPage =
        C3BotFeedJson.page(over("?before=$before&limit=$limit") { get(it, 20_000).toString(Charsets.UTF_8) })

    /** #2103 P8 GET feed/search?q=: the server's search over the stored feed, newest first. */
    override fun search(q: String, limit: Int): List<FeedItem> =
        C3BotFeedJson.page(over("/search?q=${java.net.URLEncoder.encode(q, "UTF-8")}&limit=$limit") { get(it, 20_000).toString(Charsets.UTF_8) }).items

    /** #2103 P4 POST feed/read: my read mark of one chat (the DM when [chatId] is null). */
    override fun markRead(chatId: String?, threadId: Int?, seq: Long) {
        val b = JSONObject().put("seq", seq)
        if (chatId != null) b.put("chat_id", chatId)
        if (threadId != null) b.put("thread_id", threadId)
        over("/read") { post(it, b.toString()) }
    }

    /** #2103 P6 POST feed/edit: my own item's new text (the relay refuses anyone else's item with 403). */
    override fun edit(id: String, text: String) {
        over("/edit") { post(it, JSONObject().put("id", id).put("text", text).toString()) }
    }

    /** #2103 P6 POST feed/delete: my own item becomes a tombstone (nothing is hard-deleted on the relay). */
    override fun delete(id: String) {
        over("/delete") { post(it, JSONObject().put("id", id).toString()) }
    }

    /** GET feed/file/<id>: the attachment's bytes. */
    override fun file(id: String): ByteArray = over("/file/$id") { get(it, 60_000) }

    private fun get(url: String, readTimeoutMs: Int): ByteArray = exec(url, "GET", null, readTimeoutMs)
    private fun post(url: String, body: String): String = exec(url, "POST", body, 20_000).toString(Charsets.UTF_8)

    private fun exec(url: String, method: String, body: String?, readTimeoutMs: Int, raw: ByteArray? = null): ByteArray {
        // #2200 the private mesh is token-free: with no bearer the request still goes (mesh first, no Authorization header) and the mesh leg
        // answers; only the public leg needs the bearer. A refusal then is reported as the missing bearer (the delivery state), never as a server fault.
        val tok = bearer()
        val headers = if (tok.isBlank()) mapOf("Accept" to "application/json") else mapOf("Accept" to "application/json", "Authorization" to "Bearer $tok")
        val r = when {
            raw != null -> transport.exchange(method, url, headers, raw, "application/octet-stream", readTimeoutMs)
            body != null -> transport.exchange(method, url, headers, body.toByteArray(Charsets.UTF_8), "application/json", readTimeoutMs)
            else -> transport.exchange(method, url, headers, null, null, readTimeoutMs)
        }
        if (r.code !in 200..299) throw FeedException(r.code, "Feed HTTP ${r.code}", r.body.toString(Charsets.UTF_8).take(300), r.location,
            missingBearer = tok.isBlank() && (r.code in 300..399 || r.code in 401..403))
        return r.body
    }
}
