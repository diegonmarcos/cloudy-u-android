package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.C3Clock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** #2207 stage B: the pure clock texts equal what java.text printed (HH:mm and HH:mm:ss in the platform zone), including a zone with an offset and a day wrap. */
class C3ClockParityTest {
    @After fun reset() { C3Clock.offsetMs = { 0L } }

    @Test
    fun `HH mm and HH mm ss equal SimpleDateFormat in UTC and in a zone with an offset`() {
        val ats = listOf(0L, 1_797_675_072_000L, 1_797_724_799_999L, 1_797_724_800_000L, 86_399_000L)
        for (zone in listOf("UTC", "Europe/Paris", "Asia/Kolkata", "America/Los_Angeles")) {
            val tz = TimeZone.getTimeZone(zone)
            C3Clock.offsetMs = { at -> tz.getOffset(at).toLong() }
            for (at in ats) {
                val hm = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }.format(Date(at))
                val hms = SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = tz }.format(Date(at))
                assertEquals("$zone $at", hm, C3Clock.hm(at))
                assertEquals("$zone $at", hms, C3Clock.hms(at))
            }
        }
    }
}
