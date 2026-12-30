package com.diegonmarcos.capitalfinterm

import java.net.URI
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2490 the common date and address reads answer as java.time and java.net did. */
class FinDatesParityTest {
    @Test
    fun utcDaysAndMinutesAreInstant() {
        val r = Random(2490)
        val seconds = listOf(0L, -1L, 86_399L, 86_400L) + (0 until 2000).map { r.nextLong(-2_000_000_000L, 4_000_000_000L) }
        val minute = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        val dmy = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        for (s in seconds) {
            val at = Instant.ofEpochSecond(s).atZone(ZoneOffset.UTC)
            assertEquals("$s", at.toLocalDate().toString(), utcDate(s).toString())
            assertEquals("$s", at.format(minute), utcMinute(s))
            assertEquals("$s", at.format(dmy), FxMatrix.dmy(utcDate(s)))
        }
    }

    @Test
    fun hostOfIsTheUriHost() {
        for (u in listOf("http://a.example", "https://a.example:8443/x?y=1", "http://10.0.0.1:80/", "http://u:p@a.example/x", "http://[::1]:8/x", "not an address", "")) {
            assertEquals(u, runCatching { URI(u).host }.getOrNull().orEmpty(), Mesh.hostOf(u))
        }
    }
}
