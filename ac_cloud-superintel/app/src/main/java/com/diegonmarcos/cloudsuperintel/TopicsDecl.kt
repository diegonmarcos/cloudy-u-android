package com.diegonmarcos.cloudsuperintel

import org.json.JSONArray
import org.json.JSONObject

/** One topic as a channel's marker line (grammar v1, ticket #2082) or as the default group declares it. */
data class TopicMarker(
    val g: String, val gn: String, val t: String, val l: String, val o: Int, val i: String,
    val pin: Boolean, val gen: Boolean, val ca: Boolean,
)

data class TopicFolder(val id: String, val label: String)

/** A default group: the same names, icons and order #2082 declares; [folders] are the chat-list folders it appears in. */
data class DefaultGroup(val g: String, val gn: String, val folders: List<String>, val topics: List<TopicMarker>)

/**
 * `build.json::topics` decoded (app/build.gradle bakes it as BuildConfig.TOPICS_B64): the marker grammar, the C3-bot DM, the folder
 * tabs and the default C3 Bot group. Kotlin names none of them; this is the only decoder.
 */
data class TopicsDecl(
    val prefix: String, val version: Int, val channelPattern: String,
    val dmUser: String, val dmLabel: String, val dmFolders: List<String>,
    val folders: List<TopicFolder>, val groups: List<DefaultGroup>,
) {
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
            TopicsDecl(m.getString("prefix"), m.getInt("v"), m.optString("channel_pattern", "{g}--{t}"), dm.getString("user"), dm.optString("label", dm.getString("user")), dm.optJSONArray("folders").strings(), folders, groups)
        }.getOrDefault(EMPTY)

        val EMPTY = TopicsDecl("", 0, "{g}--{t}", "", "", emptyList(), emptyList(), emptyList())   // blank prefix: no line is a marker

        /** The declaration baked into the APK. */
        val baked: TopicsDecl by lazy {
            runCatching { parse(String(java.util.Base64.getDecoder().decode(BuildConfig.TOPICS_B64))) }.getOrDefault(EMPTY)
        }

        private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
        private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
    }
}
