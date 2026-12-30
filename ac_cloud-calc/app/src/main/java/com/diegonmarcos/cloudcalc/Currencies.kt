package com.diegonmarcos.cloudcalc

import java.text.Normalizer

/**
 * #1988 the Exchange picker's currency list and its search on the phone ([CurrencyBook], shared with the web page). The list is the bundled
 * declarative dataset (classpath resource currencies.json: every active ISO 4217 currency with its English name and the countries or
 * territories that use it), so it never depends on which rates the feed carries; the engine's own rows and the codes on screen are merged over it.
 */
object Currencies {
    fun parse(json: String): List<CurrencyEntry> = CurrencyBook.parse(json)

    /** The bundled dataset (classpath resource currencies.json, in the APK and on the JVM test classpath). */
    val all: List<CurrencyEntry> by lazy {
        parse(Currencies::class.java.classLoader!!.getResourceAsStream("currencies.json")!!.use { String(it.readBytes(), Charsets.UTF_8) })
    }

    val book: CurrencyBook by lazy { CurrencyBook(all, ::fold) }

    /** [s] lower-cased with accents and diacritics removed ("Curaçao" = "curacao"). */
    fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().replace('đ', 'd').replace('ł', 'l').replace("ʻ", "")

    /** [CurrencyBook.pickList], keeping each engine row whole. */
    fun pickList(engine: List<Logic.Item>, extra: Collection<String>): List<Logic.Item> {
        val rows = engine.associateBy { it.name }
        return book.pickList(engine.map { CurrencyRow(it.name, it.title) }, extra)
            .map { rows[it.name]?.copy(title = it.title) ?: Logic.Item(it.name, it.title, "unit", "Currency") }
    }

    fun search(codes: List<String>, titles: Map<String, String>, query: String): List<String> = book.search(codes, titles, query)
}
