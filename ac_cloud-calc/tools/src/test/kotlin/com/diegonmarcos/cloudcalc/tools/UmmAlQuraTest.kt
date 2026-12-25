package com.diegonmarcos.cloudcalc.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField

/** The bundled table against the JDK's HijrahDate, day by day over the whole range. */
class UmmAlQuraTest {
    @Test fun everyDayIsHijrahDate() {
        val first = HijrahDate.of(1300, 1, 1).toEpochDay()
        val last = HijrahDate.of(1600, 12, HijrahDate.of(1600, 12, 1).lengthOfMonth()).toEpochDay()
        for (n in first..last) {
            val h = HijrahDate.from(LocalDate.ofEpochDay(n))
            assertEquals("$n", Calendars.Ymd(h.get(ChronoField.YEAR_OF_ERA).toLong(), h.get(ChronoField.MONTH_OF_YEAR), h.get(ChronoField.DAY_OF_MONTH)), UmmAlQura.of(n))
        }
        assertNull(UmmAlQura.of(first - 1))
        assertNull(UmmAlQura.of(last + 1))
    }
}
