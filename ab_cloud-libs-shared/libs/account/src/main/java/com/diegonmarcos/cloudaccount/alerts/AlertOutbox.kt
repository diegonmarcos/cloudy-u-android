package com.diegonmarcos.cloudaccount.alerts

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2091 P9 the phone's side of owner alerts: a persisted OUTBOX of reports (one code of the closed set, optionally the device id) that
 * survive the network being down, sent to POST /fleet/alert (cloudy-u-containers infra-api_c3-public-api) with exponential BACKOFF.
 * Every number and name is declared in AlertDecl (mirrors build.json::ui.fleet_alert); the code set is the server's
 * build.json#fleet_alert.codes (pinned by test-fleet-alert-2091.sh). Pure: the clock, the store and the transport are handed in, so the JVM
 * suite (AlertOutboxTest) drives it without a network.
 */
class AlertOutbox(private val decl: Decl, private val store: Store) {
    /** build.json::ui.fleet_alert: the fleet [service] (fleet_endpoints id) that serves the route, [path] of the route, the closed [codes], [backoffS] ladder, queue bound and age limit. */
    data class Decl(val path: String, val codes: Set<String>, val backoffS: List<Long>, val maxQueue: Int, val ttlS: Long, val service: String = "") {
        companion object {
            fun parse(json: String): Decl? = runCatching {
                val o = JSONObject(json)
                val c = o.getJSONArray("codes"); val b = o.getJSONArray("backoff_s")
                Decl(o.getString("path"), (0 until c.length()).map { c.getString(it) }.toSet(), (0 until b.length()).map { b.getLong(it) }, o.getInt("max_queue"), o.getLong("ttl_s"), o.optString("service"))
                    .takeIf { it.codes.isNotEmpty() && it.backoffS.isNotEmpty() && it.maxQueue > 0 && it.ttlS > 0 }
            }.getOrNull()
        }
    }

    interface Store { fun read(): String; fun write(text: String) }

    /** What the server (or the network) answered, as the outbox needs it. */
    sealed class Outcome {
        object Sent : Outcome()                       // 202, or 200 deduped: the owner has it
        data class RateLimited(val retryAfterS: Long) : Outcome()   // 429
        object Refused : Outcome()                    // 400: the report itself is wrong, retrying cannot fix it
        object Failed : Outcome()                     // network, 401, 5xx: try again later
    }

    data class Item(val code: String, val device: String, val at: Long, val attempts: Int, val nextAt: Long)

    private fun load(): MutableList<Item> = runCatching {
        val a = JSONArray(store.read().ifBlank { "[]" })
        (0 until a.length()).map { val o = a.getJSONObject(it); Item(o.getString("code"), o.optString("device"), o.getLong("at"), o.optInt("attempts"), o.optLong("next_at")) }.toMutableList()
    }.getOrDefault(mutableListOf())

    private fun save(l: List<Item>) = store.write(JSONArray().also { a -> l.forEach { a.put(JSONObject().put("code", it.code).put("device", it.device).put("at", it.at).put("attempts", it.attempts).put("next_at", it.nextAt)) } }.toString())

    fun pending(): List<Item> = load()

    /** Queue a report. False when [code] is not in the closed set. The same code+device already waiting is not queued twice. */
    fun enqueue(code: String, device: String, nowMs: Long): Boolean {
        if (code !in decl.codes) return false
        val l = load()
        if (l.none { it.code == code && it.device == device }) {
            l += Item(code, device, nowMs, 0, nowMs)
            while (l.size > decl.maxQueue) l.removeAt(0)
            save(l)
        }
        return true
    }

    /** The reports whose time has come (expired ones are dropped first). */
    fun due(nowMs: Long): List<Item> {
        val l = load().filter { nowMs - it.at < decl.ttlS * 1000 }
        save(l)
        return l.filter { it.nextAt <= nowMs }
    }

    /** Record the answer for [item]: Sent and Refused remove it; RateLimited waits the server's Retry-After; Failed climbs the backoff ladder. */
    fun result(item: Item, outcome: Outcome, nowMs: Long) {
        val l = load()
        val i = l.indexOfFirst { it.code == item.code && it.device == item.device }
        if (i < 0) return
        when (outcome) {
            Outcome.Sent, Outcome.Refused -> l.removeAt(i)
            is Outcome.RateLimited -> l[i] = l[i].copy(nextAt = nowMs + outcome.retryAfterS.coerceAtLeast(1) * 1000)
            Outcome.Failed -> l[i] = l[i].copy(attempts = l[i].attempts + 1, nextAt = nowMs + decl.backoffS[minOf(l[i].attempts, decl.backoffS.lastIndex)] * 1000)
        }
        save(l)
    }

    /** One drain pass: send every due report through [send] (the transport), record each answer. Returns how many were sent. */
    fun drain(nowMs: Long, send: (path: String, body: String) -> Outcome): Int {
        var sent = 0
        for (it in due(nowMs)) {
            val body = JSONObject().put("code", it.code).also { b -> if (it.device.isNotEmpty()) b.put("device", it.device) }.toString()
            val o = runCatching { send(decl.path, body) }.getOrDefault(Outcome.Failed)
            if (o == Outcome.Sent) sent++
            result(it, o, nowMs)
        }
        return sent
    }
}
