package com.diegonmarcos.cloudnews

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.superapp.news.core.GdeltArticle
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class FeedView(val key: String, val label: String) {
    RSS("rss", FeedText.RSS), TWEETS("tweets", FeedText.TWEETS), CARDS("cards", FeedText.CARDS)
}

/** The News tab's state; it outlives the screen, so a deck keeps its place across tabs. */
class FeedState {
    var view by mutableStateOf(FeedView.RSS)
    var trends by mutableStateOf(false)
    var demoOn by mutableStateOf(false)
    var sources by mutableStateOf(emptyList<FeedSource>())
    var sourceId by mutableStateOf("")
    var channelId by mutableStateOf("")
    var recents by mutableStateOf(emptyList<String>())
    var topics by mutableStateOf(emptyList<FeedTopic>())
    var items by mutableStateOf(emptyList<GdeltArticle>())
    var savedUrls by mutableStateOf(emptySet<String>())
    var limit by mutableIntStateOf(FEED_PAGE)
    var settled by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var refreshError by mutableStateOf<String?>(null)
    var cardIndex by mutableIntStateOf(0)
    var trendsTopic by mutableStateOf("")
    var timeline by mutableStateOf(emptyList<TrendPoint>())
    var toneRows by mutableStateOf(emptyList<ToneRow>())

    /** #2093 a channel another app asked for; opened once the sources are read. */
    var linked by mutableStateOf<String?>(null)

    internal var demo: DemoFeed? = null
    internal var deck = ""
    internal var job: Job? = null

    val source: FeedSource? get() = sources.firstOrNull { it.id == sourceId }
    fun has(capability: String): Boolean = source?.capabilities?.contains(capability) == true
}

/** What the screen does, over [host] or, in demo mode, over [DemoFeed]. */
class FeedActions(val host: FeedHost, val s: FeedState, private val scope: CoroutineScope) {
    private suspend fun call(method: String, vararg args: String): String {
        if (!s.demoOn || method in DEMO_EXEMPT) return host.call(method, *args)
        val demo = s.demo ?: DemoFeed(host::now).also { s.demo = it }
        return demo.call(method, *args)
    }

    /** cn.demoMode: on, off, or auto, which is demo only when the engine has neither topics nor articles. */
    private suspend fun resolveDemo() {
        s.demoOn = when (host.stored(FeedKeys.DEMO)) {
            "on" -> true
            "off" -> false
            else -> emptyAnswer("topics") && emptyAnswer("articles", "", FEED_PAGE.toString())
        }
    }

    private suspend fun emptyAnswer(method: String, vararg args: String): Boolean =
        (runCatching { bridgeAnswer(host.call(method, *args)) }.getOrNull() as? JsonArray).isNullOrEmpty()

    private suspend fun guarded(lead: String = SavedText.LOAD_FAILED, block: suspend () -> Unit): Boolean =
        runCatching { block() }.onSuccess { s.error = null }.onFailure {
            if (it is CancellationException) throw it
            s.error = lead + it.message.orEmpty()
        }.isSuccess

    private suspend fun readSources() {
        s.sources = sourcesOf(call("sources"))
        s.sourceId = idOf(call("activeSource")).ifEmpty { s.sources.firstOrNull()?.id.orEmpty() }
        s.channelId = idOf(call("activeChannel")).ifEmpty { s.source?.channels?.firstOrNull()?.id.orEmpty() }
        s.recents = recentsOf(host.stored(FeedKeys.RECENTS), s.sourceId)
        val deck = s.sourceId + "/" + s.channelId
        if (deck != s.deck) { s.deck = deck; s.cardIndex = 0 }
    }

    private suspend fun readArticles() {
        val list = bridgeAnswer(call("articles", s.channelId, s.limit.toString())) as? JsonArray
        s.items = list.orEmpty().filterIsInstance<JsonObject>().map { GdeltArticle.fromJson(it) }
            .sortedByDescending { parseSeenDate(it.seendate) ?: 0L }
    }

    private suspend fun readAll() {
        guarded {
            readSources()
            s.topics = topicsOf(call("topics"))
            readArticles()
            s.savedUrls = savedArticlesOf(call("saved")).map { it.url }.toSet()
        }
        if (s.trends) readTrends()
    }

    private suspend fun readTrends() {
        if (s.trendsTopic.isEmpty()) s.trendsTopic = s.topics.firstOrNull()?.topic.orEmpty()
        guarded {
            s.timeline = if (s.has("timeline")) timelineOf(call("timeline", s.trendsTopic)) else emptyList()
            s.toneRows = if (s.has("tone")) toneRowsOf(call("tone", s.trendsTopic)) else emptyList()
        }
    }

    suspend fun load() {
        s.busy = false
        val view = host.stored(FeedKeys.VIEW)
        s.view = FeedView.entries.firstOrNull { it.key == view } ?: FeedView.RSS
        resolveDemo()
        readAll()
    }

    /** #2093 the channel a link named; an id the source does not have only shows the feed. */
    suspend fun openLinked(id: String) {
        s.linked = null
        s.trends = false
        if (s.source?.channels?.any { it.id == id } == true) setChannel(id)
    }

    fun demoOff() {
        scope.launch {
            host.store(FeedKeys.DEMO, "off")
            s.demoOn = false
            readAll()
        }
    }

    fun view(v: FeedView) {
        s.view = v
        scope.launch { host.store(FeedKeys.VIEW, v.key) }
    }

    fun source(id: String) {
        if (id == s.sourceId) return
        scope.launch {
            if (!guarded(FeedText.SWITCH_SOURCE_FAILED + ": ") { requireOk(call("setSource", id)) }) return@launch
            s.trendsTopic = ""
            s.settled = false
            s.cardIndex = 0
            readAll()
            // always fetch: a just-selected source may need its channels discovered before its cache means anything
            refresh(reloadSources = true)
        }
    }

    fun channel(id: String) { scope.launch { setChannel(id) } }

    private suspend fun setChannel(id: String) {
        s.trends = false
        if (id == s.channelId) return
        if (!guarded(FeedText.SWITCH_CHANNEL_FAILED + ": ") { requireOk(call("setChannel", id)) }) return
        s.channelId = id
        s.deck = s.sourceId + "/" + id
        val recents = pushRecent(host.stored(FeedKeys.RECENTS), s.sourceId, id)
        host.store(FeedKeys.RECENTS, recents)
        s.recents = recentsOf(recents, s.sourceId)
        s.settled = false
        s.cardIndex = 0
        guarded { readArticles() }
        // a fetch only when the cache needs one
        val stale = s.items.isEmpty() || runCatching { cacheStale(call("config"), call("refreshStatus"), host.now()) }.getOrDefault(true)
        if (stale) {
            refresh(reloadSources = false)
        } else {
            s.job?.cancel()
            s.busy = false
            s.settled = true
        }
    }

    /** One run at a time: a later tap cancels this one, and the 150 ms wait means only the last of several taps fetches. */
    private fun refresh(reloadSources: Boolean) {
        s.job?.cancel()
        s.busy = true
        s.refreshError = null
        s.job = scope.launch {
            delay(150)
            val done = runCatching {
                call("refresh")
                var state: RefreshState
                do {
                    delay(400)
                    state = refreshStateOf(call("refreshStatus"))
                } while (state.running)
                state
            }
            // a later tap cancelled this run: the screen is that run's now
            if (!isActive) return@launch
            val state = done.getOrNull()
            if (state == null) {
                s.busy = false
                return@launch
            }
            s.busy = false
            s.refreshError = state.failure
            s.demo?.refreshed()
            if (reloadSources) guarded { readSources() }
            s.settled = true
            guarded { readArticles() }
            if (s.trends) { guarded { s.topics = topicsOf(call("topics")) }; readTrends() }
        }
    }

    fun loadMore() {
        s.limit += FEED_PAGE
        scope.launch { guarded { readArticles() } }
    }

    fun trends() {
        if (s.trends) return
        s.job?.cancel()
        s.busy = false
        s.trends = true
        scope.launch { readTrends() }
    }

    fun trendsTopic(topic: String) {
        s.trendsTopic = topic
        scope.launch { readTrends() }
    }

    fun openArticle(url: String) { if (!s.demoOn) host.openExternal(url) }

    fun toggleSaved(a: GdeltArticle) {
        scope.launch {
            guarded(SavedText.TOGGLE_FAILED + ": ") {
                val answer = bridgeAnswer(call("toggleSaved", a.toJsonElement().toString())) as? JsonObject
                check((answer?.get("ok") as? JsonPrimitive)?.content != "false") { (answer?.get("error") as? JsonPrimitive)?.content.orEmpty() }
                val saved = (answer?.get("saved") as? JsonPrimitive)?.content == "true"
                s.savedUrls = if (saved) s.savedUrls + a.url else s.savedUrls - a.url
                host.savedChanged()
            }
        }
    }

    /** The calendar write is a toggle keyed on the article: an already-added one is removed first, so "Add" always adds. */
    fun addToCalendar(a: GdeltArticle, startMs: Long, allDay: Boolean, done: () -> Unit) {
        val event = calendarEventJson(a.url, a.title, a.domain, startMs, allDay)
        scope.launch {
            guarded(SavedText.TOGGLE_FAILED + ": ") {
                val had = (bridgeAnswer(call("isEventSaved", "news:" + a.url)) as? JsonObject)?.get("saved") as? JsonPrimitive
                if (had?.content == "true") requireOk(call("saveEvent", event))
                requireOk(call("saveEvent", event))
                host.savedChanged()
            }
            done()
        }
    }
}
