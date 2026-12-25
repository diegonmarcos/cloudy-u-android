package com.diegonmarcos.fleet.platform

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #2361 runs on the JVM and on Kotlin/Wasm: the expected texts are java.time's and java.math's. */
class PlatformGroundworkTest {
    @Test fun calendarZonesAndInstants() {
        val at = FleetCalendar.parseInstant("2026-07-01T12:00:00Z")!!
        assertEquals(-4 * 3_600_000L, FleetCalendar.offsetMs("America/New_York", at))
        assertEquals(3_600_000L, FleetCalendar.offsetMs("Europe/Paris", FleetCalendar.parseInstant("2026-01-15T00:00:00Z")!!))
        assertEquals(at, FleetCalendar.parseInstant("2026-07-01T14:00:00+02:00"))
        assertEquals(at, FleetCalendar.parseLocal("2026-07-01T08:00:00", "America/New_York"))
        assertEquals(at, FleetCalendar.millisOf(FleetDate.of(2026, 7, 1), 8, 0, 0, "America/New_York"))
        assertEquals("2026-07-02", FleetCalendar.dateAt(at, "Pacific/Auckland").toString())
        assertEquals(8 * 3600, FleetCalendar.secondOfDay(at, "America/New_York"))
        assertTrue(FleetCalendar.systemZone().isNotEmpty())
        assertNull(FleetCalendar.parseInstant("not a date"))
        assertFailsWith<Exception> { FleetCalendar.offsetMs("Mars/Olympus", at) }
    }

    @Test fun bigDecimalsAreExact() {
        assertEquals("0.3", (FleetBig.of("0.1") + FleetBig.of("0.2")).toString())
        assertEquals("1.01", FleetBig.of("1.005").setScale(2).toString())
        assertEquals("-3", FleetBig.of("-2.5").setScale(0).toString())
        assertEquals("0.333333", FleetBig.of(1).div(FleetBig.of(3), 6).toString())
        assertEquals("-0.6667", FleetBig.of("-2").div(FleetBig.of("3"), 4).toString())
        assertEquals("121932631112635269000000", (FleetBig.of("123456789000") * FleetBig.of("987654321000")).toString())
        assertEquals("0.00000015", FleetBig.of("1.5E-7").toString())
        assertEquals("1500", FleetBig.of("1.5E3").toString())
        assertEquals(FleetBig.of("2.50"), FleetBig.of("2.5"))
        assertTrue(FleetBig.of("10") > FleetBig.of("9.999"))
        assertFailsWith<NumberFormatException> { FleetBig.of("1,5") }
    }

    @Test fun amountsAndPercentages() {
        assertEquals("1,234,567.50", FleetFmt.number(1234567.5, 2))
        assertEquals("-\$1,000.00", FleetFmt.currency(-1000.0, "\$"))
        assertEquals("1.234,50 €", FleetFmt.currency(1234.5, "€", locale = FleetLocale.DE))
        assertEquals("12.3%", FleetFmt.percent(0.1234, 1))
        assertEquals("0.00", FleetFmt.number(-0.0001, 2))
    }

    @Test fun theBearerGoesToThePublicLegOnlyAndIsNeverPrinted() = runTest {
        val p = FixtureAppPlatform()
        FleetRoute(listOf("http://mesh.internal:1"), "https://pub.example/api/").get(p.http, "/x", bearer = "s3cret")
        assertEquals(listOf(null, "s3cret"), p.requests.map { it.bearer })
        assertFalse(p.requests.last().toString().contains("s3cret"))
    }

    @Test fun filesStoresAndActions() = runTest {
        val p = FixtureAppPlatform()
        p.files.writeText("a/b.txt", "v")
        assertEquals("v", p.files.readText("a/b.txt"))
        assertTrue(p.files.delete("a/b.txt"))
        assertFailsWith<IllegalArgumentException> { p.files.read("../x") }
        p.kv("s").putInt("n", 3)
        assertEquals(3, p.kv("s").getInt("n", 0))
        p.secure("s").putString("k", "v")
        assertNull(p.kv("s").getString("k"))
        p.actions.copy("l", "t"); p.actions.share("t"); p.actions.openUrl("https://x.example")
        assertEquals(listOf("copy l|t", "share |t", "open https://x.example"), p.actions.log)
    }
}
