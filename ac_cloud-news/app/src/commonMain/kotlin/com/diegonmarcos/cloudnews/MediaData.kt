package com.diegonmarcos.cloudnews

import kotlin.time.Instant
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// #2490 the Media tab's logic, media-core.js in Kotlin: the declaration (data/media.json), YouTube's public Atom feeds merged newest first,
// the optional Data API enrichment, the chips and the card strings.

object MediaText {
    const val TITLE = "Media"
    const val REFRESH = "Refresh"
    const val RETRY = "Try again"
    const val LOADING = "Loading videos…"
    const val EMPTY = "No videos in this view."
    const val LIVE = "LIVE"
    const val NO_CHANNEL = "data/media.json declares no valid channel"
    val CHIP_LABELS = mapOf("all" to "All", "shorts" to "Shorts", "live" to "Live")
}

private const val FEED_BASE = "https://www.youtube.com/feeds/videos.xml"
private const val EMBED_BASE = "https://www.youtube-nocookie.com/embed/"
private const val API_BASE = "https://www.googleapis.com/youtube/v3/videos"
private val VIDEO_ID = Regex("^[A-Za-z0-9_-]{11}$")
private val CHANNEL_ID = Regex("^UC[0-9A-Za-z_-]{22}$")
private val PLAYLIST_ID = Regex("^[A-Za-z0-9_-]{10,60}$")
private val HANDLE = Regex("^@?[A-Za-z0-9._-]{3,30}$")
private val CHIP_KINDS = listOf("all", "shorts", "live", "category", "channel")
private const val POOL = 3

data class MediaChannel(val id: String, val label: String, val channelId: String = "", val playlistId: String = "", val handle: String = "", val category: String = "", val avatar: String = "")
data class MediaDecl(val channels: List<MediaChannel>, val chips: List<String>, val errors: List<String>)
data class Video(
    val id: String, val title: String, val url: String, val thumb: String, val published: Long, val views: Long?, val durationSec: Long?,
    val isShort: Boolean, val isLive: Boolean, val channelKey: String, val channelName: String,
)
data class MediaFeed(val videos: List<Video>, val errors: List<Pair<String, String>>)
data class MediaChip(val id: String, val kind: String, val label: String, val value: String = "")
data class VideoStats(val durationSec: Long?, val views: Long?, val isLive: Boolean)

private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
private fun JsonElement?.list(): List<JsonElement> = (this as? JsonArray).orEmpty()
private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.takeIf { it.isString || it.content != "null" }?.content.orEmpty()

fun parseMedia(json: String): MediaDecl {
    val errors = mutableListOf<String>()
    val raw = runCatching { Json.parseToJsonElement(json) }.getOrNull().obj()
    val declared = raw?.get("channels") as? JsonArray ?: return MediaDecl(emptyList(), CHIP_KINDS, listOf(if (raw == null) "not JSON" else "no channels[]"))
    val chips = raw["chips"].list().mapNotNull { (it as? JsonPrimitive)?.content }
    val seen = mutableSetOf<String>()
    val channels = mutableListOf<MediaChannel>()
    declared.forEachIndexed { i, element ->
        val c = element.obj()
        val id = c?.text("id").orEmpty()
        val where = "channels[$i]" + if (id.isNotEmpty()) " $id" else ""
        val cid = c?.text("channel_id").orEmpty()
        val pid = c?.text("playlist_id").orEmpty()
        val handle = c?.text("handle").orEmpty()
        val wrong = when {
            c == null || id.isEmpty() -> "no id"
            id in seen -> "declared twice"
            cid.isNotEmpty() && !CHANNEL_ID.matches(cid) -> "channel_id is not UC + 22 characters"
            pid.isNotEmpty() && !PLAYLIST_ID.matches(pid) -> "playlist_id is malformed"
            handle.isNotEmpty() && !HANDLE.matches(handle) -> "handle is malformed"
            cid.isEmpty() && pid.isEmpty() && handle.isEmpty() -> "needs channel_id, playlist_id or handle"
            else -> null
        }
        if (wrong != null) errors += "$where: $wrong"
        else if (c != null) {
            seen += id
            channels += MediaChannel(id, c.text("label").ifEmpty { id }, cid, pid, handle, c.text("category"), c.text("avatar").takeIf { it.startsWith("https://") }.orEmpty())
        }
    }
    return MediaDecl(channels, if (chips.isEmpty()) CHIP_KINDS else chips.filter { it in CHIP_KINDS }, errors)
}

fun feedUrl(c: MediaChannel): String = when {
    CHANNEL_ID.matches(c.channelId) -> "$FEED_BASE?channel_id=${c.channelId}"
    PLAYLIST_ID.matches(c.playlistId) -> "$FEED_BASE?playlist_id=${c.playlistId}"
    else -> ""
}

fun handleUrl(handle: String): String {
    val h = handle.trim()
    if (!HANDLE.matches(h)) return ""
    return "https://www.youtube.com/" + if (h.startsWith("@")) h else "@$h"
}

/** The official embed only; [startSec] above zero resumes. */
fun embedUrl(id: String, startSec: Int = 0): String =
    if (!VIDEO_ID.matches(id)) "" else "$EMBED_BASE$id?autoplay=1&playsinline=1" + if (startSec > 0) "&start=$startSec" else ""

fun apiUrl(ids: List<String>): String {
    val ok = ids.filter { VIDEO_ID.matches(it) }.take(50)
    return if (ok.isEmpty()) "" else "$API_BASE?part=contentDetails,statistics,snippet&id=${ok.joinToString(",")}&key={key}"
}

fun thumbHq(id: String) = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
fun thumbMax(id: String) = "https://i.ytimg.com/vi/$id/maxresdefault.jpg"

private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);")

private fun codePointText(n: Int): String? = when {
    n in 0..0xFFFF -> n.toChar().toString()
    n in 0x10000..0x10FFFF -> charArrayOf((0xD800 + ((n - 0x10000) shr 10)).toChar(), (0xDC00 + ((n - 0x10000) and 0x3FF)).toChar()).concatToString()
    else -> null
}

private fun decode(s: String): String = ENTITY.replace(s) { m ->
    when (val e = m.groupValues[1]) {
        "amp" -> "&"
        "lt" -> "<"
        "gt" -> ">"
        "quot" -> "\""
        "apos" -> "'"
        else -> (if (e[1] == 'x') e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull())?.let(::codePointText) ?: m.value
    }
}

private val CDATA = Regex("""^\s*<!\[CDATA\[([\s\S]*?)]]>\s*$""")
private const val PREFIX = "(?:[A-Za-z0-9_-]+:)?"

private fun tagText(block: String, name: String): String {
    val m = Regex("<$PREFIX$name(?:\\s[^>]*)?>([\\s\\S]*?)</$PREFIX$name>").find(block) ?: return ""
    val body = m.groupValues[1]
    return decode(CDATA.matchEntire(body)?.groupValues?.get(1) ?: body).trim()
}

private fun tagAttr(block: String, name: String, attr: String): String {
    val m = Regex("<$PREFIX$name\\b([^>]*)>").find(block) ?: return ""
    val a = Regex("\\b$attr\\s*=\\s*(\"([^\"]*)\"|'([^']*)')").find(m.groupValues[1]) ?: return ""
    return decode(a.groupValues[2].ifEmpty { a.groupValues[3] })
}

private fun authorName(block: String): String = block.indexOf("<author").let { if (it < 0) "" else tagText(block.substring(it), "name") }

private val ENTRY = Regex("""<entry\b[^>]*>([\s\S]*?)</entry>""")
private val MEDIA_GROUP = Regex("""<media:group>[\s\S]*?</media:group>""")
private val LINK = Regex("""<link\b[^>]*>""")

fun parseVideos(xml: String, channel: MediaChannel?): List<Video> {
    val first = xml.indexOf("<entry")
    if (first < 0) return emptyList()
    val author = authorName(xml.substring(0, first))
    return ENTRY.findAll(xml).mapNotNull { entry ->
        val b = entry.groupValues[1]
        val id = tagText(b, "videoId")
        if (!VIDEO_ID.matches(id)) return@mapNotNull null
        val group = MEDIA_GROUP.find(b)?.value
        val own = if (group != null) b.replace(group, "") else b
        val title = tagText(own, "title").ifEmpty { group?.let { tagText(it, "title") }.orEmpty() }
        if (title.isEmpty()) return@mapNotNull null
        var link = ""
        LINK.findAll(own).forEach { l ->
            val href = tagAttr(l.value, "link", "href")
            val rel = tagAttr(l.value, "link", "rel")
            if (href.isNotEmpty() && (link.isEmpty() || rel == "alternate" || rel.isEmpty())) link = href
        }
        if (link.isEmpty()) link = "https://www.youtube.com/watch?v=$id"
        val published = tagText(own, "published").ifEmpty { tagText(own, "updated") }
        Video(
            id = id, title = title, url = link, thumb = tagAttr(b, "thumbnail", "url").ifEmpty { thumbHq(id) },
            published = runCatching { Instant.parse(published).toEpochMilliseconds() }.getOrDefault(0L),
            views = tagAttr(b, "statistics", "views").toLongOrNull(), durationSec = null, isShort = "/shorts/" in link, isLive = false,
            channelKey = channel?.id.orEmpty(), channelName = channel?.label?.ifEmpty { null } ?: authorName(own).ifEmpty { author },
        )
    }.toList()
}

private val PAGE_IDS = listOf(
    Regex("""<link[^>]+rel=["']canonical["'][^>]+href=["']https://www\.youtube\.com/channel/(UC[0-9A-Za-z_-]{22})["']"""),
    Regex("""<meta[^>]+itemprop=["'](?:identifier|channelId)["'][^>]+content=["'](UC[0-9A-Za-z_-]{22})["']"""),
    Regex(""""externalId":"(UC[0-9A-Za-z_-]{22})""""),
    Regex(""""canonicalBaseUrl":"/channel/(UC[0-9A-Za-z_-]{22})""""),
)

fun channelIdFromHtml(html: String): String = PAGE_IDS.firstNotNullOfOrNull { it.find(html)?.groupValues?.get(1) }.orEmpty()

/** Newest first, one per video; the copy that knows more wins. */
fun mergeVideos(list: List<Video>): List<Video> {
    val best = LinkedHashMap<String, Video>()
    list.forEach { v ->
        val o = best[v.id]
        if (o == null || (v.durationSec != null && o.durationSec == null) || (v.views != null && o.views == null)) best[v.id] = v
    }
    return best.values.sortedWith(compareByDescending<Video> { it.published }.thenBy { it.id })
}

/** Every channel's feed, [POOL] at a time: one that cannot be read never empties the rest. */
suspend fun loadMediaFeed(
    channels: List<MediaChannel>,
    fetch: suspend (String) -> String,
    remembered: (String) -> String?,
    remember: (String, String) -> Unit,
): MediaFeed {
    val videos = mutableListOf<Video>()
    val errors = mutableListOf<Pair<String, String>>()
    var next = 0
    suspend fun one(c: MediaChannel) {
        var resolved = c
        if (feedUrl(c).isEmpty()) {
            val page = handleUrl(c.handle)
            require(page.isNotEmpty()) { "no channel_id, playlist_id or valid handle" }
            val key = "handle:" + page.lowercase()
            val id = remembered(key)?.takeIf { CHANNEL_ID.matches(it) } ?: channelIdFromHtml(fetch(page)).also {
                require(it.isNotEmpty()) { "no channel id on the page of ${c.handle}" }
                remember(key, it)
            }
            resolved = c.copy(channelId = id)
        }
        val found = parseVideos(fetch(feedUrl(resolved)), c)
        require(found.isNotEmpty()) { "the feed had no entries" }
        videos += found
    }
    coroutineScope {
        repeat(minOf(POOL, channels.size)) {
            launch {
                while (next < channels.size) {
                    val c = channels[next++]
                    runCatching { one(c) }.onFailure { errors += c.id to (it.message ?: it.toString()) }
                }
            }
        }
    }
    return MediaFeed(mergeVideos(videos), errors)
}

/** "No videos" is only honest when there is no source to read: otherwise it is a failure with its reason. */
fun feedFailure(channels: List<MediaChannel>, feed: MediaFeed): String {
    if (channels.isEmpty() || feed.videos.isNotEmpty()) return ""
    val why = feed.errors.firstOrNull()?.let { "${it.first}: ${it.second}" } ?: "every source answered empty"
    return "${channels.size} source(s) declared, 0 videos ($why)"
}

private val DURATION = Regex("""^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?$""")

fun parseDuration(iso: String): Long? {
    val m = DURATION.matchEntire(iso) ?: return null
    val (d, h, min, s) = m.destructured
    val total = (d.toLongOrNull() ?: 0) * 86400 + (h.toLongOrNull() ?: 0) * 3600 + (min.toLongOrNull() ?: 0) * 60 + (s.toLongOrNull() ?: 0)
    return total.takeIf { it > 0 }
}

fun parseStats(json: String): Map<String, VideoStats> {
    val items = runCatching { Json.parseToJsonElement(json) }.getOrNull().obj()?.get("items").list()
    return items.mapNotNull { element ->
        val it = element.obj() ?: return@mapNotNull null
        val id = it.text("id")
        if (!VIDEO_ID.matches(id)) return@mapNotNull null
        val live = it["snippet"].obj()?.text("liveBroadcastContent") == "live"
        val duration = if (live) null else parseDuration(it["contentDetails"].obj()?.text("duration").orEmpty())
        id to VideoStats(duration, it["statistics"].obj()?.text("viewCount")?.toLongOrNull(), live)
    }.toMap()
}

fun enrich(videos: List<Video>, stats: Map<String, VideoStats>): List<Video> = videos.map { v ->
    val e = stats[v.id] ?: return@map v
    v.copy(durationSec = e.durationSec ?: v.durationSec, views = e.views ?: v.views, isLive = e.isLive, isShort = v.isShort || (e.durationSec != null && e.durationSec <= 60))
}

fun mediaChips(order: List<String>, channels: List<MediaChannel>, videos: List<Video>): List<MediaChip> = order.flatMap { kind ->
    when (kind) {
        "all" -> listOf(MediaChip("all", kind, MediaText.CHIP_LABELS.getValue(kind)))
        "shorts" -> if (videos.any { it.isShort }) listOf(MediaChip("shorts", kind, MediaText.CHIP_LABELS.getValue(kind))) else emptyList()
        "live" -> if (videos.any { it.isLive }) listOf(MediaChip("live", kind, MediaText.CHIP_LABELS.getValue(kind))) else emptyList()
        "category" -> channels.map { it.category }.filter { it.isNotEmpty() }.distinct().map { MediaChip("cat:$it", kind, it, it) }
        "channel" -> channels.map { MediaChip("ch:${it.id}", kind, it.label, it.id) }
        else -> emptyList()
    }
}

fun filterVideos(videos: List<Video>, chip: MediaChip?, channels: List<MediaChannel>): List<Video> = when (chip?.kind) {
    "shorts" -> videos.filter { it.isShort }
    "live" -> videos.filter { it.isLive }
    "channel" -> videos.filter { it.channelKey == chip.value }
    "category" -> channels.filter { it.category == chip.value }.map { it.id }.let { ids -> videos.filter { it.channelKey in ids } }
    else -> videos
}

fun formatDuration(sec: Long?): String {
    if (sec == null || sec <= 0) return ""
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = (sec % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$s" else "$m:$s"
}

fun formatViews(n: Long?): String {
    if (n == null) return ""
    if (n == 1L) return "1 view"
    if (n < 1000) return "$n views"
    val (unit, letter) = when {
        n < 1_000_000 -> 1_000L to "K"
        n < 1_000_000_000 -> 1_000_000L to "M"
        else -> 1_000_000_000L to "B"
    }
    val tenths = n * 10 / unit
    val shown = if (tenths >= 100 || tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
    return "$shown$letter views"
}

/** The Media card's age, in words. */
fun videoAge(ms: Long, now: Long): String {
    if (ms == 0L) return ""
    val s = maxOf(0L, now - ms) / 1000
    fun ago(n: Long, w: String) = "$n $w${if (n == 1L) "" else "s"} ago"
    val day = 86400L
    return when {
        s < 60 -> "just now"
        s < 3600 -> ago(s / 60, "minute")
        s < day -> ago(s / 3600, "hour")
        s < 7 * day -> ago(s / day, "day")
        s < 30 * day -> ago(s / (7 * day), "week")
        s < 365 * day -> ago(s / (30 * day), "month")
        else -> ago(s / (365 * day), "year")
    }
}
