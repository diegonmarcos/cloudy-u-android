package com.diegonmarcos.cloudcalc.engine

import com.diegonmarcos.cloudcalc.PlotExpr
import com.diegonmarcos.cloudcalc.tools.ToolCalcs
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * #2463 the engine of the web page: libqalculate is in the APK only, so the shared screens get this [CalcApi] in the browser. It does
 * arithmetic (PlotExpr), the everyday units below, the exact SI constants and currencies from the fetched rates, and answers in the
 * engine's own JSON; what it cannot do it says.
 */
class WebEngine(private val refresh: () -> Unit = {}) : CalcApi {
    /** Units of each currency per 1 EUR, and when they were read (epoch seconds). */
    var rates: Map<String, Double> = emptyMap()
    var ratesTime: Long = 0

    /** A unit: its value in the category's base unit is x * [factor] + [offset]. */
    private class Unit_(val name: String, val title: String, val factor: Double, val offset: Double = 0.0)

    override fun info(): String = """{"ok":true,"version":"web"}"""

    override fun eval(expr: String, options: String): String {
        val c = CONVERSION.matchEntire(expr)
        return try {
            if (c != null) {
                val (value, from, to) = c.destructured
                answer(format(convert(number(value), from, to)) + " " + to)
            } else constant(expr)?.let { answer(it) } ?: answer(based(expr, options))
        } catch (x: PlotExpr.ExprException) {
            error()
        } catch (x: IllegalArgumentException) {
            error()
        }
    }

    /** y = f(x) at [steps] + 1 points of [xmin, xmax]. */
    override fun plot(expr: String, xmin: Double, xmax: Double, steps: Int): String = try {
        val f = PlotExpr.compile(expr, listOf("x"))
        val n = steps.coerceAtLeast(1)
        val xs = List(n + 1) { xmin + (xmax - xmin) * it / n }
        buildJsonObject {
            put("ok", true)
            putJsonArray("x") { xs.forEach { add(it) } }
            putJsonArray("y") { xs.forEach { val y = f.eval(mapOf("x" to it)); add(if (y.isFinite()) JsonPrimitive(y) else JsonNull) } }
        }.toString()
    } catch (x: PlotExpr.ExprException) {
        buildJsonObject { put("ok", false); put("error", x.message ?: NEEDS) }.toString()
    }

    override fun complete(prefix: String, max: Int): String = "[]"

    override fun items(kind: String, category: String, max: Int): String = buildJsonArray {
        fun row(name: String, title: String) = addJsonObject { put("name", name); put("title", title); put("kind", kind); put("category", category) }
        when {
            kind == "unit" && category == CURRENCY -> (listOf("EUR") + rates.keys).distinct().sorted().forEach { row(it, it) }
            kind == "unit" -> UNITS[category].orEmpty().forEach { row(it.name, it.title) }
            kind == "variable" -> CONSTANTS.filter { it.category == category }.forEach { row(it.name, it.title) }
        }
    }.toString()

    override fun ratesInfo(): String = buildJsonObject { put("ok", true); put("time", ratesTime) }.toString()

    override fun fetchRates(): String {
        refresh()
        return ratesInfo()
    }

    private fun answer(text: String) = buildJsonObject { put("ok", true); put("result", text); putJsonArray("messages") {} }.toString()
    private fun error() = buildJsonObject { put("ok", false); put("error", NEEDS) }.toString()

    private fun number(expr: String): Double =
        PlotExpr.compile(expr.replace(",", ""), emptyList()).eval(emptyMap()).also { require(it.isFinite()) }

    private fun format(x: Double): String {
        require(x.isFinite())
        return ToolCalcs.fmt(x)
    }

    /** Arithmetic in the options' bases: another base than ten takes whole numbers only. */
    private fun based(expr: String, options: String): String {
        fun option(key: String) = Regex("\"$key\"\\s*:\\s*(\\d+)").find(options)?.groupValues?.get(1)?.toInt() ?: 10
        val inBase = option("in_base")
        val outBase = option("out_base")
        if (inBase == 10 && outBase == 10) return format(number(expr))
        val x = if (inBase == 10) number(expr) else requireNotNull(expr.trim().toLongOrNull(inBase)).toDouble()
        if (outBase == 10) return format(x)
        require(x == x.toLong().toDouble())
        return x.toLong().toString(outBase).uppercase()
    }

    private fun convert(x: Double, from: String, to: String): Double {
        if (from in rates || from == "EUR") {
            val a = if (from == "EUR") 1.0 else rates.getValue(from)
            val b = if (to == "EUR") 1.0 else requireNotNull(rates[to])
            return x / a * b
        }
        val set = requireNotNull(UNITS.values.firstOrNull { s -> s.any { it.name == from } && s.any { it.name == to } })
        val f = set.first { it.name == from }
        val t = set.first { it.name == to }
        // fuel economy: L/100km is the reciprocal of distance per volume
        if (f.name == "L/100km" || t.name == "L/100km") {
            val perLitre = if (f.name == "L/100km") 100.0 / x else x * f.factor
            return if (t.name == "L/100km") 100.0 / perLitre else perLitre / t.factor
        }
        return (x * f.factor + f.offset - t.offset) / t.factor
    }

    private fun constant(expr: String): String? = CONSTANTS.firstOrNull { it.name == expr }?.value

    private class Constant(val name: String, val title: String, val category: String, val value: String)

    companion object {
        const val NEEDS = "needs libqalculate, which is in the APK"
        private const val CURRENCY = "Currency"
        private val CONVERSION = Regex("""\((.*)\) (\S+) to (\S+)""")

        private fun set(vararg u: String): List<Unit_> = u.map { line ->
            val p = line.split('|')
            Unit_(p[0], p[1], p[2].toDouble(), p.getOrNull(3)?.toDouble() ?: 0.0)
        }

        private val UNITS: Map<String, List<Unit_>> = mapOf(
            "Length" to set("m|Metre|1", "km|Kilometre|1000", "cm|Centimetre|0.01", "mm|Millimetre|0.001", "um|Micrometre|1e-6", "nm|Nanometre|1e-9", "mi|Mile|1609.344", "yd|Yard|0.9144", "ft|Foot|0.3048", "in|Inch|0.0254", "nmi|Nautical mile|1852", "ly|Light year|9460730472580800", "au|Astronomical unit|149597870700"),
            "Area" to set("m2|Square metre|1", "km2|Square kilometre|1e6", "cm2|Square centimetre|1e-4", "ha|Hectare|1e4", "a|Are|100", "acre|Acre|4046.8564224", "ft2|Square foot|0.09290304", "in2|Square inch|0.00064516", "mi2|Square mile|2589988.110336"),
            "Volume" to set("L|Litre|0.001", "mL|Millilitre|1e-6", "m3|Cubic metre|1", "cm3|Cubic centimetre|1e-6", "gal|US gallon|0.003785411784", "qt|US quart|0.000946352946", "pt|US pint|0.000473176473", "floz|US fluid ounce|0.0000295735295625", "ft3|Cubic foot|0.028316846592", "in3|Cubic inch|0.000016387064"),
            "Mass" to set("kg|Kilogram|1", "g|Gram|0.001", "mg|Milligram|1e-6", "t|Tonne|1000", "lb|Pound|0.45359237", "oz|Ounce|0.028349523125", "st|Stone|6.35029318", "ct|Carat|0.0002"),
            "Temperature" to set("oC|Celsius|1|273.15", "oF|Fahrenheit|0.5555555555555556|255.3722222222222", "K|Kelvin|1", "oR|Rankine|0.5555555555555556"),
            "Speed" to set("m/s|Metre per second|1", "km/h|Kilometre per hour|0.2777777777777778", "mph|Mile per hour|0.44704", "kn|Knot|0.5144444444444445", "ft/s|Foot per second|0.3048"),
            "Pressure" to set("Pa|Pascal|1", "kPa|Kilopascal|1000", "MPa|Megapascal|1e6", "bar|Bar|1e5", "mbar|Millibar|100", "atm|Atmosphere|101325", "psi|Pound per square inch|6894.757293168361", "torr|Torr|133.32236842105263", "mmHg|Millimetre of mercury|133.322387415"),
            "Energy" to set("J|Joule|1", "kJ|Kilojoule|1000", "MJ|Megajoule|1e6", "cal|Calorie|4.184", "kcal|Kilocalorie|4184", "Wh|Watt hour|3600", "kWh|Kilowatt hour|3600000", "eV|Electronvolt|1.602176634e-19", "BTU|British thermal unit|1055.05585262"),
            "Power" to set("W|Watt|1", "kW|Kilowatt|1000", "MW|Megawatt|1e6", "hp|Horsepower|745.6998715822702", "PS|Metric horsepower|735.49875"),
            "Time" to set("s|Second|1", "ms|Millisecond|0.001", "min|Minute|60", "h|Hour|3600", "day|Day|86400", "week|Week|604800", "year|Julian year|31557600"),
            "Information" to set("bit|Bit|1", "B|Byte|8", "kB|Kilobyte|8000", "MB|Megabyte|8e6", "GB|Gigabyte|8e9", "TB|Terabyte|8e12", "KiB|Kibibyte|8192", "MiB|Mebibyte|8388608", "GiB|Gibibyte|8589934592"),
            "Angle" to set("rad|Radian|1", "deg|Degree|0.017453292519943295", "gra|Gradian|0.015707963267948967", "turn|Turn|6.283185307179586", "arcmin|Arcminute|0.0002908882086657216", "arcsec|Arcsecond|0.00000484813681109536"),
            "Frequency" to set("Hz|Hertz|1", "kHz|Kilohertz|1000", "MHz|Megahertz|1e6", "GHz|Gigahertz|1e9", "rpm|Revolutions per minute|0.016666666666666666"),
            "Force" to set("N|Newton|1", "kN|Kilonewton|1000", "kgf|Kilogram-force|9.80665", "lbf|Pound-force|4.4482216152605", "dyn|Dyne|1e-5"),
            "Acceleration" to set("m/s2|Metre per second squared|1", "g0|Standard gravity|9.80665", "Gal|Gal|0.01", "ft/s2|Foot per second squared|0.3048"),
            "Density" to set("kg/m3|Kilogram per cubic metre|1", "g/cm3|Gram per cubic centimetre|1000", "kg/L|Kilogram per litre|1000", "lb/ft3|Pound per cubic foot|16.01846337396014", "lb/gal|Pound per US gallon|119.82642731689663"),
            "Fuel Economy" to set("km/L|Kilometre per litre|1", "L/100km|Litres per 100 km|1", "mpg|Miles per US gallon|0.42514370743027", "mpgUK|Miles per imperial gallon|0.35400618996"),
            "Cooking" to set("cup|US cup|236.5882365", "tbsp|Tablespoon|14.78676478125", "tsp|Teaspoon|4.92892159375", "mL|Millilitre|1", "L|Litre|1000", "floz|US fluid ounce|29.5735295625"),
            "Electric Current" to set("A|Ampere|1", "mA|Milliampere|0.001", "uA|Microampere|1e-6", "kA|Kiloampere|1000"),
            "Electric Potential" to set("V|Volt|1", "mV|Millivolt|0.001", "kV|Kilovolt|1000"),
            "Electric Resistance" to set("ohm|Ohm|1", "mohm|Milliohm|0.001", "kohm|Kiloohm|1000", "Mohm|Megaohm|1e6"),
            "Electric Charge" to set("C|Coulomb|1", "Ah|Ampere hour|3600", "mAh|Milliampere hour|3.6", "e|Elementary charge|1.602176634e-19"),
            "Capacitance" to set("F|Farad|1", "mF|Millifarad|0.001", "uF|Microfarad|1e-6", "nF|Nanofarad|1e-9", "pF|Picofarad|1e-12"),
            "Illuminance" to set("lx|Lux|1", "fc|Foot-candle|10.763910416709722", "ph|Phot|10000"),
            "Radioactivity" to set("Bq|Becquerel|1", "kBq|Kilobecquerel|1000", "MBq|Megabecquerel|1e6", "Ci|Curie|3.7e10", "uCi|Microcurie|37000"),
            "Typography" to set("pt|Point|0.3527777777777778", "pc|Pica|4.233333333333333", "mm|Millimetre|1", "cm|Centimetre|10", "in|Inch|25.4", "px|CSS pixel|0.26458333333333334"),
        )

        /** The exact defining constants of the SI and the standard values fixed by definition. */
        private val CONSTANTS = listOf(
            Constant("c", "Speed of light in vacuum", "Universal Constants", "299792458 m/s"),
            Constant("h_planck", "Planck constant", "Universal Constants", "6.62607015e-34 J*s"),
            Constant("elementary_charge", "Elementary charge", "Electromagnetic Constants", "1.602176634e-19 C"),
            Constant("k_boltzmann", "Boltzmann constant", "Physico-Chemical Constants", "1.380649e-23 J/K"),
            Constant("avogadro", "Avogadro constant", "Physico-Chemical Constants", "6.02214076e23 /mol"),
            Constant("g_0", "Standard gravity", "Basic Constants", "9.80665 m/s^2"),
            Constant("atm_0", "Standard atmosphere", "Basic Constants", "101325 Pa"),
        )
    }
}
