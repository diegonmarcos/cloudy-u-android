package com.diegonmarcos.cloudme

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// The declaration and the stored text of a ledger, read the same on both targets: the APK's stores and the web page's hold one format.

fun LedgerDef.Companion.parse(o: JsonObject): LedgerDef = LedgerDef(
    requireNotNull(o["collection"]) { "a ledger declares its collection" }.text, o.str("title"),
    o.objs("fields").map { f ->
        LedgerField(f.str("id"), f.str("label").ifEmpty { f.str("id") }, f.str("type").ifEmpty { "text" }, f.list("options").map { it.text }, f.str("required") == "true")
    },
    o.str("empty").ifEmpty { "Nothing here yet." },
    recs(o.objs("builtin")), recs(o.objs("suggestions")),
    o.str("move_to"), o.str("move_label").ifEmpty { "Move" }, o.str("move_stamp"),
    recs(o.objs("seed")),
)

private fun recs(a: List<JsonObject>): List<Rec> = a.map { r -> r.mapValues { it.value.text } }

fun LedgerData.toJson(): String = JsonObject(
    mapOf(
        "v" to JsonPrimitive(1),
        "collections" to JsonObject(data.mapValues { (_, rows) -> JsonArray(rows.map { r -> JsonObject(r.mapValues { JsonPrimitive(it.value) }) }) }),
    ),
).toString()

/** Blank or malformed text is an empty ledger, never a crash. */
fun LedgerData.Companion.fromJson(text: String?): LedgerData {
    if (text.isNullOrBlank()) return LedgerData()
    return runCatching {
        val cs = (parseJson(text) as JsonObject)["collections"] as? JsonObject ?: return LedgerData()
        LedgerData(cs.keys.associateWith { name -> cs.objs(name).map { o -> o.mapValues { it.value.text } } })
    }.getOrDefault(LedgerData())
}

/** What may be saved: the checks of a typed record. */
object LedgerRules {
    /** A decimal number, a comma or a point as the separator (what BigDecimal reads). */
    private val NUMBER = Regex("""[+-]?(\d+(\.\d*)?|\.\d+)([eE][+-]?\d+)?""")

    fun isNumber(s: String?): Boolean = s != null && NUMBER.matches(s.trim().replace(',', '.'))

    /** `yyyy-MM-dd`, with a real month and day. */
    fun isDate(s: String?): Boolean {
        val m = s?.let { Regex("""(\d{4})-(\d{2})-(\d{2})""").matchEntire(it.trim()) } ?: return false
        val (y, mo, d) = m.destructured
        val days = intArrayOf(31, if (y.toInt() % 4 == 0 && (y.toInt() % 100 != 0 || y.toInt() % 400 == 0)) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        return mo.toInt() in 1..12 && d.toInt() in 1..days[mo.toInt() - 1]
    }

    /** Field id to the sentence saying what is wrong; empty means the values may be saved. */
    fun validate(def: LedgerDef, values: Rec): Map<String, String> = buildMap {
        for (f in def.fields) {
            val v = values[f.id].orEmpty().trim()
            when {
                v.isEmpty() -> if (f.required) put(f.id, "${f.label} is required")
                f.type == "money" && !isNumber(v) -> put(f.id, "${f.label} must be a number")
                f.type == "number" && (!isNumber(v) || (v.replace(',', '.').toDouble() < 0)) -> put(f.id, "${f.label} must be a number, zero or more")
                f.type == "date" && !isDate(v) -> put(f.id, "${f.label} must be a date, yyyy-mm-dd")
                f.type == "choice" && v !in f.options -> put(f.id, "${f.label} must be one of ${f.options.joinToString(", ")}")
            }
        }
    }

    /** Only the declared fields, trimmed, blanks dropped: what [LedgerData.added] stores. */
    fun clean(def: LedgerDef, values: Rec): Rec =
        def.fields.mapNotNull { f -> values[f.id]?.trim()?.takeIf { it.isNotEmpty() }?.let { f.id to it } }.toMap()
}
