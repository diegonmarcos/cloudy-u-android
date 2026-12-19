package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.C3Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** #2207 stage B: C3Date answers what java.time.LocalDate answered for every operation the pages use, over a span that holds leap days, month ends and year ends. */
class C3DateParityTest {
    private val days = (-800L..800L step 7).map { LocalDate.of(2026, 12, 19).plusDays(it) } + listOf(LocalDate.of(2024, 2, 29), LocalDate.of(2026, 1, 31), LocalDate.of(2000, 12, 31), LocalDate.of(1970, 1, 1), LocalDate.of(1969, 12, 31))

    private fun c(d: LocalDate) = C3Date.of(d.year, d.monthValue, d.dayOfMonth)

    @Test
    fun `every operation equals LocalDate`() {
        for (d in days) {
            val x = c(d)
            assertEquals(d.toString(), x.toString())
            assertEquals(d.toEpochDay(), x.toEpochDay)
            assertEquals(d.dayOfWeek.value, x.dayOfWeek.value)
            assertEquals(d.dayOfYear, x.dayOfYear)
            for (n in listOf(1L, 6L, 13L, 29L, 400L)) {
                assertEquals(d.plusDays(n).toString(), x.plusDays(n).toString()); assertEquals(d.minusDays(n).toString(), x.minusDays(n).toString())
            }
            for (n in listOf(1L, 2L, 11L, 13L)) {
                assertEquals("$d +$n m", d.plusMonths(n).toString(), x.plusMonths(n).toString()); assertEquals("$d -$n m", d.minusMonths(n).toString(), x.minusMonths(n).toString())
            }
            assertEquals(d.plusYears(1).toString(), x.plusYears(1).toString()); assertEquals(d.minusYears(1).toString(), x.minusYears(1).toString())
            assertEquals(d.withDayOfMonth(1).toString(), x.withDayOfMonth(1).toString())
            assertEquals(d.withDayOfYear(1).toString(), x.withDayOfYear(1).toString())
            assertEquals(d.isBefore(LocalDate.of(2026, 6, 1)), x.isBefore(C3Date.of(2026, 6, 1)))
            assertEquals(x, C3Date.parse(d.toString()))
        }
    }

    @Test
    fun `an invalid date is refused as LocalDate refuses it`() {
        for (bad in listOf("2026-02-30", "2026-13-01", "soon", "2026-1-1")) assertTrue(bad, runCatching { C3Date.parse(bad) }.isFailure)
    }
}
