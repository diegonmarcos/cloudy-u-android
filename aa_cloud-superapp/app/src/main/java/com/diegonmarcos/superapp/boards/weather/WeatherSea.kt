package com.diegonmarcos.superapp.boards.weather

import android.content.Context
import com.diegonmarcos.superapp.core.BackgroundNet
import com.diegonmarcos.superapp.notificationcenter.WeatherModel
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/**
 * #2106 the Weather board's two extra free, keyless sources, next to the badge's MET Norway locationforecast (declared in build.json
 * ui.sections[communication].stack_weather[board_weather].sources, in this order):
 *
 *  1. MET Norway sunrise 3.0 (`/weatherapi/sunrise/3.0/sun`): sunrise and sunset per local date, for the Charts' sun markers and
 *     daylight shading. One request per date the charts span (today and the next two days).
 *  2. Open-Meteo Marine (`marine-api.open-meteo.com/v1/marine`): wave height / direction / period, swell wave height / period /
 *     direction and sea level (`sea_level_height_msl`, tides included) per hour for 7 days, for the Tides and Swell cards and Chart 3.
 *     MET Norway oceanforecast was the first choice and was probed for the owner's coast (5.97 N, 80.39 E): it answers HTTP 422
 *     "Oceanforecast is only available for Northern/Western Europe", so Open-Meteo Marine (global, no key) is the sea source. Inland
 *     (e.g. 48.14 N, 11.58 E) Open-Meteo answers every value as null: [Sea.hasData] is false and the board says "no sea data here".
 *
 * Both are called straight from the phone (public HTTPS, no fleet server hop, no credentials) by BackgroundNet job [JOB] on the badge's
 * own 4 h cadence (WeatherBadgeService, after its forecast), with MET's identifying User-Agent. The board itself never fetches: it
 * reads what [load] returns. Every source field is kept (the raw marine body is stored and parsed at read time).
 */
object WeatherSea {
    const val JOB = "weather-sea"
    const val PREFS = "weather_extras"
    const val SUN_SOURCE = "MET Norway"
    const val SUN_PRODUCT = "sunrise/3.0/sun"
    const val SEA_SOURCE = "Open-Meteo Marine"
    /** How many days of marine hours are fetched (the day chips reach 7 days). */
    const val SEA_DAYS = 7
    /** How many dates of sunrise / sunset are fetched (the charts span 48 h from now: at most three local dates). */
    const val SUN_DAYS = 3
    /** The hourly marine variables requested, in the order the API is asked. */
    val SEA_VARS = listOf("wave_height", "wave_direction", "wave_period", "swell_wave_height", "swell_wave_period",
        "swell_wave_direction", "sea_level_height_msl")

    /** Why the board has or has not sea data. */
    enum class SeaState { NOT_FETCHED, NO_SEA, OK, ERROR }

    data class SunDay(val date: LocalDate, val riseMs: Long?, val setMs: Long?)

    /** Hourly marine series, one entry per [times] (epoch ms, UTC); null where the source has no value. */
    data class Sea(
        val times: List<Long>,
        val units: Map<String, String>,
        val series: Map<String, List<Double?>>,
    ) {
        val waveH: List<Double?> get() = s("wave_height")
        val waveDir: List<Double?> get() = s("wave_direction")
        val wavePeriod: List<Double?> get() = s("wave_period")
        val swellH: List<Double?> get() = s("swell_wave_height")
        val swellPeriod: List<Double?> get() = s("swell_wave_period")
        val swellDir: List<Double?> get() = s("swell_wave_direction")
        val level: List<Double?> get() = s("sea_level_height_msl")
        private fun s(k: String): List<Double?> = series[k] ?: times.map { null }
        /** Sea data at this point: any wave or sea-level value. Inland every value is null. */
        val hasData: Boolean get() = (waveH + swellH + level).any { it != null }
        private val byMs: Map<Long, Int> by lazy { times.withIndex().associate { (i, t) -> t to i } }
        /** The index of the hour starting at [ms], or null. */
        fun at(ms: Long): Int? = byMs[ms]
    }

    data class Extras(
        val sun: List<SunDay>,
        val sea: Sea?,
        val seaState: SeaState,
        val savedMs: Long,
        val error: String? = null,
    )

    // ── requests ─────────────────────────────────────────────────────

    /** The offset MET's sunrise API wants for [date] in [zone]: "+05:30", never "Z". */
    fun offset(date: LocalDate, zone: ZoneId): String {
        val o: ZoneOffset = zone.rules.getOffset(date.atStartOfDay())
        return if (o.totalSeconds == 0) "+00:00" else o.id
    }

    fun sunUrl(lat: Double, lon: Double, date: LocalDate, zone: ZoneId): String = String.format(Locale.US,
        "https://api.met.no/weatherapi/sunrise/3.0/sun?lat=%.4f&lon=%.4f&date=%s&offset=%s", lat, lon, date, offset(date, zone))

    fun seaUrl(lat: Double, lon: Double): String = String.format(Locale.US,
        "https://marine-api.open-meteo.com/v1/marine?latitude=%.4f&longitude=%.4f&hourly=%s&timezone=GMT&forecast_days=%d",
        lat, lon, SEA_VARS.joinToString(","), SEA_DAYS)

    // ── parsing (pure) ───────────────────────────────────────────────

    private fun time(o: JSONObject?): Long? {
        val t = o?.opt("time")
        if (t == null || t == JSONObject.NULL) return null
        return runCatching { OffsetDateTime.parse(t.toString()).toInstant().toEpochMilli() }.getOrNull()
    }

    /** A sunrise 3.0 body for [date]: rise and set (null in polar day or night, when the source gives no time). */
    fun parseSun(body: String?, date: LocalDate): SunDay? = runCatching {
        val props = JSONObject(body ?: return null).getJSONObject("properties")
        SunDay(date, time(props.optJSONObject("sunrise")), time(props.optJSONObject("sunset")))
    }.getOrNull()

    /** An Open-Meteo Marine body asked with timezone=GMT: every hourly variable it carries, times in UTC. Null on a contract break. */
    fun parseSea(body: String?): Sea? = runCatching {
        val root = JSONObject(body ?: return null)
        val h = root.getJSONObject("hourly")
        val ts = h.getJSONArray("time")
        val times = (0 until ts.length()).map { LocalDateTime.parse(ts.getString(it)).toInstant(ZoneOffset.UTC).toEpochMilli() }
        val series = LinkedHashMap<String, List<Double?>>()
        for (k in h.keys()) {
            if (k == "time") continue
            val a = h.optJSONArray(k) ?: continue
            series[k] = (0 until times.size).map { i -> if (i >= a.length() || a.isNull(i)) null else a.optDouble(i).takeIf { !it.isNaN() } }
        }
        val units = root.optJSONObject("hourly_units")?.let { u -> u.keys().asSequence().associateWith { u.getString(it) } }.orEmpty()
        Sea(times, units, series)
    }.getOrNull()

    fun stateOf(sea: Sea?, fetched: Boolean): SeaState = when {
        !fetched -> SeaState.NOT_FETCHED
        sea == null -> SeaState.ERROR
        sea.hasData -> SeaState.OK
        else -> SeaState.NO_SEA
    }

    // ── store ────────────────────────────────────────────────────────

    fun encodeSun(days: List<SunDay>): String = JSONArray().apply {
        for (d in days) put(JSONObject().put("date", d.date.toString()).put("rise", d.riseMs ?: JSONObject.NULL).put("set", d.setMs ?: JSONObject.NULL))
    }.toString()

    fun decodeSun(s: String?): List<SunDay> = runCatching {
        val a = JSONArray(s ?: return emptyList())
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            SunDay(LocalDate.parse(o.getString("date")), if (o.isNull("rise")) null else o.getLong("rise"), if (o.isNull("set")) null else o.getLong("set"))
        }
    }.getOrDefault(emptyList())

    /** Test seam: a Robolectric render supplies its own extras. */
    @Volatile var override: (() -> Extras?)? = null

    /** What the last refresh stored (null = never fetched). */
    fun load(ctx: Context): Extras? {
        override?.let { return it() }
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = p.getLong("saved_ms", 0L)
        if (saved <= 0L) return null
        val seaBody = p.getString("sea_body", null)
        val sea = parseSea(seaBody)
        val err = p.getString("sea_error", null)
        val state = when { seaBody != null -> stateOf(sea, true); err != null -> SeaState.ERROR; else -> SeaState.NOT_FETCHED }
        return Extras(decodeSun(p.getString("sun", null)), sea, state, saved, err)
    }

    // ── fetch (BackgroundNet job, called by WeatherBadgeService after its forecast) ──

    private fun get(ctx: Context, url: String, userInitiated: Boolean = false): String? {
        val http = BackgroundNet.http(ctx, URL(url), JOB, userInitiated = userInitiated)
        val conn = http.connection.apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("User-Agent", WeatherModel.USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (conn.responseCode !in 200..299) null else http.input().bufferedReader().use { it.readText() }
        } finally {
            http.close()
        }
    }

    /** Refresh sunrise / sunset for [SUN_DAYS] dates and the marine hours at the forecast point; best effort, never throws. */
    fun refresh(ctx: Context, lat: Double, lon: Double, zone: ZoneId = ZoneId.systemDefault(), nowMs: Long = System.currentTimeMillis()) {
        fetch(ctx, lat, lon, zone, nowMs, userInitiated = false)
    }

    /**
     * #2106 the board's first-open fetch: the board found sunrise or sea data never fetched ([needsFetch]) and asks for it now, on demand,
     * off the main thread (user initiated, the same job and store as [refresh]). True when the marine answer was read.
     */
    fun fetchNow(ctx: Context, lat: Double, lon: Double): Boolean {
        val seam = fetcher
        return if (seam != null) seam(ctx, lat, lon) else fetch(ctx, lat, lon, ZoneId.systemDefault(), System.currentTimeMillis(), userInitiated = true)
    }

    /** Test seam: a Robolectric render supplies its own on-demand fetch. */
    @Volatile var fetcher: ((Context, Double, Double) -> Boolean)? = null

    /** #2106 the board must fetch on open: nothing stored yet, the sea never fetched, or no sunrise day stored. */
    fun needsFetch(e: Extras?): Boolean = e == null || e.seaState == SeaState.NOT_FETCHED || e.sun.isEmpty()

    /** The board's on-demand fetch: idle, in flight, or failed (the board then offers a Retry). */
    enum class SeaFetch { IDLE, RUNNING, FAILED }

    /** What the Tides / Swell cards and Chart 3 say when they have no sea values. */
    enum class SeaNote { OK, FETCHING, NOT_FETCHED_RETRY, NO_SEA, ERROR_RETRY }

    /**
     * "Sea data not fetched yet" only while the on-demand fetch is in flight ([SeaNote.FETCHING]) or after it failed or could not start
     * ([SeaNote.NOT_FETCHED_RETRY], with a Retry); a stored refresh error names its cause with a Retry; inland stays "no sea data here".
     */
    fun note(e: Extras?, hasSea: Boolean, fetch: SeaFetch): SeaNote = when {
        hasSea -> SeaNote.OK
        e?.seaState == SeaState.NO_SEA -> SeaNote.NO_SEA
        fetch == SeaFetch.RUNNING -> SeaNote.FETCHING
        fetch == SeaFetch.FAILED -> SeaNote.NOT_FETCHED_RETRY
        e?.seaState == SeaState.ERROR -> SeaNote.ERROR_RETRY
        e?.seaState == SeaState.OK -> SeaNote.NO_SEA
        else -> SeaNote.NOT_FETCHED_RETRY
    }

    private fun fetch(ctx: Context, lat: Double, lon: Double, zone: ZoneId, nowMs: Long, userInitiated: Boolean): Boolean =
        runCatching {
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            val sun = (0 until SUN_DAYS).map { today.plusDays(it.toLong()) }
                .mapNotNull { d -> runCatching { parseSun(get(ctx, sunUrl(lat, lon, d, zone), userInitiated), d) }.getOrNull() }
            val seaBody = runCatching { get(ctx, seaUrl(lat, lon), userInitiated) }.getOrNull()
            val err = if (seaBody == null || parseSea(seaBody) == null) "marine-api.open-meteo.com gave no readable answer" else null
            val e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            if (sun.isNotEmpty()) e.putString("sun", encodeSun(sun))
            if (err == null) e.putString("sea_body", seaBody).remove("sea_error") else e.putString("sea_error", err)
            e.putLong("saved_ms", nowMs).putFloat("lat", lat.toFloat()).putFloat("lon", lon.toFloat()).commit()
            err == null
        }.getOrDefault(false)
}
