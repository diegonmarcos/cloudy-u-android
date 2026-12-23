package com.diegonmarcos.cloudcalc

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * #2240 Configs ▸ Calc result rounding: at most [Setting.decimals] decimals on every SHOWN result of the Calc page's modes
 * (Basic, Sci, Prog, CAS, Phys) and of their rows in History. Round up = toward +∞ (ceiling), round down = toward −∞ (floor),
 * truncate = toward zero (the digits past the last decimal are cut); so -1.23456789 at 7 decimals reads -1.2345678 rounded up,
 * -1.2345679 rounded down, -1.2345678 truncated. A number with no more decimals than that is shown as the engine wrote it;
 * a rounded one drops its trailing zeros. Only the display changes: the engine's answer, the copy, the history store and the
 * field after = keep every digit. The choices, the default (truncate at 7) and the limits are the configs_calc mode's `spec`
 * in build.json; the choice is kept in the app's `cloud_calc` store (CalcState).
 */
object Rounding {
    /** The ui.modes kind of Configs ▸ Calc; its `spec` is [Spec]. */
    const val KIND = "calc_rounding"

    enum class Mode(val id: String, val java: RoundingMode) {
        ROUND_UP("round_up", RoundingMode.CEILING),
        ROUND_DOWN("round_down", RoundingMode.FLOOR),
        TRUNCATE("truncate", RoundingMode.DOWN),
    }

    data class Setting(val mode: Mode, val decimals: Int)

    /** [pages]: the ui pages whose modes' results are rounded (on their page and in History). */
    data class Spec(
        val options: List<Declarations.Option>, val defaultMode: Mode, val defaultDecimals: Int,
        val minDecimals: Int, val maxDecimals: Int, val pages: List<String>, val preview: List<String>,
    ) {
        val default: Setting get() = Setting(defaultMode, defaultDecimals)
    }

    fun mode(id: String?): Mode? = Mode.values().firstOrNull { it.id == id }

    fun parse(spec: String): Spec {
        val o = runCatching { JSONObject(spec) }.getOrElse { JSONObject() }
        val opts = (o.optJSONArray("modes") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            .map { Declarations.Option(it.getString("value"), it.getString("label")) }
        val pages = (o.optJSONArray("pages") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } }
        val preview = (o.optJSONArray("preview") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } }
        val min = o.optInt("min_decimals", 0)
        val max = o.optInt("max_decimals", 15).coerceAtLeast(min)
        return Spec(
            opts.ifEmpty { Mode.values().map { Declarations.Option(it.id, it.id) } },
            mode(o.optString("default_mode")) ?: Mode.TRUNCATE,
            o.optInt("default_decimals", 7).coerceIn(min, max), min, max, pages, preview,
        )
    }

    /** The declaration: build.json::ui.modes[kind calc_rounding].spec. */
    val spec: Spec by lazy { parse(Declarations.modes.firstOrNull { it.kind == KIND }?.spec ?: "{}") }

    /** Whether results of mode [modeId] are rounded: its page is one of [Spec.pages]. */
    fun appliesTo(modeId: String, s: Spec = spec): Boolean = Declarations.mode(modeId)?.tab?.let { it in s.pages } == true

    /** The max-decimals field's text as a value: digits only, inside the declared limits; null otherwise (nothing is saved). */
    fun decimals(typed: String, s: Spec = spec): Int? =
        typed.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) && it.length <= 3 }?.toInt()?.takeIf { it in s.minDecimals..s.maxDecimals }

    /** A stored setting read back: an unknown mode is the default's, a stored count outside the limits is clamped into them. */
    fun restore(modeId: String?, decimals: Int?, s: Spec = spec): Setting =
        Setting(mode(modeId) ?: s.defaultMode, (decimals ?: s.defaultDecimals).coerceIn(s.minDecimals, s.maxDecimals))

    // A decimal number: optional sign, digits, a point, digits, an optional exponent; not glued to a word or another number.
    private val NUMBER = Regex("""(?<![\w.])([-−]?)(\d+)\.(\d+)((?:[eE][+-]?\d+)?)(?![\d.])""")
    private const val OPERAND_END = ")]}!%"

    /** Every decimal number of [text] rounded per [s] ("x = -1.23456789 m" -> "x = -1.2345678 m" truncated at 7). */
    fun apply(text: String, s: Setting): String = NUMBER.replace(text) { m ->
        val (sign, whole, frac, exp) = m.destructured
        if (frac.length <= s.decimals) return@replace m.value
        // A minus after an operand ("x - 1.5", "5-1.5") is the subtraction: the term is negative (it rounds as one), and its "-"
        // stays where it was; a leading minus ("-1.5", "= -1.5") is the number's own and goes when it rounds to 0.
        val head = text.substring(0, m.range.first)
        val before = head.trimEnd().lastOrNull()
        val binary = sign.isNotEmpty() && before != null && (before.isLetterOrDigit() || before in OPERAND_END)
        val outside = sign.isEmpty() && before != null && before in "-−"
        val negative = sign.isNotEmpty() || outside
        val r = BigDecimal((if (negative) "-" else "") + whole + "." + frac).setScale(s.decimals, s.mode.java).stripTrailingZeros()
        val magnitude = (if (r.signum() == 0) BigDecimal.ZERO else r.abs()).toPlainString()
        val body = when {
            outside -> magnitude
            binary -> sign + magnitude
            negative && r.signum() < 0 -> sign + magnitude
            else -> magnitude
        }
        body + exp
    }
}
