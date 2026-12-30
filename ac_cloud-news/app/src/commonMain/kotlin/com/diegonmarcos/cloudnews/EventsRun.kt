package com.diegonmarcos.cloudnews

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** #2490 one search: every switched-on source in parallel; a source that fails is a status line, the others still land. */

data class SourceStatus(val state: String, val count: Int = 0, val message: String = "", val ageMs: Long = 0)

data class Found(val events: List<FoundEvent>, val status: Map<String, SourceStatus>, val range: Range)

private val ACTOR = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

/** How data/source-decl.json routes an Events source: skipped, an Apify actor, or (all null) direct. */
data class Route(val skip: String? = null, val actor: String? = null, val input: JsonObject = JsonObject(emptyMap()))

fun routeOf(decl: String, id: String, prefs: String?): Route {
    val row = Json.parseToJsonElement(decl).asObject()["sources"].arr().map { it.asObject() }.firstOrNull { it["area"].str() == "events" && it["id"].str() == id }
        ?: return Route(skip = "not declared")
    val mine = runCatching { Json.parseToJsonElement(prefs.orEmpty()).asObject() }.getOrDefault(JsonObject(emptyMap()))
    val declared = row["enabled"].str() != "false"
    val on = mine["enabled"].asObject()[id].str().toBooleanStrictOrNull() ?: declared
    if (!declared || !on) return Route(skip = "disabled")
    if (row["method"].str() != "apify") return Route()
    val override = mine["actors"].asObject()[id].str()
    return Route(actor = if (ACTOR.matches(override)) override else row["actor"].str(), input = row["input"].asObject())
}

private suspend fun runSource(
    host: EventsHost, cfg: EventsConfig, t: Ticketer, city: City, range: Range, route: Route, force: Boolean, zone: TimeZone,
): Pair<List<FoundEvent>, SourceStatus> {
    fun fail(state: String, message: String) = emptyList<FoundEvent>() to SourceStatus(state, message = message)
    fun done(rows: List<FoundEvent>, age: Long = 0) = rows to SourceStatus(if (age > 0) "cached" else "ok", rows.size, ageMs = age)
    if (t.fetch["kind"].str() == "engine") return done(parseEngineRows(host.call("events", range.from.toString(), range.to.toString())))
    route.skip?.let { return fail("skipped", it) }
    val cacheHours = t.raw["cache_hours"].num().takeIf { it > 0 } ?: 6.0
    if (route.actor != null) {
        val vars = requestVars(cfg, city, range, "all", t)
        val input = fill(route.input, vars).toString()
        if (!covers(t, city) || ("{tld}" in route.input.toString() && vars["tld"]?.content.isNullOrEmpty())) return fail("skipped", "not covered in ${city.name}")
        val r = Json.parseToJsonElement(host.apifyRun(t.id, route.actor, input, cacheHours, force)).asObject()
        if (!r["ok"].flag()) {
            val noToken = r["code"].str() == "no-token"
            return if (noToken) fail("needs-key", EventsText.NEEDS_TOKEN) else fail("error", r["error"].str().ifEmpty { "Apify run failed" })
        }
        return done(parseApifyItems(r["items"].arr(), t.id, zone), r["age_ms"].num().toLong())
    }
    val request = buildRequest(cfg, t, city, range, zone)
    request.skip?.let { return fail("skipped", it) }
    if (t.needsKey && !host.hasEventKey(t.id)) return fail("needs-key", "Add your ${t.label} key in Configs")
    if (t.fetch["robots"].flag()) {
        val (robots, path) = robotsAt(request.url)
        val ask = JsonObject(
            mapOf("method" to "GET", "url" to robots, "body" to "").mapValues { kotlinx.serialization.json.JsonPrimitive(it.value) } +
                ("headers" to JsonObject(mapOf("User-Agent" to kotlinx.serialization.json.JsonPrimitive(request.userAgent)))) +
                ("cache_hours" to kotlinx.serialization.json.JsonPrimitive(24)),
        ).toString()
        val r = Json.parseToJsonElement(host.eventFetch(t.id, ask, force)).asObject()
        if (r["ok"].flag() && !robotsAllows(r["body"].str(), path)) return fail("blocked", "robots.txt disallows this page")
    }
    val r = Json.parseToJsonElement(host.eventFetch(t.id, request.json, force)).asObject()
    if (!r["ok"].flag()) return fail("error", r["error"].str().ifEmpty { "HTTP ${r["status"].str()}" })
    return done(parseTicketer(t.fetch["parser"].str(), r["body"].str(), t.id, zone), r["age_ms"].num().toLong())
}

suspend fun runFinder(host: EventsHost, cfg: EventsConfig, prefs: EventsPrefs, force: Boolean, zone: TimeZone): Found = coroutineScope {
    val city = cfg.city(prefs.city)
    val rule = cfg.whens.firstOrNull { it.id == prefs.whenId }?.rule ?: "week"
    val range = whenRange(rule, host.now(), cfg.defaults, prefs.from, prefs.to, zone)
    val declared = host.sourceDecl()
    val choices = host.stored(EventsKeys.SOURCES)
    val results = cfg.ticketers.filter { prefs.sources[it.id] == true }.map { t ->
        async {
            val result = try {
                runSource(host, cfg, t, city, range, routeOf(declared, t.id, choices), force, zone)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList<FoundEvent>() to SourceStatus("error", message = e.message ?: e.toString())
            }
            t to result
        }
    }.awaitAll()
    val all = results.flatMap { (t, r) ->
        r.first.map { e -> e.copy(category = classify(e, cfg.categories), color = e.color.ifEmpty { t.color }, city = e.city.ifEmpty { city.name }) }
    }
    val max = cfg.defaults["max_events"].str().toIntOrNull() ?: 400
    Found(dedupe(all, zone).take(max), results.associate { (t, r) -> t.id to r.second }, range)
}
