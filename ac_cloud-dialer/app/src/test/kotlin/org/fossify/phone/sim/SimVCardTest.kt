package org.fossify.phone.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimVCardTest {
    @Test fun buildsVCard30WithCellTelAndName() {
        val v = SimVCard.build("Ana Gil", "+34 600-123 456")!!
        assertEquals(listOf("BEGIN:VCARD", "VERSION:3.0", "N:;Ana Gil;;;", "FN:Ana Gil", "TEL;TYPE=CELL:+34600123456", "END:VCARD"), v.trim().split("\r\n"))
    }

    @Test fun escapesSeparatorsAndLineBreaksInTheName() {
        val v = SimVCard.build("Gil; Ana, \\ the\nowner", "+34600123456")!!
        assertTrue(v, v.contains("FN:Gil\\; Ana\\, \\\\ the\\nowner\r\n"))
        assertEquals("a\\;b\\,c\\\\d\\ne", SimVCard.escape("a;b,c\\d\ne"))
    }

    @Test fun plusPrefixIsKeptOnlyWhenLeading() {
        assertEquals("+34600123456", SimVCard.number("+34 (600) 123.456"))
        assertEquals("600123456", SimVCard.number("600 123 456"))
        assertEquals("34600", SimVCard.number("34+600"))
        assertEquals("", SimVCard.number("n/a"))
        assertEquals("", SimVCard.number(null))
    }

    @Test fun missingNameFallsBackToTheSimLabelThenTheNumber() {
        assertTrue(SimVCard.build(null, "+34600123456", "SIM 1 · Acme")!!.contains("FN:SIM 1 · Acme\r\n"))
        assertTrue(SimVCard.build("  ", "+34600123456")!!.contains("FN:+34600123456\r\n"))
    }

    @Test fun noNumberNoCard() {
        assertNull(SimVCard.build("Ana", null))
        assertNull(SimVCard.build("Ana", "  - "))
    }

    @Test fun shareNumberPrefersTheSubscriptionThenTheTypedField() {
        val card = SimCard(0, 1, "Acme", "SIM 1", "214", "07", "es", "+34 600 000 001", "i", false, null, false, false, false, null, null)
        assertEquals("+34600000001", SimVCard.shareNumber(card, SimManual(mapOf("number" to "+34111"))))
        val hidden = card.copy(number = null)
        assertEquals("+34111", SimVCard.shareNumber(hidden, SimManual(mapOf("number" to "+34 111"))))
        assertNull(SimVCard.shareNumber(hidden, SimManual()))
        assertEquals("Ana", SimVCard.ownerName(SimManual(mapOf("ownerName" to " Ana "))))
        assertNull(SimVCard.ownerName(SimManual()))
    }
}
