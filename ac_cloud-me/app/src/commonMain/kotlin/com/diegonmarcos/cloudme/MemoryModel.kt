package com.diegonmarcos.cloudme

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * #2098 Configs > Memory: the Agents Memory audit page, READ-ONLY on the phone (owner decision Q8: the phone reads memory
 * but never writes it). The data is am-api's read API (cloudy-u-containers infra-ai_am-api), reached like cloud-me-api:
 * the endpoint pair Cloud Account publishes (`am-api` in its build.json::fleet_endpoints, mesh first, then the c3-pvt
 * public host with the fleet bearer), over the shared fleet transport. Every request says `X-AM-Client: android`, which
 * am-api maps to its read-only writer class, so even a mistaken write would be refused server-side (403).
 *
 * This file is the pure half: the wire shapes as Kotlin rows (every field am-api serves is kept: NEVER SIMPLIFY) and the
 * tab filters and sorts; the GET-only client is MemoryClient.kt. Memory2098Test checks the parsing on am-api's own JSON and
 * that no request method other than GET exists in the memory sources.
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

    private fun JsonObject.opt(k: String): String? = this[k]?.takeIf { it !is JsonNull }?.let { (it as? JsonPrimitive)?.content ?: it.toString() }
    private fun JsonObject.s(k: String, absent: String = ""): String = opt(k) ?: absent
    private fun JsonObject.int(k: String): Int = opt(k)?.toDoubleOrNull()?.toInt() ?: 0
    private fun JsonObject.flag(k: String): Boolean = opt(k).equals("true", ignoreCase = true)
    private fun JsonElement?.strings(): List<String> = (this as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.content ?: it.toString() }
    private fun JsonObject.map(): Map<String, String> = keys.associateWith { s(it) }
    private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
    private fun root(json: String): JsonObject = parseJson(json) as JsonObject

    fun entry(o: JsonObject) = Entry(
        id = o.s("id"), pointer = o.s("pointer"), scope = o.s("scope"), repo = o.s("repo"),
        child = o.s("child"), role = o.opt("role"), type = o.s("type"), slug = o.s("slug"),
        name = o.s("name"), description = o.s("description"), status = o.s("status"),
        sensitivity = o.s("sensitivity", "normal"), ownerConfirmed = o.flag("owner_confirmed"),
        tags = o["tags"].strings(), key = o.opt("key"), claim = o.opt("claim"), created = o.opt("created"),
        updated = o.opt("updated"), reviewAfter = o.opt("review_after"), expires = o.opt("expires"), author = o.opt("author"),
        session = o.opt("session"), source = o.opt("source"), ticket = o.opt("ticket"),
        supersedes = o["supersedes"].strings(), supersededBy = o.opt("superseded_by"),
        tokens = o.int("tokens"), bodySha256 = o.s("body_sha256"),
    )

    /** GET /entries or /review: {count, entries:[...]}. */
    fun entries(json: String): List<Entry> = root(json).objs("entries").map(::entry)

    /** GET /ledger: {count, lines:[...]}, newest first. */
    fun ledger(json: String): List<LedgerLine> = root(json).objs("lines").map { o ->
        LedgerLine(o.s("ts"), o.s("op"), o.s("id"), o.opt("author"), o.opt("session"), o.opt("status"),
            o.opt("from"), o.opt("reason"), o.opt("ticket"), o.opt("scope"), o.opt("type"), o.opt("hash_before"), o.opt("hash_after"),
            o["flags"].strings(), o.toString())
    }

    /** GET /health-report. */
    fun health(json: String): Health {
        val o = root(json)
        val sizes = o.obj("sizes")?.let { s -> s.keys.map { k -> val v = s.getValue(k) as JsonObject; Size(k, v.int("tokens"), v.int("cap")) } }.orEmpty()
        val dups = o.list("duplicates").map { val p = it.strings(); p.getOrElse(0) { "" } to p.getOrElse(1) { "" } }
        val lint = o.objs("lint").flatMap { x -> x["errors"].strings().map { x.s("id") to "ERROR $it" } + x["flags"].strings().map { x.s("id") to "FLAG $it" } }
        return Health(o.int("entries"), o.obj("counts")?.let { c -> c.keys.associateWith { c.int(it) } }.orEmpty(),
            sizes, o["orphans"].strings(), o["missing_from_lookup"].strings(), o["empty_descriptions"].strings(),
            dups, lint, o.opt("last_commit"), o.obj("service")?.map().orEmpty())
    }

    /** GET /entry?id=: a sealed entry comes back with body null (am-api never decrypts). */
    fun detail(json: String): Detail {
        val o = root(json)
        return Detail(entry(o), o.flag("sealed"), o.opt("body"), o.obj("frontmatter")?.map().orEmpty())
    }

    /** The `id` of GET /entry?id= in the form encoding the phone has always sent: a space is +, any other reserved byte %XX. */
    fun encodeQuery(value: String): String = buildString {
        for (b in value.encodeToByteArray()) {
            val c = (b.toInt() and 0xFF).toChar()
            when {
                c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in ".-*_" -> append(c)
                c == ' ' -> append('+')
                else -> append('%').append(c.code.toString(16).uppercase().padStart(2, '0'))
            }
        }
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

    private val INSTANT = Regex("""(\d{4})-(\d\d)-(\d\d)T(\d\d):(\d\d)(?::(\d\d)(?:\.(\d{1,9}))?)?(?:Z|([+-])(\d\d):(\d\d))""")

    /** Epoch millis of an ISO-8601 instant ("2026-12-10T00:00:00Z", or with an offset); null when it is not one. */
    fun instantMs(iso: String?): Long? {
        val g = INSTANT.matchEntire(iso ?: return null)?.groupValues ?: return null
        val (y, month, d) = Triple(g[1].toInt(), g[2].toInt(), g[3].toInt())
        val leap = y % 4 == 0 && (y % 100 != 0 || y % 400 == 0)
        val days = intArrayOf(31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        val (h, min, sec) = Triple(g[4].toInt(), g[5].toInt(), g[6].toIntOrNull() ?: 0)
        if (month !in 1..12 || d !in 1..days[month - 1] || h > 23 || min > 59 || sec > 59) return null
        // days since 1970-01-01, counting years from March so that the leap day is a year's last
        val year = if (month <= 2) y - 1L else y.toLong()
        val era = year.floorDiv(400L)
        val ofEra = year - era * 400
        val ofYear = (153 * ((month + 9) % 12) + 2) / 5 + d - 1
        val epochDay = era * 146_097 + ofEra * 365 + ofEra / 4 - ofEra / 100 + ofYear - 719_468
        val offset = if (g[8].isEmpty()) 0L else (if (g[8] == "-") -1L else 1L) * (g[9].toInt() * 3600 + g[10].toInt() * 60)
        return (epochDay * 86_400 + h * 3600 + min * 60 + sec - offset) * 1000 + g[7].padEnd(3, '0').take(3).toInt()
    }

    /** Age in whole days of an ISO timestamp against [nowMs]; null when absent or unparsable. */
    fun ageDays(iso: String?, nowMs: Long): Long? = instantMs(iso)?.let { (nowMs - it) / 86_400_000L }
}

/** One answer of the am-api routes: the code and body (both null when no route answered) and the status line, never a proxy. */
class MemoryRead(val code: Int?, val body: String?, val note: String)
