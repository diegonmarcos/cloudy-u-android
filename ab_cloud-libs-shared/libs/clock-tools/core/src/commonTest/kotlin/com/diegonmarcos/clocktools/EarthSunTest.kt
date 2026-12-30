package com.diegonmarcos.clocktools

import com.diegonmarcos.clocktools.EarthSun.City
import com.diegonmarcos.clocktools.EarthSun.Pick
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant

/**
 * #2034 the World clock's day/night map and globe: the sub-solar point against published equinox / solstice instants and
 * the equation of time, the lit / dark sides and the twilight band, the map's place <-> pixel mapping, tap-to-city hit
 * testing (nearest within the radius, a second tap on the pin removes it), the one zone list both edit, and the globe's
 * projection and pixel renderer.
 */
class EarthSunTest {
    private fun utc(y: Int, mo: Int, d: Int, h: Int, mi: Int) = LocalDateTime(y, mo, d, h, mi).toInstant(TimeZone.UTC).toEpochMilliseconds()
    private fun near(what: String, expected: Double, actual: Double, tol: Double) =
        assertTrue(abs(expected - actual) <= tol, "$what: expected $expected ± $tol, got $actual")

    // ── the sub-solar point ─────────────────────────────────────────────────────────────────

    @Test fun `at the March equinox the sun is over the equator`() {
        // 2024-03-20 03:06 UTC: the sun crosses the equator northward; local apparent noon is in the Pacific, ~135° E
        val s = EarthSun.subsolar(utc(2024, 3, 20, 3, 6))
        near("declination", 0.0, s.lat, 0.1)
        near("longitude", 135.4, s.lon, 0.5)
    }

    @Test fun `at the solstices the sun is over the tropics`() {
        near("June solstice", 23.44, EarthSun.subsolar(utc(2024, 6, 20, 20, 51)).lat, 0.05)
        near("December solstice", -23.44, EarthSun.subsolar(utc(2024, 12, 21, 9, 21)).lat, 0.05)
        near("September equinox", 0.0, EarthSun.subsolar(utc(2024, 9, 22, 12, 44)).lat, 0.1)
    }

    @Test fun `the longitude follows UTC and the equation of time`() {
        // early November the sun is ~16.4 min fast: at 12:00 UTC it has passed Greenwich by ~4.1°
        near("3 Nov 12:00 UTC", -4.1, EarthSun.subsolar(utc(2024, 11, 3, 12, 0)).lon, 0.3)
        // mid February it is ~14.2 min slow: ~3.5° east
        near("11 Feb 12:00 UTC", 3.55, EarthSun.subsolar(utc(2025, 2, 11, 12, 0)).lon, 0.3)
        // six hours later it is 90° further west
        val a = EarthSun.subsolar(utc(2024, 11, 3, 12, 0)).lon
        val b = EarthSun.subsolar(utc(2024, 11, 3, 18, 0)).lon
        near("six hours", -90.0, EarthSun.wrap(b - a), 0.1)
        near("midnight UTC is over the date line", 180.0, abs(EarthSun.subsolar(utc(2024, 6, 20, 0, 0)).lon), 1.0)
    }

    // ── day, night and twilight ─────────────────────────────────────────────────────────────

    @Test fun `the sub-solar point is noon, its antipode midnight, a quarter round the horizon`() {
        val sun = EarthSun.Point(10.0, 30.0)
        near("overhead", 90.0, EarthSun.elevation(10.0, 30.0, sun), 1e-6)
        near("antipode", -90.0, EarthSun.elevation(-10.0, -150.0, sun), 1e-6)
        near("terminator", 0.0, EarthSun.elevation(0.0, 30.0 + 90.0, EarthSun.Point(0.0, 30.0)), 1e-6)
    }

    @Test fun `light is 1 by day, 0 by night and a smooth step through twilight`() {
        assertEquals(1.0, EarthSun.light(5.0), 0.0)
        assertEquals(1.0, EarthSun.light(EarthSun.TWILIGHT_HIGH), 0.0)
        assertEquals(0.0, EarthSun.light(-20.0), 0.0)
        assertEquals(0.0, EarthSun.light(EarthSun.TWILIGHT_LOW), 0.0)
        assertEquals(0.5, EarthSun.light((EarthSun.TWILIGHT_LOW + EarthSun.TWILIGHT_HIGH) / 2), 1e-9)
        assertTrue(EarthSun.light(-3.0) > EarthSun.light(-9.0))
        assertTrue(EarthSun.light(-3.0) < 1.0 && EarthSun.light(-9.0) > 0.0)
    }

    @Test fun `Madrid at noon is day and at midnight is night, Tokyo the other way`() {
        assertTrue(EarthSun.isDay(40.4, -3.7, utc(2026, 6, 21, 12, 0)))
        assertFalse(EarthSun.isDay(40.4, -3.7, utc(2026, 6, 21, 0, 0)))
        assertFalse(EarthSun.isDay(35.7, 139.7, utc(2026, 6, 21, 15, 0)))
        assertTrue(EarthSun.isDay(35.7, 139.7, utc(2026, 6, 21, 3, 0)))
        // the June midnight sun north of the Arctic circle, the polar night south of the Antarctic one
        assertTrue(EarthSun.isDay(78.2, 15.6, utc(2026, 6, 21, 0, 0)))
        assertFalse(EarthSun.isDay(-77.8, 166.7, utc(2026, 6, 21, 0, 0)))
    }

    @Test fun `the night mask is dark opposite the sun and clear under it`() {
        val sun = EarthSun.Point(0.0, 0.0)
        val w = 36; val h = 18
        val m = EarthSun.nightMask(w, h, sun)
        assertEquals(w * h, m.size)
        assertEquals(0, m[(h / 2) * w + w / 2], "under the sun")
        assertEquals(255, m[(h / 2) * w + 0], "opposite the sun")
        // a cell just past the terminator is in between
        val cells = (0 until w).map { m[(h / 2) * w + it] }
        assertTrue(cells.any { it in 1..254 }, "a twilight cell")
    }

    // ── the map and its taps ────────────────────────────────────────────────────────────────

    private val tokyo = City("Asia/Tokyo", "Tokyo", 35.68, 139.69)
    private val osaka = City("Asia/Tokyo", "Osaka", 34.69, 135.50)
    private val madrid = City("Europe/Madrid", "Madrid", 40.42, -3.70)
    private val auckland = City("Pacific/Auckland", "Auckland", -36.85, 174.76)
    private val apia = City("Pacific/Apia", "Apia", -13.83, -171.77)
    private val cat = listOf(tokyo, osaka, madrid, auckland, apia)
    private val w = 720.0; private val h = 360.0

    @Test fun `places map to pixels and back`() {
        val (x, y) = EarthSun.toMap(40.42, -3.70, w, h)
        near("x", (180 - 3.70) * 2, x, 1e-9); near("y", (90 - 40.42) * 2, y, 1e-9)
        val p = EarthSun.fromMap(x, y, w, h)
        near("lat", 40.42, p.lat, 1e-9); near("lon", -3.70, p.lon, 1e-9)
        assertEquals(0.0, EarthSun.toMap(90.0, -180.0, w, h).second, 0.0)
    }

    @Test fun `a tap near a city adds the nearest one within the radius, a tap far from all does nothing`() {
        val (x, y) = EarthSun.toMap(35.0, 139.0, w, h)
        assertEquals(Pick.Add(tokyo), EarthSun.pick(emptyList(), cat, emptyList(), x, y, w, h, 12.0))
        val (fx, fy) = EarthSun.toMap(-60.0, -40.0, w, h)
        assertEquals(Pick.Nothing, EarthSun.pick(emptyList(), cat, emptyList(), fx, fy, w, h, 12.0))
        // the radius is a limit: Madrid is ~9 px from here, outside a 5 px radius
        val (mx, my) = EarthSun.toMap(40.42 + 4.5, -3.70, w, h)
        assertEquals(Pick.Nothing, EarthSun.pick(emptyList(), cat, emptyList(), mx, my, w, h, 5.0))
        assertEquals(Pick.Add(madrid), EarthSun.pick(emptyList(), cat, emptyList(), mx, my, w, h, 10.0))
    }

    @Test fun `a second tap on a pinned city removes it`() {
        val (x, y) = EarthSun.toMap(35.68, 139.69, w, h)
        val first = EarthSun.pick(emptyList(), cat, emptyList(), x, y, w, h, 12.0)
        val zones = EarthSun.toggle(listOf("Europe/Madrid"), first)
        assertEquals(listOf("Europe/Madrid", "Asia/Tokyo"), zones)
        val second = EarthSun.pick(listOf(tokyo, madrid), cat, zones, x, y, w, h, 12.0)
        assertEquals(Pick.Remove(tokyo), second)
        assertEquals(listOf("Europe/Madrid"), EarthSun.toggle(zones, second))
    }

    @Test fun `a tap on a neighbouring city beside a pin adds that city, a tap on the pin still removes it`() {
        val paris = City("Europe/Paris", "Paris", 48.86, 2.35)
        val europe = listOf(madrid, paris)
        // Madrid is pinned and within the (wide) radius of a tap on Paris; Paris is nearer, so it is added
        val (px, py) = EarthSun.toMap(48.86, 2.35, w, h)
        assertEquals(Pick.Add(paris), EarthSun.pick(listOf(madrid), europe, listOf("Europe/Madrid"), px, py, w, h, 40.0))
        val (mx, my) = EarthSun.toMap(40.42, -3.70, w, h)
        assertEquals(Pick.Remove(madrid), EarthSun.pick(listOf(madrid), europe, listOf("Europe/Madrid"), mx, my, w, h, 40.0))
        // a pin with no catalogue city near the tap is removed (the host's catalogue may not list it)
        assertEquals(Pick.Remove(madrid), EarthSun.pick(listOf(madrid), listOf(paris), listOf("Europe/Madrid"), mx, my, w, h, 12.0))
    }

    @Test fun `a city whose zone is already chosen is not added twice`() {
        val (x, y) = EarthSun.toMap(34.69, 135.50, w, h)
        val p = EarthSun.pick(listOf(tokyo), cat, listOf("Asia/Tokyo"), x, y, w, h, 6.0)
        assertEquals(Pick.Already(osaka), p)
        assertEquals(listOf("Asia/Tokyo"), EarthSun.toggle(listOf("Asia/Tokyo"), p))
        assertEquals(listOf("Asia/Tokyo"), EarthSun.toggle(listOf("Asia/Tokyo"), Pick.Add(osaka)))
    }

    @Test fun `hit testing wraps round the date line`() {
        // a tap at the far right edge reaches Apia (171.77° W), at the far left
        val (x, y) = EarthSun.toMap(-13.83, 179.9, w, h)
        assertEquals(Pick.Add(apia), EarthSun.pick(emptyList(), listOf(apia), emptyList(), x, y, w, h, 20.0))
        near("across the line", 2 * (180 - 171.77 + 0.1), EarthSun.mapDistance(x, y, EarthSun.toMap(-13.83, -171.77, w, h).first, y, w), 1e-6)
    }

    // ── the globe ───────────────────────────────────────────────────────────────────────────

    @Test fun `the centre of the globe is the yaw and pitch, the far side is hidden`() {
        val c = EarthSun.project(20.0, 40.0, 40.0, 20.0)
        near("x", 0.0, c[0], 1e-9); near("y", 0.0, c[1], 1e-9); near("z", 1.0, c[2], 1e-9)
        assertTrue(EarthSun.project(0.0, 50.0, 0.0, 0.0)[0] > 0, "east is right")
        assertTrue(EarthSun.project(30.0, 0.0, 0.0, 0.0)[1] > 0, "north is up")
        assertTrue(EarthSun.project(-20.0, -140.0, 40.0, 20.0)[2] < 0, "the antipode is behind")
    }

    @Test fun `unproject inverts project on the visible side`() {
        for ((lat, lon) in listOf(10.0 to 20.0, -35.0 to 60.0, 50.0 to -10.0)) {
            val v = EarthSun.project(lat, lon, 15.0, 25.0)
            assertTrue(v[2] > 0)
            val p = EarthSun.unproject(v[0], v[1], 15.0, 25.0)!!
            near("lat", lat, p.lat, 1e-6); near("lon", lon, p.lon, 1e-6)
        }
        assertNull(EarthSun.unproject(0.9, 0.9, 0.0, 0.0))
        assertEquals(EarthSun.MAX_PITCH, EarthSun.clampPitch(120.0), 0.0)
        assertEquals(-EarthSun.MAX_PITCH, EarthSun.clampPitch(-120.0), 0.0)
    }

    @Test fun `the rendered globe shows the day texture under the sun and the night texture opposite`() {
        val day = IntArray(8 * 4) { 0xFF0000FF.toInt() }   // blue
        val night = IntArray(8 * 4) { 0xFFFFFF00.toInt() } // yellow lights
        val size = 21
        val lit = EarthSun.renderGlobe(size, day, 8, 4, night, 8, 4, yaw = 0.0, pitch = 0.0, sun = EarthSun.Point(0.0, 0.0))
        assertEquals(0xFF0000FF.toInt(), lit[10 * size + 10])
        assertEquals(0, lit[0], "off the disc")
        val dark = EarthSun.renderGlobe(size, day, 8, 4, night, 8, 4, yaw = 180.0, pitch = 0.0, sun = EarthSun.Point(0.0, 0.0))
        assertEquals(0xFFFFFF00.toInt(), dark[10 * size + 10])
        assertEquals(0xFF808080.toInt(), EarthSun.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5), "half way")
    }
}
