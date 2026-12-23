package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.pages.StoresBoard.Board
import com.diegonmarcos.cloudc3.pages.StoresBoard.Fact
import com.diegonmarcos.cloudc3.pages.StoresBoard.Line
import com.diegonmarcos.cloudc3.pages.StoresBoard.Read
import com.diegonmarcos.cloudc3.pages.StoresBoard.Row
import com.diegonmarcos.cloudc3.pages.StoresBoard.Section
import com.diegonmarcos.cloudc3.pages.StoresBoard.Tone
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * #2219 Stores > Tickets: the fleet's ticket system (the Product Backlog of cloud-me-pvt-tasks) as a Stores board. Source: the generated ticket index
 * (1___BACKLOG___/1.1.Product-Backlog/dist/tickets-index.json, a manifest of shards, every ticket open and done, nothing dropped), read through git-proxy `contents`
 * (mesh first, no token). A page is Open (everything not completed) or All; the state chips are the status, the second row the project, "By repo" regroups by repo,
 * the search box filters over every field of a ticket. Pure (no Android): StoresFeedsTest runs it as it is.
 */
object StoresTickets {
    const val REPO = "diegonmarcos/cloud-me-pvt-tasks"
    const val DIST = "1___BACKLOG___/1.1.Product-Backlog/dist"
    const val SCHEMA = "tickets-index/v1"

    /** The git-proxy route of one file of the index. */
    fun contentsPath(rel: String) = "/git/repos/$REPO/contents?path=$DIST/$rel"
    val MANIFEST = "gp:" + contentsPath("tickets-index.json")
    fun shardKey(file: String) = "gp:" + contentsPath(file)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.n(k: String) = s(k).toIntOrNull() ?: 0
    private fun JsonObject.b(k: String) = s(k) == "true"
    private fun JsonObject.strs(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.contentOrNull }

    /** The text of a git-proxy `contents` answer ({encoding: base64, content}); null when it is not a file or not readable. */
    @OptIn(ExperimentalEncodingApi::class)
    fun decode(body: String?): String? {
        val o = body?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return null
        if (o.s("encoding") != "base64") return null
        return runCatching { Base64.Mime.decode(o.s("content")).decodeToString() }.getOrNull()
    }

    data class ShardRef(val file: String, val count: Int)

    /** The shards the manifest lists, in order; empty when the manifest is unreadable. */
    fun shards(manifestBody: String?): List<ShardRef> {
        val m = decode(manifestBody)?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return emptyList()
        if (m.s("schema") != SCHEMA) return emptyList()
        return (m["shards"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { o -> ShardRef(o.s("file"), o.n("count")) } }
    }

    /** The source keys the page reads: the manifest, then the shards it names. */
    fun keys(manifestBody: String?): List<String> = listOf(MANIFEST) + shards(manifestBody).map { shardKey(it.file) }

    /** One ticket of the index, every field of an entry (see the backlog's data layer). */
    data class Ticket(
        val id: String, val ticket: String, val subject: String, val activeForm: String, val status: String, val priority: String,
        val area: String, val areaName: String, val project: String, val projectName: String, val family: String, val familyName: String,
        val repos: List<String>, val blocks: List<String>, val blockedBy: List<String>, val progressLast: String, val progressCount: Int,
        val created: String, val updated: String, val statusDate: String, val shipped: Boolean, val ownerPending: Boolean,
    ) {
        val open get() = status != "completed"
    }

    fun parseShard(body: String?): List<Ticket> {
        val o = decode(body)?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return emptyList()
        if (o.s("schema") != SCHEMA) return emptyList()
        return (o["tickets"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { t ->
            Ticket(t.s("id"), t.s("ticket"), t.s("subject"), t.s("activeForm"), t.s("status"), t.s("priority"), t.s("area"), t.s("areaName"), t.s("project"), t.s("projectName"),
                t.s("family"), t.s("familyName"), t.strs("repos"), t.strs("blocks"), t.strs("blockedBy"), t.s("progressLast"), t.n("progressCount"), t.s("created"), t.s("updated"),
                t.s("statusDate"), t.b("shipped"), t.b("ownerPending"))
        } }
    }

    val STATES = listOf("in_progress" to "In progress", "pending" to "Pending", "completed" to "Done")

    private fun tone(t: Ticket) = when {
        t.ownerPending -> Tone.WARN
        t.status == "in_progress" -> Tone.WARN
        t.status == "completed" -> Tone.OK
        else -> Tone.NONE
    }

    /** The row of a ticket: every field of the entry is a fact or the reason, the last progress entry is a section of its own. */
    fun row(t: Ticket): Row = Row(
        id = "ticket:${t.id}", group = t.projectName.ifBlank { t.project }, state = t.status, tone = tone(t),
        title = t.subject.ifBlank { "#${t.id}" }, reason = t.progressLast.ifBlank { "no progress entry" }.take(240),
        metric = t.statusDate.ifBlank { t.updated }, atS = 0L,
        facts = listOf(
            Fact("id", t.id), Fact("status", t.status), Fact("priority", t.priority), Fact("area", "${t.area} ${t.areaName}"), Fact("project", "${t.project} ${t.projectName}"),
            Fact("family", "${t.family} ${t.familyName}".trim()), Fact("repos", t.repos.joinToString(", ").ifBlank { "-" }), Fact("blocks", t.blocks.joinToString(", ").ifBlank { "-" }),
            Fact("blocked by", t.blockedBy.joinToString(", ").ifBlank { "-" }), Fact("progress entries", t.progressCount.toString()), Fact("created", t.created), Fact("updated", t.updated),
            Fact("status date", t.statusDate.ifBlank { "-" }), Fact("shipped", if (t.shipped) "yes, awaiting the owner" else "no"), Fact("waiting on the owner", if (t.ownerPending) "yes" else "no"),
            Fact("active form", t.activeForm.ifBlank { "-" }),
        ),
        sections = listOf(Section("Last progress entry", listOf(Line(Tone.NONE, t.progressLast.ifBlank { "none recorded" })))),
        meta = mapOf("chip" to t.project, "repo" to (t.repos.firstOrNull() ?: "no repo"), "search" to searchText(t)),
    )

    fun searchText(t: Ticket) = listOf("#${t.id}", t.subject, t.status, t.areaName, t.projectName, t.familyName, t.repos.joinToString(" "), t.progressLast, t.activeForm).joinToString(" ").lowercase()

    /** [page] "open" lists the tickets not completed, "all" every ticket. [reads] holds the manifest and the shards under their keys. */
    fun board(page: String, reads: Map<String, Read>, now: Long): Board {
        val manifest = reads[MANIFEST]
        val refs = shards(manifest?.body)
        val shardReads = refs.map { reads[shardKey(it.file)] }
        val tickets = shardReads.flatMap { parseShard(it?.body) }
        val shown = if (page == "open") tickets.filter { it.open } else tickets
        val stamp = StoresBoard.stamp(listOf("ticket index" to MANIFEST) + refs.map { it.file to shardKey(it.file) }, reads)
        val projects = shown.groupBy { it.project }.map { (p, ts) -> p to ts.first().projectName.ifBlank { p } }.sortedBy { it.second }
        val missing = refs.size - shardReads.count { it?.body != null }
        return Board(
            page = "tickets_$page",
            headline = (if (page == "open") "Open tickets" else "All tickets") + " (${shown.size}" + (if (page == "open") " of ${tickets.size})" else ")"),
            states = if (page == "open") STATES.filter { it.first != "completed" } else STATES,
            rows = shown.map(::row), stamp = stamp, foldable = true, chips = projects,
            views = listOf("project" to "By project", "repo" to "By repo"), searchable = true,
            note = when {
                manifest?.body == null -> "the ticket index is not read yet"
                refs.isEmpty() -> "the ticket index manifest is unreadable"
                missing > 0 -> "$missing of ${refs.size} index shards are not read: their tickets are missing from this list"
                else -> ""
            },
        )
    }
}

/**
 * #2219 Stores > Agents (Active | Idle | History): the agent sessions the usage beacon reported, read from the c3 API `GET /agents/sessions` (cloudy-c3-api). Active = activity
 * within 10 minutes, Idle = alive but quiet, History = ended (by the poster, or nothing heard for the alive window). The sibling-APK list of agents is not this page.
 */
object StoresAgents {
    const val SOURCE = "api:/agents/sessions"
    val STATES = listOf("active" to "Active", "idle" to "Idle", "history" to "History")

    data class Session(
        val id: String, val agent: String, val host: String, val repo: String, val firstSeen: Long, val lastActivity: Long, val ageS: Long,
        val state: String, val ended: Boolean, val endedBy: String,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.l(k: String) = s(k).toLongOrNull() ?: 0L

    fun parse(body: String?): List<Session> {
        val o = body?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return emptyList()
        return (o["sessions"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let { s ->
            Session(s.s("session_id"), s.s("agent"), s.s("host"), s.s("repo"), s.l("first_seen"), s.l("last_activity"), s.l("age_s"), s.s("state"), s.s("ended") == "true", s.s("ended_by"))
        } }
    }

    private fun tone(s: Session) = when (s.state) { "active" -> Tone.OK; "idle" -> Tone.WARN; else -> Tone.NONE }

    fun row(s: Session, nowS: Long): Row = Row(
        id = "session:${s.id}", group = s.agent, state = s.state, tone = tone(s),
        title = "${s.agent} \u00B7 ${s.repo.ifBlank { s.host.ifBlank { "unknown" } }}",
        reason = "session ${s.id.take(12)} on ${s.host.ifBlank { "unknown host" }}, last activity ${StoresBoard.agoS(nowS, s.lastActivity)}" + if (s.ended) ", ended" + (if (s.endedBy.isNotBlank()) " (${s.endedBy})" else "") else "",
        metric = StoresBoard.agoS(nowS, s.lastActivity), atS = s.lastActivity,
        facts = listOf(Fact("session", s.id), Fact("agent", s.agent), Fact("host", s.host.ifBlank { "-" }), Fact("repo", s.repo.ifBlank { "-" }), Fact("state", s.state),
            Fact("first seen", StoresBoard.dateTime(s.firstSeen)), Fact("last activity", StoresBoard.dateTime(s.lastActivity)), Fact("ended", if (s.ended) "yes (${s.endedBy.ifBlank { "-" }})" else "no")),
        meta = mapOf("chip" to s.agent, "host" to s.host.ifBlank { "unknown host" }, "search" to listOf(s.id, s.agent, s.host, s.repo, s.state).joinToString(" ").lowercase()),
    )

    /** [page] is the state the declared page lists: active, idle or history. */
    fun board(page: String, reads: Map<String, Read>, nowMs: Long): Board {
        val read = reads[SOURCE]
        val all = parse(read?.body)
        val nowS = nowMs / 1000
        val mine = all.filter { it.state == page }.sortedByDescending { it.lastActivity }
        val word = STATES.firstOrNull { it.first == page }?.second ?: page
        val agents = mine.map { it.agent }.distinct().sorted().map { it to it }
        return Board(
            page = "agents_$page", headline = "$word agents (${mine.size})", states = listOf(page to word), rows = mine.map { row(it, nowS) },
            stamp = StoresBoard.stamp(listOf("agent sessions" to SOURCE), reads), chips = agents, views = listOf("all" to "All", "host" to "By host"), searchable = true,
            note = when {
                read?.body == null -> "the agent sessions are not read yet"
                all.isEmpty() -> "the c3 API knows no agent session yet: sessions appear when the usage beacon of a Claude Code, goose or hermes session reports"
                else -> ""
            },
        )
    }
}
