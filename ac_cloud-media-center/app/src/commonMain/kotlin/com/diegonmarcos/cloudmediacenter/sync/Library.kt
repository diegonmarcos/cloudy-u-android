package com.diegonmarcos.cloudmediacenter.sync

import kotlinx.serialization.Serializable

/* The synced library, stored as web/cmc_library_v1 in the web app's own shape. */

@Serializable
data class SyncTrack(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val isrc: String = "",
    val durationMs: Long = 0,
    val url: String = "",
    val image: String = "",
    val match: String = "",
)

@Serializable
data class SyncPlaylist(
    val id: String,
    val source: String,
    val area: String,
    val kind: String = "playlist",
    val title: String = "Untitled",
    val owner: String = "",
    val count: Int = 0,
    val url: String = "",
    val image: String = "",
    val items: List<SyncTrack> = emptyList(),
    val matched: Int? = null,
)

@Serializable
data class Report(val id: String, val ok: Boolean, val count: Int = 0, val error: String = "")

@Serializable
data class SyncLibrary(val updated: Long = 0, val playlists: List<SyncPlaylist> = emptyList(), val report: List<Report> = emptyList())

@Serializable
data class SyncSchedule(val schedule: String = "off", val last: Long = 0)

val SCHEDULES = listOf("off" to "Off, on demand only", "daily" to "Daily", "weekly" to "Weekly")

private const val DAY_MS = 86_400_000L

fun dueForSync(schedule: String, last: Long, now: Long): Boolean {
    val gap = when (schedule) {
        "daily" -> DAY_MS
        "weekly" -> 7 * DAY_MS
        else -> return false
    }
    return last == 0L || now - last >= gap
}

/** The library rows an area chip and a search leave. */
fun found(library: SyncLibrary, area: String, q: String): List<SyncPlaylist> = library.playlists.filter { p ->
    (area.isEmpty() || p.area == area) && (q.isEmpty() || "${p.title} ${p.owner} ${p.source}".lowercase().contains(q.lowercase()))
}

fun rowSub(p: SyncPlaylist): String = listOf(
    p.source,
    p.owner,
    "${p.count} " + if (p.kind == "board") "pins" else "items",
    if (p.area == "music" && p.matched != null) "${p.matched} in collection" else "",
).filter { it.isNotEmpty() }.joinToString(" · ")
