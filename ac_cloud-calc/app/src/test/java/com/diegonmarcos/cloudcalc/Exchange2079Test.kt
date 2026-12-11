package com.diegonmarcos.cloudcalc

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** #2079 Finance > Exchange typing: plain digits with at most 2 decimals are kept, the grouping marks are drawn, the caret keeps its digit. */
class Exchange2079Test {
    private val en = Locale.US
    private val de = Locale.GERMANY

    @Test fun `sanitizeTyped keeps digits and one decimal separator with at most 2 decimals`() {
        assertEquals("1234567", Exchange.sanitizeTyped("1,234,567", en, 2))
        assertEquals("12.34", Exchange.sanitizeTyped("12.345", en, 2))
        assertEquals("a second separator is dropped, its digit kept", "12.34", Exchange.sanitizeTyped("12.3.4", en, 2))
        assertEquals("1234,5", Exchange.sanitizeTyped("1.234,5", de, 2))
        assertEquals("", Exchange.sanitizeTyped("abc", en, 2))
        assertEquals(".5", Exchange.sanitizeTyped(".5", en, 2))
        assertEquals("125", Exchange.sanitizeTyped("12.5", en, 0))
    }

    @Test fun `grouped draws the locale's thousands marks in the integer part only`() {
        assertEquals("1", Exchange.grouped("1", en))
        assertEquals("999", Exchange.grouped("999", en))
        assertEquals("1,000", Exchange.grouped("1000", en))
        assertEquals("1,234,567.89", Exchange.grouped("1234567.89", en))
        assertEquals("1.234.567,89", Exchange.grouped("1234567,89", de))
        assertEquals("12,345.", Exchange.grouped("12345.", en))
        assertEquals("", Exchange.grouped("", en))
    }

    @Test fun `the caret maps both ways onto the same digit`() {
        val raw = "1234567.8"
        val drawn = Exchange.grouped(raw, en)   // 1,234,567.8
        assertEquals(0, Exchange.groupedOffset(raw, en, 0))
        assertEquals("a caret at a group point sits after its mark", 2, Exchange.groupedOffset(raw, en, 1))
        assertEquals(3, Exchange.groupedOffset(raw, en, 2))   // after "1,2"
        assertEquals(drawn.length, Exchange.groupedOffset(raw, en, raw.length))
        for (o in 0..raw.length) assertEquals("round trip at $o", o, Exchange.rawOffset(raw, en, Exchange.groupedOffset(raw, en, o)))
        for (g in 0..drawn.length) {
            val o = Exchange.rawOffset(raw, en, g)
            assert(o in 0..raw.length) { "drawn $g -> raw $o out of range" }
        }
    }

    @Test fun `the drawn amount still parses to the typed value`() {
        val raw = Exchange.sanitizeTyped("9876543.219", en, 2)
        assertEquals(java.math.BigDecimal("9876543.21"), Exchange.parseDecimal(Exchange.grouped(raw, en), en))
    }
}
