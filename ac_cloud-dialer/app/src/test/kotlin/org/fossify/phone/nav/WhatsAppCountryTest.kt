package org.fossify.phone.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** #2102 the country chip defaults to the SIM: never a fixed GB. */
class WhatsAppCountryTest {
    @Test fun aSriLankaSimWinsOverTheLocale() {
        assertEquals("LK", WhatsAppLink.pickIso(listOf("lk"), "lk", "GB"))
        assertEquals("94", WhatsAppLink.prefixFor("LK"))
    }

    @Test fun orderIsSimThenNetworkThenLocale() {
        assertEquals("DE", WhatsAppLink.pickIso(listOf(null, ""), "de", "GB"))
        assertEquals("GB", WhatsAppLink.pickIso(emptyList(), null, "gb"))
        assertEquals("FR", WhatsAppLink.pickIso(listOf("zz", "fr"), "de", "GB"))
    }

    @Test fun unknownEverywhereIsTheDeclaredFallbackNotGb() {
        assertEquals(WhatsAppLink.FALLBACK, WhatsAppLink.pickIso(emptyList(), null, null))
        assertNotEquals("GB", WhatsAppLink.FALLBACK)
    }

    @Test fun flagIsTheRegionalIndicatorPair() {
        assertEquals("🇱🇰", WhatsAppLink.flag("lk"))
        assertEquals("", WhatsAppLink.flag("x"))
    }
}
