package com.diegonmarcos.cloudcalc

import com.diegonmarcos.cloudcalc.num.Dec
import com.diegonmarcos.fleet.platform.FleetBig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** How the device writes a number and a time. The APK: java's NumberFormat of the display's language; the browser: Intl. */
interface ExchangeLocale {
    val decimal: Char
    val group: Char

    /** [plain] (a "." decimal, already rounded to [decimals] places) as this language writes it, grouping marks included. */
    fun number(plain: String, decimals: Int): String

    /** "26 Nov 2026, 21:08". */
    fun stamp(ms: Long): String
}

/** The "." decimal the stored canonical amounts are written in. */
private val DOT = object : ExchangeLocale {
    override val decimal = '.'
    override val group = ','
    override fun number(plain: String, decimals: Int) = plain
    override fun stamp(ms: Long) = ""
}

/** #1945 Finance > Exchange, the pure part both targets compute with: the declared spec, the cross-rate maths, the number formats and the selection edits. */
object ExchangeCore {
    /** build.json::ui.modes[exchange].spec. */
    data class Spec(
        val sourceName: String, val sourceUrl: String, val base: String,
        val maxTargets: Int, val amountDecimals: Int, val rateSignificant: Int,
    )

    fun spec(mode: Declarations.Mode): Spec {
        val o = json(mode.spec) as? JsonObject
        fun text(k: String) = (o?.get(k) as? JsonPrimitive)?.content
        return Spec(
            text("source_name").orEmpty(), text("source_url").orEmpty(), text("base") ?: "EUR",
            text("max_targets")?.toIntOrNull() ?: 12, text("amount_decimals")?.toIntOrNull() ?: 2, text("rate_significant")?.toIntOrNull() ?: 4,
        )
    }

    private fun json(text: String?) = runCatching { Json.parseToJsonElement(text.orEmpty()) }.getOrNull()

    /**
     * What the user picked: the source currency, the typed amount (canonical, "." decimal) and the target currencies in card order.
     * #1963 every box is editable: [active] is the index of the box the amount was typed in (0 = the source box, i + 1 = targets[i]);
     * every other box is an output computed from it.
     */
    data class State(val source: String, val amount: String, val targets: List<String>, val active: Int = 0) {
        val boxes: List<String> get() = listOf(source) + targets
    }

    fun defaults(mode: Declarations.Mode): State = State(
        mode.defaults["source"].orEmpty(),
        mode.defaults["amount"].orEmpty(),
        (json(mode.defaults["targets"]) as? JsonArray)?.map { (it as JsonPrimitive).content }.orEmpty(),
    )

    // ── selection edits ───────────────────────────────────────────────────────────────────────

    /** A new source; when it was a target the old source takes its card (so a code is never twice on screen). */
    fun setSource(s: State, code: String): State = when {
        code == s.source -> s
        code in s.targets -> s.copy(source = code, targets = s.targets.map { if (it == code) s.source else it })
        else -> s.copy(source = code)
    }

    /** Card [index] now shows [code]; a code already on another card or the source is swapped, never duplicated. */
    fun setTarget(s: State, index: Int, code: String): State {
        if (index !in s.targets.indices || code == s.targets[index]) return s
        val old = s.targets[index]
        return when {
            code == s.source -> s.copy(source = old, targets = s.targets.toMutableList().also { it[index] = code })
            code in s.targets -> s.copy(targets = s.targets.map { if (it == code) old else if (it == old) code else it })
            else -> s.copy(targets = s.targets.toMutableList().also { it[index] = code })
        }
    }

    fun addTarget(s: State, code: String, max: Int): State =
        if (code == s.source || code in s.targets || s.targets.size >= max) s else s.copy(targets = s.targets + code)

    fun removeTarget(s: State, code: String): State {
        val i = s.targets.indexOf(code)
        if (i < 0) return s
        val box = i + 1
        return s.copy(targets = s.targets - code, active = if (s.active == box) 0 else if (s.active > box) s.active - 1 else s.active)
    }

    /** The amount typed in box [index] (canonical): that box becomes the input, the others are outputs of it. */
    fun typed(s: State, index: Int, canonicalAmount: String): State = if (index in s.boxes.indices) s.copy(active = index, amount = canonicalAmount) else s

    /** Box [index] becomes the input keeping the value it showed as an output (exact, not the rounded display), so no value drifts. */
    fun activate(s: State, perBase: Map<String, Double>, index: Int): State {
        if (index !in s.boxes.indices || index == s.active) return s
        val v = values(s, perBase, parseDecimal(s.amount, DOT))[index]
        return s.copy(active = index, amount = v?.let { canonical(it) } ?: "")
    }

    /** Every box's value: the input box shows [typed], each other box is [typed] converted from the input currency (null = unknown). */
    fun values(s: State, perBase: Map<String, Double>, typed: FleetBig?): List<FleetBig?> {
        val from = s.boxes.getOrNull(s.active) ?: return s.boxes.map { null }
        return s.boxes.mapIndexed { i, code -> if (i == s.active) typed else typed?.let { convertExact(it, perBase, from, code) } }
    }

    // ── maths ─────────────────────────────────────────────────────────────────────────────────

    /** How much [to] one [from] buys, from one base table ([perBase]: units of each currency per 1 base unit): perBase[to] / perBase[from]; null when a code is missing. */
    fun rate(perBase: Map<String, Double>, from: String, to: String): Double? {
        if (from == to) return 1.0
        val a = perBase[from]; val b = perBase[to]
        return if (a == null || b == null || a == 0.0) null else b / a
    }

    /**
     * A -> EUR -> B in decimal arithmetic (amount * perBase[to] / perBase[from], 34 digits), so A -> B -> A returns the amount
     * to the last digit shown; null when a code is missing.
     */
    fun convertExact(amount: FleetBig, perBase: Map<String, Double>, from: String, to: String): FleetBig? {
        if (from == to) return amount
        val a = perBase[from]; val b = perBase[to]
        if (a == null || b == null || a == 0.0 || !a.isFinite() || !b.isFinite()) return null
        return significant(amount.times(exact(b)).div(exact(a), DIVISION_SCALE), DIGITS)
    }

    private const val DIGITS = 34
    private const val DIVISION_SCALE = 80

    /** The exact binary value of [v], as java's BigDecimal(double). */
    private fun exact(v: Double): FleetBig = FleetBig.of(Dec.exact(v).toPlainString())

    private fun significant(x: FleetBig, digits: Int): FleetBig {
        val have = x.unscaled.abs().toString().length
        return if (have <= digits) x else x.setScale(x.scale - (have - digits))
    }

    fun convert(amount: Double, perBase: Map<String, Double>, from: String, to: String): Double? = rate(perBase, from, to)?.let { it * amount }

    // ── formats ───────────────────────────────────────────────────────────────────────────────

    /** A value with [decimals] decimals, half-up. */
    fun amountText(x: FleetBig?, locale: ExchangeLocale, decimals: Int = 2): String =
        if (x == null) "—" else locale.number(x.setScale(decimals).toString(), decimals)

    /** A unit rate to 4 decimal places (0.010802 -> 0.0108); only when that would print zero, [significant] significant digits (0.00001234 -> 0.00001234). */
    fun rateText(x: Double, locale: ExchangeLocale, significant: Int = 4): String {
        if (!x.isFinite()) return "—"
        val fixed = Dec.exact(x).setScale(4)
        val bd = if (fixed.signum == 0 && x != 0.0) Dec.exact(x).round(significant).stripTrailingZeros() else fixed
        val scale = bd.scale.coerceAtLeast(0)
        return locale.number(bd.setScale(scale).toPlainString(), scale)
    }

    /** "1 INR → 0.0108 USD"; an unknown rate reads "—". */
    fun rateLine(from: String, to: String, rate: Double?, locale: ExchangeLocale, significant: Int = 4): String =
        "1 $from → ${rate?.let { rateText(it, locale, significant) } ?: "—"} $to"

    /** The typed text as a "." decimal: digits and [locale]'s decimal separator, everything else ignored; null when it is no number. */
    private fun dotted(text: String, locale: ExchangeLocale): String? {
        val dec = locale.decimal
        val cleaned = text.filter { it.isDigit() || it == dec }
        val i = cleaned.indexOf(dec)
        val canon = if (i < 0) cleaned else cleaned.substring(0, i) + "." + cleaned.substring(i + 1).replace(dec.toString(), "")
        return canon.takeIf { it.isNotEmpty() && it != "." }
    }

    fun parseAmount(text: String, locale: ExchangeLocale): Double? = dotted(text, locale)?.toDoubleOrNull()?.takeIf { it.isFinite() }

    /** [parseAmount] without the double: the exact typed decimal. */
    fun parseDecimal(text: String, locale: ExchangeLocale): FleetBig? = dotted(text, locale)?.let { runCatching { FleetBig.of(it) }.getOrNull() }

    /**
     * #2079 what the input box keeps of a keystroke: digits and ONE decimal separator ([locale]'s), at most [decimals] decimals
     * (a further decimal digit is not taken); grouping marks and anything else are dropped, because the field draws the grouping
     * itself ([grouped]) and the stored text stays plain.
     */
    fun sanitizeTyped(v: String, locale: ExchangeLocale, decimals: Int): String {
        val dec = locale.decimal
        val sb = StringBuilder()
        var seenDec = false
        var frac = 0
        for (c in v) when {
            c in '0'..'9' -> if (!seenDec) sb.append(c) else if (frac < decimals) { sb.append(c); frac++ }
            c == dec && !seenDec && decimals > 0 -> { seenDec = true; sb.append(dec) }
        }
        return sb.toString()
    }

    /** #2079 where [locale]'s grouping marks go in a plain typed text: before each raw index p of the integer part with (n - p) % 3 == 0. */
    private fun groupPoints(raw: String, locale: ExchangeLocale): List<Int> {
        val dec = locale.decimal
        val n = raw.indexOf(dec).let { if (it < 0) raw.length else it }
        return (1 until n).filter { (n - it) % 3 == 0 }
    }

    /** #2079 the plain typed text as the field draws it: [locale]'s grouping marks in its integer part ("1234567.8" -> "1,234,567.8"). */
    fun grouped(raw: String, locale: ExchangeLocale): String {
        val g = locale.group
        val points = groupPoints(raw, locale).toSet()
        val sb = StringBuilder()
        raw.forEachIndexed { i, c -> if (i in points) sb.append(g); sb.append(c) }
        return sb.toString()
    }

    /** #2079 the caret in the drawn text for caret [offset] in the plain text (a caret at a group point sits after its mark). */
    fun groupedOffset(raw: String, locale: ExchangeLocale, offset: Int): Int {
        val o = offset.coerceIn(0, raw.length)
        return o + groupPoints(raw, locale).count { it <= o }
    }

    /** #2079 the caret in the plain text for caret [offset] in the drawn text: the last plain position drawn at or before it. */
    fun rawOffset(raw: String, locale: ExchangeLocale, offset: Int): Int {
        var best = 0
        for (o in 0..raw.length) if (groupedOffset(raw, locale, o) <= offset) best = o
        return best
    }

    /** The canonical form of an exact value (25 significant digits, no exponent). */
    fun canonical(x: FleetBig): String = significant(x, 25).toString().let { if ('.' in it) it.trimEnd('0').trimEnd('.') else it }

    /** The canonical ("." decimal) form a typed amount is stored in. */
    fun canonical(x: Double): String = Dec.shortest(x).stripTrailingZeros().toPlainString()

    /** A stored canonical amount as the user types it in [locale]. */
    fun editText(canonical: String, locale: ExchangeLocale): String = canonical.replace('.', locale.decimal)

    /** A round flag's emoji: the ISO country of a real ISO 4217 code ([iso]; its first two letters, EUR = EU), a globe for funds, metals and non-ISO codes. */
    fun flag(code: String, iso: Boolean): String {
        val c = code.uppercase()
        if (c.length != 3 || c[0] == 'X' || !iso) return "🌐"
        val cc = if (c == "EUR") "EU" else c.substring(0, 2)
        // a regional indicator U+1F1E6.. as its surrogate pair
        return cc.map { "\uD83C" + (0xDDE6 + (it - 'A')).toChar() }.joinToString("")
    }

    /** Pick-list rows [codes] narrowed by [query] (code or title, any case). */
    fun filter(codes: List<String>, titles: Map<String, String>, query: String): List<String> {
        val q = query.trim()
        return if (q.isEmpty()) codes else codes.filter { it.contains(q, true) || (titles[it] ?: "").contains(q, true) }
    }

    /** A rate table and when it was last known good. */
    data class Snap(val perBase: Map<String, Double>, val updatedMs: Long)

    /** The table for the screen: [offline] when the last refresh failed (the numbers are the cached ones, [updatedMs] says from when). */
    data class Table(val perBase: Map<String, Double>, val updatedMs: Long, val offline: Boolean)
}
