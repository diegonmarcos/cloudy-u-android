package com.diegonmarcos.superapp.devtools

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * #2093 THE UNREAD REPORT every communication app publishes on its fleet IPC door: group `unread`, op `report` (`unread/report`), served by
 * [UnreadReportProvider] in every app that links libs:devtools (signature permission CONSTELLATION_DATA through FleetTokenProvider, so only a
 * constellation-signed app such as the SuperApp's Notify > Boards > Inboxes can ask). It is the app's OWN data, by name and with exact
 * counts, never the notification shade:
 *   {version, app, source, generated, note, total, groups: [{name, kind, target, unread, rows: [{name, unread, newest, kind, target}]}]}
 * A group is an account / team / space / group (Cloud Mail account, Cloud Chat team, Cloud SI group); a row is a folder / channel / DM /
 * conversation / topic / contact. `target` is the deep-link page path the app opens (`#page:<target>` after `extapp:<id>`). An app either
 * sets [producer] (computes the report when asked, from its own store) or calls [publish] (stores the last report it knew in cacheDir, with its
 * time, for apps whose data only exists while they run). Pure rules ([toJson], [parse]) are unit-tested in UnreadReportTest.
 */
object UnreadReport {
    const val GROUP = "unread"
    const val OP = "report"
    const val VERSION = 1
    private const val FILE = "unread-report.json"

    data class Row(val name: String, val unread: Int, val newest: Long = 0L, val kind: String = "", val target: String = "")
    data class Group(val name: String, val kind: String, val rows: List<Row>, val target: String = "") {
        val unread: Int get() = rows.sumOf { it.unread }
        val newest: Long get() = rows.maxOfOrNull { it.newest } ?: 0L
    }
    data class Report(val app: String, val source: String, val generated: Long, val groups: List<Group>, val note: String = "") {
        val unread: Int get() = groups.sumOf { it.unread }
    }

    fun toJson(r: Report): JSONObject = JSONObject().put("version", VERSION).put("app", r.app).put("source", r.source).put("generated", r.generated)
        .put("note", r.note).put("total", r.unread)
        .put("groups", JSONArray(r.groups.map { g ->
            JSONObject().put("name", g.name).put("kind", g.kind).put("target", g.target).put("unread", g.unread)
                .put("rows", JSONArray(g.rows.map { JSONObject().put("name", it.name).put("unread", it.unread).put("newest", it.newest).put("kind", it.kind).put("target", it.target) }))
        }))

    /** The reader's side: null when the body is not a version-[VERSION] report. */
    fun parse(body: String): Report? = runCatching {
        val o = JSONObject(body)
        if (o.optInt("version") != VERSION) return null
        val gs = o.optJSONArray("groups") ?: JSONArray()
        Report(o.optString("app"), o.optString("source"), o.optLong("generated"), (0 until gs.length()).map { gs.getJSONObject(it) }.map { g ->
            val rs = g.optJSONArray("rows") ?: JSONArray()
            Group(g.optString("name"), g.optString("kind"), (0 until rs.length()).map { rs.getJSONObject(it) }.map { r ->
                Row(r.optString("name"), r.optInt("unread"), r.optLong("newest"), r.optString("kind"), r.optString("target"))
            }, g.optString("target"))
        }, o.optString("note"))
    }.getOrNull()

    /** Set by an app that can compute its report on demand (Cloud Mail, Cloud Dialer). */
    @Volatile var producer: ((Context) -> Report?)? = null

    /** An app whose data only exists while it runs keeps its newest report here (cacheDir: a cache, refilled whenever the app runs). */
    fun publish(ctx: Context, r: Report) {
        runCatching { File(ctx.cacheDir, FILE).writeText(toJson(r).toString()) }
    }

    /** What the door answers: the producer's report, else the last published one, else an honest empty report saying so. */
    fun answer(ctx: Context): String {
        val fresh = runCatching { producer?.invoke(ctx) }.getOrNull()
        if (fresh != null) return toJson(fresh).toString()
        val stored = runCatching { File(ctx.cacheDir, FILE).readText() }.getOrNull()
        if (stored != null) return stored
        return toJson(Report(ctx.packageName, "", System.currentTimeMillis(), emptyList(), "This app has not published an unread report yet: open it once.")).toString()
    }
}

/** Registers `unread/report` on the fleet door from a provider's onCreate (the Trackers / Image debug API way). Not a real provider, not exported. */
class UnreadReportProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext ?: return false
        AppDebugServer.route(UnreadReport.GROUP, listOf(AppDebugServer.Op(UnreadReport.OP, "", "the app's own unread report by account / team / group and folder / channel / conversation, exact counts (#2093)"))) { op, _ ->
            if (op == UnreadReport.OP) UnreadReport.answer(app) else null
        }
        return true
    }
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}
