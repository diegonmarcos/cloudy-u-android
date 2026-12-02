package com.diegonmarcos.superapp.boards.weather

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * #2033 (point 5) PURE side of Notify > Boards > Weather: EVERYTHING the Weather badge's source answers, not a summary.
 *
 * The source is the one the persistent Weather badge already reads (notificationcenter/WeatherModel.apiUrl): MET Norway
 * `locationforecast/2.0/complete`, the fullest product of that API (the `compact` one drops the percentiles, the fog, the
 * cloud layers, the UV, the dew point and the thunder probability). The badge service caches the whole body
 * (WeatherFixStore.loadForecast); this model reads that body and keeps every field it carries:
 *
 *  - [Step.instant]: every `data.instant.details` key at the step (temperature and its 10/90 percentiles, pressure, humidity,
 *    dew point, cloud cover and its low/medium/high layers, fog, UV, wind speed / gust / direction and their percentiles);
 *  - [Step.blocks]: every `next_1_hours` / `next_6_hours` / `next_12_hours` block: its symbol and every detail
 *    (precipitation amount / min / max, probability of precipitation and of thunder, 6 h temperature min / max);
 *  - [Full.updatedAt], [Full.units], the geometry (lat, lon, altitude).
 *
 * Keys are read as the source names them, so a field MET adds later shows up without a code change. A field the board asks
 * for and this body does not carry ([Full.missing]) is drawn as "not provided by MET Norway", never invented. No
 * network, no Android: unit tested in WeatherFullTest on a recorded body.
 */
object WeatherFull {
    const val SOURCE = "MET Norway"
    const val PRODUCT = "locationforecast/2.0/complete"
    /** How many hours ahead the hourly table reaches (the source's hourly steps end about 60 h out). */
    const val HOURLY_H = 48

    /**
     * What a full weather page is expected to show, concept to the source key that carries it. A concept whose key no step of
     * the body carries is drawn as "not provided by MET Norway" ([missing]); MET publishes no visibility and no air quality
     * index in locationforecast, and feels-like only as `apparent_air_temperature` where its model has it.
     */
    val EXPECTED: List<Pair<String, String>> = listOf(
        "Temperature" to "air_temperature", "Feels like" to "apparent_air_temperature", "Humidity" to "relative_humidity",
        "Dew point" to "dew_point_temperature", "Pressure" to "air_pressure_at_sea_level", "Wind speed" to "wind_speed",
        "Wind gust" to "wind_speed_of_gust", "Wind direction" to "wind_from_direction", "Precipitation" to "precipitation_amount",
        "Precipitation probability" to "probability_of_precipitation", "Thunder probability" to "probability_of_thunder",
        "Cloud cover" to "cloud_area_fraction", "Fog" to "fog_area_fraction", "UV index" to "ultraviolet_index_clear_sky",
        "Visibility" to "visibility", "Air quality index" to "air_quality_index",
    )

    /** The blocks a step can carry, in duration order. */
    val BLOCKS = listOf("next_1_hours", "next_6_hours", "next_12_hours")

    /** The instant keys in reading order; any other key the source sends follows these, sorted. */
    val INSTANT_ORDER = listOf(
        "air_temperature", "apparent_air_temperature", "air_temperature_percentile_10", "air_temperature_percentile_90", "dew_point_temperature",
        "relative_humidity", "air_pressure_at_sea_level", "wind_speed", "wind_speed_of_gust", "wind_from_direction",
        "wind_speed_percentile_10", "wind_speed_percentile_90", "cloud_area_fraction", "cloud_area_fraction_low",
        "cloud_area_fraction_medium", "cloud_area_fraction_high", "fog_area_fraction", "ultraviolet_index_clear_sky",
    )

    /** [summary]: every `summary` string the source gives (symbol_code, symbol_confidence, ...); [symbol] is its symbol_code. */
    data class Block(val symbol: String?, val details: Map<String, Double>, val summary: Map<String, String> = emptyMap())
    data class Step(val epochMs: Long, val instant: Map<String, Double>, val blocks: Map<String, Block>)
    data class Day(
        val date: LocalDate, val minC: Double?, val maxC: Double?, val precipMm: Double?, val maxPrecipPct: Double?,
        val maxThunderPct: Double?, val maxWindMs: Double?, val maxGustMs: Double?, val symbols: List<String>, val steps: Int,
    )
    data class Full(
        val updatedAt: String?, val units: Map<String, String>, val lat: Double?, val lon: Double?, val altitudeM: Double?,
        /** The step the board calls "now": the first one at or after the current hour. */
        val now: Step?,
        /** The steps of the next [HOURLY_H] hours (hourly where the source is hourly). */
        val hourly: List<Step>,
        /** Every day the source covers, in local dates. */
        val daily: List<Day>,
        /** Every step the body carries (the daily aggregation's input). */
        val steps: List<Step>,
    ) {
        /** Every instant key any step carries, in [INSTANT_ORDER] then the rest sorted. */
        val instantKeys: List<String> get() = ordered(steps.flatMap { it.instant.keys }.toSet())
        /** Every key any step carries, instant or block detail. */
        val allKeys: Set<String> get() = steps.flatMap { s -> s.instant.keys + s.blocks.values.flatMap { it.details.keys } }.toSet()
        /** The [EXPECTED] concepts this body does not carry. */
        val missing: List<Pair<String, String>> get() = allKeys.let { k -> EXPECTED.filter { it.second !in k } }
        /** Every summary key per block any step carries. */
        val summaryKeys: Map<String, List<String>> get() = BLOCKS.associateWith { b ->
            steps.flatMap { it.blocks[b]?.summary?.keys.orEmpty() }.toSet().sorted()
        }.filterValues { it.isNotEmpty() }
        /** Every detail key per block any step carries. */
        val blockKeys: Map<String, List<String>> get() = BLOCKS.associateWith { b ->
            steps.flatMap { it.blocks[b]?.details?.keys.orEmpty() }.toSet().sorted()
        }.filterValues { it.isNotEmpty() }
    }

    fun ordered(keys: Set<String>): List<String> = INSTANT_ORDER.filter { it in keys } + (keys - INSTANT_ORDER.toSet()).sorted()

    private fun numbers(o: JSONObject?): Map<String, Double> {
        if (o == null) return emptyMap()
        val m = LinkedHashMap<String, Double>()
        for (k in o.keys()) { val v = o.optDouble(k); if (!v.isNaN()) m[k] = v }
        return m
    }

    /** Parse a `complete` body. Null on a contract break (no timeseries): the board then says why, never a guessed number. */
    fun parse(body: String?, now: Instant, zone: ZoneId): Full? = runCatching {
        val root = JSONObject(body ?: return null)
        val props = root.getJSONObject("properties")
        val meta = props.optJSONObject("meta")
        val units = meta?.optJSONObject("units")?.let { u -> u.keys().asSequence().associateWith { u.getString(it) } }.orEmpty()
        val coords = root.optJSONObject("geometry")?.optJSONArray("coordinates")
        val ts = props.getJSONArray("timeseries")
        val steps = ArrayList<Step>()
        for (i in 0 until ts.length()) {
            val e = ts.getJSONObject(i)
            val t = Instant.parse(e.getString("time")).toEpochMilli()
            val data = e.getJSONObject("data")
            val blocks = LinkedHashMap<String, Block>()
            for (b in BLOCKS) data.optJSONObject(b)?.let { o ->
                val sum = o.optJSONObject("summary")?.let { j -> j.keys().asSequence().associateWith { j.optString(it) } }.orEmpty()
                blocks[b] = Block(sum["symbol_code"]?.takeIf { it.isNotBlank() }, numbers(o.optJSONObject("details")), sum)
            }
            steps += Step(t, numbers(data.optJSONObject("instant")?.optJSONObject("details")), blocks)
        }
        if (steps.isEmpty()) return null
        val hourMs = now.truncatedTo(java.time.temporal.ChronoUnit.HOURS).toEpochMilli()
        val ahead = steps.filter { it.epochMs >= hourMs }
        Full(
            updatedAt = meta?.optString("updated_at")?.takeIf { it.isNotBlank() },
            units = units,
            lat = coords?.optDouble(1)?.takeIf { !it.isNaN() },
            lon = coords?.optDouble(0)?.takeIf { !it.isNaN() },
            altitudeM = coords?.takeIf { it.length() > 2 }?.optDouble(2)?.takeIf { !it.isNaN() },
            now = ahead.firstOrNull(),
            hourly = ahead.filter { it.epochMs < hourMs + HOURLY_H * 3_600_000L },
            daily = daily(steps, zone),
            steps = steps,
        )
    }.getOrNull()

    /**
     * One row per local date the body covers. Temperature min / max from every instant reading and every 6 h block's
     * min / max; precipitation summed over non-overlapping blocks (the 1 h block where the source is hourly, else the 6 h
     * one), attributed to the date the block starts on; probabilities and wind are the day's highest.
     */
    fun daily(steps: List<Step>, zone: ZoneId): List<Day> {
        val byDay = steps.groupBy { Instant.ofEpochMilli(it.epochMs).atZone(zone).toLocalDate() }
        var coveredUntil = Long.MIN_VALUE
        val precip = HashMap<LocalDate, Double>()
        for (s in steps.sortedBy { it.epochMs }) {
            if (s.epochMs < coveredUntil) continue
            val (b, h) = when {
                s.blocks["next_1_hours"]?.details?.containsKey("precipitation_amount") == true -> "next_1_hours" to 1
                s.blocks["next_6_hours"]?.details?.containsKey("precipitation_amount") == true -> "next_6_hours" to 6
                else -> continue
            }
            val d = Instant.ofEpochMilli(s.epochMs).atZone(zone).toLocalDate()
            precip[d] = (precip[d] ?: 0.0) + s.blocks.getValue(b).details.getValue("precipitation_amount")
            coveredUntil = s.epochMs + h * 3_600_000L
        }
        fun top(l: List<Double>) = l.maxOrNull()
        return byDay.toSortedMap().map { (date, ss) ->
            val temps = ss.mapNotNull { it.instant["air_temperature"] } +
                ss.mapNotNull { it.blocks["next_6_hours"]?.details?.get("air_temperature_min") } +
                ss.mapNotNull { it.blocks["next_6_hours"]?.details?.get("air_temperature_max") }
            Day(
                date = date, minC = temps.minOrNull(), maxC = temps.maxOrNull(), precipMm = precip[date],
                maxPrecipPct = top(ss.flatMap { s -> s.blocks.values.mapNotNull { it.details["probability_of_precipitation"] } }),
                maxThunderPct = top(ss.flatMap { s -> s.blocks.values.mapNotNull { it.details["probability_of_thunder"] } }),
                maxWindMs = top(ss.mapNotNull { it.instant["wind_speed"] }),
                maxGustMs = top(ss.mapNotNull { it.instant["wind_speed_of_gust"] }),
                symbols = ss.flatMap { s -> s.blocks.values.mapNotNull { it.symbol } }.distinct(),
                steps = ss.size,
            )
        }
    }

    /** A source unit as drawn: celsius -> °C, degrees -> °, the UV index's "1" -> nothing. */
    fun unit(u: String?): String = when (u) {
        null, "", "1" -> ""; "celsius" -> "°C"; "degrees" -> "°"; "%" -> "%"; else -> u
    }

    /** "12.3 °C", "250° WSW", "0.4 mm": the value with the unit the source declares for [key]. */
    fun value(key: String, v: Double, units: Map<String, String>): String {
        val n = if (v == Math.rint(v) && kotlin.math.abs(v) < 1e9) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)
        val u = unit(units[key])
        val text = when (u) { "", "%", "°", "°C" -> n + u; else -> "$n $u" }
        return if (key == "wind_from_direction") "$text ${compass(v)}" else text
    }

    /** The 16-point compass name of a direction the wind comes FROM. */
    fun compass(deg: Double): String {
        val names = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
        return names[(((deg % 360 + 360) % 360) / 22.5 + 0.5).toInt() % 16]
    }

    /** A source key as words, for a key this app has no label for: "wind_speed_of_gust" -> "Wind speed of gust". */
    fun words(key: String): String = key.replace('_', ' ').replaceFirstChar { it.uppercase() }

    /** The request the badge makes, for the board's Source section. */
    fun endpoint(lat: Double, lon: Double): String = com.diegonmarcos.superapp.notificationcenter.WeatherModel.apiUrl(lat, lon)
}
