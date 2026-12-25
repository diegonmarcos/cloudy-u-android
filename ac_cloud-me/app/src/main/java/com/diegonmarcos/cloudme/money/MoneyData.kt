package com.diegonmarcos.cloudme.money

import android.content.Context
import com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot
import com.diegonmarcos.superapp.fleetendpoints.android.FleetEndpointsClient
import com.diegonmarcos.superapp.fleetendpoints.android.FleetHttpInstall
import com.diegonmarcos.superapp.fleetconfig.FleetHttpSeam
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.util.Locale

/** A declared quote or FX source: a fleet [service] (its address comes from Cloud Account's published endpoints) or a public [url]. */
data class MarketSource(val service: String, val path: String, val url: String, val label: String)

data class Period(val id: String, val label: String, val days: Int?)

/** data/web/trackers/money-decl.json: everything the page declares rather than computes. */
data class MoneyDecl(
    val periods: List<Period>, val defaultPeriod: String, val rules: SpendRules, val budgetsSample: Boolean, val subtitles: Map<String, String>,
    val base: String, val riskFreePct: Double, val market: String, val bandPt: Double, val sleeves: List<Sleeve>,
    val benchmarkLabel: String, val benchmark: List<Pair<String, Double>>, val loserPct: Double, val topN: Int, val topLimitPct: Double,
    val scenarios: List<Scenario>, val ttlHours: Long, val quotes: List<MarketSource>, val fx: List<MarketSource>,
) {
    companion object {
        const val ASSET = "trackers/money-decl.json"

        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
        private fun JSONArray.strings(): Set<String> = (0 until length()).map { getString(it) }.toSet()
        private fun map(o: JSONObject): Map<String, String> = o.keys().asSequence().associateWith { o.getString(it) }
        private fun sources(a: JSONArray) = a.objects().map { MarketSource(it.optString("service"), it.optString("path"), it.optString("url"), it.getString("label")) }

        fun parse(json: String): MoneyDecl {
            val o = JSONObject(json)
            val p = o.getJSONObject("portfolio")
            val budgets = o.getJSONObject("budgets")
            val per = budgets.getJSONObject("per_month")
            val fixed = o.getJSONObject("fixed")
            val rec = o.getJSONObject("recurring")
            val bench = p.getJSONObject("benchmark")
            return MoneyDecl(
                periods = o.getJSONArray("periods").objects().map { Period(it.getString("id"), it.getString("label"), if (it.has("days")) it.getInt("days") else null) },
                defaultPeriod = o.getString("default_period"),
                rules = SpendRules(
                    if (o.isNull("income_per_month")) null else o.getDouble("income_per_month"),
                    per.keys().asSequence().associateWith { per.getDouble(it) },
                    fixed.getJSONArray("categories").strings(), fixed.getJSONArray("merchants").strings(),
                    o.getDouble("unusual_factor"), rec.getInt("min_months"), rec.getDouble("tolerance_pct"),
                ),
                budgetsSample = budgets.getBoolean("sample"),
                subtitles = map(o.getJSONObject("subtitles")),
                base = p.getString("base"), riskFreePct = p.getDouble("risk_free_pct"), market = p.getString("market_symbol"), bandPt = p.getDouble("rebalance_band_pt"),
                sleeves = p.getJSONArray("sleeves").objects().map { Sleeve(it.getString("id"), it.getString("label"), it.getDouble("target"), it.getString("class") == "bond", it.getString("color")) },
                benchmarkLabel = bench.getString("label"),
                benchmark = bench.getJSONArray("components").objects().map { it.getString("symbol") to it.getDouble("weight") },
                loserPct = p.getDouble("loser_pct"), topN = p.getJSONObject("concentration").getInt("top"), topLimitPct = p.getJSONObject("concentration").getDouble("limit_pct"),
                scenarios = p.getJSONArray("stress").objects().map {
                    Scenario(it.getString("label"), it.optDouble("equity_pct", 0.0), it.optDouble("bond_pct", 0.0), it.optDouble("rate_bp", 0.0), it.optDouble("spread_bp", 0.0), it.optDouble("fx_pct", 0.0))
                },
                ttlHours = p.getLong("quote_ttl_hours"), quotes = sources(p.getJSONArray("quotes")), fx = sources(p.getJSONArray("fx")),
            )
        }
    }
}

/** RFC 4180 enough for a bank or broker export: quoted cells, doubled quotes, comma or semicolon. */
object Csv {
    fun rows(text: String): List<Map<String, String>> {
        val body = text.removePrefix("\uFEFF")
        val head = body.lineSequence().firstOrNull() ?: return emptyList()
        val sep = if (head.count { it == ';' } > head.count { it == ',' }) ';' else ','
        val lines = ArrayList<List<String>>()
        var cells = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < body.length) {
            val c = body[i]
            when {
                quoted && c == '"' && body.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == sep -> { cells.add(cell.toString().trim()); cell.clear() }
                !quoted && c == '\n' -> { cells.add(cell.toString().trim()); cell.clear(); lines.add(cells); cells = ArrayList() }
                c != '\r' -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || cells.isNotEmpty()) { cells.add(cell.toString().trim()); lines.add(cells) }
        val keys = lines.firstOrNull()?.map { it.lowercase(Locale.ROOT) } ?: return emptyList()
        return lines.drop(1).filter { l -> l.any { it.isNotEmpty() } }.map { l -> keys.indices.associate { keys[it] to l.getOrElse(it) { "" } } }
    }

    private fun cell(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' || it == ';' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    const val STATEMENT_HEADER = "date,merchant,category,amount,method"

    fun statement(rows: List<Tx>): String = buildString {
        appendLine(STATEMENT_HEADER)
        rows.forEach { appendLine(listOf(it.date.toString(), it.merchant, it.category, String.format(Locale.ROOT, "%.2f", it.amount), it.method).joinToString(",") { c -> cell(c) }) }
    }

    /** (payments, lines refused): a payment needs a yyyy-mm-dd date, a merchant and an amount above zero. */
    fun payments(text: String): Pair<List<Tx>, Int> {
        val all = rows(text)
        val ok = all.mapNotNull { r ->
            val date = runCatching { LocalDate.parse(r["date"].orEmpty()) }.getOrNull() ?: return@mapNotNull null
            val amount = r["amount"]?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            val merchant = r["merchant"].orEmpty().ifBlank { return@mapNotNull null }
            Tx(date, merchant, r["category"].orEmpty().ifBlank { "Uncategorised" }, amount, r["method"].orEmpty())
        }
        return ok to all.size - ok.size
    }

    /** A statement import replaces the months it holds, so importing the same file twice changes nothing. */
    fun merge(have: List<Tx>, new: List<Tx>): List<Tx> {
        val months = new.map { it.date.withDayOfMonth(1) }.toSet()
        return (have.filter { it.date.withDayOfMonth(1) !in months } + new).sortedBy { it.date }
    }

    /**
     * (positions, lines refused). Needs ticker, quantity, cost (unit) and sleeve (a declared one); every other column is optional.
     * ticker / quantity / cost are the names of Capital Stack FinTerminal's Holding.
     */
    fun positions(text: String, sleeves: List<Sleeve>): Pair<List<Position>, Int> {
        val all = rows(text)
        val ok = all.mapNotNull { r ->
            val ticker = r["ticker"].orEmpty().uppercase(Locale.ROOT).ifBlank { return@mapNotNull null }
            val q = r["quantity"]?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            val cost = r["cost"]?.toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() } ?: return@mapNotNull null
            val want = r["sleeve"].orEmpty()
            val sleeve = sleeves.firstOrNull { it.id.equals(want, true) || it.label.equals(want, true) } ?: return@mapNotNull null
            fun num(k: String) = r[k]?.toDoubleOrNull()?.takeIf { it.isFinite() }
            fun day(k: String) = r[k]?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            Position(
                ticker, q, cost, sleeve.id, r["name"].orEmpty(), r["currency"].orEmpty().uppercase(Locale.ROOT).ifBlank { "USD" },
                num("price"), num("yield_pct"), num("duration"), num("ytm"), num("fee_pct"), day("maturity"), r["rating"].orEmpty(),
                r["country"].orEmpty(), r["sector"].orEmpty(), num("pe"), r["region"].orEmpty(), r["style"].orEmpty(), day("next_income"), r["per_year"]?.toIntOrNull() ?: 0,
            )
        }
        return ok to all.size - ok.size
    }
}

/** What the page reads and keeps on the phone: the imported statement and positions, and the market answers cached by day. */
object MoneyStore {
    private const val MOCK = "trackers/money-mock.json"

    private fun dir(ctx: Context) = File(ctx.filesDir, "money").apply { mkdirs() }
    private fun statementFile(ctx: Context) = File(dir(ctx), "statement.csv")
    private fun positionsFile(ctx: Context) = File(dir(ctx), "positions.csv")

    fun sample(ctx: Context): Sample = Sample.parse(ctx.assets.open(Sample.ASSET).bufferedReader().use { it.readText() })

    fun decl(ctx: Context): MoneyDecl = MoneyDecl.parse(ctx.assets.open(MoneyDecl.ASSET).bufferedReader().use { it.readText() })

    /** The imported statement, else the declared SAMPLE expenditure (second = true). */
    fun payments(ctx: Context): Pair<List<Tx>, Boolean> {
        val f = statementFile(ctx)
        if (f.isFile) {
            val rows = Csv.payments(f.readText()).first
            if (rows.isNotEmpty()) return rows to false
        }
        val a = JSONObject(ctx.assets.open(MOCK).bufferedReader().use { it.readText() }).getJSONArray("rows")
        val declared = sample(ctx)
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            Tx(LocalDate.parse(it.getString("date")), it.getString("merchant"), it.getString("category"), it.getDouble("amount"), it.optString("method")).let(declared::method)
        } to true
    }

    /** Imports a statement; answers what happened in words. The sample rows are never merged into real ones. */
    fun importStatement(ctx: Context, text: String): String {
        val (new, refused) = Csv.payments(text)
        if (new.isEmpty()) return "Nothing imported: the file needs the columns ${Csv.STATEMENT_HEADER} (method optional)."
        val (have, sample) = payments(ctx)
        statementFile(ctx).writeText(Csv.statement(Csv.merge(if (sample) emptyList() else have, new)))
        return "Imported ${new.size} payments" + if (refused > 0) ", $refused lines refused" else ""
    }

    fun positions(ctx: Context, decl: MoneyDecl): List<Position> =
        positionsFile(ctx).takeIf { it.isFile }?.let { Csv.positions(it.readText(), decl.sleeves).first }.orEmpty()

    fun importPositions(ctx: Context, decl: MoneyDecl, text: String): String {
        val (ok, refused) = Csv.positions(text, decl.sleeves)
        if (ok.isEmpty()) return "Nothing imported: the file needs ticker, quantity, cost, sleeve (${decl.sleeves.joinToString(" | ") { it.id }})."
        positionsFile(ctx).writeText(text)
        return "Imported ${ok.size} positions" + if (refused > 0) ", $refused lines refused" else ""
    }

    fun removePositions(ctx: Context) { positionsFile(ctx).delete() }

    // ── market data ─────────────────────────────────────────────────────────────────────────────

    /** One GET of a source; null when it did not answer. A test hands in its own. */
    @Volatile var fetch: (Context, MarketSource, Map<String, String>) -> String? = ::get

    private fun get(ctx: Context, s: MarketSource, args: Map<String, String>): String? {
        fun fill(t: String) = args.entries.fold(t) { acc, (k, v) -> acc.replace("{$k}", URLEncoder.encode(v, "UTF-8")) }
        return runCatching {
            if (s.service.isEmpty()) plain(fill(s.url)) else fleet(ctx, s.service, fill(s.path))
        }.getOrNull()
    }

    /** A fleet service's route: its address is the one Cloud Account publishes, mesh or public by the shared transport. */
    private fun fleet(ctx: Context, service: String, path: String): String? {
        val pulled = FleetEndpointsClient.pull(ctx.applicationContext) as? FleetEndpointsClient.Outcome.Pulled ?: return null
        val svc = pulled.published.entries.firstOrNull { it.service == service } ?: return null
        FleetHttpInstall.install()
        FleetBoot.register(pulled.published.entries, pulled.published.bearer)
        val url = svc.public.ifEmpty { svc.mesh }.trimEnd('/') + path
        val reply = FleetHttpSeam.exchange("GET", url, mapOf("Accept" to "application/json"), null, 8_000, 20_000) ?: return plain(url)
        return if (reply.code in 200..299) reply.body else null
    }

    private fun plain(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 20_000
        return try {
            if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            c.disconnect()
        }
    }

    /** Daily closes of the fleet route (`bars` of t/c) or of Cboe (`data` of date/close), oldest first. */
    fun bars(body: String): List<Point> = runCatching {
        val o = JSONObject(body)
        val a = o.optJSONArray("bars") ?: o.getJSONArray("data")
        (0 until a.length()).mapNotNull { i ->
            val b = a.getJSONObject(i)
            val date = runCatching { LocalDate.parse(b.optString("t").ifEmpty { b.optString("date") }.take(10)) }.getOrNull() ?: return@mapNotNull null
            val close = b.optDouble("c", b.optDouble("close"))
            if (close.isFinite() && close > 0) Point(date, close) else null
        }.sortedBy { it.date }
    }.getOrDefault(emptyList())

    private fun cached(ctx: Context, name: String, ttlHours: Long, sources: List<MarketSource>, args: Map<String, String>, good: (String) -> Boolean): String? {
        val f = File(dir(ctx), name)
        if (f.isFile && System.currentTimeMillis() - f.lastModified() < ttlHours * 3_600_000) return f.readText()
        for (s in sources) {
            val body = fetch(ctx, s, args) ?: continue
            if (good(body)) { f.writeText(body); return body }
        }
        return f.takeIf { it.isFile }?.readText()   // the last good answer, however old: its own dates show how old
    }

    fun history(ctx: Context, decl: MoneyDecl, symbol: String): List<Point> {
        val name = "q-" + symbol.filter { it.isLetterOrDigit() || it == '.' || it == '^' || it == '-' } + ".json"
        return cached(ctx, name, decl.ttlHours, decl.quotes, mapOf("symbol" to symbol)) { bars(it).isNotEmpty() }?.let(::bars).orEmpty()
    }

    /** Units of each currency per one unit of the base currency. */
    fun rates(ctx: Context, decl: MoneyDecl): Map<String, Double> {
        val body = cached(ctx, "fx-${decl.base}.json", decl.ttlHours, decl.fx, mapOf("base" to decl.base)) { runCatching { JSONObject(it).getJSONObject("rates") }.isSuccess }
        val r = body?.let { runCatching { JSONObject(it).getJSONObject("rates") }.getOrNull() } ?: return emptyMap()
        return r.keys().asSequence().associateWith { r.getDouble(it) }
    }
}

/** The portfolio priced: [unpriced] tickers have neither a quote, a manual price nor an FX rate and are left out of every total. */
data class Market(
    val held: List<Held>, val unpriced: List<String>, val histories: Map<String, List<Point>>, val rates: Map<String, Double>, val bench: List<Point>, val marketIndex: List<Point>,
) {
    fun seriesOf(list: List<Held>): List<Point> = Folio.series(list.mapNotNull { h -> histories[h.p.ticker]?.let { (h.p.quantity * h.rate) to it } })

    /** The share of the value that has a price history (what the chart and the risk figures are computed over). */
    val coverage: Double get() = Folio.totalValue(held).let { t -> if (t <= 0) 0.0 else Folio.totalValue(held.filter { histories[it.p.ticker].orEmpty().isNotEmpty() }) / t * 100 }

    companion object {
        /** #2434 the sample portfolio priced from its own closes and FX: nothing is fetched. */
        fun sample(s: Sample, decl: MoneyDecl): Market {
            val bench = Folio.benchmark(decl.benchmark.map { (sym, w) -> w to s.histories[sym].orEmpty() })
            return Market(s.held(decl.base), emptyList(), s.histories, emptyMap(), bench, s.histories[decl.market].orEmpty())
        }

        fun load(ctx: Context, decl: MoneyDecl, positions: List<Position>): Market {
            val rates = if (positions.any { it.currency != decl.base }) MoneyStore.rates(ctx, decl) else emptyMap()
            val histories = positions.filter { it.price == null }.associate { it.ticker to MoneyStore.history(ctx, decl, it.ticker) }.filterValues { it.isNotEmpty() }
            val held = positions.mapNotNull { p ->
                val rate = if (p.currency == decl.base) 1.0 else rates[p.currency]?.takeIf { it > 0 }?.let { 1 / it } ?: return@mapNotNull null
                val s = histories[p.ticker]
                val price = p.price ?: s?.last()?.v ?: return@mapNotNull null
                Held(p, price, if (p.price == null) s?.getOrNull(s.size - 2)?.v else null, rate)
            }
            val bench = Folio.benchmark(decl.benchmark.map { (sym, w) -> w to MoneyStore.history(ctx, decl, sym) })
            val index = MoneyStore.history(ctx, decl, decl.market)
            return Market(held, positions.map { it.ticker } - held.map { it.p.ticker }.toSet(), histories, rates, bench, index)
        }
    }
}
