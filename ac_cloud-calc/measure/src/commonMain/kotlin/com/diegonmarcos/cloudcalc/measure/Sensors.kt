package com.diegonmarcos.cloudcalc.measure

import com.diegonmarcos.cloudcalc.num.fmt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.max

/**
 * The sensor catalog (build.json::sensors): every measurement the Measure > Sensors page can show, as DATA. A sensor names
 * where its values come from ([Decl.source], and for a hardware sensor its Android type), its unit and the units it converts
 * to, how its values read ([Decl.display], [Decl.axes]) and the derived quantities worked out of them ([Derived], by the named
 * [Formulas]). The app enumerates SensorManager at run time and shows each declared sensor the phone has, live; one it does
 * not have is listed as absent, never with a made-up value. No Android here, so this parse, the conversions and the formulas
 * run on the JVM and PIT mutates them.
 */
object Sensors {
    /** A bucket of a derived number: the first band whose [max] is at least the value names it. */
    data class Band(val max: Double, val label: String)

    /**
     * A quantity worked out of a sensor's values by [fn]. [inputs] picks values by index (empty = all), then the first value of
     * each sensor in [needs] is appended: a derived quantity whose needed sensor the phone lacks is not shown at all. [band]
     * names the band table that turns the number into words.
     */
    data class Derived(
        val id: String,
        val label: String,
        val fn: String,
        val unit: String,
        val decimals: Int,
        val inputs: List<Int>,
        val needs: List<String>,
        val args: Map<String, Double>,
        val band: String,
    )

    data class Decl(
        val id: String,
        val label: String,
        val group: String,
        val source: String,
        val androidType: Int,
        val unit: String,
        val display: String,
        val axes: List<String>,
        val axisUnits: List<String>,
        val axisDecimals: List<Int>,
        val decimals: Int,
        val permission: String,
        val rawScale: Double,
        val units: List<String>,
        val derived: List<Derived>,
        val doc: String,
    ) {
        /** What the platform reported, scaled into the declared unit (a battery temperature arrives in tenths of a degree). */
        fun scaled(raw: DoubleArray): DoubleArray = DoubleArray(raw.size) { raw[it] * rawScale }
        fun unitOfAxis(i: Int): String = axisUnits.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: unit
        fun decimalsOfAxis(i: Int): Int = axisDecimals.getOrNull(i) ?: decimals
    }

    /** The result of a [Derived]: the number and, when it has a band table, the words for it. */
    data class Value(val number: Double, val words: String?)

    /** to = from * factor + offset. */
    data class Conversion(val from: String, val to: String, val factor: Double, val offset: Double)

    data class Catalog(val sensors: List<Decl>, val conversions: List<Conversion>, val bands: Map<String, List<Band>>) {
        fun sensor(id: String): Decl? = sensors.firstOrNull { it.id == id }
        fun inGroup(group: String): List<Decl> = sensors.filter { it.group == group }
        fun groups(): List<String> = sensors.map { it.group }.distinct()
    }

    val SOURCES = setOf("sensor", "gnss", "battery_temperature", "battery_voltage", "wifi", "cell", "nfc")
    val DISPLAYS = setOf("scalar", "vector", "rotation", "event", "trigger", "state", "gnss", "presence")
    val PERMISSIONS = setOf("", "ACTIVITY_RECOGNITION", "BODY_SENSORS", "ACCESS_FINE_LOCATION")

    /** Parse and validate; a catalog that names an unknown formula, band, unit or source never reaches the screen. */
    fun parse(json: String): Catalog {
        val o = Json.parseToJsonElement(json).jsonObject
        val conversions = o.objects("conversions").map {
            Conversion(it.req("from"), it.req("to"), it.req("factor").toDouble(), it.str("offset")?.toDoubleOrNull() ?: 0.0)
        }
        val bands = o.getValue("bands").jsonObject.let { b ->
            b.keys.associateWith { k ->
                b.objects(k).map { Band(if (it["max"] == null || it["max"] is JsonNull) Double.MAX_VALUE else it.req("max").toDouble(), it.req("label")) }
            }
        }
        val sensors = o.objects("sensors").map { s ->
            Decl(
                id = s.req("id"), label = s.req("label"), group = s.req("group"),
                source = s.req("source"), androidType = s.int("android_type", 0), unit = s.str("unit").orEmpty(),
                display = s.req("display"), axes = s.strings("axes"), axisUnits = s.strings("axis_units"),
                axisDecimals = s.strings("axis_decimals").map { it.toInt() },
                decimals = s.int("decimals", 2), permission = s.str("permission").orEmpty(), rawScale = s.str("raw_scale")?.toDoubleOrNull() ?: 1.0,
                units = s.strings("units"),
                derived = (s["derived"] as? JsonArray)?.map { it.jsonObject }.orEmpty().map { d ->
                    Derived(
                        d.req("id"), d.req("label"), d.req("fn"), d.str("unit").orEmpty(), d.int("decimals", 2),
                        d.strings("inputs").map { it.toInt() },
                        d.strings("needs"),
                        (d["args"] as? JsonObject)?.let { a -> a.keys.associateWith { k -> a.req(k).toDouble() } }.orEmpty(),
                        d.str("band").orEmpty(),
                    )
                },
                doc = s.str("_doc").orEmpty(),
            )
        }
        val catalog = Catalog(sensors, conversions, bands)
        val errors = validate(catalog)
        require(errors.isEmpty()) { "build.json::sensors is invalid: " + errors.joinToString("; ") }
        return catalog
    }

    fun validate(c: Catalog): List<String> {
        val out = mutableListOf<String>()
        val ids = c.sensors.map { it.id }
        ids.filter { id -> ids.count { it == id } > 1 }.toSet().forEach { out += "duplicate sensor id $it" }
        c.bands.forEach { (name, list) ->
            if (list.isEmpty()) out += "band $name is empty"
            if (list.zipWithNext().any { (a, b) -> a.max >= b.max }) out += "band $name is not ascending"
        }
        c.sensors.forEach { s ->
            if (s.group.isBlank()) out += "${s.id} has no group"
            if (s.source !in SOURCES) out += "${s.id} source ${s.source} is unknown"
            if (s.source == "sensor" && s.androidType <= 0) out += "${s.id} is a hardware sensor without an android_type"
            if (s.display !in DISPLAYS) out += "${s.id} display ${s.display} is unknown"
            if (s.permission !in PERMISSIONS) out += "${s.id} permission ${s.permission} is unknown"
            if ((s.display == "vector" || s.display == "rotation" || s.display == "gnss") && s.axes.isEmpty()) out += "${s.id} shows axes but declares none"
            if (s.axisUnits.isNotEmpty() && s.axisUnits.size != s.axes.size) out += "${s.id} axis_units and axes differ in length"
            if (s.axisDecimals.isNotEmpty() && s.axisDecimals.size != s.axes.size) out += "${s.id} axis_decimals and axes differ in length"
            if (s.rawScale == 0.0) out += "${s.id} raw_scale is zero"
            s.units.forEach { u -> if (Units.convert(c.conversions, 1.0, s.unit, u) == null) out += "${s.id} cannot convert ${s.unit} to $u" }
            s.derived.forEach { d ->
                if (d.fn !in Formulas.names) out += "${s.id}.${d.id} uses unknown formula ${d.fn}"
                if (d.band.isNotEmpty() && d.band !in c.bands) out += "${s.id}.${d.id} uses unknown band ${d.band}"
                d.needs.forEach { n -> if (n !in ids) out += "${s.id}.${d.id} needs unknown sensor $n" }
            }
        }
        return out
    }

    /** [v] with [decimals] places, locale-independent. */
    fun format(v: Double, decimals: Int): String = "%.${max(decimals, 0)}f".fmt(v)

    /** The derived value of [d] for [own] values; [lookup] gives the latest values of a needed sensor (null = the phone lacks it or it has not reported). */
    fun derive(c: Catalog, d: Derived, own: DoubleArray, lookup: (String) -> DoubleArray?): Value? {
        val picked = if (d.inputs.isEmpty()) own.toList() else d.inputs.map { own.getOrNull(it) ?: return null }
        val extra = d.needs.map { lookup(it)?.firstOrNull() ?: return null }
        val n = Formulas.apply(d.fn, (picked + extra).toDoubleArray(), d.args) ?: return null
        return Value(n, d.band.takeIf { it.isNotEmpty() }?.let { Bands.label(c.bands[it].orEmpty(), n) })
    }

    // #2463 a missing or mistyped field is an IllegalArgumentException / NoSuchElementException, never a default.
    private fun JsonObject.str(k: String): String? = get(k)?.takeIf { it !is JsonNull }?.jsonPrimitive?.content
    private fun JsonObject.req(k: String): String = requireNotNull(str(k)) { "build.json::sensors: \"$k\" is missing" }
    private fun JsonObject.int(k: String, default: Int): Int = str(k)?.toDoubleOrNull()?.toInt() ?: default
    private fun JsonObject.objects(k: String): List<JsonObject> = getValue(k).jsonArray.map { it.jsonObject }
    private fun JsonObject.strings(k: String): List<String> = (get(k) as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()
}
