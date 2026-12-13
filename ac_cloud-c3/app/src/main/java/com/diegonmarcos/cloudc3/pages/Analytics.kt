package com.diegonmarcos.cloudc3.pages

import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * #2047 Obsv > Analytics: the fleet's Matomo and Umami reports. Everything the page reads is DECLARED in data/ops_maps.json `analytics`
 * (the route, the ranges, every KPI field, every breakdown, every report the declared tools cannot produce and why). The route is the
 * fleet's MCP server that holds the analytics tokens (cloud-services-mcp), addressed from data/routes.json: mesh first, then the public
 * route with the Authelia bearer. No token, host or site id is written here. Pure parts (declaration, ranges, extraction, comparison)
 * are run by the JVM suite (AnalyticsTest); [Mcp] is the transport.
 */
object Analytics {

    data class Field(val key: String, val label: String, val kind: String = "", val derive: String = "")
    /** A summary tool's fields; [method] set = the tool is the source's report tool reading that Matomo report (#2047). */
    data class Kpi(val tool: String, val title: String, val fields: List<Field>, val method: String = "")
    /**
     * One breakdown. [of] = the Umami metrics type, or the Live visit field of the Matomo fallback; [report] = the Matomo report method read
     * through the source's report tool; [tool] = a dedicated tool (goals, event data); [name]/[metric] = the row keys of the answer
     * (`a+b` joins keys); [sort] `source` keeps the answer's order (time of day, day of week) instead of ranking by count.
     */
    data class Breakdown(val id: String, val label: String, val of: String, val report: String = "", val tool: String = "", val metric: String = "", val name: String = "", val sort: String = "")
    data class NotServed(val id: String, val label: String, val why: String)
    data class Sites(val tool: String, val id: String, val name: String, val url: String)
    data class Source(
        val id: String, val label: String, val sites: Sites, val kpis: List<Kpi>, val breakdowns: List<Breakdown>, val notServed: List<NotServed>,
        val rowsTool: String = "", val rowsNote: String = "", val seriesTool: String = "", val activeTool: String = "", val metricsTool: String = "",
        val reportTool: String = "", val countersTool: String = "", val reportLimit: Int = 100,
    )
    data class Range(val id: String, val label: String)
    data class Decl(
        val routeContainer: String, val routePath: String, val ranges: List<Range>, val realtimeMinutes: Int, val topN: Int, val sources: List<Source>,
        val periods: List<Range> = emptyList(),
    ) {
        fun source(id: String): Source? = sources.firstOrNull { it.id == id }
    }

    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.o(k: String): JsonObject? = this[k] as? JsonObject
    private fun JsonObject.a(k: String): List<JsonObject> = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    /** The `analytics` block of data/ops_maps.json; an absent block is an empty declaration (the page then says so). */
    fun parse(opsMaps: JsonObject): Decl {
        val a = opsMaps.o("analytics") ?: return Decl("", "", emptyList(), 30, 25, emptyList())
        val route = a.o("route")
        return Decl(
            route?.s("container").orEmpty(), route?.s("path").orEmpty(),
            a.a("ranges").map { Range(it.s("id"), it.s("label").ifBlank { it.s("id") }) },
            (a["realtime_minutes"] as? JsonPrimitive)?.longOrNull?.toInt() ?: 30,
            (a["top_n"] as? JsonPrimitive)?.longOrNull?.toInt() ?: 25,
            a.a("sources").map { s ->
                val st = s.o("sites")
                Source(
                    s.s("id"), s.s("label"), Sites(st?.s("tool").orEmpty(), st?.s("id").orEmpty(), st?.s("name").orEmpty(), st?.s("url").orEmpty()),
                    s.a("kpis").map { k -> Kpi(k.s("tool"), k.s("title"), k.a("fields").map { Field(it.s("key"), it.s("label"), it.s("kind"), it.s("derive")) }, k.s("method")) },
                    s.a("breakdowns").map { Breakdown(it.s("id"), it.s("label"), it.s("of"), it.s("report"), it.s("tool"), it.s("metric"), it.s("name"), it.s("sort")) },
                    s.a("not_served").map { NotServed(it.s("id"), it.s("label"), it.s("why")) },
                    s.s("rows_tool"), s.s("rows_note"), s.s("series_tool"), s.s("active_tool"), s.s("metrics_tool"),
                    s.s("report_tool"), s.s("counters_tool"), (s["report_limit"] as? JsonPrimitive)?.longOrNull?.toInt() ?: 100,
                )
            },
            a.a("periods").map { Range(it.s("id"), it.s("label").ifBlank { it.s("id") }) },
        )
    }

    // ── route ─────────────────────────────────────────────────────────────

    /** One way to reach the route: a URL and whether it takes the bearer (the public route) or not (the mesh, WireGuard). */
    data class Endpoint(val url: String, val bearer: Boolean, val via: String)

    /** Mesh first (data/routes.json private_url, http), then the public route (public_url, https) with the bearer. Empty when the route is not declared. */
    fun endpoints(decl: Decl, routes: List<RoutesTableModel.Row>): List<Endpoint> {
        val r = routes.firstOrNull { it.container == decl.routeContainer } ?: return emptyList()
        val path = decl.routePath.ifBlank { "/mcp" }
        fun join(base: String, scheme: String) = (if (base.contains("://")) base else "$scheme://$base").trimEnd('/') + path
        return listOfNotNull(
            r.privateUrl.takeIf { it.isNotBlank() }?.let { Endpoint(join(it, "http"), false, "mesh") },
            r.publicUrl.takeIf { it.isNotBlank() }?.let { Endpoint(join(it, "https"), true, "public") },
        )
    }

    // ── date ranges ───────────────────────────────────────────────────────

    /**
     * A closed day window [from, to] and the window just before it (the comparison). [period] `range` = any span, compared with the span
     * of the same length before it; `day`/`week`/`month`/`year` = one Matomo calendar period, compared with the calendar period before it.
     */
    data class Window(val from: LocalDate, val to: LocalDate, val period: String = "range") {
        val days: Long get() = ChronoUnit.DAYS.between(from, to) + 1
        fun previous(): Window = when (period) {
            "month" -> from.minusMonths(1).let { Window(it, it.plusMonths(1).minusDays(1), period) }
            "year" -> from.minusYears(1).let { Window(it, it.plusYears(1).minusDays(1), period) }
            else -> Window(from.minusDays(days), from.minusDays(1), period)
        }
        /** Matomo's period argument: `range`, or the calendar period. */
        fun matomoPeriod(): String = period
        /** Matomo: period=range&date=from,to (a one-day range is the same day); a calendar period is named by its first day. */
        fun matomoDate(): String = if (period == "range") "$from,$to" else "$from"
        fun startMs(zone: ZoneId): Long = from.atStartOfDay(zone).toInstant().toEpochMilli()
        fun endMs(zone: ZoneId): Long = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        override fun toString() = (if (period == "range") "" else "$period ") + if (from == to) "$from" else "$from .. $to"
    }

    /**
     * The window of a declared period over the range window [w]: `range` keeps [w]; `day`/`week`/`month`/`year` is the calendar period
     * (ISO week, Monday first) that holds [w]'s last day. Null for an unknown period.
     */
    fun periodWindow(period: String, w: Window): Window? {
        val d = w.to
        return when (period) {
            "range", "" -> w.copy(period = "range")
            "day" -> Window(d, d, "day")
            "week" -> d.minusDays((d.dayOfWeek.value - 1).toLong()).let { Window(it, it.plusDays(6), "week") }
            "month" -> d.withDayOfMonth(1).let { Window(it, it.plusMonths(1).minusDays(1), "month") }
            "year" -> d.withDayOfYear(1).let { Window(it, it.plusYears(1).minusDays(1), "year") }
            else -> null
        }
    }

    /** The window of a declared range id on [today]; `custom` uses [from]/[to]; null for an unknown id or an inverted custom range. */
    fun window(range: String, today: LocalDate, from: LocalDate? = null, to: LocalDate? = null): Window? = when (range) {
        "today" -> Window(today, today)
        "yesterday" -> today.minusDays(1).let { Window(it, it) }
        "last7" -> Window(today.minusDays(6), today)
        "last30" -> Window(today.minusDays(29), today)
        "month" -> Window(today.withDayOfMonth(1), today)
        "year" -> Window(today.withDayOfYear(1), today)
        "custom" -> if (from != null && to != null && !to.isBefore(from)) Window(from, to) else null
        else -> null
    }

    // ── answers ───────────────────────────────────────────────────────────

    sealed class Answer {
        data class Ok(val json: JsonElement, val via: String) : Answer()
        data class Fail(val why: String) : Answer()
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * The tool's text as JSON, or why not: the services-mcp tools answer `{error, status}` when the upstream failed, Matomo answers
     * `{result: "error", message}` for a refused call, and an MCP `isError` result carries its text.
     */
    fun toolText(text: String, via: String): Answer {
        // the lenient parser would take a bare word (an HTML or proxy error page) as a string: an answer is an object or an array
        if (text.trimStart().firstOrNull().let { it != '{' && it != '[' }) return Answer.Fail("the tool answered text that is not JSON: ${text.take(160)}")
        val el = runCatching { json.parseToJsonElement(text) }.getOrNull() ?: return Answer.Fail("the tool answered text that is not JSON: ${text.take(160)}")
        val o = el as? JsonObject
        if (o != null && o.containsKey("error") && (o.containsKey("status") || o.size == 1)) {
            val st = (o["status"] as? JsonPrimitive)?.contentOrNull
            return Answer.Fail("upstream ${if (st.isNullOrBlank() || st == "null") "unreachable" else "HTTP $st"}: ${(o["error"] as? JsonPrimitive)?.contentOrNull ?: o["error"].toString()}")
        }
        if (o != null && o.s("result") == "error") return Answer.Fail("Matomo refused: ${o.s("message")}")
        return Answer.Ok(el, via)
    }

    /** A number from a JSON value: a plain number, a numeric string ("63%" -> 63), or an Umami `{value, prev}` object's value. */
    fun num(e: JsonElement?): Double? = when (e) {
        null, is JsonNull -> null
        is JsonPrimitive -> e.doubleOrNull ?: e.contentOrNull?.trim()?.removeSuffix("%")?.removeSuffix("s")?.trim()?.toDoubleOrNull()
        is JsonObject -> num(e["value"])
        else -> null
    }

    /** One KPI row: the value for the window and (when compared) for the previous window. Null = not served by this answer. */
    data class KpiRow(val label: String, val kind: String, val value: Double?, val previous: Double?) {
        /** The change in percent, null when either side is missing or the previous is zero. */
        val deltaPct: Double? get() = if (value == null || previous == null || previous == 0.0) null else (value - previous) / previous * 100.0
    }

    /** The object a summary tool answered: Matomo can answer `[ {...} ]` or `{...}`, Umami `{...}`. */
    private fun summaryObject(e: JsonElement?): JsonObject? = when (e) {
        is JsonObject -> e
        is JsonArray -> e.firstOrNull() as? JsonObject
        else -> null
    }

    /** `a/b` over the answer's numbers (a derived field such as Umami's bounce rate). */
    private fun derived(o: JsonObject, spec: String, kind: String): Double? {
        val (a, b) = spec.split('/').takeIf { it.size == 2 } ?: return null
        val x = num(o[a.trim()]) ?: return null
        val y = num(o[b.trim()])?.takeIf { it != 0.0 } ?: return null
        return if (kind == "percent") x / y * 100.0 else x / y
    }

    fun field(o: JsonObject?, f: Field): Double? = if (o == null) null else if (f.derive.isNotBlank()) derived(o, f.derive, f.kind) else num(o[f.key])

    /** The KPI rows of one summary tool's answers (now and, optional, the previous window). */
    fun kpiRows(kpi: Kpi, now: JsonElement?, before: JsonElement?): List<KpiRow> {
        val a = summaryObject(now); val b = summaryObject(before)
        return kpi.fields.map { KpiRow(it.label, it.kind, field(a, it), field(b, it)) }
    }

    /** A declared site: id and display name from the site list's declared keys (Matomo idsite/name, Umami id/name). */
    data class Site(val id: String, val name: String, val url: String)

    fun sites(spec: Sites, e: JsonElement?): List<Site> {
        val list = when (e) {
            is JsonArray -> e
            is JsonObject -> e["data"] as? JsonArray ?: e["websites"] as? JsonArray ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return list.mapNotNull { it as? JsonObject }.mapNotNull { o ->
            val id = (o[spec.id] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Site(id, o.s(spec.name).ifBlank { id }, o.s(spec.url))
        }
    }

    /** One breakdown row: a name, its count and its share of the breakdown's total. */
    data class Item(val name: String, val count: Long, val share: Double)

    private fun ranked(counts: Map<String, Long>, top: Int): List<Item> {
        val total = counts.values.sum().toDouble().takeIf { it > 0 } ?: 1.0
        return counts.entries.sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key }).take(top)
            .map { Item(it.key, it.value, it.value / total * 100.0) }
    }

    /** Umami metrics rows `[{x, y}]` as ranked items. */
    fun umamiItems(e: JsonElement?, top: Int): List<Item> {
        val rows = (e as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val m = linkedMapOf<String, Long>()
        rows.forEach { o -> val k = (o["x"] as? JsonPrimitive)?.contentOrNull?.ifBlank { "(none)" } ?: "(none)"; m[k] = (m[k] ?: 0) + (num(o["y"])?.toLong() ?: 0) }
        return ranked(m, top)
    }

    /** The value of a row key; `a+b` joins the non-blank values of several keys with " / ". */
    private fun keyOf(o: JsonObject, key: String): String =
        key.split('+').map { k -> (o[k.trim()] as? JsonPrimitive)?.contentOrNull.orEmpty() }.filter { it.isNotBlank() }.joinToString(" / ")

    /**
     * The rows of a report answer as items: Matomo reports answer `[{label, nb_visits, ...}]` (or, for several sites/dates, an object of
     * such lists, which is folded), the goal and event-data tools a list of objects. [name] falls back to `label`; [metric] counts the row.
     * [keepOrder] keeps the answer's order (time of day) instead of ranking; the share is over the rows read.
     */
    fun reportItems(e: JsonElement?, name: String, metric: String, top: Int, keepOrder: Boolean = false): List<Item> {
        val rows: List<JsonObject> = when (e) {
            is JsonArray -> e.mapNotNull { it as? JsonObject }
            is JsonObject -> e.values.flatMap { v -> (v as? JsonArray).orEmpty().mapNotNull { it as? JsonObject } }
            else -> emptyList()
        }
        val m = linkedMapOf<String, Long>()
        rows.forEach { o ->
            val k = (if (name.isBlank()) "" else keyOf(o, name)).ifBlank { keyOf(o, "label") }.ifBlank { "(none)" }
            m[k] = (m[k] ?: 0) + (num(o[metric.ifBlank { "nb_visits" }])?.toLong() ?: 0)
        }
        if (!keepOrder) return ranked(m, top)
        val total = m.values.sum().toDouble().takeIf { it > 0 } ?: 1.0
        return m.entries.take(top).map { Item(it.key, it.value, it.value / total * 100.0) }
    }

    /** Matomo Live.getCounters `[{visits, actions, visitors, visitsConverted}]` as one line, or null when the answer carries none. */
    fun counters(e: JsonElement?): String? {
        val o = summaryObject(e) ?: return null
        val parts = listOf("visits" to "visits", "actions" to "actions", "visitors" to "visitors", "visitsConverted" to "converted visits")
            .mapNotNull { (k, l) -> num(o[k])?.let { "${it.toLong()} $l" } }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    /** The visits Matomo Live answered (a list of visit objects). */
    fun visits(e: JsonElement?): List<JsonObject> = (e as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun actions(v: JsonObject) = v.a("actionDetails")
    private fun pageActions(v: JsonObject) = actions(v).filter { it.s("type") == "action" }

    /** The values one visit contributes to a breakdown [of] (declared in data/ops_maps.json). */
    fun valuesOf(v: JsonObject, of: String): List<String> = when (of) {
        "page" -> pageActions(v).map { it.s("url") }
        "title" -> pageActions(v).map { it.s("pageTitle") }
        "entry" -> listOfNotNull(pageActions(v).firstOrNull()?.s("url"))
        "exit" -> listOfNotNull(pageActions(v).lastOrNull()?.s("url"))
        "referrer" -> listOf(v.s("referrerName").ifBlank { v.s("referrerTypeName").ifBlank { v.s("referrerType") } })
        "referrer_type" -> listOf(v.s("referrerTypeName").ifBlank { v.s("referrerType") })
        "campaign" -> if (v.s("referrerType") == "campaign") listOf(v.s("referrerName")) else emptyList()
        "country" -> listOf(v.s("country"))
        "city" -> listOf(listOf(v.s("city"), v.s("country")).filter { it.isNotBlank() }.joinToString(", "))
        "device" -> listOf(v.s("deviceType"))
        "browser" -> listOf(v.s("browserName").ifBlank { v.s("browser") })
        "os" -> listOf(v.s("operatingSystemName").ifBlank { v.s("operatingSystem") })
        "event" -> actions(v).filter { it.s("type") == "event" }.map { listOf(it.s("eventCategory"), it.s("eventAction"), it.s("eventName")).filter { s -> s.isNotBlank() }.joinToString(" / ") }
        "goal" -> actions(v).filter { it.s("type") == "goal" }.map { it.s("goalName").ifBlank { "goal " + it.s("goalId") } }
        else -> emptyList()
    }.map { it.ifBlank { "(none)" } }

    /** A Matomo breakdown over the Live visits. */
    fun matomoItems(visits: List<JsonObject>, of: String, top: Int): List<Item> {
        val m = linkedMapOf<String, Long>()
        visits.forEach { v -> valuesOf(v, of).forEach { m[it] = (m[it] ?: 0) + 1 } }
        return ranked(m, top)
    }

    /** Visits whose last action is within [minutes] of [nowSec] (Matomo Live lastActionTimestamp, seconds). */
    fun realtime(visits: List<JsonObject>, nowSec: Long, minutes: Int): List<JsonObject> =
        visits.filter { v -> (v["lastActionTimestamp"] as? JsonPrimitive)?.longOrNull?.let { nowSec - it <= minutes * 60L } == true }

    /** Umami's active visitors answer (`{x: n}` or `{visitors: n}`). */
    fun active(e: JsonElement?): Long? = (e as? JsonObject)?.let { o -> num(o["visitors"]) ?: num(o["x"]) ?: num(o["active"]) }?.toLong()

    /** Umami's page-view series `{pageviews: [{x, y}], sessions: [{x, y}]}` as (bucket, page views, sessions). */
    fun series(e: JsonElement?): List<Triple<String, Long, Long>> {
        val o = e as? JsonObject ?: return emptyList()
        fun pts(k: String) = (o[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.associate { (it["x"] as? JsonPrimitive)?.contentOrNull.orEmpty() to (num(it["y"])?.toLong() ?: 0L) }
        val pv = pts("pageviews"); val ss = pts("sessions")
        return (pv.keys + ss.keys).distinct().sorted().map { Triple(it, pv[it] ?: 0L, ss[it] ?: 0L) }
    }

    /** Human value of a KPI. */
    fun format(v: Double?, kind: String): String = when {
        v == null -> "not served"
        kind == "percent" -> "%.1f%%".format(v)
        kind == "seconds" -> v.toLong().let { s -> if (s >= 3600) "%dh %02dm %02ds".format(s / 3600, s % 3600 / 60, s % 60) else "%dm %02ds".format(s / 60, s % 60) }
        v % 1.0 == 0.0 -> "%,d".format(v.toLong())
        else -> "%.2f".format(v)
    }

    /** The MCP arguments of a tool for [site] over [w] (Matomo: idSite/period/date; Umami: website_id/start_at/end_at). */
    fun args(source: String, tool: String, site: String, w: Window, zone: ZoneId, extra: Map<String, String> = emptyMap()): JsonObject = buildJsonObject {
        if (source == "matomo") {
            put("idSite", site); put("period", w.matomoPeriod()); put("date", w.matomoDate())
        } else {
            put("website_id", site); put("start_at", w.startMs(zone).toString()); put("end_at", w.endMs(zone).toString())
            if (tool.endsWith(".pageviews")) put("unit", if (w.days <= 2) "hour" else if (w.days <= 92) "day" else "month")
        }
        extra.forEach { (k, v) ->
            when (k) {
                "limit", "filter_limit", "lastMinutes" -> put(k, v.toIntOrNull() ?: 25)
                "flat" -> put(k, v == "true")
                else -> put(k, v)
            }
        }
    }
}

/**
 * The MCP transport (streamable HTTP, JSON-RPC 2.0): initialize, then tools/call, over the first [Analytics.Endpoint] that answers.
 * A JSON or an SSE (`data:` lines) reply are both read. BLOCKS: call on IO. The bearer is sent only to the public route and never logged.
 */
class AnalyticsMcp(private val endpoints: List<Analytics.Endpoint>, private val bearer: String) {
    private var live: Analytics.Endpoint? = null
    private var session: String? = null
    private var seq = 1
    /** Why each endpoint was not used, in order (shown when no endpoint answers). */
    val tried = mutableListOf<String>()
    /**
     * #2105 the route that ANSWERED (mesh | public), whatever the tool's upstream said: the phone showed "answered: -" while the public
     * route was answering every call, because the page only noted a route on a tool success and every tool reported the upstream 401.
     */
    val answered: String get() = live?.via.orEmpty()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private class Reply(val code: Int, val body: String, val session: String?)

    private fun post(ep: Analytics.Endpoint, payload: String): Reply {
        val c = (URL(ep.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 6_000; readTimeout = 30_000; instanceFollowRedirects = false
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json, text/event-stream")
            setRequestProperty("User-Agent", "Cloud-C3-Analytics/1")
            session?.let { setRequestProperty("Mcp-Session-Id", it) }
            if (ep.bearer && bearer.isNotBlank()) setRequestProperty("Authorization", "Bearer $bearer")
        }
        try {
            c.outputStream.use { it.write(payload.toByteArray()) }
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            return Reply(code, body, c.getHeaderField("Mcp-Session-Id") ?: c.getHeaderField("mcp-session-id"))
        } finally { c.disconnect() }
    }

    /** The JSON-RPC message of a reply body: plain JSON, or the last `data:` line of an SSE stream that carries one. */
    internal fun message(body: String): JsonObject? {
        val t = body.trim()
        if (t.startsWith("{")) return runCatching { json.parseToJsonElement(t) as? JsonObject }.getOrNull()
        return t.lineSequence().filter { it.startsWith("data:") }.map { it.removePrefix("data:").trim() }
            .mapNotNull { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }.lastOrNull { it.containsKey("result") || it.containsKey("error") }
    }

    private fun rpc(method: String, params: JsonObject?, notify: Boolean = false): String = buildJsonObject {
        put("jsonrpc", "2.0"); if (!notify) put("id", seq++); put("method", method); params?.let { put("params", it) }
    }.toString()

    private fun open(): Analytics.Endpoint? {
        live?.let { return it }
        if (endpoints.isEmpty()) { tried += "no route: data/routes.json declares no such container"; return null }
        for (ep in endpoints) {
            if (ep.bearer && bearer.isBlank()) { tried += "${ep.via} ${ep.url}: no Authelia bearer on this device (Configs > Profile > Config import, or the Dagu login)"; continue }
            val init = buildJsonObject {
                put("protocolVersion", "2025-03-26")
                put("capabilities", JsonObject(emptyMap()))
                put("clientInfo", buildJsonObject { put("name", "cloud-c3"); put("version", "1") })
            }
            val r = runCatching { session = null; post(ep, rpc("initialize", init)) }
            val reply = r.getOrNull()
            when {
                reply == null -> tried += "${ep.via} ${ep.url}: ${r.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty().take(140)}" }}"
                reply.code !in 200..299 -> tried += "${ep.via} ${ep.url}: HTTP ${reply.code} ${reply.body.take(120)}"
                message(reply.body)?.containsKey("result") != true -> tried += "${ep.via} ${ep.url}: initialize answered no result (${reply.body.take(120)})"
                else -> {
                    session = reply.session
                    runCatching { post(ep, rpc("notifications/initialized", null, notify = true)) }
                    live = ep
                    return ep
                }
            }
        }
        return null
    }

    /** One tools/call; its text answer parsed by [Analytics.toolText]. */
    fun call(tool: String, args: JsonObject): Analytics.Answer {
        val ep = open() ?: return Analytics.Answer.Fail("no route answered: " + tried.joinToString("; "))
        val params = buildJsonObject { put("name", tool); put("arguments", args) }
        val r = runCatching { post(ep, rpc("tools/call", params)) }
        val reply = r.getOrNull() ?: return Analytics.Answer.Fail("${ep.url} $tool: ${r.exceptionOrNull()?.javaClass?.simpleName}: ${r.exceptionOrNull()?.message.orEmpty().take(140)}")
        if (reply.code !in 200..299) return Analytics.Answer.Fail("${ep.url} $tool: HTTP ${reply.code} ${reply.body.take(160)}")
        val m = message(reply.body) ?: return Analytics.Answer.Fail("${ep.url} $tool: no JSON-RPC message in the reply (${reply.body.take(120)})")
        (m["error"] as? JsonObject)?.let { return Analytics.Answer.Fail("$tool: MCP error ${(it["code"] as? JsonPrimitive)?.contentOrNull}: ${(it["message"] as? JsonPrimitive)?.contentOrNull}") }
        val res = m["result"] as? JsonObject ?: return Analytics.Answer.Fail("$tool: the reply carries no result")
        val text = (res["content"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("text") as? JsonPrimitive }.joinToString("") { it.contentOrNull.orEmpty() }
        if ((res["isError"] as? JsonPrimitive)?.contentOrNull == "true") return Analytics.Answer.Fail("$tool: ${text.take(200)}")
        return Analytics.toolText(text, ep.via)
    }
}
