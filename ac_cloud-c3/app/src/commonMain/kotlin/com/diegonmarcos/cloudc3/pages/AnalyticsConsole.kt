package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The ISO 3166 alpha-2 codes, and a country's English name (Android: java.util.Locale; the browser: Intl.DisplayNames). */
internal expect fun isoCountryCodes(): List<String>
internal expect fun englishCountryName(code: String): String

/**
 * #2105 Obsv > Analytics as ONE console: Matomo and Umami are DATA SOURCES of it (a source selector Matomo | Umami | Both merged, then a
 * site selector), not sub-pages. Its views (Overview, Traffic, Content, Acquisition, Audience, Tech, Events & Goals, Real-time, Sites), the
 * sections each view draws, the source options and the six headline KPIs (where each one is read in each source, how two sources merge)
 * are DECLARED in build.json ui.sections[ops].pages[analytics] and parsed here; the reports themselves stay declared in data/ops_maps.json
 * `analytics` ([Analytics.parse]). Everything here is pure (the JVM suite runs it): the merge of the two sources, the canonical KPIs, the
 * daily series and the real-time minute buckets.
 */
object AnalyticsConsole {

    data class SourceOption(val id: String, val label: String, val reads: List<String>)
    data class View(val id: String, val label: String, val icon: String, val sections: List<String>)
    /** A headline KPI: [from] = per source `<tool>:<field key>` (or `ratio:a/b` over other KPIs), [daily] = per source the per-day key; [merge] = sum | weighted:<kpi> | ratio:a/b. */
    data class Kpi(val id: String, val label: String, val kind: String, val merge: String, val from: Map<String, String>, val daily: Map<String, String>, val lowerIsBetter: Boolean = false)
    data class Decl(val sources: List<SourceOption>, val defaultSource: String, val views: List<View>, val kpis: List<Kpi>, val autoRefreshSec: Int, val dailyTools: Map<String, List<String>>) {
        fun source(id: String) = sources.firstOrNull { it.id == id }
        fun view(id: String) = views.firstOrNull { it.id == id }
    }

    private fun JsonObject.s(k: String): String = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.a(k: String): List<JsonObject> = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    private fun JsonObject.strs(k: String): List<String> = (this[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    private fun JsonObject.strMap(k: String): Map<String, String> = (this[k] as? JsonObject)?.mapNotNull { (a, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { a to it } }?.toMap().orEmpty()

    /** The analytics page of ui.sections (section `ops`, page `analytics`); null when absent. */
    fun page(sections: JsonElement?): JsonObject? = (sections as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        .firstOrNull { it.s("id") == "ops" }?.a("pages")?.firstOrNull { it.s("id") == "analytics" }

    fun parse(page: JsonObject?): Decl {
        if (page == null) return Decl(emptyList(), "", emptyList(), emptyList(), 30, emptyMap())
        return Decl(
            page.a("sources").map { SourceOption(it.s("id"), it.s("label"), it.strs("reads")) },
            page.s("default_source"),
            page.a("views").map { View(it.s("id"), it.s("label"), it.s("icon"), it.strs("sections")) },
            page.a("kpis").map { Kpi(it.s("id"), it.s("label"), it.s("kind"), it.s("merge"), it.strMap("from"), it.strMap("daily"), it.s("lower_is_better") == "true") },
            (page["auto_refresh_sec"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 30,
            (page["daily_tools"] as? JsonObject)?.mapValues { (_, v) -> (v as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull } }.orEmpty(),
        )
    }

    // ── canonical KPIs ────────────────────────────────────────────────────

    /** A KPI's value now and in the previous window. */
    data class Val(val now: Double?, val prev: Double?) {
        val deltaPct: Double? get() = if (now == null || prev == null || prev == 0.0) null else (now - prev) / prev * 100.0
    }

    /** The value of `<tool>:<key>` (the KPI tool's field, by key) in one source's report. */
    fun field(report: AnalyticsReport, spec: String): Val {
        val (tool, key) = spec.split(':', limit = 2).takeIf { it.size == 2 } ?: return Val(null, null)
        val (k, a) = report.kpis.firstOrNull { it.first.tool == tool && it.first.method.isBlank() && it.first.fields.any { f -> f.key == key } } ?: return Val(null, null)
        val rows = a.first ?: return Val(null, null)
        val i = k.fields.indexOfFirst { it.key == key }
        return rows.getOrNull(i)?.let { Val(it.value, it.previous) } ?: Val(null, null)
    }

    private fun ratio(spec: String, vals: Map<String, Val>): Val {
        val (a, b) = spec.removePrefix("ratio:").split('/').takeIf { it.size == 2 } ?: return Val(null, null)
        fun r(x: Double?, y: Double?) = if (x == null || y == null || y == 0.0) null else x / y
        return Val(r(vals[a]?.now, vals[b]?.now), r(vals[a]?.prev, vals[b]?.prev))
    }

    /** Every headline KPI of one source's report (a `ratio:` spec is computed after the plain ones). */
    fun kpis(decl: Decl, source: String, report: AnalyticsReport): Map<String, Val> {
        val out = linkedMapOf<String, Val>()
        decl.kpis.forEach { k -> val spec = k.from[source].orEmpty(); if (!spec.startsWith("ratio:")) out[k.id] = if (spec.isBlank()) Val(null, null) else field(report, spec) }
        decl.kpis.forEach { k -> val spec = k.from[source].orEmpty(); if (spec.startsWith("ratio:")) out[k.id] = ratio(spec, out) }
        return decl.kpis.associate { it.id to (out[it.id] ?: Val(null, null)) }
    }

    /** Several sources' KPIs as one: `sum` adds, `weighted:<kpi>` averages by that KPI (visits), `ratio:a/b` divides the merged a by b. */
    fun mergeKpis(decl: Decl, parts: List<Map<String, Val>>): Map<String, Val> {
        if (parts.size == 1) return parts.first()
        val out = linkedMapOf<String, Val>()
        fun sum(xs: List<Double?>) = xs.filterNotNull().takeIf { it.isNotEmpty() }?.sum()
        decl.kpis.filter { it.merge == "sum" }.forEach { k -> out[k.id] = Val(sum(parts.map { it[k.id]?.now }), sum(parts.map { it[k.id]?.prev })) }
        decl.kpis.filter { it.merge.startsWith("weighted:") }.forEach { k ->
            val w = k.merge.removePrefix("weighted:")
            fun wavg(sel: (Val) -> Double?): Double? {
                val pairs = parts.mapNotNull { m -> val v = m[k.id]?.let(sel); val ww = m[w]?.let(sel); if (v == null || ww == null) null else v to ww }
                val tw = pairs.sumOf { it.second }
                return if (pairs.isEmpty() || tw == 0.0) null else pairs.sumOf { it.first * it.second } / tw
            }
            out[k.id] = Val(wavg { it.now }, wavg { it.prev })
        }
        decl.kpis.filter { it.merge.startsWith("ratio:") }.forEach { k -> out[k.id] = ratio(k.merge, out) }
        return decl.kpis.associate { it.id to (out[it.id] ?: Val(null, null)) }
    }

    // ── breakdowns ────────────────────────────────────────────────────────

    /** The merge key of a row name: case and surrounding blanks ignored, a page path without its host and trailing slash, a country by its ISO code. */
    fun key(breakdown: String, name: String): String {
        val t = name.trim()
        return when (breakdown) {
            "countries" -> countryCode(t)?.lowercase() ?: t.lowercase()
            "pages", "entry", "exit" -> t.replace(Regex("^https?://[^/]+"), "").substringBefore('#').let { if (it.length > 1) it.trimEnd('/') else it }.ifBlank { "/" }.lowercase()
            else -> t.lowercase()
        }
    }

    /** Two (or more) sources' rows of one breakdown as one ranked list: counts added per merge key, the first spelling kept, shares recomputed. */
    fun mergeItems(breakdown: String, parts: List<List<Analytics.Item>>, top: Int = Int.MAX_VALUE): List<Analytics.Item> {
        val names = linkedMapOf<String, String>(); val counts = linkedMapOf<String, Long>()
        parts.forEach { list -> list.forEach { i -> val k = key(breakdown, i.name); if (k !in names) names[k] = i.name; counts[k] = (counts[k] ?: 0L) + i.count } }
        val total = counts.values.sum().toDouble().takeIf { it > 0 } ?: 1.0
        return counts.entries.sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { names[it.key] }).take(top)
            .map { Analytics.Item(names[it.key]!!, it.value, it.value / total * 100.0) }
    }

    // ── countries ─────────────────────────────────────────────────────────

    private val codes: List<String> by lazy { isoCountryCodes() }
    private val byName: Map<String, String> by lazy { codes.associateBy { englishCountryName(it).lowercase() } }

    /** The ISO 3166 alpha-2 code of a country given as a code (Umami "DE") or an English name (Matomo "Germany"); null when unknown. */
    fun countryCode(name: String): String? {
        val t = name.trim()
        if (t.length == 2 && t.all { it.isLetter() } && t.uppercase() in codes) return t.uppercase()
        return byName[t.lowercase()]
    }

    /** The flag emoji of a country (regional indicator pair), "" when the country is unknown. */
    fun flag(name: String): String = countryCode(name)?.let { c -> indicator(c[0]) + indicator(c[1]) }.orEmpty()

    /** U+1F1E6 + the letter's place in the alphabet, as its UTF-16 pair. */
    private fun indicator(letter: Char): String = charArrayOf(0xD83C.toChar(), (0xDDE6 + (letter - 'A')).toChar()).concatToString()

    /** A country row's display name: the English name for a code ("DE" -> "Germany"), the name itself otherwise. */
    fun countryName(name: String): String = name.trim().let { t -> if (t.length == 2) countryCode(t)?.let { englishCountryName(it) } ?: t else t }

    // ── daily series ──────────────────────────────────────────────────────

    /** One bucket of the time series: its label (a day YYYY-MM-DD or an hour YYYY-MM-DD HH) and the canonical KPI values. */
    data class Point(val bucket: String, val values: Map<String, Double?>)

    /** The bucket key of a raw label: a day, or (for hourly answers) the day and hour; [days] folds hours into days. */
    fun bucket(raw: String, days: Boolean): String = raw.trim().replace('T', ' ').let { if (days || it.length < 13) it.take(10) else it.take(13) }

    /**
     * Matomo's per-day answers (period=day over a range: `{ "2026-12-07": {...} | [ {...} ], ... }`) as points: for each KPI whose daily
     * spec is `<tool>:<key>`, the key of that tool's answer for the day. [answers] = tool -> answer.
     */
    fun matomoDaily(decl: Decl, answers: Map<String, JsonElement?>): List<Point> {
        val days = answers.values.flatMap { e -> (e as? JsonObject)?.keys.orEmpty() }.distinct().sorted()
        return days.map { d ->
            Point(d, decl.kpis.associate { k ->
                val spec = k.daily["matomo"].orEmpty()
                val (tool, key) = spec.split(':', limit = 2).takeIf { it.size == 2 && !spec.startsWith("ratio:") } ?: return@associate k.id to null
                val day = (answers[tool] as? JsonObject)?.get(d)
                val o = (day as? JsonObject) ?: ((day as? JsonArray)?.firstOrNull() as? JsonObject)
                k.id to Analytics.num(o?.get(key))
            }).withRatios(decl, "matomo")
        }
    }

    /** Umami's series ([Analytics.series]: bucket, page views, sessions) as points, by the KPIs whose daily spec is `series:pageviews|sessions`; [days] = day buckets (false: hourly, a window of two days or less). */
    fun umamiDaily(decl: Decl, series: List<Triple<String, Long, Long>>, days: Boolean = true): List<Point> = series.map { (b, pv, ss) ->
        Point(bucket(b, days), decl.kpis.associate { k ->
            k.id to when (k.daily["umami"]) { "series:pageviews" -> pv.toDouble(); "series:sessions" -> ss.toDouble(); else -> null }
        }).withRatios(decl, "umami")
    }

    private fun Point.withRatios(decl: Decl, source: String): Point {
        val v = values.toMutableMap()
        decl.kpis.forEach { k -> val spec = k.daily[source].orEmpty(); if (spec.startsWith("ratio:")) {
            val (a, b) = spec.removePrefix("ratio:").split('/').takeIf { it.size == 2 } ?: return@forEach
            v[k.id] = v[a]?.let { x -> v[b]?.takeIf { it != 0.0 }?.let { x / it } }
        } }
        return copy(values = v)
    }

    /** Several sources' series as one: buckets folded to days when the sources' bucket sizes differ; KPI values merged like [mergeKpis]. */
    fun mergeDaily(decl: Decl, parts: List<List<Point>>): List<Point> {
        if (parts.size == 1) return parts.first()
        val days = parts.map { p -> p.all { it.bucket.length <= 10 } }.distinct().size > 1 || parts.any { p -> p.all { it.bucket.length <= 10 } }
        val folded = parts.map { p ->
            p.groupBy { bucket(it.bucket, days) }.map { (b, ps) -> Point(b, decl.kpis.associate { k ->
                k.id to if (k.merge == "sum") ps.mapNotNull { it.values[k.id] }.takeIf { it.isNotEmpty() }?.sum() else ps.lastOrNull()?.values?.get(k.id)
            }) }
        }
        val buckets = folded.flatMap { p -> p.map { it.bucket } }.distinct().sorted()
        return buckets.map { b ->
            val at = folded.mapNotNull { p -> p.firstOrNull { it.bucket == b } }.map { pt -> pt.values.mapValues { Val(it.value, null) } }
            Point(b, mergeKpis(decl, at).mapValues { it.value.now })
        }
    }

    // ── real-time ─────────────────────────────────────────────────────────

    /** Visits per minute over the last [minutes] minutes before [nowSec] (Matomo Live lastActionTimestamp), oldest first. */
    fun minuteBuckets(visits: List<JsonObject>, nowSec: Long, minutes: Int): List<Double> {
        val out = DoubleArray(minutes)
        visits.forEach { v ->
            val t = (v["lastActionTimestamp"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: return@forEach
            val ago = ((nowSec - t) / 60).toInt()
            if (ago in 0 until minutes) out[minutes - 1 - ago] += 1.0
        }
        return out.toList()
    }

    /** Matomo Live.getCounters `[{visits, actions, visitors, visitsConverted}]` as numbers by key. */
    fun counters(e: JsonElement?): Map<String, Double> {
        val o = (e as? JsonObject) ?: ((e as? JsonArray)?.firstOrNull() as? JsonObject) ?: return emptyMap()
        return listOf("visits", "actions", "visitors", "visitsConverted").mapNotNull { k -> Analytics.num(o[k])?.let { k to it } }.toMap()
    }

    // ── sites ─────────────────────────────────────────────────────────────

    /** A site as the console offers it: its display name, and its id in each source that tracks it (matched by host). */
    data class SiteChoice(val key: String, val name: String, val ids: Map<String, String>)

    fun host(s: Analytics.Site): String = (s.url.ifBlank { s.name }).lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.").substringBefore('/').trim()

    /** The sites of the read sources, one choice per host; a site tracked by both carries both ids. */
    fun siteChoices(bySource: Map<String, List<Analytics.Site>>): List<SiteChoice> {
        val m = linkedMapOf<String, SiteChoice>()
        bySource.forEach { (src, sites) -> sites.forEach { s ->
            val k = host(s).ifBlank { "$src:${s.id}" }
            val c = m[k]
            m[k] = if (c == null) SiteChoice(k, s.name, mapOf(src to s.id)) else c.copy(ids = c.ids + (src to s.id))
        } }
        return m.values.toList()
    }

    // ── sections ──────────────────────────────────────────────────────────

    /** The section ids every view draws that are not report breakdowns (panels of their own). */
    val PANELS = setOf("kpis", "series", "source_split", "summary", "realtime", "realtime_spark", "sites_table", "not_served", "series_table")

    /** A breakdown drawn as a donut (a few categories) rather than a bar list. */
    val DONUTS = setOf("devices", "browsers", "os", "channels", "referrer_types", "os_families", "browser_engines")
}
