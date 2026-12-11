package com.diegonmarcos.cloudme

import android.content.Context
import android.provider.MediaStore
import com.diegonmarcos.cloudme.health.HcState
import com.diegonmarcos.cloudme.health.HealthHc
import com.diegonmarcos.cloudme.health.Tracked
import com.diegonmarcos.cloudme.health.TrackedHc
import com.diegonmarcos.cloudme.health.TrackedRange
import com.diegonmarcos.superapp.devtools.FleetIpc
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One Tracked metric as Health Connect answered it: today's value and the last 7 days as (ISO date, value or null). */
data class HealthReading(val today: Double?, val week: List<Pair<String, Double?>>)

/**
 * #2094 the LIVE values of the Pers > Trackers datasets, published next to the declarations on Cloud Me's fleet IPC door:
 * `trackers/<id>` answers {id, title, page, mock, data: {...declaration..., live: {...}}}. `live` is what Notify > Boards > Me draws:
 *  - health: per metric today, the last 7 days, goal, progress, last_date (the newest day with a value) and its source; when Health Connect
 *    cannot be read right now (no background read) the last values Cloud Me read while open are published as `stale` with their date.
 *  - nav: Cloud Nav's last place, moves / stops / sleeps, distance, steps, the route points and the daily distance and sleep.
 *  - money: the daily totals and the category split of the latest month (mock while the dataset is mock).
 *  - media: the phone's MediaStore photos and videos: totals, the last 7 days and the newest items.
 * Pure rules (health, nav, money, media) take what was read and return the JSON; the readers below only fetch. Tests: TrackersLiveTest.
 */
object TrackersLive {
    /** The last live Health answer, kept in cacheDir (a cache Cloud Me refills whenever Health > Tracked is open; never state worth migrating). */
    const val CACHE_FILE = "trackers-live-health.json"
    const val NAV_PKG = "com.diegonmarcos.cloudnav"
    const val NAV_DAYS = 3

    fun enrich(ctx: Context, id: String, answer: JSONObject): JSONObject {
        val data = answer.optJSONObject("data") ?: return answer
        val live = runCatching {
            when (id) {
                "health" -> healthNow(ctx, data)
                "money" -> money(data, LocalDate.now())
                "nav" -> navNow(ctx)
                "media" -> mediaNow(ctx)
                else -> null
            }
        }.getOrElse { JSONObject().put("status", "failed").put("why", "${it.javaClass.simpleName}: ${it.message ?: ""}".trim()) }
        if (live != null) data.put("live", live)
        return answer
    }

    // ── health ──
    private fun progress(v: Double?, goal: Double): Any = if (goal <= 0.0 || v == null) JSONObject.NULL else (v / goal).coerceIn(0.0, 1.0)

    /** [read] null = Health Connect could not be read ([why] says why); [cached] = the last live answer Cloud Me stored. */
    fun health(decl: JSONObject, read: Map<String, HealthReading>?, why: String, today: LocalDate, cached: JSONObject?, nowMs: Long): JSONObject {
        val ms = decl.optJSONArray("metrics") ?: JSONArray()
        val cachedBy = cached?.optJSONArray("metrics")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.associateBy { it.optString("id") } }.orEmpty()
        var live = 0; var stale = 0
        val out = JSONArray()
        for (i in 0 until ms.length()) {
            val m = ms.getJSONObject(i); val id = m.getString("id"); val goal = m.optDouble("goal", 0.0)
            val r = read?.get(id)
            val o = JSONObject().put("id", id).put("label", m.optString("label")).put("unit", m.optString("unit")).put("goal", goal)
                .put("decimals", m.optInt("decimals")).put("source", "Health Connect, read by Cloud Me")
            if (r != null && (r.today != null || r.week.any { it.second != null })) {
                live++
                o.put("today", r.today ?: JSONObject.NULL)
                o.put("week", JSONArray(r.week.map { JSONObject().put("date", it.first).put("value", it.second ?: JSONObject.NULL) }))
                o.put("last_date", if (r.today != null) today.toString() else r.week.lastOrNull { it.second != null }?.first ?: "")
                o.put("stale", false)
            } else {
                val c = cachedBy[id]?.takeIf { it.optString("last_date").isNotBlank() }
                if (c != null) {
                    stale++
                    o.put("today", c.opt("today") ?: JSONObject.NULL).put("week", c.optJSONArray("week") ?: JSONArray())
                    o.put("last_date", c.optString("last_date")).put("stale", true).put("as_of", cached?.optString("as_of").orEmpty())
                } else {
                    o.put("today", JSONObject.NULL).put("week", JSONArray()).put("last_date", "").put("stale", false)
                }
            }
            o.put("progress", progress(if (o.isNull("today")) null else o.getDouble("today"), goal))
            out.put(o)
        }
        val status = when { live > 0 -> "live"; stale > 0 -> "cached"; why.isNotBlank() -> "no_access"; else -> "empty" }
        val reason = when {
            live > 0 -> ""
            why.isNotBlank() -> why
            else -> "Health Connect gave Cloud Me no values while it ran in the background; open Cloud Me > Pers > Trackers > Health once to refresh them."
        }
        return JSONObject().put("status", status).put("why", reason).put("as_of", if (live > 0) today.toString() else cached?.optString("as_of").orEmpty())
            .put("read_at", nowMs).put("metrics", out)
    }

    private fun healthNow(ctx: Context, decl: JSONObject): JSONObject {
        val metrics = Tracked.parse(decl.toString())
        val zone = ZoneId.systemDefault(); val today = LocalDate.now(zone)
        val file = java.io.File(ctx.cacheDir, CACHE_FILE)
        val state = runBlocking {
            HealthHc.guarded(ctx, TrackedHc.readPerms(metrics.map { it.id })) { c ->
                metrics.associate { m ->
                    m.id to HealthReading(
                        runCatching { TrackedHc.today(c, m.id, zone) }.getOrNull(),
                        runCatching { TrackedHc.series(c, m.id, TrackedRange.WEEK, zone, m.avg) }.getOrDefault(emptyList()).map { it.start.toLocalDate().toString() to it.value },
                    )
                }
            }
        }
        val why = when (state) {
            is HcState.Unavailable -> state.why
            is HcState.NeedPermission -> "Health Connect has not been allowed to share these metrics with Cloud Me yet."
            else -> ""
        }
        val cached = runCatching { JSONObject(file.readText()) }.getOrNull()
        val out = health(decl, (state as? HcState.Ready<Map<String, HealthReading>>)?.data, why, today, cached, System.currentTimeMillis())
        if (out.optString("status") == "live") runCatching { file.writeText(out.toString()) }
        return out
    }

    /** Called by Health > Tracked after it read Health Connect in the foreground: the values the door publishes later while Cloud Me is closed. */
    fun cacheHealth(ctx: Context, decl: JSONObject, read: Map<String, HealthReading>) {
        val out = health(decl, read, "", LocalDate.now(), null, System.currentTimeMillis())
        if (out.optString("status") == "live") runCatching { java.io.File(ctx.cacheDir, CACHE_FILE).writeText(out.toString()) }
    }

    // ── money ──
    /** The daily totals (the latest 14 days that have rows, oldest first), the latest month's categories and its total. */
    fun money(data: JSONObject, today: LocalDate): JSONObject {
        val a = data.optJSONArray("rows") ?: JSONArray()
        val rows = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("date").length >= 10 }
        val mock = data.optBoolean("mock", false)
        if (rows.isEmpty()) return JSONObject().put("status", "empty").put("why", "The Money dataset has no rows.").put("mock", mock)
        val byDay = rows.groupBy { it.getString("date") }.mapValues { (_, v) -> v.sumOf { it.optDouble("amount", 0.0) } }.toSortedMap()
        val days = byDay.entries.toList().takeLast(14)
        val month = rows.maxOf { it.getString("date").take(7) }
        val inMonth = rows.filter { it.getString("date").startsWith(month) }
        val cats = inMonth.groupBy { it.optString("category").ifBlank { "Other" } }.mapValues { (_, v) -> v.sumOf { it.optDouble("amount", 0.0) } }
            .entries.sortedByDescending { it.value }
        return JSONObject().put("status", if (mock) "mock" else "live").put("mock", mock).put("label", data.optString("label")).put("currency", data.optString("currency"))
            .put("as_of", days.last().key).put("today", today.toString()).put("month", month).put("month_total", inMonth.sumOf { it.optDouble("amount", 0.0) })
            .put("days", JSONArray(days.map { JSONObject().put("date", it.key).put("total", it.value) }))
            .put("categories", JSONArray(cats.map { JSONObject().put("category", it.key).put("total", it.value) }))
    }

    // ── nav ──
    private fun place(loc: JSONObject?): Triple<String, Double?, Double?> {
        if (loc == null) return Triple("", null, null)
        return Triple(loc.optString("name").ifBlank { loc.optString("address") }, if (loc.has("lat")) loc.getDouble("lat") else null, if (loc.has("lon")) loc.getDouble("lon") else null)
    }

    /** Cloud Nav's `tracker/segments` (v1) bodies of the last days and its `tracker/daily` body, boiled to what the board draws. */
    fun nav(segmentBodies: List<String>, dailyBody: String?, why: String): JSONObject {
        class Seg(val kind: String, val start: Long, val end: Long, val name: String, val lat: Double?, val lon: Double?, val steps: Long, val dist: Long)
        val segs = ArrayList<Seg>()
        for (b in segmentBodies) {
            val arr = runCatching { JSONObject(b).optJSONArray("segments") }.getOrNull() ?: continue
            for (i in 0 until arr.length()) {
                val g = arr.getJSONObject(i)
                if (g.optString("type") == "move") {
                    val (n, la, lo) = place(g.optJSONObject("to"))
                    segs += Seg("move", g.getLong("start"), g.getLong("end"), n, la, lo, g.optLong("steps"), g.optLong("distance_m"))
                } else {
                    val (n, la, lo) = place(g.optJSONObject("location"))
                    segs += Seg(if (g.optString("kind") == "sleep") "sleep" else "stop", g.getLong("start"), g.getLong("end"), n, la, lo, 0L, 0L)
                }
            }
        }
        segs.sortBy { it.start }
        val daily = JSONArray()
        runCatching {
            val d = JSONObject(dailyBody ?: "").optJSONArray("days") ?: JSONArray()
            for (i in 0 until d.length()) {
                val x = d.getJSONObject(i); val veh = x.optJSONObject("vehicle_m")
                val vehM = veh?.keys()?.asSequence()?.sumOf { veh.optLong(it) } ?: 0L
                daily.put(JSONObject().put("date", x.optString("date")).put("walk_m", x.optLong("walk_m")).put("run_m", x.optLong("run_m")).put("vehicle_m", vehM)
                    .put("sleep_h", x.optDouble("sleep_h", 0.0)).put("visits", x.optInt("visits")))
            }
        }
        if (segs.isEmpty() && daily.length() == 0) return JSONObject().put("status", "no_data").put("why", why.ifBlank { "Cloud Nav holds no timeline for the last $NAV_DAYS days." })
        val last = segs.lastOrNull { it.kind != "move" && it.name.isNotBlank() }
        val pts = segs.filter { it.lat != null && it.lon != null }.takeLast(60)
        return JSONObject().put("status", "live").put("window_days", NAV_DAYS).put("source", "Cloud Nav (tracker/segments, tracker/daily)")
            .put("as_of", segs.lastOrNull()?.end ?: 0L)
            .put("last_place", if (last == null) JSONObject.NULL else JSONObject().put("name", last.name).put("since", last.start).put("kind", last.kind))
            .put("moves", segs.count { it.kind == "move" }).put("stops", segs.count { it.kind == "stop" }).put("sleeps", segs.count { it.kind == "sleep" })
            .put("distance_m", segs.sumOf { it.dist }).put("steps", segs.sumOf { it.steps })
            .put("points", JSONArray(pts.map { JSONObject().put("lat", it.lat).put("lon", it.lon).put("kind", it.kind).put("t", it.start) }))
            .put("daily", daily)
    }

    private fun navNow(ctx: Context): JSONObject {
        if (!FleetIpc.hasDoor(ctx, NAV_PKG)) return nav(emptyList(), null, "Cloud Nav is not installed.")
        val today = LocalDate.now()
        val reads = (0 until NAV_DAYS).map { FleetIpc.call(ctx, NAV_PKG, "tracker/segments", mapOf("date" to today.minusDays(it.toLong()).toString()), httpFallback = false) }
        val daily = FleetIpc.call(ctx, NAV_PKG, "tracker/daily", mapOf("days" to "7"), httpFallback = false)
        val why = reads.firstOrNull { !it.ok }?.let { "Cloud Nav did not answer (${it.status} ${it.note})".trim() }.orEmpty()
        return nav(reads.filter { it.ok }.map { it.body }, daily.takeIf { it.ok }?.body, why)
    }

    // ── media ──
    /** [id] is the MediaStore row id (0 = unknown); [thumb] a small JPEG of the item, base64 without wraps, blank when none could be made (#2094 the Me board draws it). */
    data class MediaItem(val name: String, val video: Boolean, val addedSec: Long, val id: Long = 0L, val thumb: String = "")

    /** [recent] = the photos and videos added in the last 7 days, newest first; the totals are every photo / video on the phone. */
    fun media(recent: List<MediaItem>, images: Int, videos: Int, today: LocalDate, zone: ZoneId): JSONObject {
        val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
        val per = recent.groupingBy { Instant.ofEpochSecond(it.addedSec).atZone(zone).toLocalDate() }.eachCount()
        return JSONObject().put("status", if (images + videos > 0) "live" else "empty").put("source", "MediaStore (Cloud Gallery's media)")
            .put("images", images).put("videos", videos).put("as_of", today.toString())
            .put("days", JSONArray(days.map { JSONObject().put("date", it.toString()).put("count", per[it] ?: 0) }))
            .put("recent", JSONArray(recent.take(6).map { JSONObject().put("name", it.name).put("video", it.video).put("added", it.addedSec).put("id", it.id).put("thumb", it.thumb) }))
    }

    const val THUMBS = 6
    const val THUMB_PX = 144

    /** The item's thumbnail as base64 JPEG (quality 70, at most [THUMB_PX] square), or blank: no id, Android before 10, or the system could not make one. */
    private fun thumbOf(ctx: Context, m: MediaItem): String {
        if (m.id <= 0L || android.os.Build.VERSION.SDK_INT < 29) return ""
        return runCatching {
            val base = if (m.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val bmp = ctx.contentResolver.loadThumbnail(android.content.ContentUris.withAppendedId(base, m.id), android.util.Size(THUMB_PX, THUMB_PX), null)
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, out)
            android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
        }.getOrDefault("")
    }

    private fun mediaNow(ctx: Context): JSONObject {
        val uri = MediaStore.Files.getContentUri("external")
        val since = (System.currentTimeMillis() / 1000) - 7L * 86_400
        val recent = ArrayList<MediaItem>()
        ctx.contentResolver.query(uri, arrayOf(MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.DATE_ADDED, MediaStore.Files.FileColumns._ID),
            "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (1,3) AND ${MediaStore.Files.FileColumns.DATE_ADDED} >= ?", arrayOf(since.toString()),
            "${MediaStore.Files.FileColumns.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) recent += MediaItem(c.getString(0).orEmpty(), c.getInt(1) == 3, c.getLong(2), c.getLong(3))
        }
        // #2094 a small thumbnail for the few items the board lists (media() keeps six), made from Cloud Gallery's own MediaStore rows
        val withThumbs = recent.mapIndexed { i, m -> if (i < THUMBS) m.copy(thumb = thumbOf(ctx, m)) else m }
        recent.clear(); recent += withThumbs
        fun count(type: Int) = ctx.contentResolver.query(uri, arrayOf(MediaStore.Files.FileColumns._ID), "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?", arrayOf(type.toString()), null)?.use { it.count } ?: 0
        return media(recent, count(1), count(3), LocalDate.now(), ZoneId.systemDefault())
    }
}
