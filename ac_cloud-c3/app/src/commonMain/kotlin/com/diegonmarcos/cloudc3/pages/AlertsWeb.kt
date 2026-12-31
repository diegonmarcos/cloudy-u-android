package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.fleetString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * #2490 the browser's read of the channel reader. ntfy answers a browser with `access-control-allow-origin: *`, which a signed-in request may not
 * use, so the page reads the posts through c3-infra-api with the session: `source` (with posts) for every row's post times and last title, and
 * `messages` for the posts of the channel that is open. Both become the [AlertsFeed.Cache] the APK's screens draw.
 */
object AlertsApi {
    private fun obj(text: String?): JsonObject? = runCatching { Json.parseToJsonElement(text.orEmpty()) as? JsonObject }.getOrNull()
    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.list(k: String): List<JsonObject> = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    /** The list answer as a cache: one post per time of each topic (the newest carries the last title), stamped [readAtS]. */
    fun listCache(body: String?, readAtS: Long): AlertsFeed.Cache {
        val o = obj(body) ?: return AlertsFeed.Cache()
        val posts = o.list("rows").mapNotNull { r ->
            val topic = r.s("topic").ifEmpty { return@mapNotNull null }
            val times = (r["times"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.longOrNull }.sortedDescending()
            if (times.isEmpty()) return@mapNotNull null
            topic to times.mapIndexed { i, t ->
                AlertsFeed.Post("$topic:$t:$i", topic, t, r.s("last_title").takeIf { i == 0 && it.isNotEmpty() }, "",
                    (if (i == 0) r.s("last_priority").toIntOrNull() else null) ?: 3, emptyList(), null, null, null)
            }
        }.toMap()
        return AlertsFeed.Cache(posts, asOfS = readAtS.takeIf { it > 0 }, lastError = o.s("read_error").ifEmpty { null })
    }

    /** The posts of one channel's `messages` answer, newest first; null when the answer is not one. */
    fun messages(body: String, topic: String): List<AlertsFeed.Post>? {
        val o = obj(body) ?: return null
        if (o["messages"] !is JsonArray) return null
        return o.list("messages").map { m ->
            AlertsFeed.Post(m.s("id"), topic, m.s("time").toLongOrNull() ?: 0L, m.s("title").ifEmpty { null }, m.s("message"), m.s("priority").toIntOrNull() ?: 3,
                (m["tags"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }, null, null, null)
        }.sortedByDescending { it.time }
    }

    fun encodeReads(m: Map<String, Long>): String = buildJsonObject { m.forEach { (k, v) -> put(k, v) } }.toString()
    fun decodeReads(text: String?): Map<String, Long> = obj(text).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.longOrNull?.let { k to it } }.toMap()
}

/** The Channels page of [section] in the browser, cache first; the read state is this browser's own. */
@Composable
internal fun AlertsWebPage(section: String, platform: AppPlatform, live: FleetLive) {
    val decl = remember { Alerts.decl(Declarations.uiSectionsJson) }
    val kv = remember(platform) { platform.kv("c3_alerts") }
    val layout = remember { Alerts.layout(Declarations.alertChannels) }
    val noTopics = fleetString("alerts_no_topics")
    var list by remember { mutableStateOf(kv.getString("list")) }
    var readAt by remember { mutableStateOf(kv.getString("list_at")?.toLongOrNull() ?: 0L) }
    var reads by remember { mutableStateOf(AlertsApi.decodeReads(kv.getString("read"))) }
    var posts by remember { mutableStateOf<Map<String, List<AlertsFeed.Post>>>(emptyMap()) }
    var opened by remember { mutableStateOf<String?>(null) }
    var why by remember { mutableStateOf<String?>(null) }
    var postsWhy by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val snap = remember(list) { list?.let { runCatching { Alerts.parseLive(it, layout) }.getOrNull() } ?: Alerts.parseBaked(Declarations.alertChannels, noTopics) }
    LaunchedEffect(refresh) {
        when (val r = live.get(decl.source)) {
            is FleetLive.Result.Body -> if (runCatching { Alerts.parseLive(r.text, layout) }.isSuccess) {
                list = r.text; readAt = C3Clock.nowMs() / 1000; why = null
                kv.putString("list", r.text); kv.putString("list_at", readAt.toString())
            } else why = "channel list not readable"
            is FleetLive.Result.Failed -> why = r.why
        }
    }
    LaunchedEffect(opened, refresh) {
        val channel = snap.channels.firstOrNull { it.id == opened } ?: return@LaunchedEffect
        val topic = channel.topic ?: return@LaunchedEffect
        when (val r = live.get(Alerts.messagesPath(decl, channel.id))) {
            is FleetLive.Result.Body -> AlertsApi.messages(r.text, topic).let { got ->
                if (got != null) { posts = posts + (topic to got); postsWhy = null } else postsWhy = "posts not readable"
            }
            is FleetLive.Result.Failed -> postsWhy = r.why
        }
    }
    val listed = remember(list, readAt) { AlertsApi.listCache(list, readAt) }
    // the open channel shows only its real posts, never the rows' stand-ins
    val openTopic = snap.channels.firstOrNull { it.id == opened }?.topic
    val cache = listed.copy(posts = listed.posts + posts + listOfNotNull(openTopic?.let { it to posts[it].orEmpty() }))
    val now = C3Clock.nowMs() / 1000
    fun keep(m: Map<String, Long>) { reads = m; kv.putString("read", AlertsApi.encodeReads(m)) }
    AlertsBody(section, snap, cache, reads, now, listOfNotNull(why, listed.lastError, postsWhy).joinToString("\n").ifEmpty { null },
        onOpenChannel = { c -> keep(AlertsReader.markRead(reads, c, cache, C3Clock.nowMs() / 1000)); opened = c.id },
        onMarkAllRead = { keep(AlertsReader.markAllRead(reads, snap.channels, cache, C3Clock.nowMs() / 1000)) },
        onRefresh = { refresh++ })
}
