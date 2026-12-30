package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.PureCodec
import java.math.BigDecimal
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2490 what replaced the java calls of the files moved to commonMain answers as those calls did. */
class FinPortParityTest {
    private val utcMin = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm'Z'", Locale.ROOT)

    @Test
    fun offsetTimesReadAsOffsetDateTimeDid() {
        val texts = listOf(
            "2026-10-30T08:30:00-04:00", "2026-10-30T23:59:59+14:00", "2026-12-31T22:00-05:00", "2027-01-01T00:15:30.250+01:00", "2026-03-01T00:00:00Z",
            "2026-03-01t00:00:00z", "2028-02-29T12:00:00+05:45", "2026-10-30T08:30:00+01:02:03", "2026-10-30T08:30:00-0400", "2026-10-30T08:30:00",
            "2026-02-30T08:30:00Z", "2026-10-30T24:00:00Z", "2026-10-30T08:61:00Z", "2026-10-30T08:30:00+19:00", "2026-10-30 08:30:00Z", "soon", "",
        )
        for (t in texts) {
            val old = runCatching { OffsetDateTime.parse(t).atZoneSameInstant(ZoneOffset.UTC).format(utcMin) }.getOrNull()
            assertEquals(t, old, Feeds.utc(t))
        }
        assertEquals("2026-10-30", Feeds.utc("2026-10-30"))
    }

    @Test
    fun calendarStampsReadAsTheZonedClockDid() {
        // the two New York clock changes (a time that does not exist, one that happens twice) and other zones
        val cases = listOf(
            "20260308" to "023000", "20261101" to "013000", "20261110" to "083000", "20261231" to "235900",
        )
        val zones = listOf("US-Eastern" to "America/New_York", "America/New_York" to "America/New_York", "Europe/London" to "Europe/London", "Asia/Tokyo" to "Asia/Tokyo", "Not/AZone" to "Z")
        for ((day, time) in cases) for ((id, zone) in zones) {
            val d = LocalDate.parse(day, DateTimeFormatter.BASIC_ISO_DATE)
            val local = LocalDateTime.of(d.year, d.month, d.dayOfMonth, time.substring(0, 2).toInt(), time.substring(2, 4).toInt())
            val old = local.atZone(ZoneId.of(zone)).withZoneSameInstant(ZoneOffset.UTC).format(utcMin)
            assertEquals("$id $day $time", old, Feeds.icsTs("DTSTART;TZID=$id:${day}T$time"))
        }
        assertEquals("2026-11-10T08:30Z", Feeds.icsTs("DTSTART:20261110T083000Z"))
        assertEquals("2026-11-10", Feeds.icsTs("DTSTART;VALUE=DATE:20261110"))
    }

    @Test
    fun pageDatesReadAsTheEnglishFormatterDid() {
        val f = DateTimeFormatter.ofPattern("d-MMMM-yyyy", Locale.ENGLISH)
        for (month in listOf("January", "February", "April", "December", "january", "Jan", "Maret")) for (day in listOf(0, 1, 28, 29, 30, 31, 32)) for (year in listOf(2026, 2028)) {
            val text = "$day-$month-$year"
            assertEquals(text, runCatching { LocalDate.parse(text, f).toString() }.getOrDefault(""), englishDate(day, month, year))
        }
    }

    @Test
    fun localTimesReadAsLocalDateTimeDid() {
        for (t in listOf("2026-10-30T08:30", "2026-10-30T08:30:59", "2028-02-29T00:00", "2026-02-29T00:00", "2026-10-30", "2026-10-30T8:30", "")) {
            val old = runCatching { LocalDateTime.parse(t).toEpochSecond(ZoneOffset.UTC) }.getOrNull()
            assertEquals(t, old, runCatching { localSeconds(t) }.getOrNull())
        }
    }

    @Test
    fun figuresTrimAndRoundAsBefore() {
        for (v in listOf(0.0, -0.0, -0.00001, 1.5, 100.0, 1200.0, 0.00005, 9999.99995, -3.1, 0.1234)) {
            val text = finFmt("%.4f", v)
            assertEquals(text, BigDecimal(text).stripTrailingZeros().toPlainString(), Engine.trimmed(text))
        }
        for (v in listOf(0.5, -0.5, 1.5, -1.5, 2.4999, 1e19, -1e19, Double.NaN)) assertEquals("$v", Math.round(v), javaRound(v))
    }

    @Test
    fun formValuesEncodeAsUrlEncoderDid() {
        val s = "a b+c/d?e=f&g%h~i*j-k_l.m é € ^SPX"
        assertEquals(URLEncoder.encode(s, "UTF-8"), PureCodec.encode(s))
    }

    @Test
    fun quoteAddressesAreThoseUrlEncoderMade() {
        val decl = QuotesDecl.parse(DataFiles.quotesJson)
        val symbols = QuotesSnapshot.parse(DataFiles.quotesSnapshotJson).quotes.keys + decl.classes.flatMap { c -> c.roots.mapNotNull { it.front } }
        assertEquals(symbols.map { URLEncoder.encode(it, "UTF-8") }, symbols.map { PureCodec.encode(it) })
    }
}
