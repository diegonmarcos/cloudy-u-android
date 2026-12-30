package com.diegonmarcos.cloudcalc

import android.content.SharedPreferences
import com.diegonmarcos.cloudcalc.engine.CalcApi
import com.diegonmarcos.fleet.platform.FleetBig
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale

/** [ExchangeLocale] as this phone writes numbers: java's symbols and NumberFormat for [locale], times in [zone]. */
class JavaExchangeLocale(private val locale: Locale, private val zone: ZoneId = ZoneId.systemDefault()) : ExchangeLocale {
    private val symbols = DecimalFormatSymbols.getInstance(locale)
    override val decimal: Char = symbols.decimalSeparator
    override val group: Char = symbols.groupingSeparator
    override fun number(plain: String, decimals: Int): String =
        NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = decimals; maximumFractionDigits = decimals }.format(BigDecimal(plain))
    override fun stamp(ms: Long): String = Exchange.stamp(ms, zone, locale)
}

private fun BigDecimal.fleet(): FleetBig = FleetBig.of(toString())
private fun FleetBig.java(): BigDecimal = BigDecimal(toString())

/**
 * #1945 Finance > Exchange on the phone: [ExchangeCore] (shared with the web page) under java's types, plus the two stores
 * (the rate table with its timestamp, the user's picks) and the engine reads.
 * The app opens no URL itself (C6): the engine downloads the declared mid-market feed, [Rates] reads its table through the engine.
 */
object Exchange {
    /** The app's existing declared store (fleet-config "cloud_calc"); every Exchange key is prefixed so it never meets History's. */
    const val PREFS = "cloud_calc"

    typealias Spec = ExchangeCore.Spec
    typealias State = ExchangeCore.State
    typealias Snap = ExchangeCore.Snap
    typealias Table = ExchangeCore.Table

    fun spec(mode: Declarations.Mode): Spec = ExchangeCore.spec(mode)
    fun defaults(mode: Declarations.Mode): State = ExchangeCore.defaults(mode)
    fun setSource(s: State, code: String): State = ExchangeCore.setSource(s, code)
    fun setTarget(s: State, index: Int, code: String): State = ExchangeCore.setTarget(s, index, code)
    fun addTarget(s: State, code: String, max: Int): State = ExchangeCore.addTarget(s, code, max)
    fun removeTarget(s: State, code: String): State = ExchangeCore.removeTarget(s, code)
    fun typed(s: State, index: Int, canonicalAmount: String): State = ExchangeCore.typed(s, index, canonicalAmount)
    fun activate(s: State, perBase: Map<String, Double>, index: Int): State = ExchangeCore.activate(s, perBase, index)
    fun values(s: State, perBase: Map<String, Double>, typed: BigDecimal?): List<BigDecimal?> = ExchangeCore.values(s, perBase, typed?.fleet()).map { it?.java() }
    fun rate(perBase: Map<String, Double>, from: String, to: String): Double? = ExchangeCore.rate(perBase, from, to)
    fun convertExact(amount: BigDecimal, perBase: Map<String, Double>, from: String, to: String): BigDecimal? = ExchangeCore.convertExact(amount.fleet(), perBase, from, to)?.java()
    fun convert(amount: Double, perBase: Map<String, Double>, from: String, to: String): Double? = ExchangeCore.convert(amount, perBase, from, to)

    /** An amount with [decimals] decimals in [locale]'s grouping and decimal separator. */
    fun amountText(x: Double, locale: Locale, decimals: Int = 2): String =
        if (!x.isFinite()) "—" else NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = decimals; maximumFractionDigits = decimals }.format(x)
    /** A value in [locale] with [decimals] decimals, half-up. */
    fun amountText(x: BigDecimal?, locale: Locale, decimals: Int = 2): String = ExchangeCore.amountText(x?.fleet(), JavaExchangeLocale(locale), decimals)
    fun rateText(x: Double, locale: Locale, significant: Int = 4): String = ExchangeCore.rateText(x, JavaExchangeLocale(locale), significant)
    fun rateLine(from: String, to: String, rate: Double?, locale: Locale, significant: Int = 4): String = ExchangeCore.rateLine(from, to, rate, JavaExchangeLocale(locale), significant)
    fun parseAmount(text: String, locale: Locale): Double? = ExchangeCore.parseAmount(text, JavaExchangeLocale(locale))
    fun parseDecimal(text: String, locale: Locale): BigDecimal? = ExchangeCore.parseDecimal(text, JavaExchangeLocale(locale))?.java()
    fun sanitizeTyped(v: String, locale: Locale, decimals: Int): String = ExchangeCore.sanitizeTyped(v, JavaExchangeLocale(locale), decimals)
    fun grouped(raw: String, locale: Locale): String = ExchangeCore.grouped(raw, JavaExchangeLocale(locale))
    fun groupedOffset(raw: String, locale: Locale, offset: Int): Int = ExchangeCore.groupedOffset(raw, JavaExchangeLocale(locale), offset)
    fun rawOffset(raw: String, locale: Locale, offset: Int): Int = ExchangeCore.rawOffset(raw, JavaExchangeLocale(locale), offset)
    fun canonical(x: BigDecimal): String = ExchangeCore.canonical(x.fleet())
    fun canonical(x: Double): String = ExchangeCore.canonical(x)
    fun editText(canonical: String, locale: Locale): String = ExchangeCore.editText(canonical, JavaExchangeLocale(locale))

    /** "26 Nov 2026, 21:08". */
    fun stamp(ms: Long, zone: ZoneId, locale: Locale): String =
        DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", locale).withZone(zone).format(Instant.ofEpochMilli(ms))

    /** Whether [code] is an ISO 4217 currency. */
    fun isCurrency(code: String): Boolean = runCatching { Currency.getInstance(code.uppercase()) }.isSuccess
    fun flag(code: String): String = ExchangeCore.flag(code, isCurrency(code))
    fun filter(codes: List<String>, titles: Map<String, String>, query: String): List<String> = ExchangeCore.filter(codes, titles, query)

    // ── stores ────────────────────────────────────────────────────────────────────────────────

    /** The rate table kept on the device with its timestamp, for offline use. [prefs] null = nothing is kept (previews). */
    class RateCache(private val prefs: SharedPreferences?) {
        fun load(): Snap? = runCatching {
            val o = JSONObject(prefs?.getString("exchange_rates", null) ?: return null)
            val r = o.getJSONObject("rates")
            Snap(r.keys().asSequence().associateWith { r.getDouble(it) }, o.getLong("t"))
        }.getOrNull()

        fun save(s: Snap) {
            val r = JSONObject(); s.perBase.forEach { (k, v) -> r.put(k, v) }
            prefs?.edit()?.putString("exchange_rates", JSONObject().put("t", s.updatedMs).put("rates", r).toString())?.apply()
        }
    }

    /** The user's picks, kept across launches. */
    class Store(private val prefs: SharedPreferences?) {
        fun load(defaults: State): State {
            val p = prefs ?: return defaults
            val targets = runCatching { JSONArray(p.getString("exchange_targets", null)).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrNull()
            val t = targets ?: defaults.targets
            val active = p.getInt("exchange_active", 0).takeIf { it in 0..t.size } ?: 0
            return State(p.getString("exchange_source", null) ?: defaults.source, p.getString("exchange_amount", null) ?: defaults.amount, t, active)
        }

        fun save(s: State) {
            prefs?.edit()?.putString("exchange_source", s.source)?.putString("exchange_amount", s.amount)?.putString("exchange_targets", JSONArray(s.targets).toString())?.putInt("exchange_active", s.active)?.apply()
        }
    }

    // ── rates ─────────────────────────────────────────────────────────────────────────────────

    /**
     * Reads the base table through the engine for the codes on screen, merged over the device cache, and keeps the merge with its
     * timestamp. The timestamp is the refresh's own time when one just succeeded, else the newer of the cache's and the engine's
     * rate date: a stale number is never shown as fresh.
     */
    class Rates(
        private val api: CalcApi, private val cache: RateCache, private val base: String, private val options: String,
        private val now: () -> Long = System::currentTimeMillis,
    ) {
        /** [fetched] is a fetchRates answer when a refresh was just attempted, null when none was. */
        fun read(codes: Collection<String>, fetched: String? = null): Table {
            val ok = fetched?.let { runCatching { JSONObject(it).optBoolean("ok") }.getOrDefault(false) }
            val cached = cache.load()
            val fresh = engineTable(codes)
            val merged = cached?.perBase.orEmpty() + fresh
            val engineMs = Fx.time(runCatching { api.ratesInfo() }.getOrDefault("{}")) * 1000
            val updated = if (ok == true && fresh.isNotEmpty()) now() else maxOf(cached?.updatedMs ?: 0L, if (fresh.isNotEmpty()) engineMs else 0L)
            if (merged.isNotEmpty() && (cached == null || merged != cached.perBase || updated != cached.updatedMs)) cache.save(Snap(merged, updated))
            return Table(merged, updated, offline = ok == false || (fresh.isEmpty() && codes.any { it != base }))
        }

        /** Refresh when due (stale, not tried this hour), or at once when [force]; then read. */
        fun refresh(codes: Collection<String>, force: Boolean): Table {
            val t = now()
            val fetched = if (force) Fx.refresh(api, t) else Fx.refreshIfStale(api, t)
            return read(codes, fetched)
        }

        private fun engineTable(codes: Collection<String>): Map<String, Double> = buildMap {
            codes.distinct().forEach { c ->
                if (c == base) put(c, 1.0)
                else runCatching { Logic.result(api.eval(Logic.convert("1", base, c), options)) }.getOrNull()
                    ?.takeIf { it.ok }?.let { r -> Fx.numberIn(r.text)?.takeIf { it > 0 } }?.let { put(c, it) }
            }
        }
    }

    /** The engine's Currency units that are 3-letter codes: the currencies it holds a rate for (empty when the engine is absent). */
    fun engineRows(api: CalcApi): List<Logic.Item> =
        runCatching { Logic.items(api.items("unit", "Currency", 1000)) }.getOrDefault(emptyList()).filter { it.name.matches(Regex("[A-Z]{3}")) }

    /** #1988 what the picker lists: every ISO 4217 currency (bundled dataset), the engine's rows and the base / picked codes; never narrowed by the rate feed. */
    fun pickList(api: CalcApi, base: String, picked: List<String>): List<Logic.Item> = Currencies.pickList(engineRows(api), listOf(base) + picked)

    /** The pickable currencies: the engine's Currency units that are 3-letter codes, always with the base; [fallback] when the engine lists none. */
    fun currencies(api: CalcApi, base: String, fallback: List<String>): List<Logic.Item> {
        val rows = engineRows(api)
        val all = rows.ifEmpty { fallback.map { Logic.Item(it, "", "unit", "Currency") } }
        return if (all.any { it.name == base }) all else listOf(Logic.Item(base, "Euro", "unit", "Currency")) + all
    }
}
