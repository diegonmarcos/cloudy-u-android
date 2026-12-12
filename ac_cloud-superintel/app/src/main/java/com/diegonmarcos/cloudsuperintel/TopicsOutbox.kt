package com.diegonmarcos.cloudsuperintel

import org.json.JSONArray
import org.json.JSONObject

/**
 * #2103 P3 THE OUTBOX of Topics: a message the owner wrote is kept here until its server takes it, shown in its chat as mine with its
 * state, saved (files/si-topics-outbox.json) so a restart keeps it, and sent again when a source comes back. Pure data and its JSON.
 */
object TopicsOutbox {
    const val SENDING = "sending"
    const val FAILED = "failed"

    data class Item(val id: String, val channelId: String, val text: String, val replyTo: String, val atMs: Long, val attempts: Int, val state: String)

    fun encode(items: List<Item>): String = JSONObject().put("v", 1).put("items", JSONArray(items.map {
        JSONObject().put("id", it.id).put("channel", it.channelId).put("text", it.text).put("reply_to", it.replyTo).put("at", it.atMs).put("attempts", it.attempts).put("state", it.state)
    })).toString()

    /** Anything unreadable is an empty outbox, never a crash. */
    fun decode(json: String?): List<Item> = runCatching {
        val o = JSONObject(json ?: return emptyList())
        if (o.optInt("v") != 1) return emptyList()
        val a = o.optJSONArray("items") ?: return emptyList()
        (0 until a.length()).mapNotNull { i ->
            val x = a.optJSONObject(i) ?: return@mapNotNull null
            val id = x.optString("id"); val c = x.optString("channel"); val t = x.optString("text")
            if (id.isEmpty() || c.isEmpty() || t.isEmpty()) null
            else Item(id, c, t, x.optString("reply_to"), x.optLong("at"), x.optInt("attempts"), x.optString("state").takeIf { it == SENDING || it == FAILED } ?: FAILED)
        }
    }.getOrDefault(emptyList())
}
