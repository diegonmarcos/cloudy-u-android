package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.FleetDate

/** One FRED series, from [lookbackDays] before [today]: the public graph endpoint honours the window for a single series only. */
fun Requests.fred(endpoint: String, seriesId: String, today: FleetDate, lookbackDays: Int): String =
    url(endpoint, "", listOf("id" to seriesId, "cosd" to today.minusDays(lookbackDays.toLong()).toString()))
