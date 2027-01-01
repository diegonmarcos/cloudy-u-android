package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.json.*

/** One topic as a channel's marker line (grammar v1, ticket #2082) or as the default group declares it. */
data class TopicMarker(
    val g: String, val gn: String, val t: String, val l: String, val o: Int, val i: String,
    val pin: Boolean, val gen: Boolean, val ca: Boolean,
)

data class TopicFolder(val id: String, val label: String)

/** A default group: the same names, icons and order #2082 declares; [folders] are the chat-list folders it appears in. */
data class DefaultGroup(val g: String, val gn: String, val folders: List<String>, val topics: List<TopicMarker>)

/**
 * `build.json::topics` decoded (app/build.gradle adds it to the baked sections blob as the Topics section's `data`): the marker grammar, the C3-bot DM, the folder
 * tabs and the default C3 Bot group. Kotlin names none of them; this is the only decoder.
 */
data class TopicsDecl(
    val prefix: String, val version: Int, val channelPattern: String,
    val dmUser: String, val dmLabel: String, val dmFolders: List<String>,
    val folders: List<TopicFolder>, val groups: List<DefaultGroup>,
    /** #2092 the direct C3 Bot feed: [feedPublicBase] (the older edge route, tried last) and [feedPath] (appended to every base). */
    val feedPublicBase: String = "", val feedPath: String = "",
    /** #2103 the feed's service in the fleet catalogue: its mesh and public addresses are baked from there (FEED_MESH_URL, FEED_PUBLIC_URL). */
    val feedService: String = "",
    /** #2103 P5 the largest attachment the feed stores (the relay's MAX_FILE): the app's limit for a C3 Bot chat is the same. */
    val feedMaxFileBytes: Int = 0,
    /** #2503 the served dataset holding the link Topics > Telegram opens (the group is private: never baked); blank = none declared. */
    val telegramDataset: String = "",
) {
    /** #2092 The bot's name as the notes say it (the default group's name, else the direct chat's label): declared, never spelled in Kotlin. */
    val botName: String get() = groups.firstOrNull()?.gn ?: dmLabel

    /** The Mattermost channel name of topic [t] in group [g] (`c3-bot--running`). */
    fun channelName(g: String, t: String): String = channelPattern.replace("{g}", g).replace("{t}", t)

    companion object {
        /** Fail-soft: anything unreadable gives an empty declaration, never a crash. */
        fun parse(json: String): TopicsDecl = runCatching {
            val o = JSONObject(json)
            val m = o.getJSONObject("marker")
            val dm = o.getJSONObject("dm")
            val folders = o.optJSONArray("folders").objects().map { TopicFolder(it.getString("id"), it.optString("label", it.getString("id"))) }
            val groups = o.optJSONArray("groups").objects().map { g ->
                val id = g.getString("g")
                val name = g.optString("gn", id)
                DefaultGroup(id, name, g.optJSONArray("folders").strings(), g.optJSONArray("topics").objects().map { t ->
                    TopicMarker(id, name, t.getString("t"), t.optString("l", t.getString("t")), t.optInt("o"), t.optString("i"), t.optBoolean("pin"), t.optBoolean("gen"), t.optBoolean("ca"))
                })
            }
            val feed = o.optJSONObject("feed")
            TopicsDecl(m.getString("prefix"), m.getInt("v"), m.optString("channel_pattern", "{g}--{t}"), dm.getString("user"), dm.optString("label", dm.getString("user")), dm.optJSONArray("folders").strings(), folders, groups,
                feed?.optString("public_base").orEmpty(), feed?.optString("path").orEmpty(), feed?.optString("service").orEmpty(), feed?.optInt("max_file_bytes") ?: 0, o.optJSONObject("telegram")?.optString("dataset").orEmpty())
        }.getOrDefault(EMPTY)

        /** The link in the served [telegramDataset] document; blank while it is not readable. */
        fun telegramUrl(json: String): String = runCatching { JSONObject(json).optString("url") }.getOrDefault("")

        /** The Topics section's `data` of the baked ui.sections array (build.json::topics). */
        fun fromSections(sectionsJson: String): TopicsDecl {
            val a = JSONArray(sectionsJson)
            val d = (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optString("id") == "topics" }?.optJSONObject("data") ?: return EMPTY
            return parse(d.toString())
        }

        val EMPTY = TopicsDecl("", 0, "{g}--{t}", "", "", emptyList(), emptyList(), emptyList())   // blank prefix: no line is a marker

        private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
        private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
    }
}
