package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.json.*

/** A channel as the chat client lists it: only what the marker needs. */
data class ChannelInfo(val id: String, val name: String, val purpose: String)

/** A topic of a group: its marker and the channel it is bound to (null = the server has no such channel yet). */
data class GroupTopic(val marker: TopicMarker, val channelId: String?) {
    val bound: Boolean get() = channelId != null
}

/** A group of topics. [waiting] = no topic of it is bound to a server channel yet (the UI says it is waiting for the server). */
data class ChatGroup(val g: String, val gn: String, val topics: List<GroupTopic>, val waiting: Boolean) {
    /** The left rail's order: the pinned topics first, then the rest by `o` (the virtual All is the UI's, not a topic). */
    fun rail(): List<GroupTopic> = topics.sortedBy { if (it.marker.pin) 0 else 1 }
    val general: GroupTopic? get() = topics.firstOrNull { it.marker.gen }
}

/** #2083 Pure: channel purposes to marker, markers to groups. No Android, no network: JVM tests hold it (TopicGroupsTest). */
object TopicGroups {
    /**
     * The marker of a channel's purpose: the first line that starts with [prefix] and holds a grammar-[version] JSON object with a group
     * `g` and a topic `t`. Missing optional fields take their defaults, unknown fields are ignored (forward compatible); anything else
     * (no marker, malformed JSON, another version) is null, never an exception.
     */
    fun parseMarker(purpose: String, prefix: String, version: Int): TopicMarker? {
        if (prefix.isBlank()) return null
        for (line in purpose.lineSequence()) {
            val l = line.trim()
            if (!l.startsWith(prefix)) continue
            val m = runCatching { toMarker(JSONObject(l.removePrefix(prefix).trim()), version) }.getOrNull()
            if (m != null) return m
        }
        return null
    }

    private fun toMarker(o: JSONObject, version: Int): TopicMarker? {
        if (o.optInt("v", -1) != version) return null
        val g = o.optString("g").trim().ifEmpty { return null }
        val t = o.optString("t").trim().ifEmpty { return null }
        return TopicMarker(g, o.optString("gn").trim().ifEmpty { g }, t, o.optString("l").trim().ifEmpty { t }, o.optInt("o"), o.optString("i"), o.optBoolean("pin"), o.optBoolean("gen"), o.optBoolean("ca"))
    }

    /**
     * The groups: every group the channels' markers name (all channels with the same `g`, topics by `o`) merged with the declared default
     * groups. A declared topic with no channel stays in its group unbound; the server's marker wins over the declaration for every field. With
     * no channel at all the result is exactly the declared groups, every topic unbound, [ChatGroup.waiting]. Declared groups come first, in
     * their order; others follow by name. Two channels with the same group and topic: the one whose name sorts first (deterministic).
     */
    fun derive(channels: List<ChannelInfo>, decl: TopicsDecl): List<ChatGroup> {
        val found = channels.sortedBy { it.name }.mapNotNull { c -> parseMarker(c.purpose, decl.prefix, decl.version)?.let { it to c.id } }
        val byGroup = found.groupBy { it.first.g }
        val declared = decl.groups.associateBy { it.g }
        val ids = decl.groups.map { it.g } + byGroup.keys.filter { it !in declared }.sortedBy { k -> byGroup.getValue(k).first().first.gn.lowercase() }
        return ids.map { g ->
            val server = byGroup[g].orEmpty().distinctBy { it.first.t }
            val own = declared[g]?.topics.orEmpty()
            val bound = server.map { (m, id) -> GroupTopic(m, id) }
            val missing = own.filter { d -> server.none { it.first.t == d.t } }.map { GroupTopic(it, null) }
            val topics = (bound + missing).sortedWith(compareBy({ it.marker.o }, { it.marker.t }))
            ChatGroup(g, server.firstOrNull()?.first?.gn ?: declared[g]?.gn ?: g, topics, bound.isEmpty())
        }
    }
}
