package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Obsv > Alerts as a CHANNEL READER, the pure half (no Android; AlertsFeedTest runs it as it is): how the phone reads the ntfy topics
 * and what it keeps.
 *
 * ## Why the old read returned HTTP 429
 * ntfy rate limits per VISITOR (the caller's address): a burst of 60 requests, then one more every 10 s (infra-obs_ntfy server.yml), and
 * at most 30 live subscriptions. The channel page was served by c3-infra-api, which re-read every topic over `since=168h` and shared its
 * visitor with every other client behind the same mesh address; a refresh storm or a 40-topic poll drained the bucket and ntfy answered
 * 429. Nothing remembered what had been read, so every refresh asked for the whole week again.
 *
 * ## What the phone does instead
 * - ONE request per [BATCH] topics (`GET /<t1>,<t2>,.../json?poll=1&since=<cursor>`, ntfy takes several topics in one request);
 * - an incremental cursor: after a read the topics are synced up to that moment, the next read asks only for what is newer;
 * - a cache on disk, shown first with an "as of HH:MM" stamp, so the page reads with no network at all;
 * - a floor between reads ([MIN_INTERVAL_S]) and, on 429, a back-off that honours Retry-After and survives a restart ([Cache.notBeforeS]).
 */
object AlertsFeed {
    /** Topics per request: below ntfy's default subscription limit (30). */
    const val BATCH = 25
    /** What the first read of a topic asks for (ntfy parses s/m/h, never d). */
    const val FIRST_SINCE = "168h"
    const val WINDOW_S = 7L * 86_400
    /** Clock-skew and same-second overlap: the cursor is this much older than the last read; posts are de-duplicated by id. */
    const val OVERLAP_S = 120L
    const val KEEP_PER_TOPIC = 300
    const val MIN_INTERVAL_S = 60L
    const val PAGE = 30
    const val MAX_BACKOFF_S = 3_600L

    data class Post(
        val id: String, val topic: String, val time: Long, val title: String?, val message: String, val priority: Int, val tags: List<String>,
        val click: String? = null, val attachment: String? = null, val attachmentName: String? = null,
    )

    /** The reader's disk state: posts per topic (newest first), when each topic was last synced, when the last good read was, and the back-off. */
    data class Cache(
        val posts: Map<String, List<Post>> = emptyMap(), val syncedAt: Map<String, Long> = emptyMap(), val asOfS: Long? = null,
        val notBeforeS: Long = 0, val failures: Int = 0, val lastError: String? = null,
    )

    /** One way to reach ntfy: [base] without trailing slash, and whether it takes the fleet bearer (the public route) or none (the mesh). */
    data class Leg(val name: String, val base: String, val bearer: Boolean)
    data class Raw(val code: Int, val body: String, val retryAfter: String? = null)
    /** The one network seam; throws on a transport failure. */
    fun interface Transport { fun get(leg: Leg, url: String): Raw }

    private val json = Json { ignoreUnknownKeys = true }

    // ── the read ─────────────────────────────────────────────────────────────────────────────────────────────────────

    fun batches(topics: List<String>, size: Int = BATCH): List<List<String>> = topics.distinct().chunked(size)

    /** The cursor of one batch: the oldest sync of its topics (minus the overlap), or the first-read window when any topic was never read. */
    fun sinceFor(cache: Cache, topics: List<String>): String {
        val at = topics.map { cache.syncedAt[it] ?: return FIRST_SINCE }
        return ((at.minOrNull() ?: return FIRST_SINCE) - OVERLAP_S).coerceAtLeast(0).toString()
    }

    fun pollUrl(base: String, topics: List<String>, since: String): String =
        "${base.trimEnd('/')}/${topics.joinToString(",")}/json?poll=1&since=$since"

    fun parsePosts(body: String): List<Post> = body.lineSequence().mapNotNull { line ->
        if (line.isBlank()) return@mapNotNull null
        val o = runCatching { json.parseToJsonElement(line) as? JsonObject }.getOrNull() ?: return@mapNotNull null
        if (o.s("event") != "message") return@mapNotNull null
        val att = o["attachment"] as? JsonObject
        Post(o.s("id"), o.s("topic"), o.l("time") ?: 0, o.s("title").ifEmpty { null }, o.s("message"), (o.l("priority") ?: 3).toInt(),
            (o["tags"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }, o.s("click").ifEmpty { null },
            att?.s("url")?.ifEmpty { null }, att?.s("name")?.ifEmpty { null })
    }.filter { it.id.isNotEmpty() && it.topic.isNotEmpty() }.toList()

    /** Fold [incoming] into [cache]: de-duplicated by id, newest first, [KEEP_PER_TOPIC] per topic, nothing older than the window. */
    fun merge(cache: Cache, incoming: List<Post>, nowS: Long): Cache {
        val by = cache.posts.toMutableMap()
        for ((t, ps) in incoming.groupBy { it.topic }) by[t] = ((by[t].orEmpty() + ps).distinctBy { it.id })
        val kept = by.mapValues { (_, ps) -> ps.filter { it.time >= nowS - WINDOW_S }.sortedByDescending { it.time }.take(KEEP_PER_TOPIC) }.filterValues { it.isNotEmpty() }
        return cache.copy(posts = kept)
    }

    // ── rate limit ───────────────────────────────────────────────────────────────────────────────────────────────────

    /** Retry-After as seconds: a number, or an HTTP date relative to [nowS]; null when absent or unreadable. */
    fun retryAfterS(header: String?, nowS: Long): Long? {
        val h = header?.trim().orEmpty()
        if (h.isEmpty()) return null
        h.toLongOrNull()?.let { return it.coerceAtLeast(0) }
        return runCatching {
            val f = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("GMT") }
            (f.parse(h)!!.time / 1000 - nowS).coerceAtLeast(0)
        }.getOrNull()
    }

    /** The wait after a 429: the server's Retry-After when it sent one, else 30 s doubling per consecutive failure; never more than an hour. */
    fun backoffS(retryAfter: String?, failures: Int, nowS: Long): Long =
        (retryAfterS(retryAfter, nowS) ?: (30L shl failures.coerceIn(0, 7))).coerceIn(5, MAX_BACKOFF_S)

    /** Whether a read may go out now: not inside a back-off, and (unless forced) not within [MIN_INTERVAL_S] of the last good read. */
    fun due(cache: Cache, nowS: Long, force: Boolean): Boolean =
        nowS >= cache.notBeforeS && (force || cache.asOfS == null || nowS - cache.asOfS >= MIN_INTERVAL_S)

    data class SyncResult(val cache: Cache, val requests: Int, val leg: String?, val rateLimited: Boolean)

    /**
     * One sync of [topics] over [legs]: batches of [BATCH], the cursor of each, mesh legs first. A 429 stops the whole sync at once (no other
     * leg or batch is tried: the bucket is shared) and arms the back-off; a leg that fails otherwise hands over to the next one; when every
     * leg of the first batch fails the others are not tried either. Nothing is requested inside a back-off.
     */
    fun sync(cache: Cache, topics: List<String>, legs: List<Leg>, transport: Transport, nowS: Long, force: Boolean = false): SyncResult {
        if (topics.isEmpty()) return SyncResult(cache, 0, null, false)
        if (!due(cache, nowS, force)) return SyncResult(cache, 0, null, false)
        var c = cache
        var requests = 0
        var usedLeg: String? = null
        var okBatches = 0
        var error: String? = null
        batches@ for (batch in batches(topics)) {
            val since = sinceFor(c, batch)
            for (leg in legs) {
                val raw = try { requests++; transport.get(leg, pollUrl(leg.base, batch, since)) }
                catch (t: Throwable) { error = "${leg.name}: ${t.javaClass.simpleName}"; continue }
                when {
                    raw.code == 429 -> {
                        val wait = backoffS(raw.retryAfter, c.failures, nowS)
                        return SyncResult(c.copy(notBeforeS = nowS + wait, failures = c.failures + 1, lastError = "rate limited by ntfy (HTTP 429), next read in ${wait}s"), requests, leg.name, true)
                    }
                    raw.code in 200..299 -> {
                        c = merge(c, parsePosts(raw.body), nowS)
                        c = c.copy(syncedAt = c.syncedAt + batch.associateWith { nowS })
                        usedLeg = leg.name; okBatches++
                        continue@batches
                    }
                    else -> error = "${leg.name}: HTTP ${raw.code}"
                }
            }
            if (okBatches == 0) break@batches
        }
        c = if (okBatches > 0) c.copy(asOfS = nowS, failures = 0, notBeforeS = 0, lastError = if (okBatches < batches(topics).size) error else null)
        else c.copy(lastError = error ?: "no ntfy route configured", notBeforeS = nowS + 15)
        return SyncResult(c, requests, usedLeg, false)
    }

    // ── disk ─────────────────────────────────────────────────────────────────────────────────────────────────────────

    fun toJson(c: Cache): String = buildJsonObject {
        put("version", 1)
        c.asOfS?.let { put("as_of", it) }
        put("not_before", c.notBeforeS); put("failures", c.failures); c.lastError?.let { put("last_error", it) }
        put("synced", buildJsonObject { c.syncedAt.forEach { (k, v) -> put(k, v) } })
        put("posts", buildJsonObject {
            c.posts.forEach { (t, ps) ->
                put(t, buildJsonArray {
                    ps.forEach { p ->
                        add(buildJsonObject {
                            put("id", p.id); put("time", p.time); p.title?.let { put("title", it) }; put("message", p.message); put("priority", p.priority)
                            putJsonArray("tags") { p.tags.forEach { add(JsonPrimitive(it)) } }
                            p.click?.let { put("click", it) }; p.attachment?.let { put("att", it) }; p.attachmentName?.let { put("att_name", it) }
                        })
                    }
                })
            }
        })
    }.toString()

    fun fromJson(text: String?): Cache {
        val o = runCatching { json.parseToJsonElement(text.orEmpty()) as? JsonObject }.getOrNull() ?: return Cache()
        val posts = (o["posts"] as? JsonObject).orEmpty().mapValues { (t, arr) ->
            (arr as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { p ->
                Post(p.s("id"), t, p.l("time") ?: 0, p.s("title").ifEmpty { null }, p.s("message"), (p.l("priority") ?: 3).toInt(),
                    (p["tags"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }, p.s("click").ifEmpty { null }, p.s("att").ifEmpty { null }, p.s("att_name").ifEmpty { null })
            }
        }
        val synced = (o["synced"] as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.longOrNull?.let { k to it } }.toMap()
        return Cache(posts, synced, o.l("as_of"), o.l("not_before") ?: 0, (o.l("failures") ?: 0).toInt(), o.s("last_error").ifEmpty { null })
    }

    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.l(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }
}

/**
 * The reader's view of the cache: rows per channel (name, group, unread, last post and its title), the order, the search and the group filter,
 * the header counts, and the read state. Read state is this device's own: per channel, the time of the newest post it has seen.
 */
object AlertsReader {
    data class Row(val channel: Alerts.Channel, val unread: Int, val lastTime: Long?, val lastTitle: String?, val posts7d: Int)
    data class GroupStat(val group: String, val unread: Int, val posts: Int)

    fun postsOf(c: Alerts.Channel, cache: AlertsFeed.Cache): List<AlertsFeed.Post> = c.topic?.let { cache.posts[it] }.orEmpty()

    /** Posts newer than the channel's last read (never read = all of them). */
    fun unread(posts: List<AlertsFeed.Post>, lastReadS: Long?): Int = posts.count { it.time > (lastReadS ?: 0L) }

    fun rows(channels: List<Alerts.Channel>, cache: AlertsFeed.Cache, reads: Map<String, Long>, nowS: Long): List<Row> = channels.map { c ->
        val ps = postsOf(c, cache)
        val newest = ps.maxByOrNull { it.time }
        Row(c, unread(ps, reads[c.id]), newest?.time, newest?.let { (it.title ?: it.message).lineSequence().firstOrNull().orEmpty() }, ps.count { it.time >= nowS - AlertsFeed.WINDOW_S })
    }

    /** Latest activity first; a channel with no post sinks, alphabetical among themselves. */
    fun sorted(rows: List<Row>): List<Row> = rows.sortedWith(compareByDescending<Row> { it.lastTime ?: Long.MIN_VALUE }.thenBy { it.channel.label.lowercase() })

    /** The filter: [query] in the name, group or last title; [group] blank = every group. A filter, never navigation. */
    fun filtered(rows: List<Row>, query: String, group: String): List<Row> {
        val q = query.trim().lowercase()
        return rows.filter { r ->
            (group.isEmpty() || r.channel.group.ifEmpty { r.channel.kind } == group) &&
                (q.isEmpty() || listOf(r.channel.label, r.channel.name, r.channel.group, r.lastTitle.orEmpty()).any { it.lowercase().contains(q) })
        }
    }

    fun groupOf(c: Alerts.Channel): String = c.group.ifEmpty { c.kind }
    fun groups(rows: List<Row>): List<String> = rows.map { groupOf(it.channel) }.distinct().sorted()

    /** Per group: unread and posts in 7 days, largest first. */
    fun groupStats(rows: List<Row>): List<GroupStat> =
        rows.groupBy { groupOf(it.channel) }.map { (g, rs) -> GroupStat(g, rs.sumOf { it.unread }, rs.sumOf { it.posts7d }) }.sortedWith(compareByDescending<GroupStat> { it.posts }.thenBy { it.group })

    fun totalUnread(rows: List<Row>): Int = rows.sumOf { it.unread }

    /** Opening a channel reads it: the time of its newest cached post (or [nowS] for an empty one), never moving backwards. */
    fun markRead(reads: Map<String, Long>, c: Alerts.Channel, cache: AlertsFeed.Cache, nowS: Long): Map<String, Long> {
        val newest = postsOf(c, cache).maxOfOrNull { it.time } ?: nowS
        return reads + (c.id to maxOf(newest, reads[c.id] ?: 0L))
    }

    fun markAllRead(reads: Map<String, Long>, channels: List<Alerts.Channel>, cache: AlertsFeed.Cache, nowS: Long): Map<String, Long> =
        channels.fold(reads) { acc, c -> markRead(acc, c, cache, nowS) }

    /** One page of a channel's posts (newest first): the first [shown] of the cache, and whether more are held. */
    fun page(posts: List<AlertsFeed.Post>, shown: Int): Pair<List<AlertsFeed.Post>, Boolean> = posts.sortedByDescending { it.time }.let { it.take(shown) to (it.size > shown) }

    /** "as of HH:MM" in [zone] (the device's by default). */
    fun asOf(epochS: Long?, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String? = epochS?.let {
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).apply { timeZone = zone }.format(java.util.Date(it * 1000))
    }
}
