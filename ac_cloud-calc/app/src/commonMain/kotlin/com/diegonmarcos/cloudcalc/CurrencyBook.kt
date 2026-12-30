package com.diegonmarcos.cloudcalc

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** One ISO 4217 currency: [code], its English [name] and the [countries] (or territories) that use it. */
data class CurrencyEntry(val code: String, val name: String, val countries: List<String>)

/** A currency as the picker lists it: its code and the title beside it. */
data class CurrencyRow(val name: String, val title: String)

/**
 * #1988 the Exchange picker's currency list and its search over the bundled dataset (currencies.json), shared by both targets.
 * [fold] lower-cases and removes accents and diacritics ("Curaçao" = "curacao"): the platform's Unicode normaliser.
 */
class CurrencyBook(val all: List<CurrencyEntry>, private val fold: (String) -> String) {
    private val byCode = all.associateBy { it.code }

    /** [engine] rows as they are, every dataset currency and every code in [extra], sorted by code; a row without a title takes the dataset's name. */
    fun pickList(engine: List<CurrencyRow>, extra: Collection<String>): List<CurrencyRow> {
        val rows = LinkedHashMap<String, CurrencyRow>()
        engine.forEach { rows[it.name] = it }
        all.forEach { e -> if (e.code !in rows) rows[e.code] = CurrencyRow(e.code, e.name) }
        extra.forEach { c -> if (c !in rows) rows[c] = CurrencyRow(c, "") }
        return rows.values.map { if (it.title.isEmpty()) it.copy(title = byCode[it.name]?.name.orEmpty()) else it }.sortedBy { it.name }
    }

    /** Codes of [codes] matching [query]: ISO code, currency name (the row's [titles] or the dataset's) or any country, ignoring case and accents. */
    fun search(codes: List<String>, titles: Map<String, String>, query: String): List<String> {
        val q = fold(query.trim())
        if (q.isEmpty()) return codes
        return codes.filter { c ->
            val e = byCode[c]
            fold(c).contains(q) || fold(titles[c].orEmpty()).contains(q) || e != null && (fold(e.name).contains(q) || e.countries.any { fold(it).contains(q) })
        }
    }

    companion object {
        fun parse(json: String): List<CurrencyEntry> = Json.parseToJsonElement(json).jsonArray.map { row ->
            val r = row.jsonArray
            CurrencyEntry(r[0].jsonPrimitive.content, r[1].jsonPrimitive.content, r[2].jsonArray.map { it.jsonPrimitive.content })
        }
    }
}
