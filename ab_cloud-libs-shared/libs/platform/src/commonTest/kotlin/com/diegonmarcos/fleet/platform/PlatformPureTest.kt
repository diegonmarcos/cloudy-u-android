package com.diegonmarcos.fleet.platform

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * #2216 the pure code of libs:platform; this one file runs on the JVM (testDebugUnitTest) and on Kotlin/Wasm (wasmJsBrowserTest). Every expected text below is what the JVM prints for the same call (String.format(Locale.ROOT, ...),
 * java.time.LocalDate, URLEncoder), so the two targets print the same.
 */
class PlatformPureTest {
    @Test fun formatMatchesJava() {
        assertEquals("3.14", "%.2f".fleetFormat(3.14159))
        assertEquals("1.01", "%.2f".fleetFormat(1.005 + 1e-9))
        assertEquals("-5%", "-%1\$d%%".fleetFormat(5))
        assertEquals("a=1 b=x", "a=%d b=%s".fleetFormat(1, "x"))
        assertEquals("x 1", "%2\$s %1\$d".fleetFormat(1, "x"))
        assertEquals("1,234,567", "%,d".fleetFormat(1234567))
        assertEquals("   42", "%5d".fleetFormat(42))
        assertEquals("42   |", "%-5d|".fleetFormat(42))
        assertEquals("00042", "%05d".fleetFormat(42))
        assertEquals("ff", "%x".fleetFormat(255))
        assertEquals("ffffffff", "%x".fleetFormat(-1))
        assertEquals("FF", "%X".fleetFormat(255))
        assertEquals("1.500000", "%f".fleetFormat(1.5))
        assertEquals("+3", "%+d".fleetFormat(3))
        assertEquals("1,234.50", "%,.2f".fleetFormat(1234.5))
        assertEquals("ab", "%.2s".fleetFormat("abc"))
        assertEquals("line\n", "line%n".fleetFormat())
        assertFailsWith<IllegalArgumentException> { "%d".fleetFormat("x") }
        assertFailsWith<IllegalArgumentException> { "%e".fleetFormat(1.0) }
    }

    @Test fun fixedAndGrouped() {
        assertEquals("0.0", FleetFmt.fixed(0.0, 1))
        assertEquals("-0.5", FleetFmt.fixed(-0.5, 1))
        assertEquals("NaN", FleetFmt.fixed(Double.NaN, 2))
        assertEquals("-1,000", FleetFmt.grouped(-1000))
    }

    @Test fun datesMatchLocalDate() {
        assertEquals("2024-02-29", FleetDate.of(2024, 1, 31).plusMonths(1).toString())
        assertEquals("2023-02-28", FleetDate.of(2024, 2, 29).minusYears(1).toString())
        assertEquals(19723L, FleetDate.parse("2024-01-01").toEpochDay)
        assertEquals(1, FleetDate.parse("2024-01-01").dayOfWeek.value)
        assertFailsWith<IllegalArgumentException> { FleetDate.of(2023, 2, 29) }
        assertEquals("2026-10-21 07:28", PureCodec.isoMinute(FleetClock.parseHttpDate("Wed, 21 Oct 2026 07:28:00 GMT")!!))
        assertNull(PureCodec.parseIsoDate("2026-02-30"))
    }

    @Test fun codecMatchesUrlEncoder() {
        assertEquals("a+b%26c%3D%E2%82%AC*-._", PureCodec.encode("a b&c=€*-._"))
        assertEquals("a b&c=€", PureCodec.decode("a+b%26c%3D%E2%82%AC"))
        assertFailsWith<IllegalArgumentException> { PureCodec.decode("%G1") }
    }

    @Test fun pathsCannotLeaveTheRoot() {
        assertEquals("a/b.txt", FleetPaths.safe("./a//b.txt"))
        assertFailsWith<IllegalArgumentException> { FleetPaths.safe("../x") }
        assertFailsWith<IllegalArgumentException> { FleetPaths.safe("/etc/passwd") }
    }

    @Test fun fixturePlatformAnswersOnlyItsReplies() = runTest {
        val p = FixtureAppPlatform(replies = mapOf("https://x/a" to FleetReply(200, "ok")), docs = MapDocs(mapOf("d" to "1")))
        assertEquals("ok", p.http.get("https://x/a").body)
        val miss = p.http.get("https://x/b")
        assertEquals(-1, miss.code)
        assertTrue(miss.body.startsWith("no fixture"))
        assertEquals(2, p.requests.size)
        assertEquals("1", p.docs.require("d"))
        p.kv("s").putBoolean("on", true)
        assertTrue(p.kv("s").getBoolean("on", false))
        p.files.writeText("n/a.md", "x")
        assertEquals(listOf(FleetFile("n", 0, true)), p.files.list(""))
        assertEquals("x", p.files.readText("n/a.md"))
        assertTrue(p.media.still() is Availability.Unavailable)
    }

    @Test fun routeFallsBackAndNamesEveryLeg() = runTest {
        val p = FixtureAppPlatform(replies = mapOf("https://pub.example/api/x" to FleetReply(200, "B")))
        val r = FleetRoute(listOf("http://mesh.internal:1/"), "https://pub.example/api").get(p.http, "/x")
        assertEquals(FleetRoute.Result.Body("B", "https://pub.example/api"), r)
        val f = FleetRoute(listOf("http://mesh.internal:1"), null).get(p.http, "/x") as FleetRoute.Result.Failed
        assertTrue(f.why.startsWith("mesh.internal:1: no fixture"))
    }

    @Test fun onlyDeclaredOriginsPersistSecrets() {
        val declared = setOf("https://own.example.test")
        assertTrue(SecretOrigins.mayPersist("https://own.example.test", declared))
        for (o in listOf("https://shared.example.test", "http://own.example.test", "https://own.example.test.evil.example", "https://example.test",
            "http://localhost:9876", "null", "")) {
            assertTrue(!SecretOrigins.mayPersist(o, declared), o)
        }
        assertTrue(!SecretOrigins.mayPersist("https://own.example.test", emptySet()))
    }
}
