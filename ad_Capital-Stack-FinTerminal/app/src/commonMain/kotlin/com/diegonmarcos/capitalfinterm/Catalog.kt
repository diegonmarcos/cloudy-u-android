package com.diegonmarcos.capitalfinterm

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** The FinTerm tab and entry titles one source feeds (data/sources.json `feeds`); an entry of "*" is every entry of the tab. */
data class Feed(val tab: String, val entries: List<String>)

/** Where a key goes when a connector sends it (data/sources.json `auth.key_in`): query, header, basic, oauth or message, and the parameter's name. */
data class KeyIn(val where: String, val name: String)

/** One declared data source. All fields come from data/sources.json; Kotlin names no address. */
data class Source(
    val id: String,
    val name: String,
    val category: String,
    val coverage: String,
    val endpoint: String,
    val docs: String,
    val userEndpoint: Boolean,
    val authType: String,
    val authNote: String,
    val signup: String,
    val keyIn: KeyIn?,
    val connector: String,
    val feeds: List<Feed>,
    /** Lower is tried first: the own-fleet primary (0), the key-free public sources (10), the keyed ones (20). */
    val priority: Int,
    val primary: Boolean,
    /** The id of the fleet endpoint (ac_cloud-account fleet_endpoints) whose mesh address is baked; the source's address when `endpoint` is empty. */
    val fleetEndpoint: String,
    /** The source's declared API paths under its address (health, info, topics, peek, ...). */
    val paths: Map<String, String>,
    val attribution: String,
    /** false when the source sends no CORS header (the web skips it; the APK is not a browser and reads it). */
    val cors: Boolean = true,
    /** How long an answer is kept (schedule.ttl_s, at least 60 s): the phone never asks a source more often than its declared schedule. */
    val ttlS: Int = 60,
) {
    val needsKey: Boolean get() = authType != Catalog.AUTH_NONE
    val hasConnector: Boolean get() = connector.isNotEmpty()

    /** True when this source is declared to feed [entry] of [tab]. */
    fun feeds(tab: String, entry: String): Boolean = feeds.any { it.tab == tab && ("*" in it.entries || entry in it.entries) }
}

/** The source catalog (data/sources.json): parse, group, and the mapping of FinTerm entries to the sources that feed them. */
object Catalog {
    const val AUTH_NONE = "none"
    const val AUTH_FREE = "free_key"
    const val AUTH_PAID = "paid"
    val AUTH_TYPES: Set<String> = setOf(AUTH_NONE, AUTH_FREE, AUTH_PAID)

    /** The sources in declared order; an unparsable catalog is empty (the page then says so). */
    fun parse(json: String): List<Source> {
        val arr = runCatching { Js.obj(json).optArr("sources") }.getOrNull() ?: return emptyList()
        return arr.filterIsInstance<JsonObject>().map { o ->
            val auth = o.optObj("auth") ?: JsonObject(emptyMap())
            val keyIn = auth.optObj("key_in")?.let { KeyIn(str(it, "where"), str(it, "name")) }
            Source(
                id = str(o, "id"), name = str(o, "name"), category = str(o, "category"), coverage = str(o, "coverage"),
                endpoint = str(o, "endpoint"), docs = str(o, "docs"), userEndpoint = o.optBoolean("user_endpoint", false),
                authType = str(auth, "type"), authNote = str(auth, "note"), signup = str(auth, "signup"), keyIn = keyIn,
                connector = str(o, "connector"), feeds = feedsOf(o.optArr("feeds")),
                priority = o.optInt("priority", 20), primary = o.optBoolean("primary", false), fleetEndpoint = str(o, "fleet_endpoint"),
                paths = pathsOf(o.optObj("paths")), attribution = str(o, "attribution"),
                cors = o.optBoolean("cors", true), ttlS = maxOf(60, o.optObj("schedule")?.optInt("ttl_s", 60) ?: 60),
            )
        }
    }

    /** The categories in the order the catalog declares them, then any other a source uses. */
    fun categories(json: String, sources: List<Source>): List<String> {
        val first = runCatching { Js.obj(json).optArr("categories") }.getOrNull()?.strings.orEmpty()
        return (first + sources.map { it.category }).distinct().filter { c -> sources.any { it.category == c } }
    }

    fun byId(sources: List<Source>, id: String): Source? = sources.firstOrNull { it.id == id }

    /** Every source declared to feed [entry] of [tab]. */
    fun sourcesFor(sources: List<Source>, tab: String, entry: String): List<Source> = sources.filter { it.feeds(tab, entry) }

    /** The sources feeding [entry] of [tab], best first: lower priority number, then declared order. */
    fun ranked(sources: List<Source>, tab: String, entry: String): List<Source> = sourcesFor(sources, tab, entry).sortedBy { it.priority }

    /** The (tab, entry) pairs of [entries] that no source feeds: the guard wants this empty. */
    fun unmapped(sources: List<Source>, entries: List<Pair<String, String>>): List<Pair<String, String>> =
        entries.filter { (tab, title) -> sourcesFor(sources, tab, title).isEmpty() }

    /** A JSON string field, "" when absent or null. */
    fun str(o: JsonObject, key: String): String = if (o.isNull(key)) "" else o.optString(key, "")

    private fun pathsOf(o: JsonObject?): Map<String, String> = o?.keys?.associateWith { o.optString(it) }.orEmpty()

    private fun feedsOf(arr: JsonArray?): List<Feed> = arr.orEmpty().filterIsInstance<JsonObject>().map { f ->
        Feed(str(f, "tab"), f.optArr("entries")?.strings.orEmpty())
    }
}
