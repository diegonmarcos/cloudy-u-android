package com.diegonmarcos.superapp.boards.weather

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * #2106 PURE side of Notify > Boards > Weather > Charts: shapes the stored MET Norway forecast ([WeatherFull.Full]), the MET sunrise
 * days and the Open-Meteo Marine hours ([WeatherSea.Extras]) into what the shared meteogram ([com.diegonmarcos.superapp.ops.charts.OpsTimeChart])
 * draws. One column per source hour of the next [WeatherFull.HOURLY_H] hours. Nothing is invented: a value a source does not carry
 * stays null (a gap in the curve). Wind is the board's km/h (the source's m/s x 3.6, as every other wind on the board). Directions
 * are converted from the sources' "comes from" to the arrow's "goes to" (+180°). Unit tested in WeatherCharts2106Test.
 */
object WeatherCharts {
    /** Every [ICON_STEP]-th hour carries a forecast icon along the temperature curve (the reference spaces them about two hours). */
    const val ICON_STEP = 2
    /** Every [LABEL_STEP]-th hour is labelled on the hour axis. */
    const val LABEL_STEP = 2
    private const val HOUR = 3_600_000L

    data class DayGroup(val label: String, val from: Int, val to: Int)
    data class Axis(val times: List<Long>, val hourLabels: List<String>, val days: List<DayGroup>)
    /** A forecast icon at column [index], drawn just above the temperature [tempC] of that hour. */
    data class Icon(val index: Int, val symbol: String, val glyph: String, val tempC: Double)
    /** A tide turn: high or low water at fractional column [index] (its time [epochMs]) with its height. */
    data class Extreme(val epochMs: Long, val index: Float, val heightM: Double, val high: Boolean)
    data class SunMark(val epochMs: Long, val index: Float, val rise: Boolean)
    data class Span(val from: Float, val to: Float)

    data class Shaped(
        val axis: Axis,
        val tempC: List<Double?>,
        val precipMm: List<Double?>,
        val icons: List<Icon>,
        val windKmh: List<Double?>,
        val gustKmh: List<Double?>,
        /** Where the wind goes, degrees (0 = north), for the arrows. */
        val windToDeg: List<Double?>,
        val sea: SeaCols?,
        val tides: List<Extreme>,
        val sun: List<SunMark>,
        val daylight: List<Span>,
    ) {
        val hasGust: Boolean get() = gustKmh.any { it != null }
    }

    /** The marine hours aligned on the chart's columns (null where Open-Meteo has no hour or no value). */
    data class SeaCols(
        val level: List<Double?>, val waveH: List<Double?>, val swellH: List<Double?>, val swellPeriod: List<Double?>,
        val swellToDeg: List<Double?>, val wavePeriod: List<Double?>, val waveToDeg: List<Double?>,
    )

    private val H = DateTimeFormatter.ofPattern("HH", Locale.US)

    /** "Sun 13 Dec" in [locale]. */
    fun dayLabel(d: LocalDate, locale: Locale = Locale.getDefault()): String =
        d.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).replaceFirstChar { it.uppercase(locale) } + " " + d.dayOfMonth + " " +
            d.month.getDisplayName(TextStyle.SHORT, locale).replaceFirstChar { it.uppercase(locale) }

    /** The day-grouped hour axis of [times]: one label every [LABEL_STEP] hours ("14"), the days each column belongs to. */
    fun axis(times: List<Long>, zone: ZoneId, locale: Locale = Locale.getDefault()): Axis {
        val local = times.map { Instant.ofEpochMilli(it).atZone(zone) }
        val labels = local.mapIndexed { i, z -> if (z.hour % LABEL_STEP == 0 || i == 0) z.format(H) else "" }
        val days = ArrayList<DayGroup>()
        var start = 0
        for (i in 1..local.size) {
            if (i == local.size || local[i].toLocalDate() != local[start].toLocalDate()) {
                days += DayGroup(dayLabel(local[start].toLocalDate(), locale), start, i - 1)
                start = i
            }
        }
        return Axis(times, labels, days)
    }

    /**
     * The forecast icons along the curve: on every [step]-th column (counted from the first) whose hour has a symbol the board's icon
     * set draws ([WeatherHourly.icon]) and a temperature to sit on. The icon's anchor is that hour's own temperature.
     */
    fun icons(hours: List<WeatherHourly.Hour>, step: Int = ICON_STEP): List<Icon> = hours.withIndex().mapNotNull { (i, h) ->
        val sym = h.symbol ?: return@mapNotNull null
        val t = h.tempC ?: return@mapNotNull null
        val g = WeatherHourly.icon(sym)
        if (i % step != 0 || g.isEmpty()) null else Icon(i, sym, g, t)
    }

    /** The fractional column of [ms] on [times] (hourly columns; the last column reaches one hour past its start); null outside. */
    fun indexAt(ms: Long, times: List<Long>): Float? {
        if (times.isEmpty()) return null
        if (ms < times.first() || ms > times.last() + HOUR) return null
        for (k in 0 until times.size - 1) {
            if (ms >= times[k] && ms < times[k + 1]) return k + (ms - times[k]).toFloat() / (times[k + 1] - times[k]).toFloat()
        }
        return (times.size - 1) + (ms - times.last()).toFloat() / HOUR
    }

    /**
     * Tide turns of a sea-level series: high water where the level rises then falls, low water where it falls then rises. Runs of an
     * equal value (a flat top) count once, at their middle; the first and the last run are never a turn (the series may continue).
     */
    fun tideExtremes(times: List<Long>, level: List<Double?>): List<Extreme> {
        data class Run(val from: Int, val to: Int, val v: Double)
        var segment = ArrayList<Run>()
        val out = ArrayList<Extreme>()
        fun flush() {
            for (k in 1 until segment.size - 1) {
                val a = segment[k - 1].v; val b = segment[k].v; val c = segment[k + 1].v
                val high = b > a && b > c
                val low = b < a && b < c
                if (!high && !low) continue
                val mid = (segment[k].from + segment[k].to) / 2f
                val t0 = times[segment[k].from]; val t1 = times[segment[k].to]
                out += Extreme((t0 + t1) / 2, mid, b, high)
            }
            segment = ArrayList()
        }
        for (i in level.indices) {
            val v = level[i]
            if (v == null) { flush(); continue }
            val last = segment.lastOrNull()
            if (last != null && last.v == v && last.to == i - 1) segment[segment.size - 1] = last.copy(to = i) else segment += Run(i, i, v)
        }
        flush()
        return out
    }

    /** Sunrise and sunset markers that fall on [times]' columns. */
    fun sunMarks(days: List<WeatherSea.SunDay>, times: List<Long>): List<SunMark> = days.flatMap { d ->
        listOfNotNull(d.riseMs?.let { it to true }, d.setMs?.let { it to false })
    }.mapNotNull { (ms, rise) -> indexAt(ms, times)?.let { SunMark(ms, it, rise) } }.sortedBy { it.epochMs }

    /** Daylight spans (sunrise to sunset of each day) clipped to [times]' columns. A day without a rise or a set has no span. */
    fun daylight(days: List<WeatherSea.SunDay>, times: List<Long>): List<Span> {
        if (times.isEmpty()) return emptyList()
        val start = times.first(); val end = times.last() + HOUR
        return days.mapNotNull { d ->
            val r = d.riseMs ?: return@mapNotNull null
            val s = d.setMs ?: return@mapNotNull null
            val a = maxOf(r, start); val b = minOf(s, end)
            if (b <= a) null else Span(indexAt(a, times)!!, indexAt(b, times)!!)
        }
    }

    private fun toward(fromDeg: Double?): Double? = fromDeg?.let { (it + 180.0) % 360.0 }

    /** Everything the three charts draw, from the board's model. */
    fun shape(f: WeatherFull.Full, extras: WeatherSea.Extras?, zone: ZoneId, locale: Locale = Locale.getDefault()): Shaped {
        val steps = f.hourly
        val hours = steps.map { WeatherHourly.hour(it, zone) }
        val times = hours.map { it.epochMs }
        val sea = extras?.sea?.takeIf { it.hasData }?.let { s ->
            fun col(v: List<Double?>) = times.map { t -> s.at(t)?.let { v.getOrNull(it) } }
            SeaCols(col(s.level), col(s.waveH), col(s.swellH), col(s.swellPeriod), col(s.swellDir).map(::toward), col(s.wavePeriod), col(s.waveDir).map(::toward))
        }
        val sunDays = extras?.sun.orEmpty()
        return Shaped(
            axis = axis(times, zone, locale),
            tempC = hours.map { it.tempC },
            precipMm = hours.map { it.precipMm },
            icons = icons(hours),
            windKmh = hours.map { it.windKmh },
            gustKmh = steps.map { s -> s.instant["wind_speed_of_gust"]?.let { it * 3.6 } },
            windToDeg = hours.map { toward(it.windFromDeg) },
            sea = sea,
            tides = sea?.let { tideExtremes(times, it.level) }.orEmpty(),
            sun = sunMarks(sunDays, times),
            daylight = daylight(sunDays, times),
        )
    }

    /** The Tides card of [date]: its high and low waters from the full marine series (every day the source covers). */
    fun tidesOn(sea: WeatherSea.Sea, date: LocalDate, zone: ZoneId): List<Extreme> =
        tideExtremes(sea.times, sea.level).filter { Instant.ofEpochMilli(it.epochMs).atZone(zone).toLocalDate() == date }
}
