package org.fossify.phone.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppLinkTest {
    @Test fun digitsOnly() {
        assertEquals("34600123456", WhatsAppLink.digits("+34 (600)-123.456"))
        assertEquals("https://wa.me/34600123456", WhatsAppLink.build("34", "600 123-456", null))
    }

    @Test fun prefixIsAppliedToANationalNumberAndTheTrunkZeroDropped() {
        assertEquals("447911123456", WhatsAppLink.international("44", "07911 123456"))
        assertEquals("447911123456", WhatsAppLink.international("+44", "7911123456"))
    }

    @Test fun anInternationalNumberIgnoresThePicker() {
        assertEquals("34600123456", WhatsAppLink.international("44", "+34 600 123 456"))
        assertEquals("34600123456", WhatsAppLink.international("44", "0034 600 123 456"))
    }

    @Test fun textIsUrlEncodedWithPercent20ForSpaces() {
        assertEquals("https://wa.me/34600123456?text=Hi%20Ana%2C%20caf%C3%A9%20%26%20%C3%A7a%3F", WhatsAppLink.build("34", "600123456", "Hi Ana, café & ça?"))
        assertEquals("https://wa.me/34600123456", WhatsAppLink.build("34", "600123456", "   "))
        assertEquals("https://wa.me/34600123456", WhatsAppLink.build("34", "600123456", null))
        assertTrue(WhatsAppLink.build("34", "600123456", "a+b")!!.endsWith("?text=a%2Bb"))
    }

    @Test fun noNumberNoLink() {
        assertNull(WhatsAppLink.build("34", "", "hello"))
        assertNull(WhatsAppLink.build("34", "abc", null))
    }

    @Test fun prefixFromTheSimCountry() {
        assertEquals("34", WhatsAppLink.prefixFor("es"))
        assertEquals("44", WhatsAppLink.prefixFor("GB"))
        assertNull(WhatsAppLink.prefixFor("zz"))
        assertNull(WhatsAppLink.prefixFor(null))
    }

    @Test fun openPlanIsAChooserOnlyWhenBothAppsAreInstalled() {
        assertEquals(WhatsAppOpen.Plan.Browser, WhatsAppOpen.plan(emptyList()))
        assertEquals(WhatsAppOpen.Plan.Direct("com.whatsapp.w4b"), WhatsAppOpen.plan(listOf("com.whatsapp.w4b", "x")))
        assertEquals(WhatsAppOpen.Plan.Chooser(listOf("com.whatsapp", "com.whatsapp.w4b")), WhatsAppOpen.plan(listOf("com.whatsapp.w4b", "com.whatsapp")))
    }

    @Test fun savedNumbersDedupeNewestFirstAndRemove() {
        var l = WhatsAppSaved.add(emptyList(), "34600")
        l = WhatsAppSaved.add(l, "44791")
        l = WhatsAppSaved.add(l, "34600")
        assertEquals(listOf("34600", "44791"), l)
        assertEquals(l, WhatsAppSaved.decode(WhatsAppSaved.encode(l)))
        assertEquals(listOf("44791"), WhatsAppSaved.remove(l, "34600"))
        assertEquals(l, WhatsAppSaved.add(l, "abc"))
    }
}
