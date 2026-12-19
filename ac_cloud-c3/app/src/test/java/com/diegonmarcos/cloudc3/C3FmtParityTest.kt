package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.cloudc3.cloud.C3Fmt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** #2207 stage B: the pure number and date texts equal what String.format and SimpleDateFormat printed, value for value. */
class C3FmtParityTest {
    @Test
    fun `fixed equals the percent-f format, ties and negatives included`() {
        val vals = listOf(0.0, 0.05, 0.25, 0.5, 1.25, 1.35, 2.675, 99.95, 100.0, 1234.5678, 3.14159, -0.04, -1.25, -2.5, 1e9 / 3, 0.0001, 5e-7, 123456789.987)
        for (v in vals) for (n in 0..3) assertEquals("$v/$n", String.format(Locale.US, "%.${n}f", v), C3Fmt.fixed(v, n))
    }

    @Test
    fun `grouped equals percent-comma-d`() {
        for (v in listOf(0L, 7L, 999L, 1000L, 12345L, 1_234_567L, -1000L, -987_654_321L)) assertEquals("$v", String.format(Locale.US, "%,d", v), C3Fmt.grouped(v))
    }

    @Test
    fun `the date texts equal SimpleDateFormat in a zone`() {
        val ats = listOf(0L, 86_399_999L, 1_797_675_072_000L, 1_798_000_000_000L, 4_102_444_800_000L, 951_782_400_000L)
        for (zone in listOf("UTC", "Europe/Paris", "Asia/Kolkata", "America/Los_Angeles")) {
            val tz = TimeZone.getTimeZone(zone); val off: (Long) -> Long = { at -> tz.getOffset(at).toLong() }
            fun f(p: String, l: Locale, at: Long) = SimpleDateFormat(p, l).apply { timeZone = tz }.format(Date(at))
            for (at in ats) {
                assertEquals("$zone $at", f("yyyy-MM-dd HH:mm:ss", Locale.US, at), C3Clock.ymdHms(at, off))
                assertEquals("$zone $at", f("yyyyMMdd-HHmm", Locale.US, at), C3Clock.compactStamp(at, off))
                assertEquals("$zone $at", f("d MMM yyyy", Locale.ENGLISH, at), C3Clock.dMonY(at, off))
                assertEquals("$zone $at", f("d MMM yyyy HH:mm", Locale.ENGLISH, at), C3Clock.dMonYHm(at, off))
                assertEquals("$zone $at", f("HH:mm", Locale.US, at), C3Clock.hm(at, off))
            }
        }
    }

    @Test
    fun `an HTTP date reads as the SimpleDateFormat read it`() {
        val f = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") }
        for (s in listOf("Wed, 21 Oct 2026 07:28:00 GMT", "Sun, 01 Jan 2023 00:00:00 GMT", "Tue, 29 Feb 2028 23:59:59 GMT")) assertEquals(s, f.parse(s)!!.time, C3Clock.parseHttpDate(s))
        assertNull(C3Clock.parseHttpDate("tomorrow"))
    }
}
