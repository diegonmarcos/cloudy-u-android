package com.diegonmarcos.superapp.bottomnav

import org.json.JSONObject
import org.json.JSONArray
import android.content.Context
import com.diegonmarcos.superapp.fleetendpoints.AppProfileContract
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient

/**
 * #2140 "Sync now" of an app's Profile: the app really reads each credential Cloud Account declares for it over the provider it already uses, so
 * Cloud Account records the hand-over (fingerprint, time) that Sync and Profile then show. The value is dropped at once: it is neither kept,
 * shown, logged nor returned; only the outcome per id (a sentence from [AccountClient.credential]) comes back.
 * #2264 the run itself is kept on the device (time and result), so a run with nothing to hand over is not shown as "never ran".
 */
public object AppProfileSync {
    private const val PREFS = "app_profile_sync"
    private const val AT = "at"
    private const val RESULT = "result"
    private const val HISTORY = "history"
    public const val KEPT: Int = 20

    public data class Run(val atMs: Long, val result: String)

    public fun run(ctx: Context, ids: List<String>): Map<String, String> {
        val out = ids.associateWith { id ->
            val c = AccountClient.credential(ctx, id)
            if (c.present) "synced" else c.line
        }
        val at = System.currentTimeMillis()
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(AT, at).putString(RESULT, result(out))
            .putString(HISTORY, encode(append(history(ctx), Entry(at, out)))).apply()
        return out
    }

    /** #2326 one "Sync now" of the timeline: when, and the outcome per credential id. */
    public data class Entry(val atMs: Long, val results: Map<String, String>)

    /** The last [KEPT] runs, newest first. */
    public fun history(ctx: Context): List<Entry> = decode(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(HISTORY, null))

    public fun append(old: List<Entry>, e: Entry): List<Entry> = (listOf(e) + old).take(KEPT)

    private fun encode(list: List<Entry>): String = JSONArray(list.map { e -> JSONObject().put("at", e.atMs).put("results", JSONObject(e.results)) }).toString()

    private fun decode(text: String?): List<Entry> = runCatching {
        val a = JSONArray(text ?: return emptyList())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val r = o.getJSONObject("results")
            Entry(o.getLong("at"), r.keys().asSequence().associateWith { r.getString(it) })
        }
    }.getOrDefault(emptyList())

    public fun result(out: Map<String, String>): String =
        if (out.isEmpty()) "no credential is declared for this app" else "${out.values.count { it == "synced" }} of ${out.size} credentials synced"

    public fun last(ctx: Context): Run? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return p.getLong(AT, 0L).takeIf { it > 0L }?.let { Run(it, p.getString(RESULT, "").orEmpty()) }
    }

    public fun declared(p: AppProfileContract.Profile): List<String> = p.declared.ifEmpty { p.creds.map { it.id } }
}
