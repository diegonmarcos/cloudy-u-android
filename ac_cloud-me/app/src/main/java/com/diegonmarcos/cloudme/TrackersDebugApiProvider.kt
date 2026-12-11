package com.diegonmarcos.cloudme

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import com.diegonmarcos.superapp.devtools.AppDebugServer
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2089 the Pers > Trackers datasets for the fleet: `trackers/index` and `trackers/<id>` (nav, health, money, media) on Cloud Me's fleet
 * IPC door (content://<pkg>.fleet, method fleet.ipc.v1, FleetTokenProvider; signature permission CONSTELLATION_DATA, so only a
 * constellation-signed app such as the SuperApp's Notify > Boards > Me can ask). Read-only. WHAT is published is declared, not coded:
 * build.json::ui.published_datasets (written to the asset [TrackersPublished.ASSET] by app/build.gradle) lists each dataset's id, title,
 * page and bundled asset. Registered from a provider's onCreate (the Tracker / Image debug API way) so the route exists before
 * Application code runs. Not a real provider and not exported.
 */
class TrackersDebugApiProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext ?: return false
        runCatching {
            val decl = JSONObject(app.assets.open(TrackersPublished.ASSET).bufferedReader().use { it.readText() })
            val read = { asset: String -> app.assets.open(asset).bufferedReader().use { it.readText() } }
            AppDebugServer.route(TrackersPublished.group(decl), listOf(
                AppDebugServer.Op("index", "", "the Pers > Trackers datasets Cloud Me publishes: id, title, page, mock flag"),
                AppDebugServer.Op("nav", "", "Trackers > Nav: the MyTrips Timeline page and Cloud Nav's own tracker ops, as {id, title, page, mock, data}; data.live (#2094) = last place, moves/stops/sleeps, distance, route points, daily distance and sleep"),
                AppDebugServer.Op("health", "", "Trackers > Health: the Tracked metric cards (data/health/health_tracked.json); data.live (#2094) = today and the last 7 days per metric with goal, progress, last_date and source"),
                AppDebugServer.Op("money", "", "Trackers > Money: the MOCK daily expenditure rows (date, merchant, category, amount, daily_total); label Mock data; data.live (#2094) = daily totals and the category split of the latest month"),
                AppDebugServer.Op("media", "", "Trackers > Media: the Cloud Gallery link (extapp:cloud-gallery) and its MediaStore source; data.live (#2094) = photo / video totals, the last 7 days, the newest items"),
            )) { op, _ -> TrackersPublished.answer(decl, op, read)?.let { a -> TrackersLive.enrich(app, op, a) }?.toString() }
        }
        return true
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}

/** The pure rules of the route (no Android): the declaration in, the answers out. Unit-tested without a phone. */
object TrackersPublished {
    /** Written by app/build.gradle from build.json::ui.published_datasets. */
    const val ASSET = "trackers-published.json"

    fun group(decl: JSONObject): String = decl.optString("group").ifBlank { "trackers" }

    fun ids(decl: JSONObject): List<String> = decl.optJSONArray("datasets").let { a -> if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it).getString("id") } }

    /** `index` lists the declared datasets, `<id>` returns one with its asset's content under `data`; anything else is null (404). */
    fun answer(decl: JSONObject, op: String, readAsset: (String) -> String): JSONObject? {
        val list = decl.optJSONArray("datasets") ?: JSONArray()
        val all = (0 until list.length()).map { list.getJSONObject(it) }
        fun head(d: JSONObject) = JSONObject().put("id", d.getString("id")).put("title", d.optString("title")).put("page", d.optString("page")).put("mock", d.optBoolean("mock", false))
        if (op == "index") return JSONObject().put("group", group(decl)).put("datasets", JSONArray(all.map { head(it) }))
        val d = all.firstOrNull { it.getString("id") == op } ?: return null
        return head(d).put("data", JSONObject(readAsset(d.getString("asset"))))
    }
}
