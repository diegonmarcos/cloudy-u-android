package com.diegonmarcos.cloudnews

import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** #2490 the Events finder's logic, the Kotlin twin of events-core.js and sources-decl.js route(): date ranges, city search,
 *  categories, filters, request building from data/event-finder.json, the parsers, robots.txt and the prefs. */

internal fun JsonElement?.asObject(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())
internal fun JsonElement?.arr(): List<JsonElement> = this as? JsonArray ?: emptyList()
internal fun JsonElement?.str(): String = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
internal fun JsonElement?.num(): Double = str().toDoubleOrNull() ?: 0.0
internal fun JsonElement?.flag(): Boolean = str() == "true"
internal fun JsonObject.first(vararg names: String): JsonElement? =
    names.firstNotNullOfOrNull { n -> this[n]?.takeIf { it !is JsonNull && !(it is JsonPrimitive && it.content.isEmpty()) } }

data class City(val id: String, val name: String, val country: String, val countryName: String, val slug: String, val raw: JsonObject)

data class Category(val id: String, val label: String, val color: String, val keywords: List<String>, val map: JsonObject)

data class Choice(val id: String, val label: String, val rule: String = "")

data class Ticketer(val id: String, val label: String, val short: String, val color: String, val raw: JsonObject) {
    val fetch: JsonObject get() = raw["fetch"].asObject()
    val needsKey: Boolean get() = raw["auth"].asObject()["type"].str() == "key"
    val enabledDefault: Boolean get() = raw["enabled_default"].flag()
}

/** The finder's sizes (the Store row's scale), in sp and dp. */
data class Ramp(val caption: Float, val meta: Float, val body: Float, val title: Float, val scale: Float)

class EventsConfig(raw: String) {
    private val root = Json.parseToJsonElement(raw).asObject()
    val defaults = root["defaults"].asObject()
    val ramp = root["ramp"].asObject().let { r ->
        val t = r["text_scale"].num().toFloat()
        Ramp(r["caption"].num().toFloat() * t, r["meta"].num().toFloat() * t, r["body"].num().toFloat() * t, r["title"].num().toFloat() * t, r["scale"].num().toFloat())
    }
    val categories = root["categories"].arr().map { it.asObject() }.map { c ->
        Category(c["id"].str(), c["label"].str(), c["color"].str(), c["keywords"].arr().map { it.str() }, c["map"].asObject())
    }
    val whens = root["when"].arr().map { it.asObject() }.map { Choice(it["id"].str(), it["label"].str(), it["rule"].str()) }
    val views = root["views"].arr().map { it.asObject() }.map { Choice(it["id"].str(), it["label"].str()) }
    val cities = root["cities"].arr().map { it.asObject() }.map { City(it["id"].str(), it["name"].str(), it["country"].str(), it["countryName"].str(), it["slug"].str(), it) }
    val ticketers = root["ticketers"].arr().map { it.asObject() }.map { Ticketer(it["id"].str(), it["label"].str(), it["short"].str(), it["color"].str(), it) }

    fun city(id: String): City = cities.firstOrNull { it.id == id } ?: cities.first { it.id == defaults["city"].str() }
    fun categoryLabel(id: String): String = categories.firstOrNull { it.id == id }?.label ?: id
    fun sourceLabel(id: String): String = ticketers.firstOrNull { it.id == id }?.let { it.short.ifEmpty { it.label } } ?: id
    fun label(id: String): String = ticketers.firstOrNull { it.id == id }?.label ?: id
}

data class FoundEvent(
    val id: String, val source: String, val title: String, val start: Long, val end: Long = 0, val allDay: Boolean = false, val venue: String = "",
    val city: String = "", val image: String = "", val url: String = "", val price: String = "", val hint: String = "", val genre: String = "",
    val color: String = "", val category: String = "",
)

data class EventsPrefs(val city: String, val category: String, val whenId: String, val view: String, val from: String, val to: String, val sources: Map<String, Boolean>) {
    fun toJson(): String = buildJsonObject {
        put("city", city)
        put("category", category)
        put("when", whenId)
        put("view", view)
        put("custom", buildJsonObject { put("from", from); put("to", to) })
        put("sources", JsonObject(sources.mapValues { JsonPrimitive(it.value) }))
    }.toString()
}

/** The page's stored prefs, each value kept only while the declaration still has it. */
fun eventsPrefs(cfg: EventsConfig, stored: String?): EventsPrefs {
    val d = cfg.defaults
    val saved = runCatching { Json.parseToJsonElement(stored.orEmpty()).asObject() }.getOrDefault(JsonObject(emptyMap()))
    fun pick(key: String, ids: List<String>) = saved[key].str().takeIf { it in ids } ?: d[key].str()
    val custom = saved["custom"].asObject()
    val sources = saved["sources"].asObject()
    return EventsPrefs(
        city = pick("city", cfg.cities.map { it.id }),
        category = pick("category", cfg.categories.map { it.id }),
        whenId = pick("when", cfg.whens.map { it.id }),
        view = pick("view", cfg.views.map { it.id }),
        from = custom["from"].str(),
        to = custom["to"].str(),
        sources = cfg.ticketers.associate { t -> t.id to (sources[t.id].str().toBooleanStrictOrNull() ?: t.enabledDefault) },
    )
}

fun skippedOf(stored: String?): Set<String> =
    runCatching { Json.parseToJsonElement(stored.orEmpty()).asObject().filterValues { it.flag() }.keys }.getOrDefault(emptySet())

fun skippedJson(ids: Set<String>): String = JsonObject(ids.associateWith { JsonPrimitive(true) }).toString()

/* ---- dates ----------------------------------------------------------------------------------------------- */
data class Range(val from: Long, val to: Long)

fun startOf(d: LocalDate, zone: TimeZone): Long = d.atStartOfDayIn(zone).toEpochMilliseconds()
private fun endOf(d: LocalDate, zone: TimeZone): Long = startOf(d.plus(1, DateTimeUnit.DAY), zone) - 1
fun dateKey(d: LocalDate): String = "${d.year}-${d.month.number.toString().padStart(2, '0')}-${d.day.toString().padStart(2, '0')}"

private val DATE_KEY = Regex("""^\d{4}-\d{2}-\d{2}$""")
fun parseDateKey(s: String): LocalDate? = if (DATE_KEY.matches(s)) runCatching { LocalDate.parse(s) }.getOrNull() else null

/** JavaScript's Date.parse for what the ticketers send: with an offset it is that instant, without one it is local time. */
fun parseTime(s: String, zone: TimeZone): Long? {
    if (s.isEmpty()) return null
    val t = s.replace(' ', 'T').replace(Regex("""([+-]\d{2})(\d{2})$"""), "$1:$2")
    return runCatching { Instant.parse(t).toEpochMilliseconds() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(t).toInstant(zone).toEpochMilliseconds() }.getOrNull()
        ?: parseDateKey(t)?.let { startOf(it, zone) }
}

fun whenRange(rule: String, now: Long, cfg: JsonObject, from: String, to: String, zone: TimeZone): Range {
    val today = dayOf(now, zone)
    val dow = today.dayOfWeek.isoDayNumber % 7 // Sunday = 0, as in the page
    fun plus(d: LocalDate, n: Int) = d.plus(n, DateTimeUnit.DAY)
    return when (rule) {
        "week" -> {
            val weekStart = cfg["week_starts_on"].str().toIntOrNull() ?: 1
            Range(startOf(today, zone), endOf(plus(today, (weekStart + 6 - dow + 7) % 7), zone))
        }
        "weekend" -> {
            val w = cfg["weekend"].asObject()
            val first = w["start_day"].str().toIntOrNull() ?: 5
            val last = w["end_day"].str().toIntOrNull() ?: 0
            val length = (last - first + 7) % 7
            val inside = (dow - first + 7) % 7 <= length
            val fromDay = if (inside) today else plus(today, (first - dow + 7) % 7)
            val toDay = if (inside) plus(today, (last - dow + 7) % 7) else plus(fromDay, length)
            val late = if (fromDay.dayOfWeek.isoDayNumber % 7 == first) w["start_hour"].num().toLong() * 3_600_000 else 0L
            Range(startOf(fromDay, zone) + late, endOf(toDay, zone))
        }
        "month" -> {
            val next = LocalDate(today.year, today.month.number, 1).plus(1, DateTimeUnit.MONTH)
            Range(startOf(today, zone), startOf(next, zone) - 1)
        }
        "custom" -> {
            val f = parseDateKey(from) ?: today
            val t = parseDateKey(to) ?: f
            Range(startOf(minOf(f, t), zone), endOf(maxOf(f, t), zone))
        }
        else -> Range(startOf(today, zone), endOf(today, zone))
    }
}

/* ---- text ------------------------------------------------------------------------------------------------ */
private const val ACCENTED = "àáâãäåāăąçćĉčďđèéêëēĕėęěĝğġģĥìíîïĩīĭįıĵķĺļľłñńņňòóôõöøōŏőŕŗřśŝşšţťŧùúûüũūŭůűųŵýÿŷźżž"
private const val PLAIN = "aaaaaaaaacccccddeeeeeeeeegggghiiiiiiiiijkllllnnnnooooooooorrrsssstttuuuuuuuuuuwyyyzzz"

fun fold(s: String): String = buildString {
    s.lowercase().forEach { c ->
        val i = ACCENTED.indexOf(c)
        if (i >= 0) append(PLAIN[i]) else if (c.code !in 0x300..0x36F) append(c)
    }
}

private val NOT_WORD = Regex("[^a-z0-9]+")
fun slugify(s: String): String = fold(s).replace(NOT_WORD, "-").trim('-')
private fun squash(s: String) = fold(s).replace(NOT_WORD, "")

/** Accent-insensitive: the name's start first, then a word's start, then anywhere in the name or the country. */
fun searchCities(cities: List<City>, query: String): List<City> {
    val n = fold(query).trim()
    if (n.isEmpty()) return cities
    fun score(c: City): Int {
        val name = fold(c.name)
        val country = fold(c.countryName)
        return when {
            name == n -> 100
            name.startsWith(n) -> 80
            name.split(' ', '-').any { it.startsWith(n) } -> 60
            n in name -> 40
            country.startsWith(n) || fold(c.country) == n -> 30
            n in country -> 20
            else -> 0
        }
    }
    return cities.map { it to score(it) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
}

/** The ticketer's own taxonomy wins; else the first category whose keyword is in the title, venue or genre; else "other". */
fun classify(e: FoundEvent, categories: List<Category>): String {
    if (e.hint != "all" && categories.any { it.id == e.hint }) return e.hint
    val hay = " " + fold("${e.title} ${e.venue} ${e.genre}") + " "
    return categories.firstOrNull { c -> c.keywords.any { fold(it) in hay } }?.id ?: "other"
}

fun dedupe(events: List<FoundEvent>, zone: TimeZone): List<FoundEvent> {
    val seen = LinkedHashMap<String, FoundEvent>()
    events.forEach { e ->
        val k = "${squash(e.title)}|${dateKey(dayOf(e.start, zone))}|${squash(e.venue)}"
        val had = seen[k]
        if (had == null) seen[k] = e else if (had.image.isEmpty() && e.image.isNotEmpty()) seen[k] = had.copy(image = e.image)
    }
    return seen.values.toList()
}

fun applyFilters(events: List<FoundEvent>, category: String, sources: Map<String, Boolean>, range: Range?, skipped: Set<String>): List<FoundEvent> =
    events.filter { e ->
        (category == "all" || e.category == category) && sources[e.source] != false &&
            (range == null || ((if (e.end > 0) e.end else e.start) >= range.from && e.start <= range.to)) && e.id !in skipped
    }.sortedWith(compareBy<FoundEvent> { it.start }.thenBy { it.title })

fun countByCategory(events: List<FoundEvent>): Map<String, Int> = events.groupingBy { it.category }.eachCount() + ("all" to events.size)

/* ---- requests -------------------------------------------------------------------------------------------- */
private val WHOLE = Regex("""^\{(\w+)\}$""")
private val PART = Regex("""\{(\w+)\}""")

/** A string that is exactly "{name}" takes the raw value (a number stays a number); unknown names ({key}) are left alone. */
fun fill(t: JsonElement, vars: Map<String, JsonPrimitive>): JsonElement = when (t) {
    is JsonArray -> JsonArray(t.map { fill(it, vars) })
    is JsonObject -> JsonObject(t.mapValues { fill(it.value, vars) })
    is JsonPrimitive -> if (!t.isString) t else WHOLE.matchEntire(t.content)?.let { vars[it.groupValues[1]] }
        ?: JsonPrimitive(PART.replace(t.content) { vars[it.groupValues[1]]?.content ?: it.value })
}

fun covers(t: Ticketer, city: City): Boolean {
    val needs = t.raw["needs_city_field"].str()
    if (needs.isNotEmpty() && city.raw.first(needs) == null) return false
    val coverage = t.raw["coverage"] as? JsonArray ?: return true
    return coverage.any { it.str() == city.country }
}

/** JavaScript's encodeURIComponent. */
fun encodePart(s: String): String = buildString {
    s.encodeToByteArray().forEach { b ->
        val c = (b.toInt() and 0xFF).toChar()
        if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "-_.!~*'()") append(c)
        else append('%').append((b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
    }
}

fun requestVars(cfg: EventsConfig, city: City, range: Range, category: String, t: Ticketer): Map<String, JsonPrimitive> {
    val radius = cfg.defaults["radius_km"].str().toIntOrNull() ?: 25
    fun iso(ms: Long) = Instant.fromEpochSeconds(ms.floorDiv(1000L)).toString()
    fun day(ms: Long) = iso(ms).take(10)
    val vars = mapOf(
        "from_iso" to iso(range.from), "to_iso" to iso(range.to),
        "city_slug" to city.slug.ifEmpty { slugify(city.name) }, "country_slug" to slugify(city.countryName), "country" to city.country.lowercase(),
        "tld" to t.fetch["tld"].asObject()[city.country].str(),
        "category_param" to cfg.categories.firstOrNull { it.id == category }?.map?.get(t.id).str(),
        "from_date" to day(range.from), "to_date" to day(range.to),
    ).mapValues { JsonPrimitive(it.value) }
    val numbers = mapOf("radius_km" to JsonPrimitive(radius), "radius_mi" to JsonPrimitive(max(1, (radius * 0.621371).roundToInt())))
    return vars + numbers + listOf("lat", "lng", "ra_area").mapNotNull { k -> (city.raw[k] as? JsonPrimitive)?.let { k to it } }
}

/** The request of a direct ticketer, or why there is none. */
data class Request(val url: String = "", val json: String = "", val userAgent: String = "", val skip: String? = null)

fun buildRequest(cfg: EventsConfig, t: Ticketer, city: City, range: Range, zone: TimeZone): Request {
    val f = t.fetch
    if (!covers(t, city)) return Request(skip = "not covered in ${city.name}")
    // the page dates its query in local days; the ISO stamps stay UTC
    val vars = requestVars(cfg, city, range, "all", t) +
        mapOf("from_date" to JsonPrimitive(dateKey(dayOf(range.from, zone))), "to_date" to JsonPrimitive(dateKey(dayOf(range.to, zone))))
    if (f["kind"].str() == "scrape" && f["tld"] is JsonObject && vars["tld"]?.content.isNullOrEmpty()) return Request(skip = "no site for ${city.country}")
    var url = fill(f["url"] ?: JsonPrimitive(""), vars).str()
    val query = fill(f["query"].asObject(), vars).asObject().filterValues { it.str().isNotEmpty() }
    if (query.isNotEmpty()) {
        url += (if ('?' in url) "&" else "?") + query.entries.joinToString("&") { "${encodePart(it.key)}=${encodePart(it.value.str()).replace("%7Bkey%7D", "{key}")}" }
    }
    val headers = fill(f["headers"].asObject(), vars).asObject()
    val json = buildJsonObject {
        put("method", f["method"].str().ifEmpty { "GET" })
        put("url", url)
        put("headers", headers)
        put("body", f["body"]?.takeIf { it !is JsonNull }?.let { fill(it, vars).toString() }.orEmpty())
        t.raw["cache_hours"]?.let { put("cache_hours", it) }
    }.toString()
    return Request(url, json, headers["User-Agent"].str())
}

/** The robots.txt of [url]'s origin, and the path (with query) it is asked about. */
fun robotsAt(url: String): Pair<String, String> {
    val slash = url.indexOf('/', url.indexOf("://") + 3)
    return if (slash < 0) "$url/robots.txt" to "/" else url.substring(0, slash) + "/robots.txt" to url.substring(slash)
}

/** The most specific matching rule wins (Allow beats Disallow on a tie); the `*` group unless the agent has its own. */
fun robotsAllows(txt: String, path: String, agent: String = "cloudnews"): Boolean {
    class Group(val agents: MutableList<String> = mutableListOf(), val rules: MutableList<Pair<Boolean, String>> = mutableListOf())
    val groups = mutableListOf<Group>()
    var lastAgent = false
    val line = Regex("""^([A-Za-z-]+)\s*:\s*(.*)$""")
    txt.lines().forEach { raw ->
        val m = line.matchEntire(raw.substringBefore('#').trim()) ?: return@forEach
        val key = m.groupValues[1].lowercase()
        val value = m.groupValues[2].trim()
        if (key == "user-agent") {
            if (!lastAgent) groups.add(Group())
            groups.last().agents.add(value.lowercase())
        } else if ((key == "allow" || key == "disallow") && value.isNotEmpty()) {
            groups.lastOrNull()?.rules?.add((key == "allow") to value)
        }
        lastAgent = key == "user-agent"
    }
    val named = groups.filter { g -> g.agents.any { it != "*" && it in fold(agent) } }
    var best: Pair<Boolean, String>? = null
    named.ifEmpty { groups.filter { "*" in it.agents } }.flatMap { it.rules }.forEach { rule ->
        val anchored = rule.second.endsWith("$")
        val pattern = "^" + rule.second.removeSuffix("$").split('*').joinToString(".*") { Regex.escape(it) } + if (anchored) "$" else ""
        val b = best
        if (Regex(pattern).containsMatchIn(path) && (b == null || rule.second.length > b.second.length || (rule.second.length == b.second.length && rule.first))) best = rule
    }
    return best?.first ?: true
}
