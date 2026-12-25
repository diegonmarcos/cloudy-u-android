package com.mattermost.rnbeta

import org.json.JSONArray
import org.json.JSONObject

/** #2405 one server: two routes to it and what the user set. Pure; ServersTest runs it on the JVM. */
data class Server(
    val id: String,
    val name: String,
    val mesh: String = "",
    val public: String = "",
    val route: String = AUTO,
    val notify: Boolean = true,
    val login: String = "",
) {
    /** The URLs to try, in order: mesh first, public as the fallback; a fixed route is only that one. */
    fun urls(): List<String> = when (route) {
        "mesh" -> listOf(mesh)
        "public" -> listOf(public)
        else -> listOf(mesh, public)
    }.filter { it.isNotEmpty() }

    fun routeOf(url: String): String = when (url) {
        mesh -> "mesh"
        public -> "public"
        else -> ""
    }

    fun has(url: String?): Boolean = !url.isNullOrEmpty() && (url == mesh || url == public)

    fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("mesh", mesh).put("public", public).put("route", route)
        .put("notify", notify).put("login", login)

    companion object {
        const val AUTO = "auto"

        /** A record from the page or the store, its URLs normalised; null when it has no usable URL. */
        fun parse(o: JSONObject): Server? {
            val mesh = ShellRules.serverUrl(o.optString("mesh")).orEmpty()
            val public = ShellRules.serverUrl(o.optString("public")).orEmpty()
            val first = mesh.ifEmpty { public }
            if (first.isEmpty()) return null
            val route = o.optString("route").takeIf { it == "mesh" && mesh.isNotEmpty() || it == "public" && public.isNotEmpty() } ?: AUTO
            return Server(
                o.optString("id").ifEmpty { first.substringAfter("://") }, o.optString("name").trim().ifEmpty { first.substringAfter("://") },
                mesh, public, route, o.optBoolean("notify", true), o.optString("login").trim(),
            )
        }

        fun list(json: String?): List<Server> = runCatching {
            val a = JSONArray(json.orEmpty())
            (0 until a.length()).mapNotNull { parse(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())

        /** The declared (and pushed) servers, each replaced by the user's edit of the same id, then the user's own; removed ids left out. */
        fun merge(declared: List<Server>, saved: List<Server>, removed: Set<String>): List<Server> {
            val edits = saved.associateBy { it.id }
            val all = declared.map { edits[it.id] ?: it } + saved.filter { s -> declared.none { it.id == s.id } }
            return all.filter { it.id !in removed }.ifEmpty { declared }
        }
    }
}
