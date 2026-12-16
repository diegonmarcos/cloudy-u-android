package com.diegonmarcos.superapp.notificationcenter

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * PURE side of the Weather badge: the MET Norway (api.met.no, the yr.no
 * backend) `locationforecast/2.0/complete` contract and the badge face.
 * No network, no Android — unit tested in WeatherModelTest.
 */
object WeatherModel {

    /** MET Norway's terms REQUIRE an identifying User-Agent; anonymous calls get 403. */
    const val USER_AGENT = "CloudSuperApp/1.0 github.com/diegonmarcos/cloudy-u-android"

    /** How far ahead the rain chance looks: "will I need an umbrella soon". */
    const val RAIN_WINDOW_H = 6

    data class Forecast(
        val currentC: Double,
        val maxC: Double,
        val minC: Double,
        /** Max probability of precipitation (%) over the next [RAIN_WINDOW_H] hours; null = source gave none. */
        val rainPct: Int?,
        /** local hour-of-day → temperature, for the rest of today. */
        val hours: List<Pair<Int, Double>>,
        /** #2126 the forecast days from today on (up to [DAYS]), each with its highest and lowest air temperature; empty when unparsed. */
        val days: List<Day> = emptyList(),
        /** #2143 the next [HOURLY_N] hours from the current hour on (temperature, rain probability and millimetres where the source gives them); empty when unparsed. */
        val next: List<Hour> = emptyList(),
    )

    /** One forecast hour: [epochMs] of its start, air temperature, and the rain the same MET Norway response gives for it ([popPct] probability %, [mm] precipitation amount; null = not given). */
    data class Hour(val epochMs: Long, val tempC: Double, val popPct: Int? = null, val mm: Double? = null)

    /** How many hours the Weather card's temperature and rain charts show. */
    const val HOURLY_N = 24

    /** One forecast day: the local [date] and the highest and lowest air temperature the source gives for it. */
    data class Day(val date: java.time.LocalDate, val maxC: Double, val minC: Double)

    /** How many days the Weather card's vertical bars show. */
    const val DAYS = 7

    /** api.met.no URL; coordinates trimmed to 4 decimals as MET asks (cache friendliness). */
    fun apiUrl(lat: Double, lon: Double): String = String.format(Locale.US,
        "https://api.met.no/weatherapi/locationforecast/2.0/complete?lat=%.4f&lon=%.4f", lat, lon)

    /**
     * Parse a `complete` body. Times are UTC; "today" and hour labels are in [zone].
     * Returns null on any contract break — never a guessed number.
     */
    fun parse(body: String?, now: Instant, zone: ZoneId): Forecast? = runCatching {
        val ts = JSONObject(body ?: return null).getJSONObject("properties").getJSONArray("timeseries")
        val today = now.atZone(zone).toLocalDate()
        val nowHour = now.truncatedTo(java.time.temporal.ChronoUnit.HOURS)
        val horizon = nowHour.plusSeconds(RAIN_WINDOW_H * 3600L)
        var current: Double? = null
        var rain: Int? = null
        val todayTemps = ArrayList<Pair<Int, Double>>()
        val perDay = java.util.TreeMap<java.time.LocalDate, MutableList<Double>>()
        val next = ArrayList<Hour>()
        for (i in 0 until ts.length()) {
            val e = ts.getJSONObject(i)
            val t = Instant.parse(e.getString("time"))
            val data = e.getJSONObject("data")
            val temp = data.getJSONObject("instant").getJSONObject("details").getDouble("air_temperature")
            if (t.isBefore(nowHour)) continue
            if (current == null) current = temp
            val local = t.atZone(zone)
            if (local.toLocalDate() == today) todayTemps += local.hour to temp
            perDay.getOrPut(local.toLocalDate()) { ArrayList() } += temp
            if (next.size < HOURLY_N) next += Hour(t.toEpochMilli(), temp, precipProbability(data), precipAmount(data))
            if (t.isBefore(horizon)) {
                val p = precipProbability(data)
                if (p != null) rain = maxOf(rain ?: 0, p)
            }
        }
        val cur = current ?: return null
        val temps = todayTemps.map { it.second }.ifEmpty { listOf(cur) }
        val days = perDay.entries.take(DAYS).map { (d, t) -> Day(d, t.max(), t.min()) }
        Forecast(cur, temps.max(), temps.min(), rain, todayTemps, days, next)
    }.getOrNull()

    /** next_1_hours carries it in the Nordics; elsewhere next_6_hours does. */
    private fun precipProbability(data: JSONObject): Int? {
        for (k in listOf("next_1_hours", "next_6_hours")) {
            val d = data.optJSONObject(k)?.optJSONObject("details") ?: continue
            if (d.has("probability_of_precipitation"))
                return Math.round(d.getDouble("probability_of_precipitation")).toInt().coerceIn(0, 100)
        }
        return null
    }

    /** Millimetres of precipitation in the hour: next_1_hours.details.precipitation_amount (null when the source gives none for that hour). */
    private fun precipAmount(data: JSONObject): Double? {
        val d = data.optJSONObject("next_1_hours")?.optJSONObject("details") ?: return null
        return if (d.has("precipitation_amount")) d.getDouble("precipitation_amount").takeIf { it >= 0 } else null
    }

    private fun deg(v: Double): String = String.format(Locale.US, "%.0f°", v).replace("-0°", "0°")

    /** x-axis label of an hour: its local hour of day, every [LABEL_EVERY] hours. */
    const val LABEL_EVERY = 3

    private fun hourLabel(h: Hour, i: Int, zone: ZoneId): String =
        if (i % LABEL_EVERY == 0) Instant.ofEpochMilli(h.epochMs).atZone(zone).hour.toString() else ""

    /**
     * #2143 chart 1: the next hours' air temperature as a line, the highest and lowest hour marked with their degrees, the first hour is "now".
     * null with fewer than two hours (no forecast parsed).
     */
    fun tempChart(f: Forecast, zone: ZoneId): CardGraphic.Series? {
        val h = f.next
        if (h.size < 2) return null
        val hi = h.indices.maxByOrNull { h[it].tempC }!!; val lo = h.indices.minByOrNull { h[it].tempC }!!
        val span = (h[hi].tempC - h[lo].tempC).coerceAtLeast(1.0)
        val pts = h.mapIndexed { i, x ->
            val mark = when { i == hi && i == 0 -> "now ${deg(x.tempC)} max"; i == hi -> deg(x.tempC); i == lo && i == 0 -> "now ${deg(x.tempC)} min"; i == lo -> deg(x.tempC); i == 0 -> "now ${deg(x.tempC)}"; else -> "" }
            CardGraphic.Pt((0.1 + 0.9 * (x.tempC - h[lo].tempC) / span).toFloat(), hourLabel(x, i, zone), mark)
        }
        return CardGraphic.Series(pts, 0, 0xFFFFB84D.toInt(), true, "Temperature next ${h.size} h", "max ${deg(h[hi].tempC)} · min ${deg(h[lo].tempC)}", "temp_hourly")
    }

    /**
     * #2143 chart 2: the same hours' rain as bars, as tall as the precipitation probability (the whole axis is 0..100 %) or, where the source gives no
     * probability at all, the millimetres in the hour against the wettest hour (at least 1 mm); an hour the source says nothing about is a bare baseline.
     */
    fun rainChart(f: Forecast, zone: ZoneId): CardGraphic.Series? {
        val h = f.next
        if (h.size < 2) return null
        val byProb = h.any { it.popPct != null }
        val mmTop = Math.max(1.0, h.maxOf { it.mm ?: 0.0 })
        val pts = h.mapIndexed { i, x ->
            val frac = if (byProb) (x.popPct ?: 0) / 100f else ((x.mm ?: 0.0) / mmTop).toFloat()
            CardGraphic.Pt(frac.coerceIn(0f, 1f), hourLabel(x, i, zone), "")
        }
        val maxPop = h.mapNotNull { it.popPct }.maxOrNull(); val totalMm = h.mapNotNull { it.mm }.takeIf { it.isNotEmpty() }?.sum()
        val right = listOfNotNull(maxPop?.let { "max $it%" }, totalMm?.let { String.format(Locale.US, "%.1f mm", it) }).joinToString(" · ").ifEmpty { "no rain data" }
        return CardGraphic.Series(pts, 0, 0xFF4DB6FF.toInt(), false, if (byProb) "Rain chance next ${h.size} h" else "Rain next ${h.size} h (mm)", right, "rain_hourly")
    }

    /** #2126 the Weather card's vertical bars: one column per forecast day (its maximum on top, "Today" for [today]); null with fewer than two days. */
    fun graphic(f: Forecast, today: java.time.LocalDate): CardGraphic.Columns? {
        if (f.days.size < 2) return null
        return CardGraphic.forecast(f.days.map { d ->
            CardGraphic.Day(if (d.date == today) "Today" else d.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.US), d.maxC, d.minC)
        })
    }

    /** Dense badge head: "18° · 💧40%"; the drop is omitted when the source has no probability. */
    fun headline(f: Forecast): String {
        val t = String.format(Locale.US, "%.0f°", f.currentC).replace("-0°", "0°")
        return if (f.rainPct == null) t else "$t · 💧${f.rainPct}%"
    }
}
