package com.diegonmarcos.capitalfinterm.calc

import com.diegonmarcos.fleet.platform.fleetFormat
import kotlin.math.abs

/**
 * #2465 the PR and VL calculators as DATA: a page is a pure function of the typed values to a list of blocks; CalcScreen draws them. No page holds
 * state and no market figure is typed here (they come from the runtime dataset, [Market]), so the JVM suite reads every input and output directly.
 */
enum class Tone { PLAIN, GOOD, BAD, WARN, ACCENT, MUTED }

data class Field(
    val key: String, val label: String, val value: String,
    /** Non-empty = a choice (chips) of (value, label). */
    val options: List<Pair<String, String>> = emptyList(),
    val toggle: Boolean = false,
    /** A slider under the number, when both are set. */
    val min: Double? = null, val max: Double? = null,
)

data class Act(val id: String, val label: String, val selected: Boolean = false)

data class Kpi(val label: String, val value: String, val sub: String = "", val tone: Tone = Tone.PLAIN, val action: String = "")

data class Cell(
    val text: String, val sub: String = "", val tone: Tone = Tone.PLAIN, val action: String = "", val selected: Boolean = false,
    /** Non-empty = the cell is an input bound to this key. */
    val field: String = "",
    val spark: List<Double> = emptyList(),
    /** Model range bar: (value position, composite position) in 0..1. */
    val range: Pair<Double, Double>? = null,
)

data class Series(val name: String, val values: List<Double>)

enum class ChartKind { BARS, STACKED, LINES, HBARS, FLOAT }

sealed class Block {
    data class Head(val title: String, val note: String = "") : Block()
    data class Note(val text: String, val tone: Tone = Tone.MUTED) : Block()
    data class Inputs(val fields: List<Field>) : Block()
    data class Actions(val acts: List<Act>) : Block()
    data class Kpis(val items: List<Kpi>) : Block()
    /** BARS grouped, STACKED, LINES, HBARS (diverging from [base]), FLOAT (two series: the low and the high end of each bar). [ref] is a level line. */
    data class Chart(val kind: ChartKind, val labels: List<String>, val series: List<Series>, val ref: Double? = null, val refLabel: String = "", val base: Double = 0.0) : Block()
    data class Grid(val headers: List<Cell>, val rows: List<List<Cell>>) : Block()
}

fun grid(headers: List<String>, rows: List<List<Cell>>): Block.Grid = Block.Grid(headers.map { Cell(it) }, rows)

fun c(text: String, tone: Tone = Tone.PLAIN, sub: String = "") = Cell(text, sub, tone)

/** The typed values over their declared defaults. */
class Form(val values: Map<String, String>) {
    fun str(key: String, default: String): String = values[key] ?: default
    fun num(key: String, default: Double): Double = values[key]?.replace(",", "")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: default
    fun bool(key: String, default: Boolean): Boolean = values[key]?.let { it == "true" } ?: default

    fun field(key: String, label: String, default: Double, min: Double? = null, max: Double? = null) =
        Field(key, label, values[key] ?: Fmt.plain(default), min = min, max = max)

    fun choice(key: String, label: String, default: String, options: List<Pair<String, String>>) = Field(key, label, str(key, default), options = options)

    fun toggle(key: String, label: String, default: Boolean) = Field(key, label, bool(key, default).toString(), toggle = true)
}

object Fmt {
    /** A number as typed: at most 4 decimals, no trailing zeros. */
    fun plain(v: Double): String {
        if (!v.isFinite()) return ""
        val t = "%.4f".fleetFormat(v)
        return t.trimEnd('0').trimEnd('.')
    }

    fun n(v: Double, d: Int = 2): String = if (!v.isFinite()) "—" else "%,.${d}f".fleetFormat(v)

    fun signed(v: Double, d: Int = 2): String = if (!v.isFinite()) "—" else (if (v > 0) "+" else "") + n(v, d)

    fun pct(v: Double, d: Int = 2): String = if (!v.isFinite()) "—" else n(v, d) + "%"

    fun signedPct(v: Double, d: Int = 2): String = if (!v.isFinite()) "—" else signed(v, d) + "%"

    fun usd(v: Double, d: Int = 2): String = if (!v.isFinite()) "$0.00" else (if (v < 0) "-" else "") + "$" + n(abs(v), d)

    fun compact(v: Double): String {
        if (!v.isFinite()) return "$0"
        val s = if (v < 0) "-" else ""
        val a = abs(v)
        return when {
            a >= 1e6 -> s + "$" + n(a / 1e6, 2) + "M"
            a >= 1e3 -> s + "$" + n(a / 1e3, 1) + "k"
            else -> s + "$" + n(a, 0)
        }
    }

    fun tone(v: Double, band: Double = 0.05): Tone = if (v > band) Tone.GOOD else if (v < -band) Tone.BAD else Tone.MUTED
}
