package com.diegonmarcos.superapp.network

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2209 The Buds | Watch | Ring | Others pages: classification by device class and name, the declared empty state, the status line. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BtDevices2209Test {
    private fun d(name: String, major: Int = 0, device: Int = 0, connected: Boolean = false, battery: BtLinks.Battery = BtLinks.Battery(), seen: Long = 0L, profiles: List<String> = emptyList()) =
        BtDevices.Facts("AA:BB:${name.hashCode()}", name, major, device, connected, battery, profiles, seen)

    @Test fun `audio class devices are buds, by class and by name`() {
        assertEquals(BtDevices.Kind.BUDS, BtDevices.classify(d("X1", 0x0400, 0x0404)))   // wearable headset
        assertEquals(BtDevices.Kind.BUDS, BtDevices.classify(d("X2", 0x0400, 0x0418)))   // headphones
        assertEquals(BtDevices.Kind.BUDS, BtDevices.classify(d("Galaxy Buds2 Pro")))
        assertEquals(BtDevices.Kind.BUDS, BtDevices.classify(d("WF-1000XM5")))
        assertEquals("a car kit is audio but not buds", BtDevices.Kind.OTHERS, BtDevices.classify(d("Car", 0x0400, 0x0420)))
    }

    @Test fun `a wrist watch class or name is a watch`() {
        assertEquals(BtDevices.Kind.WATCH, BtDevices.classify(d("W", 0x0700, 0x0704)))
        assertEquals(BtDevices.Kind.WATCH, BtDevices.classify(d("Galaxy Watch7 (A1B2)")))
        assertEquals(BtDevices.Kind.WATCH, BtDevices.classify(d("Forerunner 265")))
    }

    @Test fun `a ring is recognised by its name (there is no ring class), not by words that merely contain ring`() {
        assertEquals(BtDevices.Kind.RING, BtDevices.classify(d("Galaxy Ring (1234)")))
        assertEquals(BtDevices.Kind.RING, BtDevices.classify(d("Oura Ring 4")))
        assertEquals(BtDevices.Kind.OTHERS, BtDevices.classify(d("Mirroring Display")))
        assertEquals(BtDevices.Kind.OTHERS, BtDevices.classify(d("Spring Speaker")))
    }

    @Test fun `everything else is Others and each device lands in exactly one kind`() {
        val all = listOf(d("Galaxy Buds2"), d("Galaxy Watch"), d("Galaxy Ring"), d("Kitchen Printer"), d("Keyboard K380"))
        val per = BtDevices.Kind.values().map { k -> k to BtDevices.of(k, all).map { it.name } }.toMap()
        assertEquals(listOf("Galaxy Buds2"), per[BtDevices.Kind.BUDS]); assertEquals(listOf("Galaxy Watch"), per[BtDevices.Kind.WATCH])
        assertEquals(listOf("Galaxy Ring"), per[BtDevices.Kind.RING]); assertEquals(listOf("Keyboard K380", "Kitchen Printer"), per[BtDevices.Kind.OTHERS])
        assertEquals(all.size, per.values.sumOf { it.size })
    }

    @Test fun `connected devices come first`() {
        val rows = BtDevices.of(BtDevices.Kind.BUDS, listOf(d("Buds A"), d("Buds B", connected = true)))
        assertEquals(listOf("Buds B", "Buds A"), rows.map { it.name })
    }

    @Test fun `no device of a kind gives the declared empty state, a device gives none`() {
        assertEquals("No watch paired", BtDevices.emptyText(BtDevices.Kind.WATCH, emptyList()))
        assertEquals("No buds paired", BtDevices.emptyText(BtDevices.Kind.BUDS, emptyList()))
        assertEquals("No ring paired", BtDevices.emptyText(BtDevices.Kind.RING, emptyList()))
        assertEquals("No other paired device", BtDevices.emptyText(BtDevices.Kind.OTHERS, emptyList()))
        assertNull(BtDevices.emptyText(BtDevices.Kind.WATCH, listOf(d("Galaxy Watch"))))
    }

    @Test fun `the status line reads connection, battery where reported and last seen`() {
        val zone = java.util.TimeZone.getTimeZone("UTC")
        assertEquals("Connected \u00b7 L 80% \u00b7 R 75% \u00b7 A2DP", BtDevices.line(d("B", connected = true, battery = BtLinks.Battery(left = 80, right = 75), profiles = listOf("A2DP")), zone))
        assertEquals("Connected \u00b7 60%", BtDevices.line(d("W", connected = true, battery = BtLinks.Battery(main = 60)), zone))
        assertEquals("Not connected \u00b7 last seen unknown", BtDevices.line(d("R"), zone))
        val seen = java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC")).apply { clear(); set(2026, 11, 18, 16, 24) }.timeInMillis
        assertEquals("Not connected \u00b7 last seen Dec 18, 16:24", BtDevices.line(d("R", seen = seen), zone))
        assertTrue("no made-up battery", !BtDevices.line(d("X", connected = true), zone).contains("%"))
    }
}
