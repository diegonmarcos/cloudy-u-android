package com.diegonmarcos.cloudnews

import androidx.compose.ui.graphics.ImageBitmap
import com.diegonmarcos.superapp.news.core.DynamicChannels
import com.diegonmarcos.superapp.news.core.EventCalendarConfig
import com.diegonmarcos.superapp.news.core.EventCalendars
import com.diegonmarcos.superapp.news.core.GdeltArticle
import com.diegonmarcos.superapp.news.core.IcsParser
import com.diegonmarcos.superapp.news.core.NewsChannelConfig
import com.diegonmarcos.superapp.news.core.NewsSourceConfig
import com.diegonmarcos.superapp.news.core.NewsSourcesConfig
import com.diegonmarcos.superapp.news.core.NewsTopicsConfig
import com.diegonmarcos.superapp.news.core.RssParser
import com.diegonmarcos.superapp.news.core.SavedEvent
import com.diegonmarcos.superapp.news.core.TimelinePoint
import com.diegonmarcos.superapp.news.core.ToneEntry
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** What the browser host is given by the page it runs in. */
interface BrowserDoor {
    /** code -1 when the browser got no answer (offline, or a site that refuses cross-site pages). [session]: a fleet route, so the sign-in cookie goes along. */
    suspend fun request(url: String, method: String = "GET", bearer: String? = null, body: String? = null, session: Boolean = false): Pair<Int, String>
    fun read(key: String): String?
    fun write(key: String, value: String)
    fun secret(name: String): String
    /** A blank [value] forgets it. */
    fun setSecret(name: String, value: String)

    /** data/<name>.json as the build baked it; "news-base" is the declared news service. */
    fun doc(name: String): String
    fun open(url: String)
    fun share(title: String, url: String) {}
    fun copy(text: String) {}
    fun now(): Long
    suspend fun picture(url: String, minSide: Int): ImageBitmap?
}

/**
 * The browser's [AppHost]: what the news engine APK does on the phone, done by the page itself over the same declarations, readers
 * (libs:news-core) and answer shapes. Choices and caches live in the browser's storage. What a browser cannot reach is said, never
 * shown as empty.
 */
class BrowserHost(private val door: BrowserDoor, private val scope: CoroutineScope) : AppHost {
    private val sources: List<NewsSourceConfig> by lazy { NewsSourcesConfig.parseSources(door.doc("sources")) }
    private val bakedTopics by lazy { NewsTopicsConfig.parseTopics(door.doc("topics")) }
    private val bakedApi by lazy { NewsTopicsConfig.parseApi(door.doc("topics"), door.doc("news-base")) }
    private val calendars: List<EventCalendarConfig> by lazy { EventCalendars.parse(door.doc("events")) }

    private var running = false
    private var ok = 0
    private var failed = 0
    private var messages: List<String> = emptyList()
    private var lastFetch = 0L
    private val calendarRows = mutableMapOf<String, Pair<Long, String>>()

    private fun element(raw: String?): JsonElement? = raw?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }
    private fun obj(raw: String?): JsonObject = element(raw) as? JsonObject ?: JsonObject(emptyMap())
    private fun rows(raw: String?): List<JsonObject> = (element(raw) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    private fun JsonObject.text(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()
    private fun answer(pair: Pair<String, JsonElement>): String = JsonObject(mapOf(pair)).toString()
    private fun yes(): String = answer("ok" to JsonPrimitive(true))
    private fun no(why: String): String = buildJsonObject { put("ok", false); put("error", why) }.toString()

    // -- the News wire -------------------------------------------------------------------------------------------------

    override suspend fun call(method: String, vararg args: String): String = when (method) {
        "sources" -> sourcesAnswer()
        "activeSource" -> answer("id" to JsonPrimitive(source().id))
        "setSource" -> yes().also { door.write("news.source", args[0]) }
        "activeChannel" -> answer("id" to JsonPrimitive(channel(source())))
        "setChannel" -> yes().also { door.write("news.channel." + source().id, args[0]) }
        "topics" -> buildJsonArray {
            topics().forEach { add(buildJsonObject { put("topic", it.topic); put("label", it.label); put("enabled", it.enabled); put("custom", it.custom) }) }
        }.toString()
        "setTopicEnabled" -> yes().also { editTopics { o -> o.toggle("off", args[0], args[1] != "true") } }
        "addTopic" -> answer("topic" to JsonPrimitive(addTopic(args[0], args[1])))
        "removeTopic" -> answer("topic" to JsonPrimitive(removeTopic(args[0])))
        "articles" -> articles(args[0], args[1].toIntOrNull() ?: 0)
        "timeline" -> door.read(cacheKey("timeline", source().id, args[0])) ?: "[]"
        "tone" -> door.read(cacheKey("tone", source().id, args[0])) ?: "[]"
        "refresh" -> refresh()
        "refreshStatus" -> buildJsonObject {
            put("running", running); put("ok", ok); put("failed", failed)
            putJsonArray("messages") { messages.forEach { add(JsonPrimitive(it)) } }
            put("lastFetch", lastFetch.toString())
        }.toString()
        "config" -> api().let { buildJsonObject { put("base", it.first); put("refreshSeconds", it.second); put("maxArticles", it.third) }.toString() }
        "setConfig" -> setConfig(args[0])
        "saved" -> door.read("news.saved") ?: "[]"
        "toggleSaved" -> toggle("news.saved", "url", GdeltArticle.fromJson(obj(args[0])).toJsonElement())
        "savedEvents" -> door.read("news.savedEvents") ?: "[]"
        "isEventSaved" -> answer("saved" to JsonPrimitive(rows(door.read("news.savedEvents")).any { it.text("id") == args[0] }))
        "saveEvent" -> element(args[0]).let { it as? JsonObject }?.let { toggle("news.savedEvents", "id", SavedEvent.fromJson(it).toJsonElement()) }
            ?: no("bad payload")
        "events" -> calendarEvents(args[0].toLongOrNull() ?: 0L, args[1].toLongOrNull() ?: Long.MAX_VALUE)
        else -> answer("error" to JsonPrimitive("unknown method $method"))
    }

    /** Adds the row, or takes it out when its [id] is there; answers the new state. */
    private fun toggle(key: String, id: String, row: JsonObject): String {
        val all = rows(door.read(key))
        val there = all.any { it.text(id) == row.text(id) }
        door.write(key, JsonArray(if (there) all.filter { it.text(id) != row.text(id) } else listOf(row) + all).toString())
        return answer("saved" to JsonPrimitive(!there))
    }

    private fun source(): NewsSourceConfig {
        val id = door.read("news.source") ?: NewsSourcesConfig.parseDefaultSource(door.doc("sources"))
        return sources.firstOrNull { it.id == id } ?: sources.first()
    }

    private fun channelsFor(s: NewsSourceConfig): List<NewsChannelConfig> {
        val list = when {
            s.queryDriven -> listOf(NewsChannelConfig(ALL_CHANNELS, "All")) + topics().map { NewsChannelConfig(it.topic, it.label) }
            s.dynamicChannels -> DynamicChannels.parse(door.read("news.channels." + s.id).orEmpty(), s.base)
            else -> s.channels
        }
        return list.ifEmpty { listOf(NewsChannelConfig(s.id, s.label, s.url)) }
    }

    private fun channel(s: NewsSourceConfig): String = door.read("news.channel." + s.id) ?: channelsFor(s).first().id

    private fun sourcesAnswer(): String = buildJsonArray {
        sources.forEach { s ->
            add(
                buildJsonObject {
                    put("id", s.id); put("label", s.label); put("kind", s.kind); put("queryDriven", s.queryDriven)
                    putJsonArray("capabilities") { s.capabilities.forEach { add(JsonPrimitive(it)) } }
                    put("requiresMesh", s.requiresMesh)
                    putJsonArray("channels") {
                        channelsFor(s).forEach { c ->
                            add(buildJsonObject { put("id", c.id); put("label", c.label); c.group?.takeIf { it.isNotBlank() }?.let { put("group", it) } })
                        }
                    }
                },
            )
        }
    }.toString()

    // -- topics: the baked list under the reader's changes ------------------------------------------------------------

    private data class Topic(val topic: String, val label: String, val enabled: Boolean, val custom: Boolean)

    private fun topics(): List<Topic> {
        val o = obj(door.read("news.topics"))
        val off = o.names("off")
        val removed = o.names("removed")
        val added = (o["added"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        return bakedTopics.filter { it.topic !in removed }.map { Topic(it.topic, it.label, it.topic !in off, false) } +
            added.map { Topic(it.text("topic"), it.text("label"), it.text("topic") !in off, true) }
    }

    private fun JsonObject.names(key: String): Set<String> = (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.toSet()

    private fun MutableMap<String, JsonElement>.toggle(key: String, value: String, present: Boolean) {
        val set = JsonObject(this).names(key).toMutableSet()
        if (present) set.add(value) else set.remove(value)
        this[key] = JsonArray(set.map { JsonPrimitive(it) })
    }

    private fun editTopics(change: (MutableMap<String, JsonElement>) -> Unit) {
        val o = obj(door.read("news.topics")).toMutableMap()
        change(o)
        door.write("news.topics", JsonObject(o).toString())
    }

    private fun addedRows(): List<JsonObject> = (obj(door.read("news.topics"))["added"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

    /** The engine's answers: "" done, else why not. */
    private fun addTopic(topic: String, label: String): String {
        val key = topic.trim()
        if (key.isEmpty()) return "topic is required"
        if (bakedTopics.any { it.topic == key }) {
            if (key !in obj(door.read("news.topics")).names("removed")) return "topic already exists"
            editTopics { it.toggle("removed", key, false) }
            return ""
        }
        if (addedRows().any { it.text("topic") == key }) return "topic already exists"
        val row = buildJsonObject { put("topic", key); put("label", label.trim().ifEmpty { key }) }
        editTopics { it["added"] = JsonArray(addedRows() + row) }
        return ""
    }

    private fun removeTopic(topic: String): String {
        val key = topic.trim()
        val custom = addedRows().any { it.text("topic") == key }
        if (!custom && bakedTopics.none { it.topic == key }) return "unknown topic"
        editTopics { o ->
            if (custom) o["added"] = JsonArray(addedRows().filter { it.text("topic") != key }) else o.toggle("removed", key, true)
            o.toggle("off", key, false)
        }
        return ""
    }

    // -- config and articles ------------------------------------------------------------------------------------------

    /** base, refresh seconds, max articles: the declared values under the reader's own. */
    private fun api(): Triple<String, Int, Int> {
        val o = obj(door.read("news.config"))
        return Triple(
            o.text("base").ifBlank { bakedApi.base },
            o.text("refreshSeconds").toIntOrNull() ?: bakedApi.refreshSeconds,
            o.text("maxArticles").toIntOrNull() ?: bakedApi.maxArticles,
        )
    }

    private fun setConfig(raw: String): String {
        val o = element(raw) as? JsonObject ?: return no("bad payload")
        val base = o.text("base").trim()
        if (base.isNotEmpty() && !base.startsWith("http://") && !base.startsWith("https://")) return no("base must be http:// or https://")
        door.write("news.config", o.toString())
        return yes()
    }

    private fun cacheKey(kind: String, source: String, topic: String) = "news.cache.$kind.$source::$topic"

    private fun cached(source: String, topic: String): List<GdeltArticle> =
        rows(door.read(cacheKey("articles", source, topic))).map { GdeltArticle.fromJson(it) }

    private fun articles(channelArg: String, limit: Int): String {
        val s = source()
        val id = channelArg.ifBlank { channel(s) }
        val list = if (s.queryDriven && id == ALL_CHANNELS) {
            topics().filter { it.enabled }.flatMap { cached(s.id, it.topic) }.distinctBy { it.url }
        } else {
            cached(s.id, id)
        }
        return JsonArray(list.sortedByDescending { it.seendate }.take(limit.takeIf { it > 0 } ?: api().third).map { it.toJsonElement() }).toString()
    }

    // -- refresh ------------------------------------------------------------------------------------------------------

    private fun refresh(): String {
        if (running) return answer("started" to JsonPrimitive(false))
        running = true
        scope.launch {
            var done = 0
            val why = mutableListOf<String>()
            try {
                jobs(source()).forEach { (name, work) ->
                    try {
                        work()
                        done++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        why += "$name: ${e.message ?: e.toString()}"
                    }
                }
            } finally {
                ok = done; failed = why.size; messages = why; lastFetch = door.now(); running = false
            }
        }
        return answer("started" to JsonPrimitive(true))
    }

    private suspend fun body(url: String, session: Boolean): String {
        val (code, text) = door.request(url, session = session)
        check(code != -1) { "the browser got no answer (offline, or the site refuses cross-site pages)" }
        check(code in 200..299) { "HTTP $code" }
        return text
    }

    private fun envelope(text: String, key: String): List<JsonObject> {
        val e = element(text.trim()) ?: error("the answer is not JSON")
        return ((e as? JsonArray) ?: (e as? JsonObject)?.get(key) as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
    }

    private fun keep(source: String, topic: String, list: List<GdeltArticle>) =
        door.write(cacheKey("articles", source, topic), JsonArray(list.take(api().third).map { it.toJsonElement() }).toString())

    /** What one refresh reads: the engine's scope (every enabled topic of a query source, else the channel on screen). */
    private suspend fun jobs(s: NewsSourceConfig): List<Pair<String, suspend () -> Unit>> {
        val wanted = topics().filter { it.enabled }
        return when {
            s.isGdelt -> {
                val (base, _, max) = api()
                val root = base.trimEnd('/')
                wanted.map { t ->
                    t.label to suspend {
                        val q = encodePart(t.topic)
                        keep(s.id, t.topic, envelope(body("$root/articles?q=$q&limit=$max", true), "articles").map { GdeltArticle.fromJson(it) })
                        if (s.hasTimeline) {
                            val line = envelope(body("$root/timeline?q=$q", true), "timeline").map { TimelinePoint.fromJson(it).toJsonElement() }
                            door.write(cacheKey("timeline", s.id, t.topic), JsonArray(line).toString())
                        }
                        if (s.hasTone) {
                            val tone = envelope(body("$root/tone?q=$q", true), "tone").map { ToneEntry.fromJson(it).toJsonElement() }
                            door.write(cacheKey("tone", s.id, t.topic), JsonArray(tone).toString())
                        }
                    }
                }
            }
            s.queryDriven -> wanted.map { t -> t.label to suspend { keep(s.id, t.topic, RssParser.parse(body(s.url.replace("{query}", encodePart(t.topic)), false))) } }
            else -> {
                var found = ""
                if (s.dynamicChannels) {
                    runCatching { body(s.channelsUrl, true) }.onSuccess { door.write("news.channels." + s.id, it) }.onFailure { found = it.message.orEmpty() }
                }
                val id = channel(s)
                val row = channelsFor(s).firstOrNull { it.id == id } ?: channelsFor(s).first()
                listOf(
                    row.label to suspend {
                        check(row.url.isNotBlank()) { "no feed address" + if (found.isEmpty()) "" else " (channel list: $found)" }
                        keep(s.id, row.id, RssParser.parse(body(row.url, s.requiresMesh)))
                    },
                )
            }
        }
    }

    private suspend fun calendarEvents(from: Long, to: Long): String {
        val found = mutableListOf<JsonObject>()
        calendars.filter { it.enabled }.forEach { c ->
            val now = door.now()
            val held = calendarRows[c.id]?.takeIf { now - it.first < c.refreshHours * HOUR }?.second
                ?: runCatching { body(c.url, false) }.getOrNull()?.also { calendarRows[c.id] = now to it }
                ?: return@forEach
            IcsParser.parse(held, c.id).filter { it.endUtcMillis > from && it.startUtcMillis < to }.forEach { e ->
                found += buildJsonObject {
                    put("id", e.id); put("calendarId", e.calendarId); put("title", e.title); put("location", e.location)
                    put("start", e.startUtcMillis); put("end", e.endUtcMillis); put("allDay", e.allDay)
                }
            }
        }
        return JsonArray(found.sortedBy { it.text("start").toLongOrNull() ?: 0L }).toString()
    }

    // -- the other tabs -----------------------------------------------------------------------------------------------

    override fun openExternal(url: String) { if (url.startsWith("https://") || url.startsWith("http://")) door.open(url) }
    override fun share(title: String, url: String) = door.share(title, url)
    override fun copy(text: String) = door.copy(text)
    override fun now(): Long = door.now()
    override suspend fun image(url: String, minSide: Int): ImageBitmap? = door.picture(url, minSide)
    override fun savedChanged() = Unit
    override suspend fun stored(key: String): String? = door.read(key)
    override suspend fun store(key: String, value: String) = door.write(key, value)

    override fun config(): String = door.doc("media")
    override fun eventConfig(): String = door.doc("event-finder")
    override fun sourceDecl(): String = door.doc("source-decl")

    override suspend fun fetch(url: String, force: Boolean): String {
        check(MEDIA_PREFIXES.any { url.startsWith(it) }) { "this request is not allowed" }
        val asked = if (KEY_SLOT in url) {
            val key = door.secret(YOUTUBE_KEY)
            check(key.isNotBlank()) { "no YouTube Data API key is stored" }
            url.replace(KEY_SLOT, encodePart(key))
        } else {
            url
        }
        return body(asked, false)
    }

    override fun remembered(key: String): String? = door.read("news.handle.$key")
    override fun remember(key: String, value: String) = door.write("news.handle.$key", value)
    override fun hasKey(): Boolean = door.secret(YOUTUBE_KEY).isNotBlank()
    override fun resumeSec(id: String): Int = 0

    /** No in-app player in the page: a video opens on YouTube. */
    override fun play(url: String, slot: MediaSlot): Boolean = false
    override fun playerMode(mini: Boolean, slot: MediaSlot) = Unit

    override suspend fun eventFetch(ticketer: String, request: String, force: Boolean): String {
        val row = (obj(eventConfig())["ticketers"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().firstOrNull { it.text("id") == ticketer }
            ?: return no("unknown ticketer")
        val hosts = ((row["fetch"] as? JsonObject)?.get("hosts") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        val req = obj(request)
        val url = req.text("url")
        if (!url.startsWith("https://") || url.removePrefix("https://").substringBefore('/').substringBefore('?') !in hosts) {
            return no("this address is not declared for this ticketer")
        }
        val key = door.secret("event.$ticketer")
        if (KEY_SLOT in url && key.isBlank()) return no("no key stored for $ticketer")
        val (code, text) = door.request(url.replace(KEY_SLOT, encodePart(key)), req.text("method").ifEmpty { "GET" }, body = req.text("body").ifEmpty { null })
        if (code !in 200..299) return no(if (code == -1) "this site refuses cross-site pages; the phone app reads it" else "HTTP $code")
        return buildJsonObject { put("ok", true); put("status", code); put("body", text); put("age_ms", 0) }.toString()
    }

    override fun hasEventKey(id: String): Boolean = door.secret("event.$id").isNotBlank()

    // -- Apify --------------------------------------------------------------------------------------------------------

    private val apify: JsonObject by lazy { obj(sourceDecl())["apify"] as? JsonObject ?: JsonObject(emptyMap()) }

    /** The declared backends a page can reach: Apify Cloud and the fleet's own runner; the phone's browsers are the phone's. */
    private fun backends(): List<JsonObject> =
        (apify["backends"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().filter { it.text("id") in WEB_BACKENDS }

    private fun backend(): String = door.read("news.apify.backend") ?: apify.text("default_backend").ifEmpty { "cloud" }

    private fun selfUrl(): String = door.read("news.apify.selfUrl")
        ?: backends().firstOrNull { it.text("id") == SELF }?.text("default_url").orEmpty()

    private fun apifyConfig(): String = buildJsonObject {
        putJsonArray("backends") {
            backends().forEach { b ->
                add(buildJsonObject { put("id", b.text("id")); put("label", b.text("label")); put("selfHosted", b.text("id") == SELF); put("cloudflare", false) })
            }
        }
        put("hasToken", JsonObject(backends().associate { it.text("id") to JsonPrimitive(door.secret("apify." + it.text("id")).isNotBlank()) }))
        put("backend", backend()); put("selfUrl", selfUrl()); put("accountId", ""); put("cfMode", "worker"); put("workerUrl", "")
    }.toString()

    override fun configure(method: String, vararg args: String): String = when (method) {
        "setKey" -> args[0].trim().let { v -> if (v.any { it.isWhitespace() }) no("a key has no spaces") else yes().also { door.setSecret(YOUTUBE_KEY, v) } }
        "apifyConfig" -> apifyConfig()
        "apifySetBackend" -> yes().also { door.write("news.apify.backend", args[0]) }
        "apifySetSelfUrl" -> if (args[0].startsWith("https://")) yes().also { door.write("news.apify.selfUrl", args[0].trim()) } else no("https only")
        "apifySetToken" -> yes().also { door.setSecret("apify." + args[0], args[1].trim()) }
        else -> no("not available in a browser")
    }

    override suspend fun apifyRun(source: String, actor: String, input: String, cacheHours: Double, force: Boolean): String {
        fun refuse(why: String, code: String) = buildJsonObject { put("ok", false); put("error", why); put("code", code) }.toString()
        val row = (obj(sourceDecl())["sources"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .firstOrNull { it.text("id") == source && it.text("method") == "apify" }
        if (row == null) return refuse("source $source is not a declared Apify source", "not-declared")
        val name = actor.takeIf { ACTOR_ID.matches(it) } ?: row.text("actor")
        if (!ACTOR_ID.matches(name)) return refuse("no actor id", "no-actor")
        val id = backend()
        val chosen = backends().firstOrNull { it.id() == id } ?: return refuse("this backend is not available in a browser", "error")
        val token = door.secret("apify.$id")
        if (token.isBlank()) return refuse("no token stored for ${chosen.text("label")}", "no-token")
        val api = (if (id == SELF) selfUrl().trimEnd('/') else chosen.text("api").trimEnd('/')).let { if (it.endsWith("/v2")) it else "$it/v2" }
        if (!api.startsWith("https://")) return refuse("https only", "insecure")
        val url = "$api/acts/${name.replace('/', '~')}/run-sync-get-dataset-items?format=json&clean=1"
        val (code, text) = door.request(url, "POST", bearer = token, body = input)
        if (code !in 200..299) return refuse(if (code == -1) "the browser got no answer" else "HTTP $code", "error")
        val items = element(text) as? JsonArray ?: return refuse("the actor did not answer with a JSON list", "error")
        return buildJsonObject { put("ok", true); put("items", items); put("age_ms", 0) }.toString()
    }

    private fun JsonObject.id(): String = text("id")

    private companion object {
        /** The merged channel's id, the engine's (NewsEngine). */
        const val ALL_CHANNELS = "__all::channels__"
        const val KEY_SLOT = "{key}"
        const val YOUTUBE_KEY = "youtube-data-api"
        const val SELF = "selfhosted"
        const val HOUR = 3_600_000L
        val WEB_BACKENDS = listOf("cloud", SELF)
        val MEDIA_PREFIXES = listOf("https://www.youtube.com/", "https://youtube.com/", "https://www.googleapis.com/youtube/v3/videos")
        val ACTOR_ID = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    }
}
