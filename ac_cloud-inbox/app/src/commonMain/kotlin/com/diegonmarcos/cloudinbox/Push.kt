package com.diegonmarcos.cloudinbox

import kotlinx.serialization.json.JsonElement

/*
 * #2498 push through the fleet ntfy, with no third app and no Google. The phone listens on one unguessable topic; the fleet
 * Matrix server reaches it through ntfy's Matrix gateway, the fleet Mattermost through its push relay. Only the fleet's own
 * servers can post there, so only an account on one of them is registered.
 */

/** This device's end of it. None on the web. */
interface PushDoor {
    /** The ntfy topic this install listens on. */
    val topic: String
    /** What a Matrix homeserver is given: the pushkey and the gateway it posts to. */
    val pushKey: String
    val gateway: String
    fun listen(on: Boolean)
}

/** The platform name the fleet's Mattermost push relay publishes to ntfy (chat-mattermost push-relay.py). */
const val PUSH_PLATFORM = "fleet_ntfy"

/** What one push says. [clear] takes the notification of [key] away. */
data class PushNote(val key: String, val title: String = "", val text: String = "", val clear: Boolean = false, val roomId: String = "", val eventId: String = "")

private fun readable(text: String): JsonElement? = try {
    parseJson(text)
} catch (_: IllegalArgumentException) {
    null
}

/** A message of the topic: the Mattermost relay's JSON, or a Matrix gateway notification (event ids only). Null: nothing to show. */
fun pushNote(content: String): PushNote? {
    val body = readable(content) ?: return null
    body["notification"]?.let { n ->
        val room = n["room_id"].str
        val event = n["event_id"].str
        return when {
            room.isNotEmpty() && event.isNotEmpty() -> PushNote(room, "Matrix", "New message", roomId = room, eventId = event)
            room.isNotEmpty() && n["counts"]["unread"].long == 0L -> PushNote(room, clear = true)
            else -> null
        }
    }
    val key = body["channel_id"].str
    return when (body["type"].str) {
        "clear" -> PushNote(key, clear = true)
        "message", "session" -> PushNote(key, body["channel_name"].str.ifEmpty { body["sender_name"].str.ifEmpty { "Mattermost" } }, body["message"].str)
        else -> null
    }
}

/** One line of ntfy's JSON stream as (message id, content); null for keepalives, the open event and anything unreadable. */
fun ntfyMessage(line: String): Pair<String, String>? {
    val event = readable(line) ?: return null
    return if (event["event"].str == "message") event["id"].str to event["message"].str else null
}
