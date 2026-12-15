package com.diegonmarcos.superapp.network

import com.diegonmarcos.superapp.network.DataCategories.Cat
import com.diegonmarcos.superapp.network.DataCategories.Period
import com.diegonmarcos.superapp.network.DataCategories.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * #2127 Data usage details (Android's "Data usage details"): the categories, the windows of Day / Week / Month and the fold of
 * per-app NetworkStats bytes into the stacked bars and the "By category" list.
 *   D1 the seven categories of Android's list, in its order, each with an icon, a label and a colour
 *   D2 packages map to their category (exact lists, then the name's word fragments, else Other)
 *   D3 the windows: Day = the hours so far, Week = seven days, Month = the days so far; contiguous, the last one ends now
 *   D4 the fold: per-bucket sums, the total, percentages, rows sorted by size with the seven categories always present
 */
class DataCategories2127Test {
    private val zone = ZoneId.of("Europe/Madrid")
    private val now = ZonedDateTime.of(2026, 12, 15, 14, 30, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun `D1 the seven categories in Android's order`() {
        assertEquals(listOf("VPN & Security", "Browsing", "Streaming", "Social", "Downloads & updates", "Calls", "Other"), Cat.values().map { it.label })
        assertTrue(Cat.values().all { it.glyph.isNotBlank() })
        assertEquals(7, Cat.values().map { it.color }.toSet().size)
        assertEquals(listOf("Day", "Week", "Month"), Period.values().map { it.label })
    }

    @Test fun `D2 packages map to categories`() {
        val want = mapOf(
            "com.wireguard.android" to Cat.VPN_SECURITY, "com.x8bit.bitwarden" to Cat.VPN_SECURITY, "ch.protonvpn.android" to Cat.VPN_SECURITY,
            "com.diegonmarcos.cloudvault" to Cat.VPN_SECURITY, "com.example.fastvpn" to Cat.VPN_SECURITY,
            "com.android.chrome" to Cat.BROWSING, "org.mozilla.firefox" to Cat.BROWSING, "com.diegonmarcos.cloudbrowser" to Cat.BROWSING,
            "com.google.android.youtube" to Cat.STREAMING, "com.spotify.music" to Cat.STREAMING, "com.netflix.mediaclient" to Cat.STREAMING,
            "com.diegonmarcos.cloudmedia" to Cat.OTHER, "org.videolan.vlc" to Cat.STREAMING,
            "com.whatsapp" to Cat.SOCIAL, "org.telegram.messenger" to Cat.SOCIAL, "com.instagram.android" to Cat.SOCIAL,
            "com.android.vending" to Cat.DOWNLOADS, "com.android.providers.downloads" to Cat.DOWNLOADS, "org.fdroid.fdroid" to Cat.DOWNLOADS,
            "com.google.android.dialer" to Cat.CALLS, "us.zoom.videomeetings" to Cat.CALLS, "com.google.android.apps.tachyon" to Cat.CALLS,
            "com.diegonmarcos.superapp" to Cat.OTHER, "com.google.android.gms" to Cat.OTHER, "com.foo.bar" to Cat.OTHER,
        )
        for ((pkg, cat) in want) assertEquals(pkg, cat, DataCategories.categoryOf(pkg))
    }

    @Test fun `D3 the day tab is the hours so far`() {
        val w = DataCategories.windows(Period.DAY, now, zone)
        assertEquals(15, w.size)
        assertEquals(now, w.last().endMs)
        assertEquals(listOf("00", "06", "12"), w.map { it.label }.filter { it.isNotBlank() })
        assertTrue(w.zipWithNext().all { (a, b) -> a.endMs == b.startMs })
        assertEquals(ZonedDateTime.of(2026, 12, 15, 0, 0, 0, 0, zone).toInstant().toEpochMilli(), w.first().startMs)
    }

    @Test fun `D3 the week tab is seven days ending today and the month tab the days so far`() {
        val w = DataCategories.windows(Period.WEEK, now, zone)
        assertEquals(listOf("Wed", "Thu", "Fri", "Sat", "Sun", "Mon", "Tue"), w.map { it.label })
        assertEquals(now, w.last().endMs)
        assertTrue(w.zipWithNext().all { (a, b) -> a.endMs == b.startMs })
        val m = DataCategories.windows(Period.MONTH, now, zone)
        assertEquals(15, m.size)
        assertEquals(ZonedDateTime.of(2026, 12, 1, 0, 0, 0, 0, zone).toInstant().toEpochMilli(), m.first().startMs)
        assertEquals(now, m.last().endMs)
        assertTrue(m.zipWithNext().all { (a, b) -> a.endMs == b.startMs })
        // a DST day is 23 or 25 hours long, never a fixed 24
        val dst = ZonedDateTime.of(2026, 3, 29, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val d = DataCategories.windows(Period.MONTH, dst, zone).last()
        assertEquals(12L * 3600_000 - 3600_000, d.endMs - d.startMs)
    }

    @Test fun `D4 the fold`() {
        val w = DataCategories.windows(Period.WEEK, now, zone)
        val apps = w.indices.map { i ->
            if (i == 6) listOf("com.android.chrome" to 600L, "com.whatsapp" to 300L, "com.foo.bar" to 100L, "com.google.android.youtube" to 0L)
            else if (i == 5) listOf("com.android.chrome" to 400L, "com.android.vending" to 600L)
            else emptyList()
        }
        val r = DataCategories.report(Period.WEEK, Source.MOBILE, w, apps)
        assertEquals(2000L, r.total)
        assertEquals(7, r.buckets.size); assertEquals(1000L, r.buckets[6].total); assertEquals(1000L, r.buckets[5].total)
        assertEquals(7, r.rows.size)
        assertEquals(listOf(Cat.BROWSING, Cat.DOWNLOADS, Cat.SOCIAL, Cat.OTHER), r.rows.take(4).map { it.cat })
        assertEquals(listOf(1000L, 600L, 300L, 100L), r.rows.take(4).map { it.bytes })
        assertEquals(listOf(50, 30, 15, 5), r.rows.take(4).map { it.percent })
        assertEquals(0.5f, r.rows.first().frac, 0.0001f)
        assertEquals(setOf(Cat.VPN_SECURITY, Cat.STREAMING, Cat.CALLS), r.rows.drop(4).map { it.cat }.toSet())
        assertTrue(r.rows.drop(4).all { it.bytes == 0L && it.percent == 0 })
        assertEquals(Cat.values().toSet(), r.rows.map { it.cat }.toSet())
    }

    @Test fun `D4 an empty period is zeros, never a division by zero`() {
        val w = DataCategories.windows(Period.DAY, now, zone)
        val r = DataCategories.report(Period.DAY, Source.ALL, w, w.map { emptyList() })
        assertEquals(0L, r.total); assertTrue(r.rows.all { it.bytes == 0L && it.percent == 0 && it.frac == 0f })
        assertEquals(0, DataCategories.percent(5, 0))
    }
}
