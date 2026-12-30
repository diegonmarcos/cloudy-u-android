package com.diegonmarcos.clocktools

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * #2034 the World clock's 2D day/night map and 3D globe, decided without Android so the JVM suite (EarthSunTest) and its
 * planted mutants hold every rule:
 *  - where the sun is overhead at a UTC instant (the sub-solar point: declination and the equation of time, NOAA's
 *    low-precision solar position, good to a fraction of a degree), and from it how lit any place is, with a soft twilight
 *    band between [TWILIGHT_LOW] and [TWILIGHT_HIGH] degrees of sun elevation;
 *  - the equirectangular map's place <-> pixel mapping, and what a tap on it does ([pick]): a pinned city near the tap is
 *    removed, else the nearest catalogue city within the tap radius is added; the map, the list and the globe read and
 *    write the same stored zone list (ClockEngine.setZones), so [toggle] is the one edit;
 *  - the globe's orthographic projection (a place to the screen disc and back) and a plain pixel renderer of the lit
 *    sphere ([renderGlobe]) that the phone uses where the GPU shader is not available (Android below 13).
 */
object EarthSun {
    data class Point(val lat: Double, val lon: Double)

    /** Sun elevation (degrees) at or above which a place is full day, and at or below which it is full night. */
    const val TWILIGHT_HIGH = 0.0
    const val TWILIGHT_LOW = -12.0

    private const val DAY_MS = 86_400_000.0
    private const val UNIX_EPOCH_JD = 2440587.5
    private const val J2000 = 2451545.0
    private fun rad(d: Double) = d * PI / 180.0
    private fun deg(r: Double) = r * 180.0 / PI

    /** Longitude wrapped to [-180, 180). */
    fun wrap(lon: Double): Double = (lon + 180.0).mod(360.0) - 180.0

    /**
     * The point where the sun is straight overhead at [ms] (UTC epoch milliseconds): latitude = the sun's declination,
     * longitude = where it is local apparent noon (12:00 UTC at Greenwich, moved by the equation of time).
     */
    fun subsolar(ms: Long): Point {
        val n = ms / DAY_MS + UNIX_EPOCH_JD - J2000
        val meanLon = (280.460 + 0.9856474 * n).mod(360.0)
        val g = rad((357.528 + 0.9856003 * n).mod(360.0))
        val lambda = rad(meanLon + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val eps = rad(23.439 - 0.0000004 * n)
        val decl = asin(sin(eps) * sin(lambda))
        val ra = deg(atan2(cos(eps) * sin(lambda), cos(lambda))).mod(360.0)
        // equation of time in degrees (4 minutes per degree), in [-180, 180)
        val eot = wrap(meanLon - ra)
        val utcHours = (ms.toDouble().mod(DAY_MS)) / 3_600_000.0
        return Point(deg(decl), wrap(-15.0 * (utcHours - 12.0) - eot))
    }

    /** The sun's elevation (degrees above the horizon) at [lat] / [lon] when it stands over [sun]. */
    fun elevation(lat: Double, lon: Double, sun: Point): Double {
        val phi = rad(lat); val d = rad(sun.lat); val h = rad(lon - sun.lon)
        return deg(asin((sin(phi) * sin(d) + cos(phi) * cos(d) * cos(h)).coerceIn(-1.0, 1.0)))
    }

    /** How lit a place is: 1 full day, 0 full night, a smooth step through the twilight band. */
    fun light(elevationDeg: Double): Double {
        if (elevationDeg >= TWILIGHT_HIGH) return 1.0
        if (elevationDeg <= TWILIGHT_LOW) return 0.0
        val t = (elevationDeg - TWILIGHT_LOW) / (TWILIGHT_HIGH - TWILIGHT_LOW)
        return t * t * (3 - 2 * t)
    }

    fun isDay(lat: Double, lon: Double, ms: Long): Boolean = elevation(lat, lon, subsolar(ms)) > 0.0

    /**
     * The night mask of the 2D map: [w] x [h] cells of the equirectangular world (row 0 at 90° N, column 0 at 180° W),
     * each the darkness 0..255 (255 = full night). Rows and columns are sampled at their centres.
     */
    fun nightMask(w: Int, h: Int, sun: Point): IntArray {
        val out = IntArray(w * h)
        val sd = sin(rad(sun.lat)); val cd = cos(rad(sun.lat))
        val cosH = DoubleArray(w) { x -> cos(rad(-180.0 + (x + 0.5) * 360.0 / w - sun.lon)) }
        for (y in 0 until h) {
            val phi = rad(90.0 - (y + 0.5) * 180.0 / h)
            val a = sin(phi) * sd; val b = cos(phi) * cd
            for (x in 0 until w) {
                val e = deg(asin((a + b * cosH[x]).coerceIn(-1.0, 1.0)))
                out[y * w + x] = ((1.0 - light(e)) * 255.0 + 0.5).toInt()
            }
        }
        return out
    }

    // ── the 2D map ──────────────────────────────────────────────────────────────────────────

    /** A place on the equirectangular map [w] x [h]: x from 180° W, y from 90° N. */
    fun toMap(lat: Double, lon: Double, w: Double, h: Double): Pair<Double, Double> =
        (wrap(lon) + 180.0) / 360.0 * w to (90.0 - lat.coerceIn(-90.0, 90.0)) / 180.0 * h

    fun fromMap(x: Double, y: Double, w: Double, h: Double): Point =
        Point((90.0 - y / h * 180.0).coerceIn(-90.0, 90.0), wrap(x / w * 360.0 - 180.0))

    /** A city that can be pinned: its zone (what the world clock stores), its name and where it is. */
    data class City(val zone: String, val name: String, val lat: Double, val lon: Double)

    sealed interface Pick {
        data class Add(val city: City) : Pick
        data class Remove(val city: City) : Pick
        /** The nearest city's zone is already on the list under another city of that zone. */
        data class Already(val city: City) : Pick
        data object Nothing : Pick
    }

    /** Distance in map pixels, the shorter way round the date line. */
    fun mapDistance(ax: Double, ay: Double, bx: Double, by: Double, w: Double): Double {
        val dx = abs(ax - bx).let { minOf(it, w - it) }
        val dy = ay - by
        return sqrt(dx * dx + dy * dy)
    }

    private fun nearest(cities: List<City>, x: Double, y: Double, w: Double, h: Double, radius: Double): Pair<City, Double>? =
        cities.map { c -> c to toMap(c.lat, c.lon, w, h).let { (cx, cy) -> mapDistance(x, y, cx, cy, w) } }
            .filter { it.second <= radius }.minByOrNull { it.second }

    /**
     * A tap at [x] / [y] on a [w] x [h] map. The nearest pin (a chosen city, [pinned]) within [radius] pixels is removed
     * when no [catalogue] city is nearer to the tap than it (a tap on a pin removes it; a tap on a neighbouring city beside
     * a pin adds that city); else the nearest catalogue city within [radius] is added, unless its zone is already chosen.
     */
    fun pick(pinned: List<City>, catalogue: List<City>, chosen: Collection<String>, x: Double, y: Double, w: Double, h: Double, radius: Double): Pick {
        val pin = nearest(pinned, x, y, w, h, radius)
        val near = nearest(catalogue, x, y, w, h, radius)
        if (pin != null && (near == null || pin.second <= near.second)) return Pick.Remove(pin.first)
        val c = near?.first ?: return Pick.Nothing
        return if (c.zone in chosen) Pick.Already(c) else Pick.Add(c)
    }

    /** The world clock's zone list after a pick: an added zone goes last, a removed one leaves; the rest keep their order. */
    fun toggle(zones: List<String>, p: Pick): List<String> = when (p) {
        is Pick.Add -> if (p.city.zone in zones) zones else zones + p.city.zone
        is Pick.Remove -> zones.filter { it != p.city.zone }
        else -> zones
    }

    // ── the 3D globe ────────────────────────────────────────────────────────────────────────

    /** The unit vector of a place (x toward 90° E, y toward the North Pole, z toward 0° / 0°). */
    fun vector(lat: Double, lon: Double): DoubleArray =
        doubleArrayOf(cos(rad(lat)) * sin(rad(lon)), sin(rad(lat)), cos(rad(lat)) * cos(rad(lon)))

    /**
     * Where a place is on the globe seen from space with [yaw] (the longitude at the centre) and [pitch] (the latitude at
     * the centre), degrees: x right, y up, both -1..1 on the disc, and z > 0 on the side facing the viewer.
     */
    fun project(lat: Double, lon: Double, yaw: Double, pitch: Double): DoubleArray {
        val l = rad(lon - yaw); val p = rad(lat)
        val px = cos(p) * sin(l); val py = sin(p); val pz = cos(p) * cos(l)
        val cp = cos(rad(pitch)); val sp = sin(rad(pitch))
        return doubleArrayOf(px, py * cp - pz * sp, py * sp + pz * cp)
    }

    /** The place under disc point [x] / [y] (-1..1, y up), or null off the disc: the inverse of [project]. */
    fun unproject(x: Double, y: Double, yaw: Double, pitch: Double): Point? {
        val d2 = x * x + y * y
        if (d2 > 1.0) return null
        val z = sqrt(1.0 - d2)
        val cp = cos(rad(pitch)); val sp = sin(rad(pitch))
        val wy = y * cp + z * sp
        val wz = -y * sp + z * cp
        return Point(deg(asin(wy.coerceIn(-1.0, 1.0))), wrap(deg(atan2(x, wz)) + yaw))
    }

    /** Pitch is kept off the poles so the globe never turns over. */
    const val MAX_PITCH = 80.0

    fun clampPitch(p: Double): Double = p.coerceIn(-MAX_PITCH, MAX_PITCH)

    /**
     * The lit globe as ARGB pixels, [size] x [size], for the phone's CPU path: [day] / [night] are equirectangular
     * textures ([dw] x [dh], [nw] x [nh], ARGB); each disc pixel takes the day colour where the sun is up, the night
     * lights where it is down, blended through the twilight band; off the disc it is transparent.
     */
    fun renderGlobe(size: Int, day: IntArray, dw: Int, dh: Int, night: IntArray, nw: Int, nh: Int, yaw: Double, pitch: Double, sun: Point): IntArray {
        val out = IntArray(size * size)
        val r = size / 2.0
        for (j in 0 until size) for (i in 0 until size) {
            val x = (i + 0.5 - r) / r; val y = (r - (j + 0.5)) / r
            val p = unproject(x, y, yaw, pitch) ?: continue
            val k = light(elevation(p.lat, p.lon, sun))
            val u = (p.lon + 180.0) / 360.0; val v = (90.0 - p.lat) / 180.0
            val dc = day[(v * dh).toInt().coerceIn(0, dh - 1) * dw + (u * dw).toInt().coerceIn(0, dw - 1)]
            val nc = night[(v * nh).toInt().coerceIn(0, nh - 1) * nw + (u * nw).toInt().coerceIn(0, nw - 1)]
            out[j * size + i] = mix(nc, dc, k)
        }
        return out
    }

    /** [a] toward [b] by [t] (0..1), per channel, opaque. */
    fun mix(a: Int, b: Int, t: Double): Int {
        fun ch(s: Int) = ((((a shr s) and 0xFF) * (1 - t) + ((b shr s) and 0xFF) * t) + 0.5).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
