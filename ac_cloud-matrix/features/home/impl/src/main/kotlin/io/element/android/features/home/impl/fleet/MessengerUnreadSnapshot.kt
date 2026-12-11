/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2024, 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.home.impl.fleet

import android.content.Context
import io.element.android.features.home.impl.model.RoomListRoomSummary
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/**
 * #2093 Cloud Messenger's unread report for the fleet door (`unread/report`, libs:devtools UnreadReport): the room list's own unread counters,
 * per conversation by NAME (direct messages first, then rooms), exact (the SDK's counters, no window). The room list only exists while the app runs,
 * so the newest list is written whenever it changes to the file the door serves (cacheDir/unread-report.json, wire version 1, the same file
 * libs:devtools UnreadReport.publish writes); the report carries its time. This module does not depend on libs:devtools, so it writes the wire itself.
 */
object MessengerUnreadSnapshot {
    /** Set by the Application (the presenter has no Context of its own, and a presenter test has none: null = nothing is written). */
    @Volatile var appContext: Context? = null

    /** One conversation as the report needs it. */
    data class Entry(val name: String, val roomId: String, val dm: Boolean, val unread: Long, val marked: Boolean, val session: String = "")

    fun entries(rooms: List<RoomListRoomSummary>, session: String = ""): List<Entry> = rooms.filter { !it.isSpace }.map {
        Entry(it.name.orEmpty().ifBlank { if (it.isDm) "Direct message" else "Unnamed room" }, it.roomId.value, it.isDm || it.isDirect,
            it.numberOfUnreadMessages.coerceAtLeast(0L), it.isMarkedUnread, session)
    }

    /** A conversation's unread: the SDK's counter, or 1 when the owner marked it unread by hand. */
    fun unreadOf(e: Entry): Long = if (e.unread > 0) e.unread else if (e.marked) 1L else 0L

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** The row-tap link (`page:room/<room>/<session>`, the fleet's PageLink grammar): the app's MainActivity turns it into the elementx://open deep link, which needs the session too. */
    fun target(e: Entry): String = "room/" + enc(e.roomId) + (if (e.session.isBlank()) "" else "/" + enc(e.session))

    fun toJson(list: List<Entry>, now: Long): JSONObject {
        fun row(e: Entry) = JSONObject().put("name", e.name).put("unread", unreadOf(e).toInt()).put("newest", 0L).put("kind", if (e.dm) "dm" else "room")
            .put("target", target(e))
        fun group(name: String, kind: String, es: List<Entry>): JSONObject {
            val rows = es.filter { unreadOf(it) > 0 }.sortedWith(compareByDescending<Entry> { unreadOf(it) }.thenBy { it.name })
            return JSONObject().put("name", name).put("kind", kind).put("target", "").put("unread", rows.sumOf { unreadOf(it) }.toInt()).put("rows", JSONArray(rows.map(::row)))
        }
        val groups = listOf(group("Direct messages", "dm", list.filter { it.dm }), group("Rooms", "room", list.filter { !it.dm }))
        return JSONObject().put("version", 1).put("app", "cloud-matrix").put("source", "Cloud Messenger: the room list's unread counters").put("generated", now)
            .put("note", "").put("total", groups.sumOf { it.getInt("unread") }).put("groups", JSONArray(groups))
    }

    fun write(ctx: Context, rooms: List<RoomListRoomSummary>, session: String = "", now: Long = System.currentTimeMillis()) {
        File(ctx.cacheDir, "unread-report.json").writeText(toJson(entries(rooms, session), now).toString())
    }
}
