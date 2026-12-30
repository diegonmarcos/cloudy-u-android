package com.diegonmarcos.cloudme

import com.diegonmarcos.superapp.fleetconfig.FleetHttpSeam
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2098 Configs > Memory: the Agents Memory audit page, READ-ONLY on the phone (owner decision Q8: the phone reads memory
 * but never writes it). The data is am-api's read API (cloudy-u-containers infra-ai_am-api), reached like cloud-me-api:
 * the endpoint pair Cloud Account publishes (`am-api` in its build.json::fleet_endpoints, mesh first, then the c3-pvt
 * public host with the fleet bearer), over the shared fleet transport. Every request says `X-AM-Client: android`, which
 * am-api maps to its read-only writer class, so even a mistaken write would be refused server-side (403).
 *
 * This file is the pure half: the wire shapes as Kotlin rows (every field am-api serves is kept: NEVER SIMPLIFY), the
 * tab filters and sorts, and the GET-only client. MemoryModelTest checks the parsing on am-api's own JSON and that no
 * request method other than GET exists here or in MemoryScreen.kt.
 */
object MemoryModel {
    const val SERVICE = "am-api"
    const val CLIENT_HEADER = "X-AM-Client"
    const val CLIENT = "android"

    /** The ONLY method the phone uses against am-api. */
    const val METHOD = "GET"

    /** Read endpoints the page calls (memory.schema.json api.endpoints with auth read/none). */
    val READ_PATHS = listOf("/health", "/schema", "/index", "/entries", "/entry", "/recall", "/ledger", "/review", "/health-report")

    val TABS = listOf("Entries", "Ledger", "Review", "Health", "Declarations")

    data class Entry(
        val id: String, val pointer: String, val scope: String, val repo: String, val child: String, val role: String?,
        val type: String, val slug: String, val name: String, val description: String, val status: String,
        val sensitivity: String, val ownerConfirmed: Boolean, val tags: List<String>, val key: String?, val claim: String?,
        val created: String?, val updated: String?, val reviewAfter: String?, val expires: String?, val author: String?,
        val session: String?, val source: String?, val ticket: String?, val supersedes: List<String>,
        val supersededBy: String?, val tokens: Int, val bodySha256: String,
    )

    data class LedgerLine(
        val ts: String, val op: String, val id: String, val author: String?, val session: String?, val status: String?,
        val from: String?, val reason: String?, val ticket: String?, val scope: String?, val type: String?,
        val hashBefore: String?, val hashAfter: String?, val flags: List<String>, val raw: String,
    )

    data class Size(val view: String, val tokens: Int, val cap: Int) { val over get() = tokens > cap }

    data class Health(
        val entries: Int, val counts: Map<String, Int>, val sizes: List<Size>, val orphans: List<String>,
        val missingFromLookup: List<String>, val emptyDescriptions: List<String>, val duplicates: List<Pair<String, String>>,
        val lintFindings: List<Pair<String, String>>, val lastCommit: String?, val service: Map<String, String>,
    )

    data class Detail(val entry: Entry, val sealed: Boolean, val body: String?, val frontmatter: Map<String, String>)

    private fun JSONObject.str(k: String): String? = if (isNull(k) || !has(k)) null else optString(k)
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }
    private fun JSONObject.map(): Map<String, String> = keys().asSequence().associateWith { k -> if (isNull(k)) "" else opt(k)?.toString().orEmpty() }

    fun entry(o: JSONObject) = Entry(
        id = o.optString("id"), pointer = o.optString("pointer"), scope = o.optString("scope"), repo = o.optString("repo"),
        child = o.optString("child"), role = o.str("role"), type = o.optString("type"), slug = o.optString("slug"),
        name = o.optString("name"), description = o.optString("description"), status = o.optString("status"),
        sensitivity = o.optString("sensitivity", "normal"), ownerConfirmed = o.optBoolean("owner_confirmed"),
        tags = o.optJSONArray("tags").strings(), key = o.str("key"), claim = o.str("claim"), created = o.str("created"),
        updated = o.str("updated"), reviewAfter = o.str("review_after"), expires = o.str("expires"), author = o.str("author"),
        session = o.str("session"), source = o.str("source"), ticket = o.str("ticket"),
        supersedes = o.optJSONArray("supersedes").strings(), supersededBy = o.str("superseded_by"),
        tokens = o.optInt("tokens"), bodySha256 = o.optString("body_sha256"),
    )

    /** GET /entries or /review: {count, entries:[...]}. */
    fun entries(json: String): List<Entry> = JSONObject(json).optJSONArray("entries")?.let { a -> (0 until a.length()).map { entry(a.getJSONObject(it)) } }.orEmpty()

    /** GET /ledger: {count, lines:[...]}, newest first. */
    fun ledger(json: String): List<LedgerLine> = JSONObject(json).optJSONArray("lines")?.let { a ->
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            LedgerLine(o.optString("ts"), o.optString("op"), o.optString("id"), o.str("author"), o.str("session"), o.str("status"),
                o.str("from"), o.str("reason"), o.str("ticket"), o.str("scope"), o.str("type"), o.str("hash_before"), o.str("hash_after"),
                o.optJSONArray("flags").strings(), o.toString())
        }
    }.orEmpty()

    /** GET /health-report. */
    fun health(json: String): Health {
        val o = JSONObject(json)
        val sizes = o.optJSONObject("sizes")?.let { s -> s.keys().asSequence().map { k -> val v = s.getJSONObject(k); Size(k, v.optInt("tokens"), v.optInt("cap")) }.toList() }.orEmpty()
        val dups = o.optJSONArray("duplicates")?.let { a -> (0 until a.length()).map { val p = a.getJSONArray(it); p.optString(0) to p.optString(1) } }.orEmpty()
        val lint = o.optJSONArray("lint")?.let { a -> (0 until a.length()).flatMap { i -> val x = a.getJSONObject(i)
            x.optJSONArray("errors").strings().map { x.optString("id") to "ERROR $it" } + x.optJSONArray("flags").strings().map { x.optString("id") to "FLAG $it" } } }.orEmpty()
        return Health(o.optInt("entries"), o.optJSONObject("counts")?.let { c -> c.keys().asSequence().associateWith { c.optInt(it) } }.orEmpty(),
            sizes, o.optJSONArray("orphans").strings(), o.optJSONArray("missing_from_lookup").strings(), o.optJSONArray("empty_descriptions").strings(),
            dups, lint, o.str("last_commit"), o.optJSONObject("service")?.map().orEmpty())
    }

    /** GET /entry?id=: a sealed entry comes back with body null (am-api never decrypts). */
    fun detail(json: String): Detail {
        val o = JSONObject(json)
        return Detail(entry(o), o.optBoolean("sealed"), o.str("body"), o.optJSONObject("frontmatter")?.map().orEmpty())
    }

    /** Entries tab: free-text search over name, description, id, tags, author; every non-blank filter must match. */
    fun filter(all: List<Entry>, q: String, scope: String?, status: String?, type: String?): List<Entry> {
        val words = q.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        return all.filter { e ->
            (scope == null || e.scope == scope) && (status == null || e.status == status) && (type == null || e.type == type) &&
                words.all { w -> listOf(e.name, e.description, e.id, e.author.orEmpty(), e.tags.joinToString(" ")).any { it.lowercase().contains(w) } }
        }
    }

    val SORTS = listOf("updated", "scope", "type", "repo", "status", "author", "name")
    fun sort(list: List<Entry>, by: String, desc: Boolean): List<Entry> {
        val s = when (by) {
            "scope" -> list.sortedBy { it.scope + it.id }
            "type" -> list.sortedBy { it.type + it.id }
            "repo" -> list.sortedBy { it.repo + "/" + it.child + "/" + it.slug }
            "status" -> list.sortedBy { it.status + it.id }
            "author" -> list.sortedBy { (it.author ?: "") + it.id }
            "name" -> list.sortedBy { it.name.lowercase() }
            else -> list.sortedBy { (it.updated ?: "") + it.id }
        }
        return if (desc) s.reversed() else s
    }

    /** Review tab: what waits for a desktop or cloud session (the phone shows the queue, it never promotes). */
    fun reviewGroups(list: List<Entry>): Map<String, List<Entry>> =
        listOf("proposed", "disputed", "stale").associateWith { st -> list.filter { it.status == st }.sortedBy { it.id } }

    /** Age in whole days of an ISO timestamp against [nowMs]; null when absent or unparsable. */
    fun ageDays(iso: String?, nowMs: Long): Long? = runCatching {
        java.time.Instant.parse(iso).toEpochMilli().let { (nowMs - it) / 86_400_000L }
    }.getOrNull()

    /** One GET through the shared fleet transport (mesh first, public + fleet bearer second). A test hands in its own. */
    @Volatile var http: (String, Map<String, String>) -> Pair<Int, String>? = { url, headers ->
        FleetHttpSeam.exchange(METHOD, url, headers, null, 15_000, 30_000)?.let { it.code to it.body }
    }

    /** GET base+path with the read-only client header; (status, body) or null when the transport has no route. */
    fun get(base: String, path: String, bearer: String = ""): Pair<Int, String>? {
        require(READ_PATHS.any { path == it || path.startsWith("$it?") }) { "not a read path: $path" }
        val auth = if (bearer.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer $bearer")
        return http(base.trimEnd('/') + path, mapOf(CLIENT_HEADER to CLIENT, "Accept" to "application/json") + auth)
    }

    /** One answer of [read]: the route's code and body (both null when no route answered) and the status line, never a proxy. */
    class Read(val code: Int?, val body: String?, val note: String)

    /**
     * #2496 mesh first with no credential, then the public route with the fleet bearer (left out without one). A leg that does not
     * answer 2xx is named with its reason; the first 2xx wins.
     */
    fun read(mesh: String, public: String, bearer: String, path: String): Read {
        val tried = mutableListOf<String>()
        var last: Pair<Int, String>? = null
        for ((name, base) in listOf("mesh" to mesh, "public" to public)) {
            val token = if (name == "public") bearer else ""
            val why = when {
                base.isBlank() -> "not declared"
                name == "public" && token.isBlank() -> "no fleet bearer"
                else -> {
                    val got = runCatching { get(base, path, token) }.getOrNull()
                    if (got != null && got.first in 200..299) return Read(got.first, got.second, "HTTP ${got.first} from $name $base$path")
                    if (got != null) last = got
                    got?.let { "HTTP ${it.first}" } ?: "unreachable"
                }
            }
            tried += "$name: $why"
        }
        return Read(last?.first, last?.second, "am-api ${tried.joinToString("; ")}")
    }
}
