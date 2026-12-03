package com.diegonmarcos.superapp.boards.weather

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/**
 * #2046 PURE side of the Weather board's Hourly / Daily blocks (the reference layout: a "Now" header, an hourly strip,
 * Precipitation / Wind / Humidity sections over the same hours, and a row of day chips that switch the hours to that day).
 *
 * Everything is read from the MET Norway body the badge cached ([WeatherFull.Full]); a value the source does not carry stays
 * null and the board draws it as "not provided", never a guess. Wind is converted from the source's m/s to km/h
 * (x 3.6), nothing else is derived except sums, maxima and averages of source values. Beyond about 60 h the source steps
 * are 6-hourly: such a step is kept as one 6 h entry ([Hour.periodH] = 6), so a later day shows the steps MET publishes.
 */
object WeatherHourly {
    /** How many hours the "next 24 h" strip covers, and how many day chips are drawn. */
    const val HOURS = 24
    const val DAYS = 7

    data class Hour(
        val epochMs: Long,
        /** "HH:mm" local time of the step. */
        val time: String,
        val tempC: Double?,
        val symbol: String?,
        val precipPct: Double?,
        val precipMm: Double?,
        val windKmh: Double?,
        val windFromDeg: Double?,
        val humidityPct: Double?,
        /** The length of the block the precipitation and symbol come from: 1 (hourly) or 6 (6-hourly steps). */
        val periodH: Int,
    )

    data class Now(val tempC: Double?, val symbol: String?, val condition: String?, val feelsLikeC: Double?)

    data class DayChip(val date: LocalDate, val symbol: String?, val maxC: Double?, val minC: Double?)

    /** What the sections draw for the selected hours (and their day). */
    data class Sections(
        val dayPrecipMm: Double?,
        val dayWindHighKmh: Double?,
        val dayHumidityAvgPct: Double?,
    )

    private val HM = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

    fun hour(s: WeatherFull.Step, zone: ZoneId): Hour {
        val one = s.blocks["next_1_hours"]
        val six = s.blocks["next_6_hours"]
        val oneHasPrecip = one?.details?.containsKey("precipitation_amount") == true
        val block = if (one != null && (oneHasPrecip || one.symbol != null)) one else six
        return Hour(
            epochMs = s.epochMs,
            time = Instant.ofEpochMilli(s.epochMs).atZone(zone).format(HM),
            tempC = s.instant["air_temperature"],
            symbol = one?.symbol ?: six?.symbol ?: s.blocks["next_12_hours"]?.symbol,
            precipPct = block?.details?.get("probability_of_precipitation"),
            precipMm = block?.details?.get("precipitation_amount"),
            windKmh = s.instant["wind_speed"]?.let { it * 3.6 },
            windFromDeg = s.instant["wind_from_direction"],
            humidityPct = s.instant["relative_humidity"],
            periodH = if (block === one) 1 else 6,
        )
    }

    /** The first step at or after the current hour, as the "Now" header. */
    fun now(f: WeatherFull.Full): Now? {
        val s = f.now ?: return null
        val sym = s.blocks["next_1_hours"]?.symbol ?: s.blocks["next_6_hours"]?.symbol
        return Now(s.instant["air_temperature"], sym, condition(sym), s.instant["apparent_air_temperature"])
    }

    /** The next [HOURS] hours from the current hour (the strip's default, "today"). */
    fun next24(f: WeatherFull.Full, nowMs: Long, zone: ZoneId): List<Hour> {
        val hourMs = nowMs - Math.floorMod(nowMs, 3_600_000L)
        return f.steps.filter { it.epochMs >= hourMs && it.epochMs < hourMs + HOURS * 3_600_000L }.map { hour(it, zone) }
    }

    /** Every step the source publishes on [date] (local), from the current hour on when [date] is today. */
    fun day(f: WeatherFull.Full, date: LocalDate, nowMs: Long, zone: ZoneId): List<Hour> {
        val hourMs = nowMs - Math.floorMod(nowMs, 3_600_000L)
        return f.steps.filter { Instant.ofEpochMilli(it.epochMs).atZone(zone).toLocalDate() == date && it.epochMs >= hourMs }
            .map { hour(it, zone) }
    }

    /** The hours drawn for a chip: the first chip (today) is the next 24 h, any other the steps of that day. */
    fun hoursFor(f: WeatherFull.Full, chip: Int, chips: List<DayChip>, nowMs: Long, zone: ZoneId): List<Hour> =
        if (chip <= 0 || chip >= chips.size) next24(f, nowMs, zone) else day(f, chips[chip].date, nowMs, zone)

    /** Up to [DAYS] day chips from today: weekday, the midday symbol, max / min from the source. */
    fun chips(f: WeatherFull.Full, nowMs: Long, zone: ZoneId): List<DayChip> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        return f.daily.filter { !it.date.isBefore(today) }.take(DAYS).map { d -> DayChip(d.date, middaySymbol(f, d.date, zone), d.maxC, d.minC) }
    }

    /** The symbol of the step nearest local noon on [date] (its 6 h block where there is one, else its 1 h block). */
    fun middaySymbol(f: WeatherFull.Full, date: LocalDate, zone: ZoneId): String? {
        val noon = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        return f.steps.filter { Instant.ofEpochMilli(it.epochMs).atZone(zone).toLocalDate() == date }
            .sortedBy { abs(it.epochMs - noon) }
            .firstNotNullOfOrNull { s -> s.blocks["next_6_hours"]?.symbol ?: s.blocks["next_1_hours"]?.symbol ?: s.blocks["next_12_hours"]?.symbol }
    }

    /** The day figures of the sections: the day's precipitation (the source's blocks summed), highest wind, mean humidity. */
    fun sections(f: WeatherFull.Full, date: LocalDate, zone: ZoneId): Sections {
        val d = f.daily.firstOrNull { it.date == date }
        val hum = f.steps.filter { Instant.ofEpochMilli(it.epochMs).atZone(zone).toLocalDate() == date }.mapNotNull { it.instant["relative_humidity"] }
        return Sections(d?.precipMm, d?.maxWindMs?.let { it * 3.6 }, if (hum.isEmpty()) null else hum.average())
    }

    /** The weekday as the chip shows it ("Thu"), in [locale]. */
    fun weekday(date: LocalDate, locale: Locale = Locale.getDefault()): String =
        date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale).replaceFirstChar { it.uppercase(locale) }

    /** Beaufort force (0..12) of a wind speed in km/h. */
    fun beaufort(kmh: Double): Int {
        val limits = doubleArrayOf(1.0, 6.0, 12.0, 20.0, 29.0, 39.0, 50.0, 62.0, 75.0, 89.0, 103.0, 118.0)
        for ((i, l) in limits.withIndex()) if (kmh < l) return i
        return 12
    }

    /** MET symbol_code to the condition the header writes: "lightrainshowers_day" -> "Light rain showers". Null for no symbol. */
    fun condition(symbol: String?): String? {
        val s = symbol?.substringBefore('_')?.lowercase(Locale.US)?.ifBlank { null } ?: return null
        val tokens = listOf("clearsky" to "clear sky", "partlycloudy" to "partly cloudy", "cloudy" to "cloudy", "fair" to "fair",
            "fog" to "fog", "light" to "light", "heavy" to "heavy", "rainshowers" to "rain showers", "sleetshowers" to "sleet showers",
            "snowshowers" to "snow showers", "rain" to "rain", "sleet" to "sleet", "snow" to "snow", "showers" to "showers",
            "and" to "and", "thunder" to "thunder", "s" to "")
        val out = ArrayList<String>()
        var i = 0
        while (i < s.length) {
            val t = tokens.firstOrNull { s.startsWith(it.first, i) } ?: return s.replaceFirstChar { it.uppercase() }
            if (t.second.isNotEmpty()) out += t.second
            i += t.first.length
        }
        return out.joinToString(" ").replaceFirstChar { it.uppercase() }
    }

    /** The icon of a MET symbol, as an emoji (night variants of clear / fair get the moon). Empty for no symbol. */
    fun icon(symbol: String?): String {
        val s = symbol?.lowercase(Locale.US) ?: return ""
        val night = s.endsWith("_night") || s.endsWith("_polartwilight")
        val b = s.substringBefore('_')
        return when {
            b.isBlank() -> ""
            "thunder" in b -> "⛈"
            "sleet" in b -> "🌨"
            "snow" in b -> "❄"
            "showers" in b -> if (night) "🌧" else "🌦"
            "rain" in b || "drizzle" in b -> "🌧"
            b == "fog" -> "🌫"
            b == "clearsky" -> if (night) "🌙" else "☀"
            b == "fair" -> if (night) "🌙" else "🌤"
            b == "partlycloudy" -> if (night) "☁" else "⛅"
            b == "cloudy" -> "☁"
            else -> ""
        }
    }
}
