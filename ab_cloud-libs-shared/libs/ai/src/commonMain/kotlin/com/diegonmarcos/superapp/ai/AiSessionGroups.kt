package com.diegonmarcos.superapp.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** One named group of chat sessions; [collapsed] is its header's state in the all-chats drawer. */
data class AiSessionGroup(val id: String, val name: String, val collapsed: Boolean = false)

/**
 * The chat sessions organised into named groups: the groups in order, each collapsible, and which group a session belongs to
 * (none = ungrouped). Kept through [save] (a host passes where: [prefs] or memory) and read back at construction, so groups and
 * membership survive restarts. Membership of a deleted group falls back to ungrouped.
 */
class AiSessionGroups(private val load: () -> String = { "" }, private val save: (String) -> Unit = {}) {
    private class Snapshot(val groups: List<AiSessionGroup>, val members: Map<String, String>, val archived: Set<String> = emptySet())

    private var state by mutableStateOf(parse(load()))

    val groups: List<AiSessionGroup> get() = state.groups

    /** The group [sessionId] is in, or null when ungrouped. */
    fun groupOf(sessionId: String): String? = state.members[sessionId]?.takeIf { g -> state.groups.any { it.id == g } }

    fun add(name: String): String? {
        val n = name.trim()
        if (n.isEmpty()) return null
        val id = "g" + (state.groups.mapNotNull { it.id.drop(1).toIntOrNull() }.maxOrNull() ?: 0).plus(1)
        put(Snapshot(state.groups + AiSessionGroup(id, n), state.members, state.archived))
        return id
    }

    fun toggle(groupId: String) = put(Snapshot(state.groups.map { if (it.id == groupId) it.copy(collapsed = !it.collapsed) else it }, state.members, state.archived))

    fun rename(groupId: String, name: String) {
        if (name.isBlank()) return
        put(Snapshot(state.groups.map { if (it.id == groupId) it.copy(name = name.trim()) else it }, state.members, state.archived))
    }

    fun remove(groupId: String) = put(Snapshot(state.groups.filterNot { it.id == groupId }, state.members.filterValues { it != groupId }, state.archived))

    /** Moves a session into [groupId] (null = ungrouped). */
    fun assign(sessionId: String, groupId: String?) =
        put(Snapshot(state.groups, if (groupId == null) state.members - sessionId else state.members + (sessionId to groupId), state.archived))

    /** Archived chats leave the All and Groups views and the rail, and list under Archived. */
    fun isArchived(sessionId: String): Boolean = sessionId in state.archived
    fun archive(sessionId: String, on: Boolean) =
        put(Snapshot(state.groups, state.members, if (on) state.archived + sessionId else state.archived - sessionId))

    private fun put(s: Snapshot) { state = s; save(encode(s)) }

    private fun encode(s: Snapshot): String = buildJsonObject {
        putJsonArray("groups") { s.groups.forEach { addJsonObject { put("id", it.id); put("name", it.name); put("collapsed", it.collapsed) } } }
        putJsonObject("members") { s.members.forEach { (session, group) -> put(session, group) } }
        put("archived", JsonArray(s.archived.map { JsonPrimitive(it) }))
    }.toString()

    private fun parse(text: String): Snapshot = runCatching {
        val o = aiObject(text)
        val mo = o.optObject("members") ?: JsonObject(emptyMap())
        Snapshot(
            o.optArray("groups").map { it.jsonObject }.map { AiSessionGroup(it.getString("id"), it.getString("name"), it.optBoolean("collapsed")) },
            mo.keys.associateWith { mo.getString(it) },
            o.optArray("archived").map { (it as JsonPrimitive).content }.toSet(),
        )
    }.getOrDefault(Snapshot(emptyList(), emptyMap()))

    companion object {
        private const val FILE = "ai_session_groups"

        /** Groups kept in the app's SharedPreferences under [app]. */
        fun prefs(ctx: AiCtx, app: String): AiSessionGroups {
            val app0 = ctx.applicationContext
            val key = "groups." + app.ifBlank { "app" }
            return AiSessionGroups({ aiPrefString(app0, FILE, key) }, { aiPutPrefString(app0, FILE, key, it) })
        }
    }
}
