package com.diegonmarcos.superapp.core

import android.app.NotificationManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2120 CLOUD STORE POSTS NO ANDROID NOTIFICATION OF ITS OWN. Its install / update / failure alerts (the pass summary "N failed",
 * "Install done", the install results; [StoreNotifyGate.isStoreAlert] keys) are kept here instead, and the SuperApp's Cloud Store card
 * (the hub card built from the Store's status) shows them as State lines. [FleetAlerts.raise] and [FleetAlerts.withdraw] call this for
 * every Store alert; the Store's card republishes after. Pure storage: [lines] is what the card draws.
 */
object StoreAlertCard {
    private const val PREFS = "store_alert_card"
    private const val KEY = "alerts"
    private const val MAX = 6
    private const val LOCAL_ID = 0xA1E7   // FleetAlerts' former local notification id: retired on every put

    /** Keep (replace by [key]) one alert's line. Also cancels the notification an older build posted under [key]. */
    @Synchronized fun put(ctx: Context, key: String, title: String, text: String) {
        runCatching { (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(key, LOCAL_ID) }
        val line = listOf(title, text.lineSequence().firstOrNull().orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
        save(ctx, load(ctx).filterNot { it.first == key } + (key to line))
    }

    /** Forget [key]'s line (the alert was taken back or answered). */
    @Synchronized fun remove(ctx: Context, key: String) {
        save(ctx, load(ctx).filterNot { it.first == key })
    }

    /** The lines the Store card shows, newest last, at most [MAX]. */
    fun lines(ctx: Context): List<String> = runCatching { load(ctx).map { it.second } }.getOrDefault(emptyList())

    private fun load(ctx: Context): List<Pair<String, String>> = runCatching {
        val a = JSONArray(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"))
        (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("k") to o.getString("l") } }
    }.getOrDefault(emptyList())

    private fun save(ctx: Context, all: List<Pair<String, String>>) {
        val a = JSONArray(); all.takeLast(MAX).forEach { a.put(JSONObject().put("k", it.first).put("l", it.second)) }
        runCatching { ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, a.toString()).commit() }
    }
}
