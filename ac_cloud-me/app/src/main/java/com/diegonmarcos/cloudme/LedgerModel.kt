package com.diegonmarcos.cloudme

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * The pure half of Buro and LLC's user data (ticket: Cloud Me restructure). Both sections keep what the owner types as
 * LEDGERS: named collections of flat records, declared by the page's `ledger` block in data/ui/<section>/<page>.json
 * (fields, labels, types). One store per section (SharedPreferences `buro_user` / `llc_user`, declared in
 * fleet-config.json so the backup and the new-phone migration carry them), one JSON string per store. Nothing here
 * is seeded: a collection nobody typed into is empty and the page says so.
 *
 * Money is text in the store and [BigDecimal] in arithmetic, so a sum of cents never drifts.
 */
fun LedgerDef.Companion.parse(o: JSONObject): LedgerDef = LedgerDef(
    o.getString("collection"), o.optString("title"),
    (o.optJSONArray("fields") ?: JSONArray()).let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.map { f ->
            LedgerField(f.getString("id"), f.optString("label", f.getString("id")), f.optString("type", "text"),
                (f.optJSONArray("options") ?: JSONArray()).let { op -> (0 until op.length()).map { op.getString(it) } },
                f.optBoolean("required", false))
        }
    },
    o.optString("empty", "Nothing here yet."),
    recs(o.optJSONArray("builtin")), recs(o.optJSONArray("suggestions")),
    o.optString("move_to"), o.optString("move_label", "Move"), o.optString("move_stamp"),
    recs(o.optJSONArray("seed")),
)

private fun recs(a: JSONArray?): List<Rec> =
    (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }.map { r -> r.keys().asSequence().associateWith { k -> r.optString(k) } }

fun LedgerData.toJson(): String = JSONObject().put("v", 1).put("collections", JSONObject().apply {
    data.forEach { (name, rows) -> put(name, JSONArray().apply { rows.forEach { r -> put(JSONObject(r)) } }) }
}).toString()

/** Blank or malformed text is an empty ledger, never a crash. */
fun LedgerData.Companion.fromJson(text: String?): LedgerData {
    if (text.isNullOrBlank()) return LedgerData()
    return runCatching {
        val cs = JSONObject(text).optJSONObject("collections") ?: return LedgerData()
        LedgerData(cs.keys().asSequence().associateWith { name ->
            val a = cs.optJSONArray(name) ?: JSONArray()
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o -> o.keys().asSequence().associateWith { k -> o.optString(k) } }
        })
    }.getOrDefault(LedgerData())
}

object LedgerModel {
    fun money(s: String?): BigDecimal? = s?.trim()?.replace(',', '.')?.takeIf { it.isNotEmpty() }?.toBigDecimalOrNull()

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
                f.type == "money" && money(v) == null -> put(f.id, "${f.label} must be a number")
                f.type == "number" && (money(v)?.signum() ?: -1) < 0 -> put(f.id, "${f.label} must be a number, zero or more")
                f.type == "date" && !isDate(v) -> put(f.id, "${f.label} must be a date, yyyy-mm-dd")
                f.type == "choice" && v !in f.options -> put(f.id, "${f.label} must be one of ${f.options.joinToString(", ")}")
            }
        }
    }

    /** Only the declared fields, trimmed, blanks dropped: what [LedgerData.added] stores. */
    fun clean(def: LedgerDef, values: Rec): Rec =
        def.fields.mapNotNull { f -> values[f.id]?.trim()?.takeIf { it.isNotEmpty() }?.let { f.id to it } }.toMap()

    fun fmt(v: BigDecimal, currency: String): String = v.setScale(2, RoundingMode.HALF_UP).toPlainString() + (if (currency.isBlank()) "" else " $currency")
}
