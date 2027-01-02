package com.diegonmarcos.cloudnews

import com.diegonmarcos.superapp.news.core.GdeltArticle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Calls that always reach the engine, demo or not (the page's NEWS_EXEMPT_METHODS). */
val DEMO_EXEMPT = setOf("refresh", "refreshStatus", "config", "setConfig")

/** A demo article's picture: the initials block of its domain, drawn with no network. */
const val DEMO_IMAGE = "demo:"

private fun gdeltDate(ms: Long): String {
    val t = Instant.fromEpochMilliseconds(ms).toLocalDateTime(TimeZone.UTC)
    fun two(n: Int) = n.toString().padStart(2, '0')
    return "${t.year}${two(t.month.number)}${two(t.day)}T${two(t.hour)}${two(t.minute)}${two(t.second)}Z"
}

private fun oneDecimal(v: Double): Double = round(v * 10) / 10

internal object DemoWords {
    val TOPICS = listOf(
        "economy" to "Economy", "technology" to "Technology", "geopolitics" to "Geopolitics", "climate change" to "Climate",
        "finance markets" to "Finance", "artificial intelligence" to "AI", "energy" to "Energy", "health" to "Health",
    )

    /** Eight per topic, in [TOPICS] order. */
    val HEADLINES = listOf(
        listOf(
            "Central bank holds rates steady", "Inflation data comes in below forecasts", "Trade deficit narrows for third straight month",
            "Regulators unveil new banking guidelines", "Manufacturing index signals slowdown ahead", "Currency markets steady after volatile week",
            "Job growth beats expectations in latest report", "Consumer spending shows signs of cooling",
        ),
        listOf(
            "Chipmaker announces fab expansion", "Startup unveils new battery technology", "Major platform rolls out privacy update",
            "Tech firm reports record quarterly revenue", "Cybersecurity researchers flag new vulnerability",
            "Cloud provider expands data center footprint", "Antitrust regulators open new inquiry", "Semiconductor shortage eases across supply chain",
        ),
        listOf(
            "Diplomats resume talks after weeks-long pause", "Regional leaders meet to discuss border tensions",
            "Sanctions regime extended for another year", "Peace negotiations enter new phase", "Alliance announces joint military exercise",
            "United Nations calls for de-escalation", "Trade bloc considers new membership bid", "Ceasefire holds into second week",
        ),
        listOf(
            "Renewable capacity reaches new milestone", "Drought conditions worsen across region", "Coastal cities unveil flood defense plan",
            "Emissions targets revised upward by regulators", "Heatwave breaks decades-old records",
            "Reforestation project expands to new provinces", "Climate summit ends with mixed results", "Insurance costs rise amid extreme weather",
        ),
        listOf(
            "Markets close mixed after volatile session", "Bond yields tick higher on rate expectations", "IPO market shows signs of recovery",
            "Hedge fund reports strong quarterly returns", "Credit rating agency issues sector warning", "Stock rally fades into the close",
            "Currency traders eye central bank signals", "Merger talks reportedly advance between rivals",
        ),
        listOf(
            "Researchers publish new benchmark results", "Regulators propose new oversight framework",
            "Startup raises new funding round for AI tools", "Major lab releases updated model", "Industry group publishes safety guidelines",
            "Enterprise adoption grows for AI tools", "Study raises questions about model reliability", "New chip architecture targets AI workloads",
        ),
        listOf(
            "Oil prices steady after inventory report", "Utility announces new grid investment", "Solar project reaches full capacity",
            "Energy regulator approves pipeline expansion", "Natural gas prices ease on mild weather", "Battery storage project breaks ground",
            "Refinery outage tightens fuel supply", "Renewable subsidies extended for another year",
        ),
        listOf(
            "Health agency updates vaccination guidance", "Study links exercise to improved outcomes", "Hospital network announces expansion plan",
            "Regulators approve new treatment option", "Public health officials monitor seasonal illness",
            "Researchers report progress on early detection", "Health insurers adjust coverage policies", "New guidelines target chronic disease prevention",
        ),
    )

    /** domain, country, language. */
    val DOMAINS = listOf(
        "reuters.com|United States|en", "apnews.com|United States|en", "bbc.co.uk|United Kingdom|en", "ft.com|United Kingdom|en",
        "spiegel.de|Germany|de", "bloomberg.com|United States|en", "aljazeera.com|Qatar|en", "theguardian.com|United Kingdom|en",
        "nytimes.com|United States|en", "cnbc.com|United States|en", "dw.com|Germany|en", "lemonde.fr|France|fr", "elpais.com|Spain|es",
        "japantimes.co.jp|Japan|en", "scmp.com|Hong Kong|en", "abc.net.au|Australia|en",
    )
    val TONES = listOf(-8.4, -6.1, -3.2, -0.8, 0.6, 2.9, 5.4, 7.8)

    class Source(val id: String, val label: String, val kind: String, val queryDriven: Boolean, val capabilities: List<String>, val mesh: Boolean)

    private fun rss(id: String, label: String, queryDriven: Boolean = false) = Source(id, label, "rss", queryDriven, listOf("articles"), false)

    val SOURCES = listOf(
        Source("gdelt-self", "GDELT (self-hosted)", "gdelt", true, listOf("articles", "timeline", "tone"), true),
        rss("google-news", "Google News (search)", queryDriven = true), rss("google-top", "Google News (top stories)"),
        rss("bbc-world", "BBC World"), rss("dw-en", "DW (English)"), rss("guardian-world", "The Guardian (World)"),
        rss("aljazeera", "Al Jazeera"), rss("tagesschau", "Tagesschau"), rss("spiegel", "Der Spiegel"), rss("hackernews", "Hacker News"),
        Source("ntfy-self", "Cloud Feeds (ntfy)", "ntfy", false, listOf("articles"), true),
    )
    const val ALL = "__all__"

    private val SECTIONS = listOf("world" to "World", "technology" to "Technology", "business" to "Business", "science" to "Science")

    /** The fixed feeds' own sections; every other feed is the single "All". */
    val FIXED = mapOf(
        "bbc-world" to SECTIONS,
        "guardian-world" to SECTIONS,
        "dw-en" to listOf("all" to "All", "business" to "Business"),
        "hackernews" to listOf("frontpage" to "Front Page", "newest" to "Newest", "best" to "Best"),
    )

    private val LOG_SERVICES = listOf(
        "caddy", "postgres", "nginx", "redis", "mesh", "gdelt-fetcher", "ntfy-bridge", "cron", "sshd", "fail2ban", "docker", "borgbackup",
        "smokeping", "netdata", "wireguard", "unbound", "acme", "syncthing", "vaultwarden", "miniflux", "searxng", "jellyfin", "photoprism",
        "gitea", "pihole", "homeassistant", "zigbee2mqtt", "node-red", "grafana", "prometheus",
    )
    private val APPS = listOf(
        "weather", "calendar", "notes", "budget", "recipes", "habit-tracker", "photo-backup", "rss-reader", "password-vault", "family-chat",
    )

    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

    val NTFY: List<FeedChannel> =
        listOf("alerts", "deploys", "backups", "uptime", "billing", "security").map { FeedChannel(it, cap(it), "declared") } +
            LOG_SERVICES.map { FeedChannel("log-$it", "Log: $it", "logs") } +
            APPS.map { FeedChannel("app-$it", cap(it).replace('-', ' '), "apps") }
}

private class DemoArticle(val topic: String, val article: GdeltArticle)

/** The page's demo data, answering the same calls as the engine; writes stay in memory. */
class DemoFeed(private val now: () -> Long, private val zone: TimeZone = TimeZone.currentSystemDefault()) {
    private val articles: List<DemoArticle> = seed()
    private val enabled = DemoWords.TOPICS.associate { it.first to true }.toMutableMap()
    private val topics = DemoWords.TOPICS.toMutableList()
    private var source = DemoWords.SOURCES.first().id
    private val channelOf = mutableMapOf<String, String>()
    private var ntfyDiscovered = false
    private val saved = DemoWords.TOPICS.mapNotNull { (topic, _) -> articles.filter { it.topic == topic }.getOrNull(2)?.article }
        .associateBy { it.url }.toMutableMap()
    private val calendar by lazy { demoEvents(now(), zone) }
    private val events by lazy {
        listOf(8, 12, 16, 20).map { calendar[it] }.associateBy { (it["id"] as JsonPrimitive).content }.toMutableMap()
    }

    private fun setTopicEnabled(topic: String, on: Boolean): String {
        if (topics.none { it.first == topic }) return answer(false, "topic not found")
        enabled[topic] = on
        return answer(true)
    }

    private fun addTopic(topic: String, label: String): String {
        if (topic.isEmpty()) return answer(false, "topic query is required")
        if (topics.any { it.first.equals(topic, ignoreCase = true) }) return answer(false, "topic already exists")
        topics.add(topic to label.ifEmpty { topic })
        enabled[topic] = true
        return answer(true)
    }

    private fun removeTopic(topic: String): String {
        if (!topics.removeAll { it.first == topic }) return answer(false, "topic not found")
        enabled.remove(topic)
        return answer(true)
    }

    private fun seed(): List<DemoArticle> {
        val at = now()
        return DemoWords.TOPICS.flatMapIndexed { ti, (topic, _) ->
            DemoWords.HEADLINES[ti].mapIndexed { i, title ->
                // the ladder rotated per topic plus a small bias, so topics differ on average and keep both signs
                val tone = oneDecimal(DemoWords.TONES[(i + ti * 3) % DemoWords.TONES.size] + (ti - 3.5) * 1.1).coerceIn(-9.8, 9.8)
                val (domain, country, language) = DemoWords.DOMAINS[(i + ti * 5) % DemoWords.DOMAINS.size].split('|')
                val seen = at - ((i * 9 + ti * 5) % 71) * 3_600_000L - ((i * 17 + ti * 11) % 60) * 60_000L
                val url = "https://$domain/article/${topic.replace(' ', '-')}-$i"
                DemoArticle(topic, GdeltArticle(url, title, gdeltDate(seen), DEMO_IMAGE + domain, domain, language, country, tone, gkg = demoGkg(ti, i, country, tone)))
            }
        }
    }

    /** Mock GKG and event values: made up, like the headlines, and only ever in demo mode. */
    private fun demoGkg(topic: Int, i: Int, country: String, tone: Double): JsonObject {
        val themes = listOf(
            listOf("ECON_INTEREST_RATES", "ECON_INFLATION", "GENERAL_GOVERNMENT", "LEADER"), listOf("SCIENCE", "TECH_AUTOMATION", "CYBER_ATTACK"),
            listOf("ARMEDCONFLICT", "LEADER", "PROTEST", "MILITARY"), listOf("ENV_CLIMATECHANGE", "NATURAL_DISASTER", "LEGISLATION"),
            listOf("ECON_STOCKMARKET", "ECON_BOND"), listOf("TECH_AI", "LEGISLATION", "EDUCATION"), listOf("WB_ENERGY", "ENV_SOLAR", "ECON_TRADE"),
            listOf("HEALTH_VACCINATION", "MEDICAL", "GENERAL_GOVERNMENT"),
        )[topic].let { it.drop(i % 2) }
        fun round1(v: Double) = oneDecimal(v)
        return buildJsonObject {
            put("summary", "Demo summary of a made-up report.")
            putJsonArray("themes") { themes.forEach { add(JsonPrimitive(it)) } }
            putJsonArray("locations") { addJsonObject { put("name", country); put("country", country) } }
            putJsonArray("organizations") { add(JsonPrimitive("Example Agency")) }
            putJsonArray("persons") { add(JsonPrimitive("A. Example")) }
            put("positive", round1(maxOf(tone, 0.0) + 2.0))
            put("negative", round1(maxOf(-tone, 0.0) + 1.0))
            put("polarity", round1(kotlin.math.abs(tone) + 3.0))
            put("activity_density", round1(18.0 + i))
            put("word_count", 320 + 40 * i)
            put("cameo_root", if (tone >= 0) "Consult" else "Threaten")
            put("quad_class", if (tone >= 0) 1 + i % 2 else 3 + i % 2)
            put("goldstein", round1((tone * 0.9).coerceIn(-10.0, 10.0)))
            put("mentions", 12 + 7 * i + topic)
            put("sources", 3 + i)
            put("articles", 5 + i)
        }
    }

    private fun meta(): DemoWords.Source = DemoWords.SOURCES.first { it.id == source }

    private fun channels(s: DemoWords.Source): List<FeedChannel> = when {
        s.queryDriven -> listOf(FeedChannel(DemoWords.ALL, "All", "")) + topics.map { FeedChannel(it.first, it.second, "") }
        s.id == "ntfy-self" -> if (ntfyDiscovered) DemoWords.NTFY else emptyList()
        else -> (DemoWords.FIXED[s.id] ?: listOf("all" to "All")).map { FeedChannel(it.first, it.second, "") }
    }

    private fun activeChannel(): String {
        val available = channels(meta())
        val stored = channelOf[source]
        return if (available.any { it.id == stored }) stored!! else available.firstOrNull()?.id.orEmpty()
    }

    private fun answer(ok: Boolean, error: String = "", more: JsonObjectBuilder.() -> Unit = {}): String = buildJsonObject {
        put("ok", ok)
        put("error", error)
        more()
    }.toString()

    private fun inChannel(channel: String): List<DemoArticle> {
        val s = meta()
        val ch = channel.ifEmpty { activeChannel() }
        if (s.queryDriven) {
            return articles.filter { if (ch == DemoWords.ALL) enabled[it.topic] == true else ch.isEmpty() || it.topic == ch }
        }
        val available = channels(s)
        val index = available.indexOfFirst { it.id == ch }.coerceAtLeast(0)
        return if (available.size <= 1) articles else articles.filterIndexed { i, _ -> i % available.size == index }
    }

    private fun sources(): String = buildJsonArray {
        DemoWords.SOURCES.forEach { s ->
            addJsonObject {
                put("id", s.id)
                put("label", s.label)
                put("kind", s.kind)
                put("queryDriven", s.queryDriven)
                putJsonArray("capabilities") { s.capabilities.forEach { add(JsonPrimitive(it)) } }
                put("requiresMesh", s.mesh)
                putJsonArray("channels") {
                    channels(s).forEach { c -> addJsonObject { put("id", c.id); put("label", c.label); if (c.group.isNotEmpty()) put("group", c.group) } }
                }
            }
        }
    }.toString()

    private fun topicRows(): String = buildJsonArray {
        val s = meta()
        val rows = if (s.queryDriven) topics else listOf(s.id to s.label)
        rows.forEach { (topic, label) ->
            val mine = articles.filter { !s.queryDriven || it.topic == topic }
            addJsonObject {
                put("topic", topic)
                put("label", label)
                put("articleCount", mine.size)
                put("avgTone", if (!s.queryDriven || mine.isEmpty()) 0.0 else oneDecimal(mine.sumOf { it.article.tone ?: 0.0 } / mine.size))
                val latest = mine.maxOfOrNull { parseSeenDate(it.article.seendate) ?: 0L }
                put("lastFetch", (if (!s.queryDriven) now() - 300_000 else latest ?: (now() - 3_600_000)).toString())
                put("enabled", enabled[topic] ?: true)
            }
        }
    }.toString()

    private fun timeline(topic: String): String = buildJsonArray {
        if ("timeline" !in meta().capabilities) return@buildJsonArray
        val seed = topic.ifEmpty { "all" }.fold(0) { h, c -> (h * 31 + c.code) % 1000 }
        val phase = (seed % 20) / 20.0 * PI * 2
        for (i in 23 downTo 0) {
            val v = 3.2 * sin(i / 4.0 + phase) + 1.4 * cos(i / 7.0 + phase * 0.5) + ((seed % 7) - 3) * 0.3
            addJsonObject { put("date", gdeltDate(now() - i * 7_200_000L)); put("value", oneDecimal(v.coerceIn(-10.0, 10.0))) }
        }
    }.toString()

    private fun tone(topic: String): String = buildJsonArray {
        if ("tone" !in meta().capabilities) return@buildJsonArray
        articles.filter { topic.isEmpty() || it.topic == topic }.forEach {
            addJsonObject {
                put("url", it.article.url)
                put("title", it.article.title)
                put("tone", it.article.tone)
                put("domain", it.article.domain)
            }
        }
    }.toString()

    private fun newest(list: List<GdeltArticle>): List<GdeltArticle> = list.sortedByDescending { parseSeenDate(it.seendate) ?: 0L }

    private fun toggle(json: String): String {
        val a = GdeltArticle.fromJson(Json.parseToJsonElement(json) as JsonObject)
        if (a.url.isEmpty()) return answer(false, "missing url")
        val added = saved.remove(a.url) == null
        if (added) saved[a.url] = a
        return answer(true) { put("saved", added) }
    }

    private fun saveEvent(json: String): String {
        val e = Json.parseToJsonElement(json) as JsonObject
        val id = (e["id"] as? JsonPrimitive)?.content ?: return answer(false, "missing id")
        val added = events.remove(id) == null
        if (added) events[id] = e
        return answer(true) { put("saved", added) }
    }

    private fun setSource(id: String): String {
        if (DemoWords.SOURCES.none { it.id == id }) return answer(false, "unknown source id")
        source = id
        return answer(true)
    }

    private fun setChannel(id: String): String {
        if (channels(meta()).none { it.id == id }) return answer(false, "unknown channel id")
        channelOf[source] = id
        return answer(true)
    }

    /** A refresh ran for real while this source was on: the demo's ntfy channels are discovered now. */
    fun refreshed() { if (source == "ntfy-self") ntfyDiscovered = true }

    fun call(method: String, vararg args: String): String = when (method) {
        "sources" -> sources()
        "activeSource" -> buildJsonObject { put("id", source) }.toString()
        "setSource" -> setSource(args[0])
        "activeChannel" -> buildJsonObject { put("id", activeChannel()) }.toString()
        "setChannel" -> setChannel(args[0])
        "topics" -> topicRows()
        "setTopicEnabled" -> setTopicEnabled(args[0], args[1] == "true")
        "addTopic" -> addTopic(args[0], args.getOrElse(1) { "" })
        "removeTopic" -> removeTopic(args[0])
        "events" -> buildJsonArray {
            val from = args.getOrNull(0)?.toLongOrNull() ?: 0L
            val to = args.getOrNull(1)?.toLongOrNull() ?: 0L
            calendar.filter { e -> startOf(e).let { (from == 0L || it >= from) && (to == 0L || it <= to) } }.forEach { add(it) }
        }.toString()
        "savedEvents" -> buildJsonArray { events.values.sortedBy(::startOf).forEach { add(it) } }.toString()
        "articles" -> buildJsonArray {
            val limit = args.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 } ?: FEED_PAGE
            newest(inChannel(args.getOrElse(0) { "" }).map { it.article }).take(limit).forEach { add(it.toJsonElement()) }
        }.toString()
        "timeline" -> timeline(args[0])
        "tone" -> tone(args[0])
        "saved" -> buildJsonArray { newest(saved.values.toList()).forEach { add(it.toJsonElement()) } }.toString()
        "toggleSaved" -> toggle(args[0])
        "isEventSaved" -> buildJsonObject { put("saved", args[0] in events) }.toString()
        "saveEvent" -> saveEvent(args[0])
        else -> buildJsonObject { put("error", "unknown method $method") }.toString()
    }
}
