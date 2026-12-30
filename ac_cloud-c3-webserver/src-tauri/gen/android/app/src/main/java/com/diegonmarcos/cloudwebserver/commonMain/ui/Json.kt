package com.diegonmarcos.cloudwebserver.ui

import com.diegonmarcos.cloudwebserver.json.JSONArray
import com.diegonmarcos.cloudwebserver.json.JSONObject

// ── JSON helpers: every read is optional, a missing key is a "-" on screen, never an exception ────────────────────────────

fun JSONObject?.str(key: String, def: String = "-"): String {
    if (this == null || !has(key) || isNull(key)) return def
    val v = opt(key)
    return if (v is JSONArray) (0 until v.length()).joinToString(", ") { v.opt(it)?.toString().orEmpty() } else v.toString()
}

fun JSONObject?.objs(key: String): List<JSONObject> {
    val a = this?.optJSONArray(key) ?: return emptyList()
    return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
}

fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

fun JSONArray?.strs(): List<String> = if (this == null) emptyList() else (0 until length()).map { opt(it)?.toString().orEmpty() }

/** `[[k, v], ...]` rows (the shape of the about / sections JSON). */
fun JSONArray?.pairs(): List<Pair<String, String>> = if (this == null) emptyList() else (0 until length()).mapNotNull { i ->
    optJSONArray(i)?.let { it.opt(0)?.toString().orEmpty() to it.opt(1)?.toString().orEmpty() }
}

/** The web shell's fmtUp. */
fun fmtUp(sec: Long?): String = when {
    sec == null || sec < 0 -> "-"
    sec >= 3600 -> "${sec / 3600} h ${sec % 3600 / 60} min"
    sec >= 60 -> "${sec / 60} min ${sec % 60} s"
    else -> "$sec s"
}

fun JSONObject?.longOrNull(key: String): Long? = if (this == null || !has(key) || isNull(key)) null else optLong(key)
