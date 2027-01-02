package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.chat.json.*

/*
 * #2523 The Context > MCPs pages as data (the served dataset `directory`) and the one status rule. The dots are never stored: they come
 * from the router's GET /probe, the deployed health of every backend it fronts.
 */

/** One entry: [via] is the router backend it is reached through ("" = none). */
data class McpEntry(val name: String, val desc: String, val icon: String = "", val via: String = "")
data class McpCategory(val name: String, val icon: String, val services: List<String>, val companies: List<McpEntry>)
data class McpArea(val page: String, val icon: String, val label: String)
data class McpRouter(val name: String, val note: String, val tools: List<String>, val auth: String)

/** NOT_CONNECTED = down or no route; NEEDS_LOGIN = the router holds no credential for it; NO_ENDPOINT = no service to dial. */
enum class LinkState { CONNECTED, NOT_CONNECTED, DENIED, UNKNOWN, NEEDS_LOGIN, NO_ENDPOINT }

data class LinkTotals(
    val connected: Int, val notConnected: Int, val denied: Int, val unknown: Int, val total: Int, val needsLogin: Int = 0, val noEndpoint: Int = 0,
)

/** #2544 One connected server of list_servers; [down] of [addresses] = what the probe could not reach. */
data class McpServer(val name: String, val aliases: List<String>, val description: String, val tools: Int, val down: Int, val addresses: Int)

/** One service that is not connected: [connect] says how (a vault path, never a value), [source] where its endpoint is published. */
data class McpMarket(val name: String, val via: String, val category: String, val description: String, val source: String, val state: String, val connect: String)

/** The router's list_servers as its probe report carries it (`list`). */
data class McpListing(val servers: List<McpServer>, val market: List<McpMarket>, val tools: Int) {
    /** The marketplace entries a person can connect: a denied one is shown as denied, never offered. */
    val offered: List<McpMarket> get() = market.filter { it.state != "denied" }
}

/** One marketplace heading and its entries, each with the directory's icon. */
data class McpShelf(val name: String, val icon: String, val entries: List<Pair<McpMarket, String>>)

data class McpDirectory(
    val router: McpRouter,
    val areas: List<McpArea>,
    val denied: Map<String, String>,
    val categories: List<McpCategory>,
    /** Public knowledge graphs by CGC page id (the groups and domains are the declaration's). */
    val publicKgs: Map<String, List<McpEntry>>,
    val cloudyTools: List<McpEntry>,
    val cloudyKgs: List<McpEntry>,
    val me: List<McpEntry>,
) {
    /**
     * [up] = the backends the router's probe reached; null = the router has not answered. A denied name is denied whatever the router
     * says; an entry the router has no route to is not connected. [why] = the router's state of a `via` that is not up.
     */
    fun state(e: McpEntry, up: Set<String>?, why: Map<String, String> = emptyMap()): LinkState = when {
        e.name in denied -> LinkState.DENIED
        e.via.isEmpty() -> LinkState.NOT_CONNECTED
        up == null -> LinkState.UNKNOWN
        e.via in up -> LinkState.CONNECTED
        why[e.via] == "needs_login" -> LinkState.NEEDS_LOGIN
        why[e.via] == "no_endpoint" -> LinkState.NO_ENDPOINT
        why[e.via] == "denied" -> LinkState.DENIED
        else -> LinkState.NOT_CONNECTED
    }

    fun totals(entries: List<McpEntry>, up: Set<String>?, why: Map<String, String> = emptyMap()): LinkTotals {
        val s = entries.groupingBy { state(it, up, why) }.eachCount()
        return LinkTotals(
            s[LinkState.CONNECTED] ?: 0, s[LinkState.NOT_CONNECTED] ?: 0, s[LinkState.DENIED] ?: 0, s[LinkState.UNKNOWN] ?: 0, entries.size,
            s[LinkState.NEEDS_LOGIN] ?: 0, s[LinkState.NO_ENDPOINT] ?: 0,
        )
    }

    /** Everything one area page lists. [domains] = the CGC page ids: each is a domain graph served by the public CGC. */
    fun entries(area: String, domains: List<String>): List<McpEntry> = when (area) {
        AREA_PUBLIC_TOOLS -> categories.flatMap { it.companies }
        AREA_PUBLIC_KGS -> publicKgs.values.flatten()
        AREA_CLOUDY_TOOLS -> cloudyTools
        AREA_CLOUDY_KGS -> cloudyKgs + domains.map { McpEntry(it, "", via = cloudyKgs.firstOrNull()?.via.orEmpty()) }
        AREA_ME -> me
        else -> emptyList()
    }

    /**
     * The marketplace under the directory's categories (in its order), then the router's own headings for what the directory keeps
     * elsewhere; [query] matches name and description, [state] "" = every state.
     */
    fun shelves(listing: McpListing, query: String, state: String): List<McpShelf> {
        val q = query.trim()
        val shown = listing.offered.filter { (state.isEmpty() || it.state == state) && (it.name.contains(q, true) || it.description.contains(q, true)) }
        val home = categories.flatMap { c -> c.companies.map { it.via to (c to it.icon) } }.toMap()
        val icons = (publicKgs.values.flatten() + cloudyTools + cloudyKgs + me).associate { it.via to it.icon }
        val (listed, other) = shown.partition { it.via in home }
        val byCategory = categories.mapNotNull { c ->
            val rows = listed.filter { home.getValue(it.via).first.name == c.name }.map { it to home.getValue(it.via).second }
            if (rows.isEmpty()) null else McpShelf(c.name, c.icon, rows)
        }
        return byCategory + other.groupBy { it.category }.map { (name, rows) -> McpShelf(name, "", rows.map { it to icons[it.via].orEmpty() }) }
    }

    /** The categories matching [query] over category names, companies, their descriptions and services; all when blank. */
    fun filter(query: String): List<McpCategory> {
        val q = query.trim()
        if (q.isEmpty()) return categories
        return categories.filter { c ->
            c.name.contains(q, true) || c.services.any { it.contains(q, true) } || c.companies.any { it.name.contains(q, true) || it.desc.contains(q, true) }
        }
    }

    companion object {
        const val ASSET = "ai/directory.json"
        const val DATASET = "directory"

        // the area page ids of build.json::ui, as the dataset's `areas` name them
        const val AREA_PUBLIC_TOOLS = "public_tools"
        const val AREA_PUBLIC_KGS = "public_kgs"
        const val AREA_CLOUDY_TOOLS = "mcp"
        const val AREA_CLOUDY_KGS = "mcp_kg"
        const val AREA_ME = "me_kgs"

        /** Null when the dataset is not served or unreadable. */
        fun parse(text: String): McpDirectory? = runCatching {
            val o = JSONObject(text)
            val r = o.getJSONObject("router")
            val kgs = o.getJSONObject("public_kgs")
            McpDirectory(
                McpRouter(r.getString("name"), r.getString("note"), strings(r, "tools"), r.getString("auth")),
                objects(o, "areas").map { McpArea(it.getString("page"), it.getString("icon"), it.getString("label")) },
                o.getJSONObject("denied").let { d -> d.keys().asSequence().associateWith { d.getString(it) } },
                objects(o, "categories").map { c -> McpCategory(c.getString("name"), c.getString("icon"), strings(c, "services"), entries(c, "companies")) },
                kgs.keys().asSequence().associateWith { entries(kgs, it) },
                entries(o, "cloudy_tools"), entries(o, "cloudy_kgs"), entries(o, "me"),
            )
        }.getOrNull()

        /**
         * The backends the router's probe report reached on any of their urls, plus the router itself (it answered); null when
         * [body] is no probe report.
         */
        fun probed(body: String?, router: String): Set<String>? = runCatching {
            val servers = JSONObject(body!!).getJSONObject("report").getJSONObject("servers")
            servers.keys().asSequence().filter { name ->
                val urls = servers.getJSONObject(name).getJSONArray("urls")
                (0 until urls.length()).any { urls.getJSONObject(it).optBoolean("ok") }
            }.toSet() + router + vias(body).filterValues { it == "connected" }.keys
        }.getOrNull()

        /** The report's state of every directory `via` (#2544); empty for a router that does not send it. */
        fun vias(body: String?): Map<String, String> = runCatching {
            val v = JSONObject(body!!).getJSONObject("report").getJSONObject("via")
            v.keys().asSequence().associateWith { v.getString(it) }
        }.getOrDefault(emptyMap())

        /** The report's `list` (#2544); null for a router that does not send it, or when no report came. */
        fun listing(body: String?): McpListing? = runCatching {
            val root = JSONObject(body!!)
            val list = root.getJSONObject("list")
            val probed = root.getJSONObject("report").getJSONObject("servers")
            McpListing(
                objects(list, "servers").map { s ->
                    val name = s.getString("name")
                    val urls = probed.optJSONObject(name)?.let { objects(it, "urls") }.orEmpty()
                    McpServer(name, strings(s, "aliases"), s.getString("description"), s.getInt("catalogued_tools"), urls.count { !it.optBoolean("ok") }, urls.size)
                },
                objects(list, "marketplace").map {
                    McpMarket(it.getString("name"), it.getString("via"), it.getString("category"), it.getString("description"), it.optString("source"), it.getString("state"), it.getString("connect"))
                },
                list.getInt("total_tools"),
            )
        }.getOrNull()

        /** What a phone says when no report came: the cause [AiSources.routerProbe] gave behind a `!`, else blank. */
        fun failure(body: String?): String = body?.takeIf { it.startsWith("!") }?.drop(1).orEmpty()

        private fun objects(o: JSONObject, key: String): List<JSONObject> = o.getJSONArray(key).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        private fun strings(o: JSONObject, key: String): List<String> = o.getJSONArray(key).let { a -> (0 until a.length()).map { a.getString(it) } }
        private fun entries(o: JSONObject, key: String): List<McpEntry> =
            objects(o, key).map { McpEntry(it.getString("name"), it.optString("desc"), it.optString("icon"), it.optString("via")) }
    }
}

/**
 * The page a section shows for [asked]: a page that has its own data ([data]) is shown as itself even when it holds pages (Cloudy MCP
 * KGs holds the CGC experts), any other container shows its first leaf, and an unknown or absent id shows the first page.
 */
fun NavSection.shownPage(asked: String?, data: Set<String>): String? {
    val p = asked?.let { path(it).lastOrNull() } ?: pages.firstOrNull() ?: return null
    return if (p.id in data) p.id else p.leaf().id
}
