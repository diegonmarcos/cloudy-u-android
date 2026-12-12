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

data class FeedPoll(val pollId: String, val telegramPollId: String?, val question: String, val options: List<String>, val multiple: Boolean, val chosen: List<Int>)

/**
 * One feed item. [kind] is `text`, `poll`, `file` (an attachment) or `owner` (the owner wrote it in a client). [surface] is `dm` or
 * `group`; [topic] is the topic key of a group message (null in the DM). [seq] moves when the item changes (a poll vote), [id] never does.
 */
data class FeedItem(
    val seq: Long, val id: String, val atMs: Long, val rev: Int, val kind: String, val surface: String, val chatId: String,
    val threadId: Int?, val topic: String?, val topicLabel: String?, val from: String, val text: String,
    val replyTo: String? = null, val poll: FeedPoll? = null, val file: FeedFile? = null,
    /** The emoji names I reacted with (the feed's only reactor is the owner). */
    val reactions: List<String> = emptyList(),
)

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
        )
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
}

/** The error of a feed call: [code] is the HTTP status, 0 for "no base answered". */
class FeedException(val code: Int, message: String) : IOException(message)

/**
 * BLOCKS. [bases] are the feed endpoints in order, mesh first then the public one (`.../c3bot/feed` without the trailing path); a network
 * failure or a 5xx moves to the next base, a 4xx (a refused bearer) stops: the next base would refuse it too. [bearer] is read per call
 * (Cloud Account delivers it; nothing here stores or logs it).
 */
class C3BotFeedClient(private val bases: List<String>, private val bearer: () -> String) : C3BotFeedApi {
    private fun <T> over(path: String, f: (String) -> T): T {
        var last: Throwable = FeedException(0, "No feed address is declared")
        for (b in bases.map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }) {
            try { return f(b + path) } catch (e: FeedException) { if (e.code in 400..499) throw e; last = e } catch (e: IOException) { last = e }
        }
        throw if (last is FeedException) last else FeedException(0, "The feed did not answer")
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

    /** GET feed/file/<id>: the attachment's bytes. */
    override fun file(id: String): ByteArray = over("/file/$id") { get(it, 60_000) }

    private fun get(url: String, readTimeoutMs: Int): ByteArray = exec(url, "GET", null, readTimeoutMs)
    private fun post(url: String, body: String): String = exec(url, "POST", body, 20_000).toString(Charsets.UTF_8)

    private fun exec(url: String, method: String, body: String?, readTimeoutMs: Int, raw: ByteArray? = null): ByteArray {
        val tok = bearer()
        if (tok.isBlank()) throw FeedException(401, "No fleet bearer")
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = 8_000; c.readTimeout = readTimeoutMs
            c.setRequestProperty("Accept", "application/json"); c.setRequestProperty("Authorization", "Bearer $tok")
            if (raw != null) { c.doOutput = true; c.setFixedLengthStreamingMode(raw.size); c.setRequestProperty("Content-Type", "application/octet-stream"); c.outputStream.use { it.write(raw) } }
            else if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
            val code = c.responseCode
            if (code !in 200..299) throw FeedException(code, "Feed HTTP $code")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }
}
