package com.diegonmarcos.cloudme.money

import androidx.compose.runtime.Composable
import com.diegonmarcos.cloudme.parseJson
import com.diegonmarcos.cloudme.str
import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.fleet.platform.fleetFormat
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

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

        private fun sources(a: List<JsonObject>) = a.map { MarketSource(it.str("service"), it.str("path"), it.str("url"), it.str("label")) }

        fun parse(json: String): MoneyDecl {
            val o = parseJson(json) as JsonObject
            val p = o.child("portfolio")
            val budgets = o.child("budgets")
            val per = budgets.child("per_month")
            val fixed = o.child("fixed")
            val rec = o.child("recurring")
            val bench = p.child("benchmark")
            val subtitles = o.child("subtitles")
            return MoneyDecl(
                periods = o.objects("periods").map { Period(it.str("id"), it.str("label"), it.numberOrNull("days")?.toInt()) },
                defaultPeriod = o.str("default_period"),
                rules = SpendRules(
                    if (o["income_per_month"] == null || o["income_per_month"] == JsonNull) null else o.number("income_per_month"),
                    per.keys.associateWith { per.number(it) },
                    fixed.strings("categories"), fixed.strings("merchants"),
                    o.number("unusual_factor"), rec.number("min_months").toInt(), rec.number("tolerance_pct"),
                ),
                budgetsSample = budgets.flag("sample"),
                subtitles = subtitles.keys.associateWith { subtitles.str(it) },
                base = p.str("base"), riskFreePct = p.number("risk_free_pct"), market = p.str("market_symbol"), bandPt = p.number("rebalance_band_pt"),
                sleeves = p.objects("sleeves").map { Sleeve(it.str("id"), it.str("label"), it.number("target"), it.str("class") == "bond", it.str("color")) },
                benchmarkLabel = bench.str("label"),
                benchmark = bench.objects("components").map { it.str("symbol") to it.number("weight") },
                loserPct = p.number("loser_pct"), topN = p.child("concentration").number("top").toInt(), topLimitPct = p.child("concentration").number("limit_pct"),
                scenarios = p.objects("stress").map {
                    Scenario(it.str("label"), it.numberOrNull("equity_pct") ?: 0.0, it.numberOrNull("bond_pct") ?: 0.0, it.numberOrNull("rate_bp") ?: 0.0, it.numberOrNull("spread_bp") ?: 0.0, it.numberOrNull("fx_pct") ?: 0.0)
                },
                ttlHours = p.number("quote_ttl_hours").toLong(), quotes = sources(p.objects("quotes")), fx = sources(p.objects("fx")),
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
        val keys = lines.firstOrNull()?.map { it.lowercase() } ?: return emptyList()
        return lines.drop(1).filter { l -> l.any { it.isNotEmpty() } }.map { l -> keys.indices.associate { keys[it] to l.getOrElse(it) { "" } } }
    }

    private fun cell(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' || it == ';' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    const val STATEMENT_HEADER = "date,merchant,category,amount,method"

    fun statement(rows: List<Tx>): String = buildString {
        appendLine(STATEMENT_HEADER)
        rows.forEach { appendLine(listOf(it.date.toString(), it.merchant, it.category, "%.2f".fleetFormat(it.amount), it.method).joinToString(",") { c -> cell(c) }) }
    }

    /** (payments, lines refused): a payment needs a yyyy-mm-dd date, a merchant and an amount above zero. */
    fun payments(text: String): Pair<List<Tx>, Int> {
        val all = rows(text)
        val ok = all.mapNotNull { r ->
            val date = runCatching { FleetDate.parse(r["date"].orEmpty()) }.getOrNull() ?: return@mapNotNull null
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
            val ticker = r["ticker"].orEmpty().uppercase().ifBlank { return@mapNotNull null }
            val q = r["quantity"]?.toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return@mapNotNull null
            val cost = r["cost"]?.toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() } ?: return@mapNotNull null
            val want = r["sleeve"].orEmpty()
            val sleeve = sleeves.firstOrNull { it.id.equals(want, true) || it.label.equals(want, true) } ?: return@mapNotNull null
            fun num(k: String) = r[k]?.toDoubleOrNull()?.takeIf { it.isFinite() }
            fun day(k: String) = r[k]?.let { runCatching { FleetDate.parse(it) }.getOrNull() }
            Position(
                ticker, q, cost, sleeve.id, r["name"].orEmpty(), r["currency"].orEmpty().uppercase().ifBlank { "USD" },
                num("price"), num("yield_pct"), num("duration"), num("ytm"), num("fee_pct"), day("maturity"), r["rating"].orEmpty(),
                r["country"].orEmpty(), r["sector"].orEmpty(), num("pe"), r["region"].orEmpty(), r["style"].orEmpty(), day("next_income"), r["per_year"]?.toIntOrNull() ?: 0,
            )
        }
        return ok to all.size - ok.size
    }
}

/**
 * What the page asks of its host: the three declared documents, the phone's files (on the web: this browser's storage), one market
 * request, today in the reader's zone and the file picker.
 */
interface MoneyHost {
    /** A declared document by its asset path (trackers/...). */
    fun asset(name: String): String
    /** A stored file of the page; null when there is none. */
    fun read(name: String): String?
    fun write(name: String, text: String)
    fun remove(name: String)
    /** How long ago the file was written; null when there is none. */
    fun ageMs(name: String): Long?
    /** One GET of a source; null when it did not answer. */
    suspend fun fetch(source: MarketSource, args: Map<String, String>): String?
    fun today(): FleetDate
    /** Answers a function that asks for a text file; [onDone] gets its text, or why it could not be read. */
    @Composable fun openFile(onDone: (Result<String>) -> Unit): () -> Unit
    /** Answers a function that saves [content] under a proposed name. */
    @Composable fun saveFile(content: () -> String, onDone: (Result<Unit>) -> Unit): (name: String) -> Unit
}

/** What the page reads and keeps: the imported statement and positions, and the market answers cached by day. */
class MoneyBook(val host: MoneyHost) {
    companion object {
        const val MOCK = "trackers/money-mock.json"
        private const val STATEMENT = "statement.csv"
        private const val POSITIONS = "positions.csv"
    }

    fun sample(): Sample = Sample.parse(host.asset(Sample.ASSET))

    fun decl(): MoneyDecl = MoneyDecl.parse(host.asset(MoneyDecl.ASSET))

    /** The imported statement, else the declared SAMPLE expenditure (second = true). */
    fun payments(): Pair<List<Tx>, Boolean> {
        host.read(STATEMENT)?.let {
            val rows = Csv.payments(it).first
            if (rows.isNotEmpty()) return rows to false
        }
        val declared = sample()
        return (parseJson(host.asset(MOCK)) as JsonObject).objects("rows").map {
            Tx(FleetDate.parse(it.str("date")), it.str("merchant"), it.str("category"), it.number("amount"), it.str("method")).let(declared::method)
        } to true
    }

    /** Imports a statement; answers what happened in words. The sample rows are never merged into real ones. */
    fun importStatement(text: String): String {
        val (new, refused) = Csv.payments(text)
        if (new.isEmpty()) return "Nothing imported: the file needs the columns ${Csv.STATEMENT_HEADER} (method optional)."
        val (have, sample) = payments()
        host.write(STATEMENT, Csv.statement(Csv.merge(if (sample) emptyList() else have, new)))
        return "Imported ${new.size} payments" + if (refused > 0) ", $refused lines refused" else ""
    }

    fun positions(decl: MoneyDecl): List<Position> = host.read(POSITIONS)?.let { Csv.positions(it, decl.sleeves).first }.orEmpty()

    fun importPositions(decl: MoneyDecl, text: String): String {
        val (ok, refused) = Csv.positions(text, decl.sleeves)
        if (ok.isEmpty()) return "Nothing imported: the file needs ticker, quantity, cost, sleeve (${decl.sleeves.joinToString(" | ") { it.id }})."
        host.write(POSITIONS, text)
        return "Imported ${ok.size} positions" + if (refused > 0) ", $refused lines refused" else ""
    }

    fun removePositions() { host.remove(POSITIONS) }

    // ── market data ─────────────────────────────────────────────────────────────────────────────

    /** Daily closes of the fleet route (`bars` of t/c) or of Cboe (`data` of date/close), oldest first. */
    fun bars(body: String): List<Point> = runCatching {
        val o = parseJson(body) as JsonObject
        val a = o["bars"] as? JsonArray ?: o.array("data")
        a.mapNotNull { e ->
            val b = e as JsonObject
            val date = runCatching { FleetDate.parse(b.str("t").ifEmpty { b.str("date") }.take(10)) }.getOrNull() ?: return@mapNotNull null
            val close = b.str("c").toDoubleOrNull() ?: b.str("close").toDoubleOrNull() ?: return@mapNotNull null
            if (close.isFinite() && close > 0) Point(date, close) else null
        }.sortedBy { it.date }
    }.getOrDefault(emptyList())

    private suspend fun cached(name: String, ttlHours: Long, sources: List<MarketSource>, args: Map<String, String>, good: (String) -> Boolean): String? {
        val age = host.ageMs(name)
        if (age != null && age < ttlHours * 3_600_000) return host.read(name)
        for (s in sources) {
            val body = host.fetch(s, args) ?: continue
            if (good(body)) { host.write(name, body); return body }
        }
        return host.read(name)   // the last good answer, however old: its own dates show how old
    }

    suspend fun history(decl: MoneyDecl, symbol: String): List<Point> {
        val name = "q-" + symbol.filter { it.isLetterOrDigit() || it == '.' || it == '^' || it == '-' } + ".json"
        return cached(name, decl.ttlHours, decl.quotes, mapOf("symbol" to symbol)) { bars(it).isNotEmpty() }?.let(::bars).orEmpty()
    }

    private fun rateTable(body: String): Map<String, Double> {
        val r = (parseJson(body) as JsonObject).child("rates")
        return r.keys.associateWith { r.number(it) }
    }

    /** Units of each currency per one unit of the base currency. */
    suspend fun rates(decl: MoneyDecl): Map<String, Double> {
        val body = cached("fx-${decl.base}.json", decl.ttlHours, decl.fx, mapOf("base" to decl.base)) { runCatching { rateTable(it) }.isSuccess }
        return body?.let { runCatching { rateTable(it) }.getOrNull() }.orEmpty()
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

        suspend fun load(book: MoneyBook, decl: MoneyDecl, positions: List<Position>): Market {
            val rates = if (positions.any { it.currency != decl.base }) book.rates(decl) else emptyMap()
            val histories = positions.filter { it.price == null }.associate { it.ticker to book.history(decl, it.ticker) }.filterValues { it.isNotEmpty() }
            val held = positions.mapNotNull { p ->
                val rate = if (p.currency == decl.base) 1.0 else rates[p.currency]?.takeIf { it > 0 }?.let { 1 / it } ?: return@mapNotNull null
                val s = histories[p.ticker]
                val price = p.price ?: s?.last()?.v ?: return@mapNotNull null
                Held(p, price, if (p.price == null) s?.getOrNull(s.size - 2)?.v else null, rate)
            }
            val bench = Folio.benchmark(decl.benchmark.map { (sym, w) -> w to book.history(decl, sym) })
            val index = book.history(decl, decl.market)
            return Market(held, positions.map { it.ticker } - held.map { it.p.ticker }.toSet(), histories, rates, bench, index)
        }
    }
}
