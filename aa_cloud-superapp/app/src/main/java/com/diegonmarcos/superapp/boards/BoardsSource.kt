package com.diegonmarcos.superapp.boards

import android.app.PendingIntent
import android.content.Context
import android.database.Cursor
import android.net.Uri
import com.diegonmarcos.superapp.devtools.FleetIpc
import com.diegonmarcos.superapp.launcher.AggregatorModel
// The PHONE feed (other apps' notifications captured by the listener), not core.NotificationStore — the in-app
// feed keeps exactly one reader (test-notification-centre-is-singular T4), and this file is not it.
import com.diegonmarcos.superapp.notificationcenter.PhoneNotificationStore as PhoneFeed
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/**
 * Boards (was Projects) — where each board's data comes from. Every board reads the app that OWNS the data; none of
 * them carries a number of its own. Each read answers [Read.Ok] or [Read.Unavailable] with the honest reason
 * (not installed, no permission, too old, failed), and the page prints that reason instead of an empty list.
 *
 *  - Inboxes: cloud-mail's agentmail provider (signature permission CONSTELLATION_DATA) for fleet mail, and the
 *    SuperApp's own notification listener (PhoneNotificationStore) for every other app — fleet chat / matrix / ntfy
 *    and third-party WhatsApp, Gmail, Telegram… — grouped by app.
 *  - ME (was My-PM): cloud-nav's tracker over the fleet IPC door (com.diegonmarcos.cloudnav.fleet, signature-guarded):
 *    `tracker/steps`, `tracker/places` and, for MyTrips and MyHealth, the contract-v1 `tracker/segments` and
 *    `tracker/daily`. The old `tracker/timeline` is read only as a compatibility shim for a Cloud Nav that predates v1
 *    (one release; then the shim and [BoardsWire.timeline] go).
 *  - Tasks: cloud-tasks over the same door: `projects/list`.
 *
 * Tests swap [Boards.source] for a fake; the parsers in [BoardsWire] are pure.
 */
interface BoardsSource {
    fun fleetMail(limit: Int = 30): Read<List<InboxItem>>
    fun phoneNotifications(): Read<List<InboxItem>>
    /** #2017 The unread report's mail: the newest [limit] messages Cloud Mail shares, any age, each with its account and folder id. */
    fun mailWindow(limit: Int): Read<List<InboxItem>> = Read.Unavailable(Why.FAILED, "the mail window is not wired to this source")
    /** #2017 The unread report's other apps: the notifications still in the shade (live listener), folder = conversation, else channel. */
    fun activeNotifications(): Read<List<InboxItem>> = Read.Unavailable(Why.FAILED, "the live notification list is not wired to this source")
    fun steps(days: Int = 7): Read<StepsBoard>
    /** My-Health: Health Connect read in this app (steps, distance, resting HR, sleep), 30 days ending today. */
    fun health(days: Int = 30): Read<HealthBoard> = Read.Unavailable(Why.FAILED, "Health Connect is not wired to this source")
    fun places(days: Int = 7): Read<List<PlacesDay>>
    /** MyTrips: the last [hours] of Cloud Nav's ONE timeline store (tracker/segments v1; tracker/timeline only as the shim). Read-only: the SuperApp stores nothing. */
    fun timeline(hours: Int = 24): Read<TimelineBoard> = Read.Unavailable(Why.FAILED, "the timeline is not wired to this source")
    /** MyHealth / ME: per-day sleep hours and walking distance from Cloud Nav's tracker/daily (contract v1), oldest first. */
    fun daily(days: Int = 7): Read<List<TrackerDay>> = Read.Unavailable(Why.FAILED, "the tracker daily aggregates are not wired to this source")
    fun taskProjects(): Read<List<TaskProject>>
    /** #2090 One fleet app's door answer as JSON (Boards > Me: Cloud Me's trackers/<id>, then the op its Nav descriptor names). */
    fun fleetJson(pkg: String, app: String, op: String, q: Map<String, String>): Read<JSONObject> =
        Read.Unavailable(Why.FAILED, "$app's $op is not wired to this source")
}

sealed interface Read<out T> {
    data class Ok<T>(val value: T) : Read<T>
    data class Unavailable(val why: Why, val detail: String) : Read<Nothing>
}

enum class Why { NOT_INSTALLED, NO_PERMISSION, OUTDATED, FAILED }

/** One message. [target] is a routeTarget string (extapp:/app:); [threadKey] finds the notification's own
 *  contentIntent in [ThreadIntents] so a tap opens the thread, not only the app. */
data class InboxItem(
    val pkg: String,
    val appLabel: String,
    val sender: String,
    val preview: String,
    val ts: Long,
    val unread: Boolean,
    val target: String,
    val threadKey: String? = null,
    val fleet: Boolean = false,
    /** #2017 The account and the folder / conversation / channel the item sits in, when the source exposes them (Cloud Mail: its account and mailbox ids); blank = the source does not say. */
    val account: String = "",
    val folder: String = "",
)

data class InboxGroup(val pkg: String, val appLabel: String, val fleet: Boolean, val items: List<InboxItem>) {
    val newest: Long get() = items.maxOfOrNull { it.ts } ?: 0L
    val unread: Int get() = items.count { it.unread }
}

data class StepsDay(val date: LocalDate, val steps: Long)

/** [source] is HEALTH_CONNECT or DEVICE, [status] cloud-nav's SourceStatus (READY, NEEDS_PERMISSION, …). */
data class StepsBoard(
    val today: Long,
    val days: List<StepsDay>,
    val source: String,
    val status: String,
    val statusLine: String,
    val hint: String?,
) {
    val ready: Boolean get() = status == "READY" || status == "DEVICE_FALLBACK"
}

data class PlaceVisit(val part: String, val label: String, val lat: Double, val lon: Double, val predicted: Boolean)

data class PlacesDay(val date: LocalDate, val visits: List<PlaceVisit>, val steps: Long)

/** One timeline segment as Cloud Nav's store holds it: [kind] is move | stop | sleep; [place] is empty for a move. */
data class TimelineSeg(
    val kind: String, val startMs: Long, val endMs: Long, val place: String,
    val lat: Double?, val lon: Double?, val steps: Long, val distanceM: Long, val locSrc: String,
)

data class TimelineBoard(val nowMs: Long, val hours: Int, val segments: List<TimelineSeg>)

/** One day of Cloud Nav's tracker/daily (contract v1). [vehicleM] is metres per vehicle mode (walking and running excluded). */
data class TrackerDay(val date: LocalDate, val sleepH: Double, val sleepCity: String, val walkM: Long, val runM: Long, val vehicleM: Map<String, Long>, val visits: Int)

data class TaskProject(
    val id: String,
    val name: String,
    val open: Int,
    val done: Int,
    val nextDueName: String?,
    val nextDue: String?,
)

object Boards {
    const val MAIL_PKG = "com.diegonmarcos.comms.mail"
    const val NAV_PKG = "com.diegonmarcos.cloudnav"
    const val TASKS_PKG = "com.diegonmarcos.cloudagenda"

    /** Fleet comms apps: their notifications group under "Fleet" on the inbox, ahead of third-party apps. */
    val FLEET_COMMS = mapOf(
        MAIL_PKG to "extapp:cloud-mail",
        "com.diegonmarcos.comms.chat" to "extapp:cloud-chat",
        "com.diegonmarcos.comms.matrix" to "extapp:cloud-matrix",
        "io.element.android.x" to "extapp:cloud-matrix",
        "io.heckel.ntfy" to "app:io.heckel.ntfy",
    )

    /** Swapped by tests. */
    @Volatile var source: (Context) -> BoardsSource = { FleetBoardsSource(it.applicationContext) }

    /** Fleet mail first (when the provider answered, its own notifications are dropped as duplicates), then every
     *  other app; inside a group newest first; groups ordered fleet-first, then by newest message. */
    fun group(mail: List<InboxItem>, phone: List<InboxItem>): List<InboxGroup> {
        val dropMailNotifs = mail.isNotEmpty()
        val all = mail + phone.filter { !(dropMailNotifs && it.pkg == MAIL_PKG) }
        return all.groupBy { it.pkg }.map { (pkg, items) ->
            val sorted = items.sortedWith(compareByDescending<InboxItem> { it.unread }.thenByDescending { it.ts })
            InboxGroup(pkg, sorted.first().appLabel, sorted.any { it.fleet }, sorted)
        }.sortedWith(compareByDescending<InboxGroup> { it.fleet }.thenByDescending { it.newest })
    }
}

/** sbn.key -> the notification's contentIntent, filled by the listener; a tap on an inbox row sends it. In memory:
 *  a PendingIntent cannot be persisted, and after a restart the row falls back to opening the app. */
object ThreadIntents {
    private val map = ConcurrentHashMap<String, PendingIntent>()
    private const val MAX = 200
    fun put(key: String, pi: PendingIntent?) {
        if (pi == null) return
        if (map.size >= MAX) map.keys.firstOrNull()?.let { map.remove(it) }
        map[key] = pi
    }
    fun get(key: String?): PendingIntent? = key?.let { map[it] }
}

/** The JSON each fleet route answers, parsed. Pure, so a JVM test holds the wire. */
object BoardsWire {
    fun steps(body: String): StepsBoard {
        val o = JSONObject(body)
        val arr = o.optJSONArray("days")
        val days = (0 until (arr?.length() ?: 0)).map { i ->
            val d = arr!!.getJSONObject(i)
            StepsDay(LocalDate.parse(d.getString("date")), d.optLong("steps"))
        }.sortedBy { it.date }
        return StepsBoard(
            today = o.optLong("today"),
            days = days,
            source = o.optString("source"),
            status = o.optString("status"),
            statusLine = o.optString("status_line"),
            hint = o.optString("hint").takeIf { it.isNotBlank() },
        )
    }

    fun places(body: String): List<PlacesDay> {
        val arr = JSONObject(body).optJSONArray("days") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val d = arr.getJSONObject(i)
            val v = d.optJSONArray("visits")
            PlacesDay(
                date = LocalDate.parse(d.getString("date")),
                steps = d.optLong("steps"),
                visits = (0 until (v?.length() ?: 0)).map { j ->
                    val p = v!!.getJSONObject(j)
                    PlaceVisit(p.optString("part"), p.optString("label"), p.optDouble("lat"), p.optDouble("lon"),
                        p.optBoolean("predicted"))
                },
            )
        }.sortedByDescending { it.date }
    }

    fun timeline(body: String): TimelineBoard {
        val o = JSONObject(body)
        val arr = o.optJSONArray("segments")
        val segs = (0 until (arr?.length() ?: 0)).map { i ->
            val g = arr!!.getJSONObject(i)
            TimelineSeg(g.optString("kind"), g.getLong("start"), g.getLong("end"), g.optString("place"),
                if (g.has("lat")) g.getDouble("lat") else null, if (g.has("lon")) g.getDouble("lon") else null,
                g.optLong("steps"), g.optLong("distance_m"), g.optString("loc_src"))
        }.sortedBy { it.startMs }
        return TimelineBoard(o.optLong("now"), o.optInt("hours", 24), segs)
    }

    /** The only contract version this reader understands (Cloud Nav's DayJson.VERSION). A different one is refused, never half-read. */
    const val TRACKER_CONTRACT = 1

    private fun checkVersion(o: JSONObject) {
        val v = o.optInt("version", 0)
        if (v != TRACKER_CONTRACT) throw IllegalStateException("tracker contract v$v, expected v$TRACKER_CONTRACT")
    }

    private fun placeText(loc: JSONObject?): Triple<String, Double?, Double?> {
        if (loc == null) return Triple("", null, null)
        val name = loc.optString("name")
        val label = name.ifBlank { loc.optString("address") }
        return Triple(label, if (loc.has("lat")) loc.getDouble("lat") else null, if (loc.has("lon")) loc.getDouble("lon") else null)
    }

    /** `tracker/segments` (v1) to the rows MyTrips draws: stay(sleep) is "sleep", stay(idle) "stop", move "move". */
    fun segments(body: String): List<TimelineSeg> {
        val o = JSONObject(body); checkVersion(o)
        val arr = o.optJSONArray("segments") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val g = arr.getJSONObject(i)
            if (g.optString("type") == "move") {
                val (_, lat, lon) = placeText(g.optJSONObject("to"))
                TimelineSeg("move", g.getLong("start"), g.getLong("end"), "", lat, lon, g.optLong("steps"), g.optLong("distance_m"), "")
            } else {
                val (label, lat, lon) = placeText(g.optJSONObject("location"))
                TimelineSeg(if (g.optString("kind") == "sleep") "sleep" else "stop", g.getLong("start"), g.getLong("end"), label, lat, lon, 0L, 0L, "")
            }
        }.sortedBy { it.startMs }
    }

    /** The last [hours] of several days' v1 segments, clipped to the window ending [nowMs]. */
    fun timelineOf(segs: List<TimelineSeg>, nowMs: Long, hours: Int): TimelineBoard {
        val from = nowMs - hours * 3_600_000L
        val clipped = segs.filter { it.endMs > from && it.startMs < nowMs }.sortedBy { it.startMs }.map { s ->
            val a = maxOf(s.startMs, from); val b = minOf(s.endMs, nowMs)
            if (a == s.startMs && b == s.endMs) s else {
                val f = (b - a).toDouble() / (s.endMs - s.startMs).coerceAtLeast(1)
                s.copy(startMs = a, endMs = b, steps = Math.round(s.steps * f), distanceM = Math.round(s.distanceM * f))
            }
        }
        return TimelineBoard(nowMs, hours, clipped)
    }

    /**
     * MyTrips' read: the days that cover the window from tracker/segments (v1). A Cloud Nav that predates v1 answers 404
     * (OUTDATED); only then the old tracker/timeline is asked via [legacy] (the compatibility shim, for one release).
     */
    fun timelineV1OrShim(today: LocalDate, nowMs: Long, hours: Int, segments: (LocalDate) -> Read<List<TimelineSeg>>, legacy: () -> Read<TimelineBoard>): Read<TimelineBoard> {
        val reads = (0..(hours + 23) / 24).map { segments(today.minusDays(it.toLong())) }
        val bad = reads.filterIsInstance<Read.Unavailable>().firstOrNull()
            ?: return Read.Ok(timelineOf(reads.flatMap { (it as Read.Ok).value }, nowMs, hours))
        return if (bad.why == Why.OUTDATED) legacy() else bad
    }

    /** `tracker/daily` (v1), oldest first. */
    fun daily(body: String): List<TrackerDay> {
        val o = JSONObject(body); checkVersion(o)
        val arr = o.optJSONArray("days") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val d = arr.getJSONObject(i)
            val veh = d.optJSONObject("vehicle_m")
            TrackerDay(LocalDate.parse(d.getString("date")), d.optDouble("sleep_h", 0.0), d.optString("sleep_city"), d.optLong("walk_m"), d.optLong("run_m"),
                veh?.keys()?.asSequence()?.associateWith { veh.optLong(it) } ?: emptyMap(), d.optInt("visits"))
        }.sortedBy { it.date }
    }

    fun projects(body: String): List<TaskProject> {
        val arr = JSONObject(body).optJSONArray("projects") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val p = arr.getJSONObject(i)
            TaskProject(
                id = p.getString("id"),
                name = p.optString("name"),
                open = p.optInt("open"),
                done = p.optInt("done"),
                nextDueName = p.optString("next_due_name").takeIf { it.isNotBlank() },
                nextDue = p.optString("next_due").takeIf { it.isNotBlank() },
            )
        }
    }
}

/**
 * The ONE Health Connect route: [HealthBoardReader] then the pure [HealthAgg]. Boards > MyHealth and the Notify MyHealth
 * card both come through here, so they can never disagree. Cancellable, so a caller can put a timeout on it.
 */
suspend fun readHealthBoard(ctx: Context, days: Int = 30, today: LocalDate = LocalDate.now()): Read<HealthBoard> = try {
    val raw = com.diegonmarcos.superapp.health.HealthBoardReader.read(ctx, days, today)
    when (raw.status) {
        com.diegonmarcos.superapp.health.HealthBoardReader.Status.UPDATE_REQUIRED ->
            Read.Unavailable(Why.OUTDATED, "Health Connect needs an update before it can be read")
        com.diegonmarcos.superapp.health.HealthBoardReader.Status.UNAVAILABLE ->
            Read.Unavailable(Why.NOT_INSTALLED, "Health Connect is not available on this phone")
        else -> Read.Ok(HealthAgg.board(raw, today))
    }
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    Read.Unavailable(Why.FAILED, "Health Connect: ${e.message ?: e.javaClass.simpleName}")
}

/** The real reads. Blocking: call off the main thread. */
class FleetBoardsSource(private val ctx: Context) : BoardsSource {

    override fun fleetMail(limit: Int): Read<List<InboxItem>> = mail(limit, System.currentTimeMillis() - 14L * 86_400_000L)

    /** #2017 any age (since = 0): the report counts what is unread, not what is recent. The window size is the card's declared limit. */
    override fun mailWindow(limit: Int): Read<List<InboxItem>> =
        if (limit <= 0) Read.Unavailable(Why.FAILED, "the report's mail window (limit) is not declared in build.json") else mail(limit, 0L)

    override fun activeNotifications(): Read<List<InboxItem>> {
        if (!AggregatorModel.isNotificationAccessGranted(ctx))
            return Read.Unavailable(Why.NO_PERMISSION, "Notification Access is off, so other apps' unread cannot be counted")
        val live = com.diegonmarcos.superapp.notificationcenter.PhoneNotificationListenerService.active()
            ?: return Read.Unavailable(Why.FAILED, "The notification listener is not connected right now, so other apps' unread cannot be counted")
        return Read.Ok(live.map { a ->
            val fleetTarget = Boards.FLEET_COMMS[a.pkg]
            InboxItem(a.pkg, a.appLabel, a.title, a.text, a.ts, unread = true, target = fleetTarget ?: "app:${a.pkg}", threadKey = a.key,
                fleet = fleetTarget != null, folder = a.conversation.ifBlank { a.channel })
        })
    }

    private fun mail(limit: Int, since: Long): Read<List<InboxItem>> {
        val authority = "$MAIL_AUTH"
        if (ctx.packageManager.resolveContentProvider(authority, 0) == null)
            return Read.Unavailable(Why.NOT_INSTALLED, "Cloud Mail is not installed, or too old to share its inbox")
        val uri = Uri.parse("content://$authority/messages?limit=$limit&since=$since")
        return try {
            val rows = ctx.contentResolver.query(uri, null, null, null, null)?.use { c -> mailRows(c) }
                ?: return Read.Unavailable(Why.FAILED, "Cloud Mail did not answer")
            Read.Ok(rows)
        } catch (e: SecurityException) {
            Read.Unavailable(Why.NO_PERMISSION, "Cloud Mail refused: this build is not signed with the fleet key")
        } catch (e: Exception) {
            Read.Unavailable(Why.FAILED, "Cloud Mail: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun mailRows(c: Cursor): List<InboxItem> {
        val out = ArrayList<InboxItem>()
        val iName = c.getColumnIndex("from_name"); val iMail = c.getColumnIndex("from_email")
        val iSubj = c.getColumnIndex("subject"); val iSort = c.getColumnIndex("sort_key")
        val iRecv = c.getColumnIndex("received_at"); val iSeen = c.getColumnIndex("seen")
        // #2017 the contract's own columns (cloud-mail AgentMailContract.MESSAGE_COLUMNS): ids, the provider shares no names.
        val iAcc = c.getColumnIndex("account_id"); val iFold = c.getColumnIndex("mailbox_id")
        while (c.moveToNext()) {
            val name = c.getString(iName).orEmpty(); val mail = c.getString(iMail).orEmpty()
            val ts = when {
                iSort >= 0 && c.getType(iSort) == Cursor.FIELD_TYPE_INTEGER -> c.getLong(iSort)
                iRecv >= 0 && c.getType(iRecv) == Cursor.FIELD_TYPE_INTEGER -> c.getLong(iRecv)
                else -> 0L
            }
            out += InboxItem(MAIL_PKG, "Cloud Mail", name.ifBlank { mail }, c.getString(iSubj).orEmpty(), ts,
                unread = c.getInt(iSeen) == 0, target = "extapp:cloud-mail", fleet = true,
                account = if (iAcc >= 0) c.getString(iAcc).orEmpty() else "", folder = if (iFold >= 0) c.getString(iFold).orEmpty() else "")
        }
        return out
    }

    override fun phoneNotifications(): Read<List<InboxItem>> {
        if (!AggregatorModel.isNotificationAccessGranted(ctx))
            return Read.Unavailable(Why.NO_PERMISSION, "Notification Access is off, so other apps' messages cannot be read")
        return Read.Ok(PhoneFeed.all(ctx).map { e ->
            val fleetTarget = Boards.FLEET_COMMS[e.packageName]
            InboxItem(e.packageName, e.appLabel, e.title, e.text, e.ts, unread = true,
                target = fleetTarget ?: "app:${e.packageName}", threadKey = e.key, fleet = fleetTarget != null)
        })
    }

    override fun steps(days: Int): Read<StepsBoard> =
        ask(Boards.NAV_PKG, "Cloud Nav", "tracker/steps", mapOf("days" to days.toString())) { BoardsWire.steps(it) }

    override fun health(days: Int): Read<HealthBoard> =
        try { kotlinx.coroutines.runBlocking { readHealthBoard(ctx, days) } }
        catch (e: Exception) { Read.Unavailable(Why.FAILED, "Health Connect: ${e.message ?: e.javaClass.simpleName}") }

    override fun places(days: Int): Read<List<PlacesDay>> =
        ask(Boards.NAV_PKG, "Cloud Nav", "tracker/places", mapOf("days" to days.toString())) { BoardsWire.places(it) }

    /** v1 first: the days that cover the window from tracker/segments. A Cloud Nav without v1 (404) is read through the old tracker/timeline (compatibility shim, one release). */
    override fun timeline(hours: Int): Read<TimelineBoard> =
        BoardsWire.timelineV1OrShim(LocalDate.now(), System.currentTimeMillis(), hours,
            { d -> ask(Boards.NAV_PKG, "Cloud Nav", "tracker/segments", mapOf("date" to d.toString())) { BoardsWire.segments(it) } },
            { ask(Boards.NAV_PKG, "Cloud Nav", "tracker/timeline", mapOf("hours" to hours.toString())) { BoardsWire.timeline(it) } })

    override fun daily(days: Int): Read<List<TrackerDay>> =
        ask(Boards.NAV_PKG, "Cloud Nav", "tracker/daily", mapOf("days" to days.toString())) { BoardsWire.daily(it) }

    override fun taskProjects(): Read<List<TaskProject>> =
        ask(Boards.TASKS_PKG, "Cloud Tasks", "projects/list", emptyMap()) { BoardsWire.projects(it) }

    override fun fleetJson(pkg: String, app: String, op: String, q: Map<String, String>): Read<JSONObject> =
        ask(pkg, app, op, q) { JSONObject(it) }

    private fun <T> ask(pkg: String, app: String, op: String, q: Map<String, String>, parse: (String) -> T): Read<T> {
        if (!FleetIpc.hasDoor(ctx, pkg)) return Read.Unavailable(Why.NOT_INSTALLED, "$app is not installed")
        val r = FleetIpc.call(ctx, pkg, op, q, httpFallback = false)
        return when {
            r.ok -> runCatching { Read.Ok(parse(r.body)) }
                .getOrElse { Read.Unavailable(Why.FAILED, "$app answered something unreadable") }
            r.status == 403 -> Read.Unavailable(Why.NO_PERMISSION, "$app refused: not signed with the fleet key")
            r.status == 404 -> Read.Unavailable(Why.OUTDATED, "$app is too old to share this (no $op) — update it")
            else -> Read.Unavailable(Why.FAILED, "$app did not answer ($op: ${r.status} ${r.note})".trim())
        }
    }

    private companion object {
        const val MAIL_AUTH = "${Boards.MAIL_PKG}.agentmail"
        const val MAIL_PKG = Boards.MAIL_PKG
    }
}
