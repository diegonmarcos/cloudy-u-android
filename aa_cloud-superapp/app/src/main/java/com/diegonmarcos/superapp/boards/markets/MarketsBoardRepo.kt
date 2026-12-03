package com.diegonmarcos.superapp.boards.markets

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate

/**
 * #2033 (point 6) the I/O of Notify > Boards > Markets: every declared endpoint, fetched when the board is open and its
 * cached answer is older than the declared `refresh_minutes` (the year-ago curve window once a day), kept in one
 * SharedPreferences file so a reopen or a restart draws the last answer with its age. A failed request keeps the last
 * good answer and records why; a source that never answered shows only its reason. Nothing is invented.
 */
class MarketsBoardRepo(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** A source's last good body, when it was fetched, and its last error. */
    data class Cached(val body: String?, val fetchedMs: Long, val error: String?, val errorMs: Long)

    data class CurveData(val curve: MarketsFull.Curve, val history: MarketsFull.History, val fetchedMs: Long, val error: String?, val errorMs: Long)
    data class PolicyData(val policy: MarketsFull.Policy, val rates: List<MarketsFull.Rate>, val fetchedMs: Long, val error: String?, val errorMs: Long)
    /** #2046 the sector rows with the time of their answer and its last error. */
    data class SectorData(val rows: List<MarketsFull.Sector>, val fetchedMs: Long, val error: String?)

    data class Data(
        val quotes: Map<String, MarketsFull.Quote>,
        val curves: List<CurveData>,
        val policies: List<PolicyData>,
        /** #2046 the intraday closes of each symbol (the sparklines), from the same cached answer as its quote. */
        val series: Map<String, List<Double>> = emptyMap(),
        val sectors: SectorData? = null,
    )

    fun cached(key: String): Cached = Cached(
        prefs.getString("$key.body", null), prefs.getLong("$key.ms", 0L),
        prefs.getString("$key.err", null), prefs.getLong("$key.err_ms", 0L))

    private fun get(key: String, url: String, maxAgeMs: Long, nowMs: Long, fetch: Boolean, valid: (String) -> Boolean): Cached {
        val c = cached(key)
        if (!fetch || (c.body != null && nowMs - c.fetchedMs in 0 until maxAgeMs)) return c
        val (body, err) = http(url)
        return if (body != null && valid(body)) {
            prefs.edit().putString("$key.body", body).putLong("$key.ms", nowMs).commit()
            c.copy(body = body, fetchedMs = nowMs)
        } else {
            val why = err ?: "the answer does not parse"
            prefs.edit().putString("$key.err", why).putLong("$key.err_ms", nowMs).commit()
            c.copy(error = why, errorMs = nowMs)
        }
    }

    /**
     * #2046 the batched quote fetch: the declared symbols in chunks of at most [MarketsFull.Decl.batchMax], one request per
     * chunk, only for a chunk with a symbol older than [maxAgeMs]. Each symbol's part of the answer is cached under its own
     * key (the same key the one-symbol path uses), so a symbol the answer lacks keeps its last good quote and records why.
     */
    private fun fetchBatches(decl: MarketsFull.Decl, symbols: List<String>, maxAgeMs: Long, nowMs: Long) {
        for (chunk in symbols.chunked(decl.batchMax)) {
            val stale = chunk.any { s -> val c = cached("q:$s"); c.body == null || nowMs - c.fetchedMs !in 0 until maxAgeMs }
            if (!stale) continue
            val url = decl.batchEndpoint.replace("{symbols}", chunk.joinToString(",") { URLEncoder.encode(it, "UTF-8") })
            val (body, err) = http(url)
            val parts = MarketsFull.parseSpark(body)
            val e = prefs.edit()
            for (s in chunk) {
                val b = parts[s]
                if (b != null && MarketsFull.parseQuote(s, b).price != null) e.putString("q:$s.body", b).putLong("q:$s.ms", nowMs)
                else e.putString("q:$s.err", err ?: "the batch answer carries no quote for $s").putLong("q:$s.err_ms", nowMs)
            }
            e.commit()
        }
    }

    /** Everything the board draws. [fetch] false = cache only (a test, or the screen is off). */
    fun load(decl: MarketsFull.Decl, nowMs: Long = System.currentTimeMillis(), fetch: Boolean = true): Data {
        val maxAge = decl.refreshMinutes * 60_000L
        val quotes = LinkedHashMap<String, MarketsFull.Quote>()
        val series = LinkedHashMap<String, List<Double>>()
        val batched = decl.batchEndpoint.isNotBlank()
        if (batched && fetch) fetchBatches(decl, decl.instruments.map { it.symbol }.distinct(), maxAge, nowMs)
        for (i in decl.instruments) {
            val url = decl.quoteEndpoint.replace("{symbol}", URLEncoder.encode(i.symbol, "UTF-8"))
            val c = get("q:${i.symbol}", url, maxAge, nowMs, fetch && !batched) { MarketsFull.parseQuote(i.symbol, it).price != null }
            val q = MarketsFull.parseQuote(i.symbol, c.body)
            val err = c.error?.takeIf { c.errorMs >= c.fetchedMs } ?: if (c.body == null) NOT_FETCHED else null
            quotes[i.symbol] = q.copy(fetchedMs = c.fetchedMs, error = err)
            series[i.symbol] = MarketsFull.series(c.body)
        }
        val sectors = decl.layout?.takeIf { it.sectorsEndpoint.isNotBlank() && it.sectors.isNotEmpty() }?.let { l ->
            val url = l.sectorsEndpoint.replace("{symbols}", l.sectors.joinToString(",") { URLEncoder.encode(it.symbol, "UTF-8") })
            val c = get("sectors", url, maxAge, nowMs, fetch) { MarketsFull.parseSpark(it).isNotEmpty() }
            SectorData(MarketsFull.sectors(l.sectors, c.body), c.fetchedMs,
                c.error?.takeIf { c.errorMs >= c.fetchedMs } ?: if (c.body == null) NOT_FETCHED else null)
        }
        val today = LocalDate.now()
        val curves = decl.curves.map { cv ->
            val parse: (String?) -> MarketsFull.History = { b ->
                if (cv.format == "fed_h15_csv") MarketsFull.parseFedH15(b, cv.tenors) else MarketsFull.parseEcbCsv(b, cv.tenors)
            }
            val c = get("c:${cv.id}", cv.endpoint, maxAge, nowMs, fetch) { parse(it).latest != null }
            var h = parse(c.body)
            var err = c.error?.takeIf { c.errorMs >= c.fetchedMs }
            if (cv.endpointYearAgo.isNotBlank()) {
                val y = get("cy:${cv.id}", MarketsFull.yearAgoUrl(cv.endpointYearAgo, today), DAY_MS, nowMs, fetch) { parse(it).latest != null }
                h = h.merge(parse(y.body))
                if (err == null) err = y.error?.takeIf { y.errorMs >= y.fetchedMs }?.let { "year-ago window: $it" }
            }
            CurveData(cv, h, c.fetchedMs, err, c.errorMs)
        }
        val policies = decl.policies.map { p ->
            val rates: (String?) -> List<MarketsFull.Rate> = { b ->
                if (p.format == "nyfed_effr") MarketsFull.parseNyFedEffr(b) else MarketsFull.ecbRates(MarketsFull.parseEcbCsv(b, p.series), p.series)
            }
            val c = get("p:${p.id}", p.endpoint, maxAge, nowMs, fetch) { rates(it).isNotEmpty() }
            PolicyData(p, rates(c.body), c.fetchedMs, c.error?.takeIf { c.errorMs >= c.fetchedMs }, c.errorMs)
        }
        return Data(quotes, curves, policies, series, sectors)
    }

    companion object {
        const val PREFS = "markets_board_cache"
        const val NOT_FETCHED = "not fetched yet"
        private const val DAY_MS = 24 * 60 * 60_000L
        /** The same identifying User-Agent the Markets badge sends. */
        private const val UA = "Diego-SuperApp/1.0 (+https://diegonmarcos.com)"

        /** One GET: the body on a 200, else the reason (HTTP code or the exception's class). */
        fun http(url: String): Pair<String?, String?> = runCatching {
            val c = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"; connectTimeout = 12_000; readTimeout = 20_000
                setRequestProperty("User-Agent", UA)
            }
            try {
                val code = c.responseCode
                if (code == 200) c.inputStream.bufferedReader().use { it.readText() } to null
                else null to "HTTP $code from ${URL(url).host}"
            } finally { c.disconnect() }
        }.getOrElse { null to "could not reach ${runCatching { URL(url).host }.getOrDefault(url)}: ${it.javaClass.simpleName}" }
    }
}
