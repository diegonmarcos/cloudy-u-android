package com.diegonmarcos.cloudcalc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #1988 the Exchange picker lists every ISO 4217 currency whatever the rate feed carries, and its search matches code, currency name and country. */
@RunWith(RobolectricTestRunner::class)
class CurrencyPickerTest {
    private fun codes(rows: List<Logic.Item> = Currencies.pickList(emptyList(), listOf("EUR"))) = rows.map { it.name }
    private fun find(q: String, rows: List<Logic.Item> = Currencies.pickList(emptyList(), listOf("EUR"))) =
        Currencies.search(rows.map { it.name }, rows.associate { it.name to it.title }, q)

    @Test fun `the bundled list is the full ISO 4217 set`() {
        val all = Currencies.all
        assertTrue("only ${all.size} currencies", all.size >= 150)
        listOf("LKR", "BRL", "JPY", "EUR", "INR", "USD", "GBP", "CHF", "PKR", "NPR", "CNY", "KRW", "ZAR", "MXN").forEach { c ->
            assertTrue("$c missing", all.any { it.code == c })
        }
        assertEquals("a code is listed twice", all.size, all.map { it.code }.toSet().size)
        all.forEach { e ->
            assertTrue("bad code ${e.code}", e.code.matches(Regex("[A-Z]{3}")))
            assertTrue("${e.code} has no name", e.name.isNotBlank())
            assertTrue("${e.code} has no country", e.countries.isNotEmpty())
        }
    }

    @Test fun `the picker lists every currency with an empty feed and keeps the engine's rows`() {
        val none = Currencies.pickList(emptyList(), listOf("EUR", "INR"))
        assertTrue(none.size >= 150)
        assertTrue(codes(none).containsAll(listOf("LKR", "BRL", "JPY", "EUR", "INR")))
        assertEquals("sorted by code", codes(none).sorted(), codes(none))
        // The engine's rows stay as they are (their title wins); a code only the engine knows is not dropped.
        val engine = listOf(Logic.Item("USD", "US Dollar", "unit", "Currency"), Logic.Item("ZZZ", "", "unit", "Currency"))
        val some = Currencies.pickList(engine, listOf("EUR"))
        assertEquals("US Dollar", some.first { it.name == "USD" }.title)
        assertTrue(codes(some).contains("ZZZ"))
        assertTrue(codes(some).containsAll(codes(none)))
        assertEquals("United States dollar", none.first { it.name == "USD" }.title)
    }

    @Test fun `search matches the country, the currency name and the code`() {
        assertEquals(listOf("LKR"), find("sri"))
        assertEquals(listOf("LKR"), find("Sri Lanka"))
        assertTrue(find("brazil").contains("BRL"))
        assertEquals(listOf("JPY"), find("yen"))
        assertTrue(find("spain").contains("EUR"))
        assertTrue(find("rupee").containsAll(listOf("INR", "LKR", "PKR", "NPR", "MUR", "SCR")))
        assertTrue(find("dollar").containsAll(listOf("USD", "AUD", "CAD", "NZD")))
        assertEquals(listOf("BRL"), find("brl"))
        assertEquals(listOf("INR"), find("india").filter { it == "INR" })
        assertTrue(find("switzerland").contains("CHF"))
        assertEquals(emptyList<String>(), find("qqqq"))
        assertEquals(codes().size, find("  ").size)
    }

    @Test fun `search ignores case and accents`() {
        assertEquals(find("SRI"), find("sri"))
        assertEquals(find("curacao"), find("CURAÇAO"))
        assertTrue(find("curacao").containsAll(listOf("ANG", "XCG")))
        assertTrue(find("turkiye").contains("TRY"))
        assertTrue(find("Türkiye").contains("TRY"))
        assertTrue(find("sao tome").contains("STN"))
        assertTrue(find("icelandic krona").contains("ISK"))
    }

    @Test fun `a row matches by its engine title too`() {
        val rows = listOf(Logic.Item("ZZZ", "Zorkmid", "unit", "Currency"))
        assertEquals(listOf("ZZZ"), find("zork", rows))
    }
}
