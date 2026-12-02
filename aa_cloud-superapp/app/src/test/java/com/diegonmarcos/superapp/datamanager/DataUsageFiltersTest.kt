package com.diegonmarcos.superapp.datamanager

import com.diegonmarcos.superapp.datamanager.DataUsageFilters.Apps
import com.diegonmarcos.superapp.datamanager.DataUsageFilters.Range
import com.diegonmarcos.superapp.datamanager.DataUsageFilters.State
import com.diegonmarcos.superapp.datamanager.DataUsageProvider.AppUsage
import com.diegonmarcos.superapp.datamanager.DataUsageProvider.Totals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** #2032 the Data Usage page's filters: every combination of Source, Apps and Range, on fakes (JVM). */
class DataUsageFiltersTest {
    private val t = Totals(mobileRx = 100, mobileTx = 20, wifiRx = 1000, wifiTx = 200)
    private val apps = listOf(
        AppUsage(1, "com.diegonmarcos.superapp", "SuperApp", Totals(mobileRx = 50, wifiRx = 10)),
        AppUsage(2, "com.whatsapp", "WhatsApp", Totals(mobileRx = 5, wifiRx = 500)),
        AppUsage(3, "cld.termux", "Termux", Totals(wifiRx = 7)),
        AppUsage(4, "org.mozilla.firefox", "Firefox", Totals(mobileRx = 70)),
    )

    @Test fun `source multi-select - All clears, the last chip off returns to All`() {
        var s = State()
        assertTrue(s.allSources && s.wifi && s.mobile)
        s = DataUsageFilters.toggle(s, DataUsageFilters.WIFI)
        assertTrue(s.wifi); assertFalse(s.mobile)
        s = DataUsageFilters.toggle(s, DataUsageFilters.sub(7))
        assertTrue(s.wifi && s.mobile && s.hasSub(7)); assertFalse(s.hasSub(8))
        s = DataUsageFilters.toggle(s, DataUsageFilters.WIFI)
        assertFalse(s.wifi); assertTrue(s.mobile)
        s = DataUsageFilters.toggle(s, DataUsageFilters.sub(7))
        assertTrue("the last chip off is All again", s.allSources)
        assertTrue(DataUsageFilters.toggle(State(sources = setOf("wifi", "sub:1")), null).allSources)
    }

    @Test fun `bytes and the summary view follow the selected transports`() {
        assertEquals(1320L, DataUsageFilters.bytes(t, State()))
        assertEquals(1200L, DataUsageFilters.bytes(t, State(sources = setOf("wifi"))))
        assertEquals(120L, DataUsageFilters.bytes(t, State(sources = setOf("sub:3"))))
        val v = DataUsageFilters.view(t, State(sources = setOf("sub:3")))
        assertEquals(0L, v.wifi); assertEquals(120L, v.mobile); assertEquals(100L, v.mobileRx)
    }

    @Test fun `apps filter combined with source - fleet vs phone, ranked by the selected bytes`() {
        assertEquals(listOf("com.whatsapp", "org.mozilla.firefox", "com.diegonmarcos.superapp", "cld.termux"),
            DataUsageFilters.apps(apps, State()).map { it.pkg })
        assertEquals(listOf("com.diegonmarcos.superapp", "cld.termux"), DataUsageFilters.apps(apps, State(apps = Apps.CLOUDY)).map { it.pkg })
        assertEquals(listOf("com.whatsapp", "org.mozilla.firefox"), DataUsageFilters.apps(apps, State(apps = Apps.PHONE)).map { it.pkg })
        // mobile only: Termux (Wi-Fi only) drops out, Firefox leads
        assertEquals(listOf("org.mozilla.firefox", "com.diegonmarcos.superapp", "com.whatsapp"),
            DataUsageFilters.apps(apps, State(sources = setOf("sub:1"))).map { it.pkg })
        assertEquals(listOf("com.diegonmarcos.superapp"), DataUsageFilters.apps(apps, State(sources = setOf("sub:1"), apps = Apps.CLOUDY)).map { it.pkg })
        assertEquals(listOf("com.diegonmarcos.superapp", "cld.termux"), DataUsageFilters.apps(apps, State(sources = setOf("wifi"), apps = Apps.CLOUDY)).map { it.pkg })
    }

    @Test fun `the per-app SIM note shows only when some but not all SIMs are selected`() {
        assertFalse(DataUsageFilters.perAppSimNote(State(), listOf(1, 2)))
        assertTrue(DataUsageFilters.perAppSimNote(State(sources = setOf("sub:1")), listOf(1, 2)))
        assertFalse(DataUsageFilters.perAppSimNote(State(sources = setOf("sub:1", "sub:2")), listOf(1, 2)))
        assertFalse(DataUsageFilters.perAppSimNote(State(sources = setOf("wifi")), listOf(1, 2)))
    }

    @Test fun `chip labels name SIM slots and eSIM profiles`() {
        assertEquals("SIM 1 · Vivo", DataUsageFilters.subLabel(0, false, 0, "Vivo"))
        assertEquals("eSIM 2", DataUsageFilters.subLabel(1, true, 2, ""))
    }

    @Test fun `range windows - today, this week, this month, last 7 and 30 days`() {
        val tz = TimeZone.getTimeZone("UTC")
        fun cal() = Calendar.getInstance(tz, Locale.UK).apply { firstDayOfWeek = Calendar.MONDAY }
        val now = cal().apply { set(2026, Calendar.DECEMBER, 2, 15, 30, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis   // a Wednesday
        fun day(d: Int, m: Int = Calendar.DECEMBER) = cal().apply { clear(); set(2026, m, d) }.timeInMillis
        assertEquals(day(2), DataUsageFilters.windowStart(Range.TODAY, now, cal()))
        assertEquals(day(30, Calendar.NOVEMBER), DataUsageFilters.windowStart(Range.THIS_WEEK, now, cal()))
        assertEquals(day(1), DataUsageFilters.windowStart(Range.THIS_MONTH, now, cal()))
        assertEquals(day(26, Calendar.NOVEMBER), DataUsageFilters.windowStart(Range.LAST_7, now, cal()))
        assertEquals(day(3, Calendar.NOVEMBER), DataUsageFilters.windowStart(Range.LAST_30, now, cal()))
        assertEquals(listOf("Today", "This week", "This month", "Last 7 days", "Last 30 days"), Range.values().map { it.label })
    }
}
