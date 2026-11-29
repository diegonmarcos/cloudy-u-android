package com.diegonmarcos.cloudcalc

import org.json.JSONArray
import java.text.Normalizer

/**
 * #1988 the Exchange picker's currency list and its search, pure (a JVM test holds it). The list is the bundled declarative dataset
 * (classpath resource currencies.json: every active ISO 4217 currency with its English name and the countries or territories that use it),
 * so it never depends on which rates the feed carries; the engine's own rows and the codes on screen are merged over it.
 */
object Currencies {
    /** One ISO 4217 currency: [code], its English [name] and the [countries] (or territories) that use it. */
    data class Entry(val code: String, val name: String, val countries: List<String>)

    fun parse(json: String): List<Entry> = JSONArray(json).let { a ->
        (0 until a.length()).map { i ->
            val r = a.getJSONArray(i); val c = r.getJSONArray(2)
            Entry(r.getString(0), r.getString(1), (0 until c.length()).map { c.getString(it) })
        }
    }

    /** The bundled dataset (classpath resource currencies.json, in the APK and on the JVM test classpath). */
    val all: List<Entry> by lazy {
        parse(Currencies::class.java.classLoader!!.getResourceAsStream("currencies.json")!!.use { String(it.readBytes(), Charsets.UTF_8) })
    }

    private val byCode by lazy { all.associateBy { it.code } }

    /** [s] lower-cased with accents and diacritics removed ("Curaçao" = "curacao"). */
    fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().replace('đ', 'd').replace('ł', 'l').replace("ʻ", "")

    /**
     * The pick list: [engine] rows (the currencies the rate engine can convert, kept as they are) plus every dataset currency and every
     * code in [extra] (the base and the codes already picked), sorted by code. A row without a title takes the dataset's name.
     */
    fun pickList(engine: List<Logic.Item>, extra: Collection<String>): List<Logic.Item> {
        val rows = LinkedHashMap<String, Logic.Item>()
        engine.forEach { rows[it.name] = it }
        all.forEach { e -> if (e.code !in rows) rows[e.code] = Logic.Item(e.code, e.name, "unit", "Currency") }
        extra.forEach { c -> if (c !in rows) rows[c] = Logic.Item(c, "", "unit", "Currency") }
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
}
