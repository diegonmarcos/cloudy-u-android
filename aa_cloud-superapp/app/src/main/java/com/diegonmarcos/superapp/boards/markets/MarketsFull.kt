package com.diegonmarcos.superapp.boards.markets

import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

/**
 * #2033 (point 6) PURE side of Notify > Boards > Markets: the declaration, the parsers of every source and the curve
 * arithmetic. No network, no Android: unit tested in MarketsFullTest on recorded answers.
 *
 * Sources (all keyless and free, terms checked 2026-12-02, each declared in build.json
 * ui.notification_center.markets_board with its endpoint, terms and attribution):
 *  - instruments: the quote source the Markets badge already uses (Yahoo Finance chart v8, [parseQuote]);
 *  - US Treasury curve: the Federal Reserve Board's H.15 release, Treasury constant maturities (the Treasury's own par
 *    yield curve rates), from the Board's Data Download Program as CSV ([parseFedH15]); public domain, cite the Board;
 *  - euro area curves: the ECB Data Portal, dataset YC (AAA and all-issuer government spot curves), CSV ([parseEcbCsv]);
 *    free reuse with the source quoted;
 *  - policy rates: the ECB key interest rates (dataset FM, [parseEcbCsv]) and the New York Fed's EFFR with the FOMC
 *    target range ([parseNyFedEffr]); NY Fed terms require the notice that use is subject to its Terms of Use.
 * A source that cannot answer shows its reason; no number is ever invented.
 */
object MarketsFull {

    // ── declaration ──────────────────────────────────────────────────────────

    data class Instrument(val symbol: String, val label: String, val decimals: Int, val url: String)
    data class AssetClass(val id: String, val label: String, val instruments: List<Instrument>)
    /** [tenors]: source series code -> tenor label ("RIFLGFCY10_N.B" -> "10Y"), in curve order. */
    data class Curve(
        val id: String, val label: String, val source: String, val format: String, val endpoint: String,
        val endpointYearAgo: String, val tenors: List<Pair<String, String>>, val terms: String, val attribution: String,
    )
    /** [series]: source series code -> label, for a policy-rate source. */
    data class Policy(
        val id: String, val label: String, val source: String, val format: String, val endpoint: String,
        val series: List<Pair<String, String>>, val terms: String, val attribution: String,
    )
    data class Decl(
        val quoteSource: String, val quoteEndpoint: String, val quoteTerms: String, val refreshMinutes: Int,
        val classes: List<AssetClass>, val curves: List<Curve>, val policies: List<Policy>,
    ) {
        val instruments: List<Instrument> get() = classes.flatMap { it.instruments }
    }

    /** The tenor grid every curve table is drawn on (a tenor a source does not publish reads "not published by <source>"). */
    val TENORS = listOf("1M", "3M", "6M", "1Y", "2Y", "3Y", "5Y", "7Y", "10Y", "20Y", "30Y")

    /** Tenor in years, for the chart's x axis. */
    fun years(tenor: String): Double {
        val n = tenor.dropLast(1).toDoubleOrNull() ?: return Double.NaN
        return if (tenor.endsWith("M")) n / 12.0 else n
    }

    /** An ordered list of [code, label] pairs (an array keeps the declared order; a JSON object does not on every runtime). */
    private fun pairs(a: org.json.JSONArray?): List<Pair<String, String>> =
        if (a == null) emptyList() else (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { it.optString(0) to it.optString(1) } }
            .filter { it.first.isNotBlank() && it.second.isNotBlank() }

    /** Parses `markets_board` out of the baked `ui.notification_center` text; null when undeclared. */
    fun parseDecl(notificationCenterJson: String): Decl? = runCatching {
        val b = JSONObject(notificationCenterJson).optJSONObject("markets_board") ?: return null
        val q = b.getJSONObject("quote_source")
        val classes = b.getJSONArray("classes").let { a ->
            (0 until a.length()).map { i ->
                val c = a.getJSONObject(i)
                val ins = c.getJSONArray("instruments")
                AssetClass(c.getString("id"), c.getString("label"), (0 until ins.length()).map { j ->
                    val o = ins.getJSONObject(j)
                    Instrument(o.getString("symbol"), o.getString("label"), o.optInt("decimals", 2).coerceIn(0, 8), o.optString("url"))
                })
            }
        }
        val curves = b.optJSONArray("curves")?.let { a ->
            (0 until a.length()).map { i ->
                val c = a.getJSONObject(i)
                Curve(c.getString("id"), c.getString("label"), c.getString("source"), c.getString("format"), c.getString("endpoint"),
                    c.optString("endpoint_year_ago"), pairs(c.getJSONArray("tenors")), c.optString("terms"), c.optString("attribution"))
            }
        }.orEmpty()
        val policies = b.optJSONArray("policy")?.let { a ->
            (0 until a.length()).map { i ->
                val c = a.getJSONObject(i)
                Policy(c.getString("id"), c.getString("label"), c.getString("source"), c.getString("format"), c.getString("endpoint"),
                    pairs(c.optJSONArray("series")), c.optString("terms"), c.optString("attribution"))
            }
        }.orEmpty()
        Decl(q.getString("name"), q.getString("endpoint"), q.optString("terms"), b.optInt("refresh_minutes", 30).coerceAtLeast(15),
            classes, curves, policies)
    }.getOrNull()

    // ── instruments ──────────────────────────────────────────────────────────

    /** Every field of a quote the board draws; a null field is one the source did not send. */
    data class Quote(
        val symbol: String, val price: Double?, val previousClose: Double?, val dayLow: Double?, val dayHigh: Double?,
        val low52: Double?, val high52: Double?, val volume: Long?, val asOfMs: Long, val currency: String?,
        val exchange: String?, val name: String?, val error: String? = null, val fetchedMs: Long = 0L,
    ) {
        val change: Double? get() = if (price != null && previousClose != null) price - previousClose else null
        val changePct: Double? get() = change?.let { c -> previousClose?.takeIf { it != 0.0 }?.let { c / it * 100.0 } }
    }

    /** The fields of the quote table, in column order. */
    val QUOTE_FIELDS = listOf("last", "change", "change_pct", "day_range", "previous_close", "range_52w", "volume", "time", "age", "source")

    private fun num(o: JSONObject, k: String): Double? = (o.opt(k) as? Number)?.toDouble()?.takeIf { it.isFinite() }

    /** One Yahoo chart v8 answer. A body without a positive price is an error quote that says why. */
    fun parseQuote(symbol: String, body: String?): Quote {
        fun err(why: String) = Quote(symbol, null, null, null, null, null, null, null, 0L, null, null, null, why)
        if (body.isNullOrBlank()) return err("empty answer")
        val meta = runCatching { JSONObject(body).getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta") }
            .getOrNull() ?: return err("the answer carries no quote")
        val price = num(meta, "regularMarketPrice")?.takeIf { it > 0.0 } ?: return err("the answer carries no price")
        return Quote(
            symbol, price, num(meta, "previousClose") ?: num(meta, "chartPreviousClose"),
            num(meta, "regularMarketDayLow"), num(meta, "regularMarketDayHigh"),
            num(meta, "fiftyTwoWeekLow"), num(meta, "fiftyTwoWeekHigh"),
            (meta.opt("regularMarketVolume") as? Number)?.toLong()?.takeIf { it > 0 },
            ((meta.opt("regularMarketTime") as? Number)?.toLong() ?: 0L) * 1000L,
            meta.optString("currency").ifBlank { null }, meta.optString("fullExchangeName").ifBlank { meta.optString("exchangeName").ifBlank { null } },
            meta.optString("longName").ifBlank { meta.optString("shortName").ifBlank { null } },
        )
    }

    fun fmt(v: Double?, decimals: Int): String = v?.let { String.format(Locale.US, "%,.${decimals}f", it) } ?: "—"

    fun signed(v: Double?, decimals: Int, suffix: String = ""): String =
        v?.let { String.format(Locale.US, "%+,.${decimals}f", it) + suffix } ?: "—"

    fun volume(v: Long?): String = when {
        v == null -> "—"
        v >= 1_000_000_000L -> String.format(Locale.US, "%.2fB", v / 1e9)
        v >= 1_000_000L -> String.format(Locale.US, "%.2fM", v / 1e6)
        v >= 1_000L -> String.format(Locale.US, "%.1fk", v / 1e3)
        else -> v.toString()
    }

    fun age(nowMs: Long, thenMs: Long): String {
        if (thenMs <= 0L) return "—"
        val m = ((nowMs - thenMs) / 60_000L).coerceAtLeast(0)
        return when { m < 1 -> "now"; m < 60 -> "$m min"; m < 1_440 -> "${m / 60} h"; else -> "${m / 1_440} d" }
    }

    // ── curves ───────────────────────────────────────────────────────────────

    /** One curve's history: date -> tenor -> yield (%). */
    data class History(val byDate: java.util.TreeMap<LocalDate, Map<String, Double>>) {
        val latest: LocalDate? get() = if (byDate.isEmpty()) null else byDate.lastKey()
        /** The last date on or before [d] that carries at least one tenor. */
        fun onOrBefore(d: LocalDate): LocalDate? = byDate.floorKey(d)
        fun merge(o: History): History = History(java.util.TreeMap<LocalDate, Map<String, Double>>().apply { putAll(byDate); putAll(o.byDate) })
    }

    fun empty() = History(java.util.TreeMap())

    /**
     * The Federal Reserve Board's DDP CSV, layout seriescolumn with labels: five header rows (description, unit,
     * multiplier, currency, unique identifier), then "Time Period" and the series codes, then one row per business day;
     * "ND" (no data, a holiday) is skipped, never read as zero.
     */
    fun parseFedH15(csv: String?, tenors: List<Pair<String, String>>): History {
        val out = java.util.TreeMap<LocalDate, Map<String, Double>>()
        val lines = csv?.lines().orEmpty()
        val head = lines.indexOfFirst { it.startsWith("\"Time Period\"") }
        if (head < 0) return History(out)
        val codes = split(lines[head]).drop(1)
        val map = tenors.toMap()
        for (l in lines.drop(head + 1)) {
            val cells = split(l)
            val d = cells.firstOrNull()?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: continue
            val row = LinkedHashMap<String, Double>()
            for ((i, c) in codes.withIndex()) {
                val t = map[c] ?: continue
                cells.getOrNull(i + 1)?.toDoubleOrNull()?.let { row[t] = it }
            }
            if (row.isNotEmpty()) out[d] = row
        }
        return History(out)
    }

    /**
     * The ECB Data Portal's csvdata (detail=dataonly or full): a header naming KEY, TIME_PERIOD and OBS_VALUE, one row per
     * observation. [series] maps the last part of the KEY (SR_10Y, DFR, ...) to its label.
     */
    fun parseEcbCsv(csv: String?, series: List<Pair<String, String>>): History {
        val out = java.util.TreeMap<LocalDate, MutableMap<String, Double>>()
        val lines = csv?.lines()?.filter { it.isNotBlank() }.orEmpty()
        if (lines.isEmpty()) return History(java.util.TreeMap())
        val h = split(lines[0])
        val ki = h.indexOf("KEY"); val ti = h.indexOf("TIME_PERIOD"); val vi = h.indexOf("OBS_VALUE")
        if (ki < 0 || ti < 0 || vi < 0) return History(java.util.TreeMap())
        val map = series.toMap()
        for (l in lines.drop(1)) {
            val c = split(l)
            // the series code is one dotted part of the KEY: the last for YC (..SR_10Y), not for FM (..KR.DFR.LEV)
            val label = c.getOrNull(ki)?.split('.')?.firstNotNullOfOrNull { map[it] } ?: continue
            val d = c.getOrNull(ti)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: continue
            val v = c.getOrNull(vi)?.toDoubleOrNull() ?: continue
            out.getOrPut(d) { LinkedHashMap() }[label] = v
        }
        return History(java.util.TreeMap<LocalDate, Map<String, Double>>().apply { putAll(out) })
    }

    /** A CSV line split on commas outside quotes, quotes removed. */
    fun split(line: String): List<String> {
        val out = ArrayList<String>(); val sb = StringBuilder(); var q = false
        for (ch in line) when {
            ch == '"' -> q = !q
            ch == ',' && !q -> { out += sb.toString().trim(); sb.setLength(0) }
            else -> sb.append(ch)
        }
        out += sb.toString().trim()
        return out
    }

    /** The comparison points of a curve, in drawing order. */
    val POINTS = listOf("today", "1w", "1m", "1y")

    data class Snapshot(val point: String, val date: LocalDate, val yields: Map<String, Double>)

    /** Today (the latest date), then the last date on or before 1 week, 1 month and 1 year earlier; a point the history does not reach is left out. */
    fun snapshots(h: History): List<Snapshot> {
        val last = h.latest ?: return emptyList()
        val targets = listOf("today" to last, "1w" to last.minusWeeks(1), "1m" to last.minusMonths(1), "1y" to last.minusYears(1))
        return targets.mapNotNull { (p, t) ->
            val d = if (p == "today") last else h.onOrBefore(t)
            // a comparison date more than 10 days before its target is not that point (the history does not reach it)
            d?.takeIf { p == "today" || !it.isBefore(t.minusDays(10)) }?.let { Snapshot(p, it, h.byDate.getValue(it)) }
        }
    }

    /** A spread in basis points ([long] minus [short]); null when either tenor is missing. */
    fun spreadBp(y: Map<String, Double>, long: String, short: String): Double? {
        val a = y[long] ?: return null; val b = y[short] ?: return null
        return (a - b) * 100.0
    }

    // ── policy rates ─────────────────────────────────────────────────────────

    data class Rate(val label: String, val value: String, val date: String)

    /** The NY Fed's EFFR answer: the rate, its percentiles, the volume and the FOMC target range. */
    fun parseNyFedEffr(body: String?): List<Rate> = runCatching {
        val r = JSONObject(body ?: return emptyList()).getJSONArray("refRates").getJSONObject(0)
        val d = r.optString("effectiveDate")
        fun pct(k: String) = (r.opt(k) as? Number)?.let { String.format(Locale.US, "%.2f%%", it.toDouble()) }
        listOfNotNull(
            pct("percentRate")?.let { Rate("Effective federal funds rate (EFFR)", it, d) },
            if (r.has("targetRateFrom") && r.has("targetRateTo")) Rate("FOMC target range",
                String.format(Locale.US, "%.2f%% – %.2f%%", r.getDouble("targetRateFrom"), r.getDouble("targetRateTo")), d) else null,
            pct("percentPercentile1")?.let { Rate("EFFR 1st percentile", it, d) },
            pct("percentPercentile25")?.let { Rate("EFFR 25th percentile", it, d) },
            pct("percentPercentile75")?.let { Rate("EFFR 75th percentile", it, d) },
            pct("percentPercentile99")?.let { Rate("EFFR 99th percentile", it, d) },
            (r.opt("volumeInBillions") as? Number)?.let { Rate("EFFR volume", "$${it} B", d) },
        )
    }.getOrDefault(emptyList())

    /** ECB key rates: the latest level per declared series, with the date it took effect. */
    fun ecbRates(h: History, series: List<Pair<String, String>>): List<Rate> = series.mapNotNull { (_, label) ->
        h.byDate.entries.lastOrNull { label in it.value }?.let { (d, m) -> Rate(label, String.format(Locale.US, "%.2f%%", m.getValue(label)), "since $d") }
    }

    /** Fills {start} and {end} of a year-ago window (one year before [today], a two-week window). */
    fun yearAgoUrl(template: String, today: LocalDate): String =
        template.replace("{start}", today.minusYears(1).minusDays(14).toString()).replace("{end}", today.minusYears(1).plusDays(1).toString())
}
