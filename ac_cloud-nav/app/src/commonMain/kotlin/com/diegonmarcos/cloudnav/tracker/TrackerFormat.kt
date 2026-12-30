package com.diegonmarcos.cloudnav.tracker

object TrackerFormat {
    fun distance(m: Long) = if (m >= 1000) "${fixed(m / 1000.0, 1)} km" else "$m m"
    fun coords(lat: Double?, lon: Double?): String = if (lat != null && lon != null) "${fixed(lat, 5)}, ${fixed(lon, 5)}" else "no coordinates"
    fun hours(h: Double) = "${fixed(h, 1)} h"
    /** Thousands grouped with commas. */
    fun n(v: Long): String = (if (v < 0) "-" else "") + v.toString().removePrefix("-").reversed().chunked(3).joinToString(",").reversed()
}
