package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.FleetDown
import com.diegonmarcos.cloudc3.cloud.GitHubFeed
import com.diegonmarcos.cloudc3.pages.TopologyModel.Health as H
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport as PR
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.time.Instant

/**
 * #2168 Stores on the Cloud Store and Obsv Health patterns, the pure half (no Android; StoresBoardTest runs it as it is).
 *
 * ONE row type for every page ([Row]: state, tone, title, one-line reason, a right-aligned metric, the facts and sections of its detail sheet) and ONE header
 * ([Board]: the counts of [Board.states] are the state filter, the as-of stamp of the oldest source, the real refresh errors). Every state is the real state of the
 * row's own source: a source that was not read says so and never reads as success. CACHE FIRST: [keep] is the rule a refresh follows (a failed refresh keeps the
 * previous answer beside the real error), [stamp] and [stampText] print "as of HH:MM" for the answer that is shown.
 *
 * Sources are keyed strings ([SHIP], [ghRuns], ...): "api:<path>" is a c3 API read, "gh:<path>" an anonymous GitHub read, "dagu", "phones", "ghcr:<image>".
 */
object StoresBoard {

    // ── the row, the board, the cache rule ───────────────────────────────────

    enum class Tone { BAD, WARN, OK, NONE }

    data class Fact(val key: String, val value: String)

    /** One line of a detail section; [act] (non-blank) makes it a tap target (the page's onLine). */
    data class Line(val tone: Tone, val text: String, val url: String = "", val act: String = "")
    data class Section(val title: String, val lines: List<Line>)

    /**
     * [state] is the filter id (one of [Board.states], or "info" for a row that is not counted); [atS] orders the rows (epoch seconds, 0 = unknown);
     * [action] is the label of the row's one action in the sheet ("" = none); [meta] carries what the action needs; [extra] names a body the screen draws in the sheet.
     */
    data class Row(
        val id: String, val group: String, val state: String, val tone: Tone, val title: String, val reason: String, val metric: String = "", val atS: Long = 0L,
        val facts: List<Fact> = emptyList(), val sections: List<Section> = emptyList(), val url: String = "", val action: String = "",
        val meta: Map<String, String> = emptyMap(), val extra: String = "",
        /** #2274 short labels drawn as pills at the top of the detail sheet (a ticket's scope). */
        val chips: List<String> = emptyList(),
        /** #2480 small labels the row itself shows (a ticket's raw status, its phone check). */
        val badges: List<String> = emptyList(),
        /** #2480 the row's switcher (a ticket's stage): (id, word), empty = none; [choice] is the current id. */
        val choices: List<Pair<String, String>> = emptyList(), val choice: String = "",
        /** #2330 rows nested under this one (an agent session's subagents): drawn below it, counted like rows. */
        val children: List<Row> = emptyList(),
        /** #2509 a progress bar under the row: (kind of [BAR_KINDS], count); empty = none. */
        val bar: List<Pair<String, Int>> = emptyList(),
    )

    /** #2509 one tappable count: a tap lists the rows whose meta["f_<key of its group>"] holds [id]. */
    data class Tile(val id: String, val label: String, val count: Int, val tone: Tone = Tone.NONE)
    data class TileGroup(val key: String, val title: String, val note: String, val tiles: List<Tile>)

    /** #2509 the kinds of a progress bar segment, in the order they are drawn. */
    val BAR_KINDS = listOf("done", "doing", "idle", "hold")

    /** One read of one source: [body] is the answer (the kept copy when [error] is set), [at] when that body was taken (ms), [error] the real failure of the last refresh. */
    data class Read(
        val body: String?, val at: Long, val error: String? = null,
        /** #2327 ticket reads: the source that gave [body], its ETag, and the sources that did not answer on the last try. */
        val source: String = "", val etag: String = "", val tried: List<String> = emptyList(),
    )

    data class Stamp(val asOf: Long, val errors: List<String>, val pending: Boolean)

    /** A built page. [states] are the header counts in order (id to word); [more] = a "Load more" is offered; [note] is a line under the header (a degraded source named). */
    data class Board(
        val page: String, val headline: String, val states: List<Pair<String, String>>, val rows: List<Row>, val stamp: Stamp, val more: Boolean = false, val note: String = "",
        /** #2435 the one button of a page that needs the user ("" = none); a tap is the line "button". */
        val button: String = "",
        /** #2210 a second chip row under the state chips: (id, word); a row is in a chip when its meta["chip"] is the id. */
        val chips: List<Pair<String, String>> = emptyList(),
        /** #2496 one status line per source; drawn instead of the refresh-failed lines. */
        val status: List<SourceStatus> = emptyList(),
        /** #2210 the group headers fold and each group shows its first [FOLD_LIMIT] rows, then "+ N more". */
        val foldable: Boolean = false,
        /** #2210 view modes (id, word): "repo" regroups the rows by meta["repo"] into one table per repo; the first is the default (rows as given). */
        val views: List<Pair<String, String>> = emptyList(),
        /** #2219 a search box above the rows: a row is kept when every word of the query is in its meta["search"] (the title and reason when it has none). */
        val searchable: Boolean = false,
        /** #2274 toggle chips (id, word): a row is in a flag when its meta["flags"] holds the id. */
        val flags: List<Pair<String, String>> = emptyList(),
        /** #2274 rows a detail link may open that the page does not list. */
        val linked: List<Row> = emptyList(),
        /** #2327 lines under the stamp: which source answered, and one line per source that failed. */
        val sources: List<String> = emptyList(),
        /** #2327 what the empty list says instead of "Nothing to list yet." (the reason it is empty). */
        val empty: String = "",
        /** #2330 views that list the nested rows on their own instead of under their parent. */
        val flatViews: Set<String> = emptySet(),
        /** #2480 the first view's groups in this order, each with its row count and listed even when empty. */
        val sections: List<String> = emptyList(),
        /** #2480 more toggle rows: (key, (id, word)); a row is in one when its meta["f_<key>"] is the id. One of each can be on. */
        val filters: List<Pair<String, List<Pair<String, String>>>> = emptyList(),
        /** #2509 sections of tappable counts drawn above the list; while there are any, rows are listed only once one is picked or a search is typed. */
        val tiles: List<TileGroup> = emptyList(),
        /** #2509 true: a view does not regroup the rows, it lists those whose meta["v"] is its id; [view] is the one shown first. */
        val split: Boolean = false,
        val view: String = "",
    ) {
        /** #2330 every row of the page, the nested ones too. */
        val all: List<Row> get() = rows.flatMap { listOf(it) + it.children }
        fun flagCount(flag: String) = all.count { flag in it.meta["flags"].orEmpty().split(' ') }
        fun count(state: String) = all.count { it.state == state }
        fun chipCount(chip: String) = all.count { it.meta["chip"] == chip }
    }

    /** The answer to keep after a refresh: a fresh body replaces the copy; a failed refresh keeps the previous copy (and its time) with the real error, never a blank. */
    fun keep(prev: Read?, body: String?, error: String?, now: Long, source: String = "", etag: String = "", tried: List<String> = emptyList()): Read = when {
        body != null && error == null -> Read(body, now, source = source, etag = etag, tried = tried)
        body != null -> Read(body, prev?.at ?: 0L, error)
        else -> Read(prev?.body, prev?.at ?: 0L, error ?: "not read").copy(source = prev?.source.orEmpty(), etag = prev?.etag.orEmpty(), tried = tried)
    }

    fun stamp(labels: List<Pair<String, String>>, reads: Map<String, Read>): Stamp {
        val rs = labels.map { it.first to reads[it.second] }
        return Stamp(
            rs.mapNotNull { it.second?.takeIf { r -> r.body != null && r.at > 0 }?.at }.minOrNull() ?: 0L,
            rs.mapNotNull { (label, r) -> r?.error?.let { "$label: $it" } },
            rs.any { it.second == null },
        )
    }

    /** "as of 14:03 (5m ago)", "reading...", or "not read" when no source answered and none is pending. */
    fun stampText(s: Stamp, now: Long): String = when {
        s.asOf > 0 -> "as of ${clock(s.asOf)} (${agoMs(now, s.asOf)})" + if (s.pending) ", reading..." else ""
        s.pending -> "reading..."
        else -> "not read"
    }

    fun clock(ms: Long): String = if (ms <= 0) "-" else com.diegonmarcos.cloudc3.cloud.C3Clock.hm(ms, com.diegonmarcos.cloudc3.cloud.C3Clock.offsetMs)

    fun agoMs(now: Long, ms: Long): String {
        if (ms <= 0) return "never"
        val d = ((now - ms) / 1000).coerceAtLeast(0)
        return when { d < 60 -> "just now"; d < 3600 -> "${d / 60}m ago"; d < 86_400 -> "${d / 3600}h ago"; else -> "${d / 86_400}d ago" }
    }

    fun agoS(nowS: Long, atS: Long?): String = if (atS == null || atS <= 0) "-" else agoMs(nowS * 1000, atS * 1000)

    fun dateTime(atS: Long?): String = ShipProgress.dateTime(atS)

    fun tone(h: H): Tone = when (h) { H.OK -> Tone.OK; H.WARN -> Tone.WARN; H.BAD -> Tone.BAD; else -> Tone.NONE }

    /** #2219 the rows whose searchable text holds every word of [query] (case-insensitive); a blank query keeps all. */
    fun search(rows: List<Row>, query: String): List<Row> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return rows
        return rows.filter { r -> val text = r.meta["search"] ?: (r.title + " " + r.reason).lowercase(); words.all { it in text } }
    }

    /** The rows a state filter keeps; null = all. */
    fun filter(rows: List<Row>, state: String?): List<Row> = if (state == null) rows else rows.filter { it.state == state }

    /**
     * #2330 [rows] under a filter, nested rows included: a row stays when it or one of its children passes. The children that pass stay; a row that passes on its own
     * while no child does (a search for its own text) keeps the children of the chosen [state].
     */
    fun nested(rows: List<Row>, state: String?, query: String, keep: (Row) -> Boolean): List<Row> {
        fun passes(list: List<Row>) = search(filter(list, state), query).filter(keep)
        return rows.mapNotNull { r ->
            val own = passes(listOf(r)).isNotEmpty()
            val kids = passes(r.children)
            when {
                kids.isNotEmpty() -> r.copy(children = kids)
                own -> r.copy(children = filter(r.children, state).filter(keep))
                else -> null
            }
        }
    }

    /** Rows in groups, in the order the groups first appear. */
    fun grouped(rows: List<Row>): List<Pair<String, List<Row>>> = rows.groupBy { it.group }.map { it.key to it.value }

    /** #2480 [groups] in the order of [sections], an empty section kept; the groups outside them follow. */
    fun sectioned(sections: List<String>, groups: List<Pair<String, List<Row>>>): List<Pair<String, List<Row>>> {
        val by = groups.toMap()
        return sections.map { it to by[it].orEmpty() } + groups.filter { it.first !in sections }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    fun JsonObject.l(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull
    fun JsonObject.b(k: String): Boolean = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull ?: false
    fun JsonObject.a(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    fun obj(body: String?): JsonObject? = body?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
    fun arr(body: String?): List<JsonObject>? = body?.let { b -> runCatching { (json.parseToJsonElement(b) as? JsonArray)?.mapNotNull { it as? JsonObject } }.getOrNull() }

    private fun iso(t: String): Long? = StoresPipeline.isoS(t)

    /** The phones' Cloud Store reports of the "phones" source (a JSON object, host to the raw state text). */
    fun parsePhones(body: String?): Map<String, PR.Report> =
        obj(body)?.entries?.mapNotNull { (h, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { PR.parse(it) }?.let { h to it } }?.toMap().orEmpty()

    // ── source keys ──────────────────────────────────────────────────────────

    const val OWNER = "diegonmarcos"
    const val SHIP_REPO = "cloudy-t-infra"
    const val SHIP_BASE = "api:/ship/progress?limit="
    fun ship(limit: Int) = "$SHIP_BASE$limit"
    const val SHIP_LIMITS_MAX = 20
    val SHIP_LIMITS = listOf(6, 12, SHIP_LIMITS_MAX)
    fun ghRuns(repo: String) = "gh:/repos/$OWNER/$repo/actions/runs?per_page=50"
    val SHIP_RUNS = "gh:/repos/$OWNER/$SHIP_REPO/actions/workflows/ship.yml/runs?per_page=100"
    const val DAGU = "dagu"
    const val PHONES = "phones"
    const val DEPLOYS = "api:/db/deploy/history?limit=100"
    fun commits(repo: String, page: Int = 1, size: Int = 30) = "gh:/repos/$OWNER/$repo/commits?per_page=$size" + (if (page > 1) "&page=$page" else "")
    fun commit(repo: String, sha: String) = "gh:/repos/$OWNER/$repo/commits/$sha"
    fun releases(repo: String) = "gh:/repos/$OWNER/$repo/releases?per_page=10"
    /** #2496 one release by its tag, with every asset. */
    fun releaseByTag(repo: String, tag: String) = "gh:/repos/$OWNER/$repo/releases/tags/$tag"
    /** The id the c3 API knows a VM by: the /hosts/:host routes resolve only the declared ids of its config (oci-E2-f_0), never the alias (oci-mail) the pages carry, so every host route maps through here (the fragment sets it from data/fleet_slice.json). */
    var apiHostId: (String) -> String = { it }
    fun installed(host: String) = "api:/hosts/${apiHostId(host)}/installed"
    fun hostHistory(host: String) = "api:/hosts/${apiHostId(host)}/history"
    fun storeState(host: String) = "api:/stores/${apiHostId(host)}/state"
    fun ghcr(image: String) = "ghcr:$image"
    /** #2149 the `<asset>.source` sidecar the publish gate stamps: line 2 is the commit that asset was built from. */
    fun sidecar(url: String) = "src:$url"
    private val FULL_SHA = Regex("^[0-9a-f]{40}$")
    fun sourceOf(r: Rel, asset: String): String = r.assets.firstOrNull { it.name == "$asset.source" }?.url.orEmpty()
    fun builtFrom(source: String, reads: Map<String, Read>): String {
        if (source.isBlank()) return "no build sha published"
        val rd = reads[sidecar(source)]
        val sha = rd?.body?.lines()?.getOrNull(1)?.trim()?.takeIf { FULL_SHA.matches(it) }
        return when {
            sha != null -> "built from ${sha.take(10)}"
            rd?.body != null -> "no build sha in the .source file"
            rd?.error != null -> "build sha not read: ${rd.error}"
            else -> "build sha: open the line"
        }
    }
    /** A release of hundreds of assets reads no sidecar on open (one download each): its binaries carry the sha under Bin. */
    private const val SIDECARS_PER_ROW = 16

    // ══ Workflows: GitHub Actions + Dagu, merged ══════════════════════════════

    /** One GitHub Actions run (GET /repos/:o/:r/actions/runs). */
    data class GhRun(
        val id: Long, val number: Long, val name: String, val title: String, val status: String, val conclusion: String, val event: String, val sha: String,
        val url: String, val startS: Long?, val updatedS: Long?, val file: String, val branch: String = "",
    )

    fun parseGhRuns(body: String?): List<GhRun>? {
        val list = (obj(body)?.a("workflow_runs")) ?: return null
        return list.map { r ->
            val start = iso(r.s("run_started_at")) ?: iso(r.s("created_at"))
            GhRun(r.l("id") ?: 0, r.l("run_number") ?: 0, r.s("name"), r.s("display_title"), r.s("status"), r.s("conclusion"), r.s("event"), r.s("head_sha"), r.s("html_url"),
                start, iso(r.s("updated_at")), r.s("path").substringAfterLast('/'), r.s("head_branch"))
        }
    }

    /** running / queued / failed / success / idle, from a GitHub run's own status and conclusion. */
    fun runState(r: GhRun): String = when {
        r.status == "in_progress" -> "running"
        r.status != "completed" && r.status.isNotBlank() -> "queued"
        r.conclusion == "success" -> "success"
        r.conclusion in setOf("failure", "timed_out", "startup_failure", "cancelled", "action_required", "stale") -> "failed"
        else -> "idle"
    }

    /** #2307 the head of main as the run list shows it: the commit of the newest push run (run ids only grow, a re-run keeps its id). */
    fun headSha(runs: List<GhRun>): String =
        runs.filter { it.event == "push" && it.branch in setOf("", "main") }.maxByOrNull { it.id }?.sha.orEmpty()

    /** #2307 a red push run on a commit main has since moved past. A scheduled or dispatched failure is never superseded. */
    fun superseded(r: GhRun, head: String): Boolean = r.event == "push" && head.isNotBlank() && r.sha != head && runState(r) == "failed"

    /** What a workflow's status chip says: the newest run's state, a superseded red being no failure. */
    fun currentState(r: GhRun, head: String): String = if (superseded(r, head)) "idle" else runState(r)

    /** The run's duration: updated - started for a finished run, now - started while it runs. */
    fun runDurationS(r: GhRun, nowS: Long): Long? {
        val s = r.startS ?: return null
        return when (runState(r)) {
            "running" -> (nowS - s).coerceAtLeast(0)
            "queued", "idle" -> if (r.status == "completed") ((r.updatedS ?: s) - s).coerceAtLeast(0) else null
            else -> ((r.updatedS ?: s) - s).coerceAtLeast(0)
        }
    }

    private fun stateTone(state: String): Tone = when (state) { "failed" -> Tone.BAD; "running", "queued" -> Tone.WARN; "success" -> Tone.OK; else -> Tone.NONE }

    /** One Dagu DAG with its last run; [status] is Dagu's own number (1 running, 2 failed, 3 cancelled, 4 success, 5 queued, 6 partial). */
    data class Dag(val name: String, val file: String, val schedule: String, val description: String, val status: Int?, val startedMs: Long, val finishedMs: Long)
    data class DaguRun(val name: String, val status: Int, val startedMs: Long, val finishedMs: Long)
    data class Dagu(val dags: List<Dag>, val runs: List<DaguRun>)

    fun parseDagu(body: String?): Dagu? {
        val o = obj(body) ?: return null
        return Dagu(
            o.a("dags").map { d -> Dag(d.s("name"), d.s("file"), d.s("schedule"), d.s("description"), d.l("status")?.toInt(), d.l("startedMs") ?: 0L, d.l("finishedMs") ?: 0L) },
            o.a("runs").map { r -> DaguRun(r.s("name"), (r.l("status") ?: 0L).toInt(), r.l("startedMs") ?: 0L, r.l("finishedMs") ?: 0L) },
        )
    }

    /** c3-infra-api's Dagu answer: every DAG with its last run, the status as Dagu's own label. The API reads Dagu itself, so no Dagu sign-in is needed. */
    const val DAGU_API = "/workflows/dagu"

    /** That answer as [parseDagu]'s shape, its one run per DAG kept as the run history; (null, why) when the API could not read Dagu. */
    fun daguFromApi(body: String): Pair<String?, String?> {
        val o = obj(body) ?: return null to "the Dagu answer is not readable"
        o.s("error").takeIf { it.isNotBlank() }?.let { return null to it }
        if (o["dags"] !is JsonArray) return null to "the Dagu answer lists no DAGs"
        fun ms(t: String): Long = runCatching { Instant.parse(t).toEpochMilliseconds() }.getOrDefault(0L)
        val dags = o.a("dags")
        fun status(label: String): Int? = when (label.lowercase()) {
            "running" -> 1; "failed" -> 2; "aborted", "cancelled", "canceled" -> 3; "succeeded", "success" -> 4; "queued" -> 5; "partially_succeeded", "partial_success" -> 6; else -> null
        }
        return buildJsonObject {
            putJsonArray("dags") {
                dags.forEach { d ->
                    add(buildJsonObject {
                        put("name", d.s("name")); put("file", d.s("name")); put("schedule", d.s("schedule")); put("description", "")
                        status(d.s("status"))?.let { put("status", it) }; put("startedMs", ms(d.s("startedAt"))); put("finishedMs", ms(d.s("finishedAt")))
                    })
                }
            }
            putJsonArray("runs") {
                dags.forEach { d ->
                    val st = status(d.s("status")) ?: return@forEach
                    add(buildJsonObject { put("name", d.s("name")); put("status", st); put("startedMs", ms(d.s("startedAt"))); put("finishedMs", ms(d.s("finishedAt"))) })
                }
            }
        }.toString() to null
    }

    fun daguState(status: Int?): String = when (status) { 1 -> "running"; 5 -> "queued"; 2, 3, 6 -> "failed"; 4 -> "success"; else -> "idle" }
    fun daguWord(status: Int?): String = when (status) { 1 -> "running"; 5 -> "queued"; 2 -> "failed"; 3 -> "cancelled"; 4 -> "success"; 6 -> "partially succeeded"; else -> "never run" }

    data class Agent(val display: String, val pkg: String, val installed: Boolean)

    val WORKFLOW_STATES = listOf("running" to "Running", "queued" to "Queued", "failed" to "Failed", "success" to "Success", "idle" to "Idle")

    /** What the Workflows page is built from: the pipeline repos, the Dagu sign-in, the pipeline declaration and the launchable siblings. */
    data class WorkflowsIn(val repos: List<String>, val decl: OrchFlow.Decl, val agents: List<Agent>, val daguSignedIn: Boolean, val reposDeclared: Int = 0)

    fun workflowSources(i: WorkflowsIn): List<Pair<String, String>> =
        i.repos.map { "$it runs" to ghRuns(it) } + listOf("Dagu" to DAGU, "deploy history" to DEPLOYS) + i.repos.map { "$it releases" to releases(it) }

    private fun live(r: Read?): HomeLive.Live<String> = when {
        r == null -> HomeLive.Live.Pending
        r.body != null -> HomeLive.Live.Ok(r.body)
        else -> HomeLive.Live.Failed(r.error ?: "not read")
    }

    fun toFeedRun(r: GhRun, head: String = "") = GitHubFeed.Run(r.name, r.title, r.status, if (superseded(r, head)) "superseded" else r.conclusion, r.url, (r.startS ?: r.updatedS ?: 0L) * 1000, r.file)

    /** The Releases of a repo as the pipeline fold reads them (tag, assets, published). */
    fun toFeedRelease(r: Rel) = GitHubFeed.Release(r.tag, r.assets.map { GitHubFeed.Release.Asset(it.name, it.size, (it.updatedS ?: 0L) * 1000) }, (r.publishedS ?: 0L) * 1000, r.url)

    fun workflows(i: WorkflowsIn, reads: Map<String, Read>, now: Long): Board {
        val nowS = now / 1000
        val rows = mutableListOf<Row>()
        // GitHub Actions: one row per workflow (its file), the newest run is the headline
        for (repo in i.repos) {
            val rd = reads[ghRuns(repo)]
            val runs = parseGhRuns(rd?.body).orEmpty().sortedByDescending { it.startS ?: 0L }
            val byWf = runs.groupBy { it.file.ifBlank { it.name } }
            val main = headSha(runs)
            for ((file, rs) in byWf) {
                val head = rs.first()
                val st = currentState(head, main)
                val word = if (superseded(head, main)) "superseded ${head.conclusion}" else st
                rows += Row(
                    "gha:$repo:$file", repo, st, stateTone(st), head.name.ifBlank { file }, "$word  ${head.title.take(70)}", agoS(nowS, head.startS), head.startS ?: 0L,
                    listOf(
                        Fact("Source", "GitHub workflow run"), Fact("Repo", repo), Fact("Workflow file", file), Fact("State", "$st (${head.status} ${head.conclusion})".trim()),
                        Fact("Last run", "#${head.number}  ${dateTime(head.startS)}"), Fact("Duration", ShipProgress.duration(runDurationS(head, nowS))), Fact("Event", head.event),
                        Fact("Commit", ShipProgress.short(head.sha)), Fact("Title", head.title),
                    ),
                    listOf(Section("Recent runs", rs.take(10).map { r ->
                        Line(stateTone(runState(r)), "#${r.number}  ${runState(r)}  ${agoS(nowS, r.startS)}  ${ShipProgress.duration(runDurationS(r, nowS))}  ${ShipProgress.short(r.sha)}  ${r.title.take(60)}", r.url)
                    })),
                    url = head.url,
                )
            }
            if (byWf.isEmpty()) rows += Row("gha:$repo:-", repo, "idle", Tone.NONE, repo, rd?.error?.let { "runs not read: $it" } ?: if (rd == null) "reading..." else "no workflow run read", facts = listOf(Fact("Source", "GitHub workflow run"), Fact("Repo", repo)))
        }
        // Dagu: one row per DAG
        val dRead = reads[DAGU]
        val dagu = parseDagu(dRead?.body)
        if (dagu != null) for (d in dagu.dags) {
            val st = daguState(d.status)
            val mine = dagu.runs.filter { it.name == d.name }.sortedByDescending { it.startedMs }
            val end = if (d.status == 1) now else d.finishedMs
            rows += Row(
                "dagu:${d.file.ifBlank { d.name }}", "Dagu", st, stateTone(st), d.name, "${daguWord(d.status)}  ${d.schedule.ifBlank { "no schedule" }}", agoS(nowS, d.startedMs / 1000), d.startedMs / 1000,
                listOf(
                    Fact("Source", "Dagu"), Fact("DAG file", d.file), Fact("Schedule", d.schedule.ifBlank { "-" }), Fact("State", daguWord(d.status)), Fact("Last run", dateTime(d.startedMs / 1000)),
                    Fact("Duration", if (d.startedMs > 0 && end >= d.startedMs) ShipProgress.duration((end - d.startedMs) / 1000) else "-"), Fact("Description", d.description.ifBlank { "-" }),
                ),
                listOf(Section("Recent runs", mine.take(10).map { r -> Line(stateTone(daguState(r.status)), "${daguWord(r.status)}  ${agoS(nowS, r.startedMs / 1000)}  ${if (r.finishedMs >= r.startedMs && r.finishedMs > 0) ShipProgress.duration((r.finishedMs - r.startedMs) / 1000) else "-"}") })),
                action = "Run now", meta = mapOf("dagu_file" to d.file),
            )
        } else rows += Row("dagu:-", "Dagu", "idle", Tone.NONE, "Dagu", when {
            dRead == null -> "reading..."
            dRead.error != null -> "not read: ${dRead.error}"
            !i.daguSignedIn -> "not signed in: open this row to sign in"
            else -> "not read: no answer"
        }, facts = listOf(Fact("Source", "Dagu"), Fact("Signed in", if (i.daguSignedIn) "yes" else "no")), action = "Sign in to Dagu")
        // order: groups by their most recent run, rows by recency; the moved groups (Pipeline, Agents) come last
        val ordered = rows.sortedByDescending { it.atS }.let { all ->
            val groupAt = all.groupBy { it.group }.mapValues { e -> e.value.maxOf { it.atS } }
            all.sortedWith(compareByDescending<Row> { groupAt[it.group] ?: 0L }.thenBy { it.group }.thenByDescending { it.atS })
        }
        // pipeline lanes and the flow map (moved from the deleted Home page)
        val reading = OrchFlow.fold(i.decl, OrchFlow.Inputs(
            runs = i.repos.associateWith { r -> live(reads[ghRuns(r)]).let { l -> if (l is HomeLive.Live.Ok) HomeLive.Live.Ok(parseGhRuns(l.value).orEmpty().let { rs -> rs.map { toFeedRun(it, headSha(rs)) } }) else l as HomeLive.Live<List<GitHubFeed.Run>> } },
            releases = i.repos.associateWith { r -> live(reads[releases(r)]).let { l -> if (l is HomeLive.Live.Ok) HomeLive.Live.Ok(parseReleases(r, l.value).orEmpty().map { toFeedRelease(it) }) else l as HomeLive.Live<List<GitHubFeed.Release>> } },
            dagu = if (dagu != null) HomeLive.Live.Ok(dagu.runs.map { com.diegonmarcos.cloudc3.cloud.DaguRunsFeed.Run(it.name, it.status, it.startedMs, it.finishedMs) }) else live(dRead).let { l -> if (l is HomeLive.Live.Ok) HomeLive.Live.Failed("unreadable Dagu answer") else l as HomeLive.Live<List<com.diegonmarcos.cloudc3.cloud.DaguRunsFeed.Run>> },
            deploys = live(reads[DEPLOYS]).let { l -> if (l is HomeLive.Live.Ok) (OrchFlow.parseDeploys(l.value)?.let { HomeLive.Live.Ok(it) } ?: HomeLive.Live.Failed("unreadable deploy history")) else l as HomeLive.Live<List<OrchFlow.Deploy>> },
            running = HomeLive.Live.Failed("the running state is read in Containers and Obsv > Health, not here"),
            reposDeclared = i.reposDeclared, nowMs = now,
        ))
        val stages = reading.stages.map { sr ->
            Row("stage:${sr.stage.id}", "Pipeline", "info", tone(sr.health), sr.stage.label, sr.text.take(120), atS = 0L,
                facts = listOf(Fact("Stage", sr.stage.label), Fact("State", sr.health.name.lowercase()), Fact("Reading", sr.text)),
                sections = listOf(Section("Items", sr.items.take(40).map { Line(tone(it.health), "${it.label}  ${it.detail}", it.url) })))
        }
        val lanes = i.decl.pipelines.map { p ->
            val cells = reading.cells.filter { it.pipeline == p.id }
            Row("lane:${p.id}", "Pipeline", "info", tone(cells.map { it.health }.filter { it != H.NONE }.minOrNull() ?: H.UNKNOWN), "Lane ${p.label}", cells.joinToString("  ") { "${it.stage} ${it.text}" }.take(120),
                facts = listOf(Fact("Pipeline", p.label), Fact("Repo", p.repo.ifBlank { "-" }), Fact("Stages", p.stages.joinToString(" > "))),
                sections = listOf(Section("Stages", cells.map { Line(tone(it.health), "${it.stage}: ${it.text}") })))
        }
        val flow = Row("flowmap", "Pipeline", "info", Tone.NONE, "CI/CD flow map", "the declared flow of every pipeline (rows and edges)", extra = "flow_map")
        val agents = i.agents.map { a ->
            Row("agent:${a.pkg}", "Agents", "info", if (a.installed) Tone.OK else Tone.NONE, a.display, if (a.installed) "installed, tap to open" else "not installed",
                facts = listOf(Fact("Package", a.pkg), Fact("Installed", if (a.installed) "yes" else "no")), action = if (a.installed) "Open ${a.display}" else "", meta = mapOf("pkg" to a.pkg, "display" to a.display))
        }
        val all = ordered + stages + lanes + flow + agents
        val sources = workflowSources(i)
        val failing = ordered.count { it.state == "failed" }
        return Board("workflows", "${ordered.count { it.group != "Dagu" }} GitHub workflows, ${ordered.count { it.group == "Dagu" && !it.id.endsWith(":-") }} Dagu DAGs${if (failing > 0) ", $failing failed" else ""}",
            WORKFLOW_STATES, all, stamp(sources, reads))
    }

    // ══ Actions: the declared actions per repo with the status of each (#2208) ══════════════

    fun ghWorkflows(repo: String) = "gh:/repos/$OWNER/$repo/actions/workflows?per_page=100"

    /** One workflow a repo declares (GET /repos/:o/:r/actions/workflows): its name, file and GitHub's own state (active, disabled_manually, ...). */
    data class DeclaredAction(val name: String, val file: String, val state: String)

    fun parseDeclaredActions(body: String?): List<DeclaredAction>? =
        obj(body)?.a("workflows")?.map { DeclaredAction(it.s("name"), it.s("path").substringAfterLast('/'), it.s("state")) }

    fun actionSources(i: WorkflowsIn): List<Pair<String, String>> =
        i.repos.flatMap { listOf("$it workflows" to ghWorkflows(it), "$it runs" to ghRuns(it)) } + listOf("Dagu" to DAGU)

    /**
     * Every action a pipeline repo DECLARES, grouped by repo, each with the state of its newest run (last run, conclusion, time); a declared action that never ran says so and a
     * disabled one says that. When the declaration of a repo cannot be read, the files that did run stand in for it and the row says why. The Dagu DAGs follow, as declared.
     */
    const val FOLD_LIMIT = 12
    const val GROUP_SEP = "  >  "

    fun actionsBoard(i: WorkflowsIn, reads: Map<String, Read>, now: Long, tax: ActionTaxonomy.Taxonomy = ActionTaxonomy.EMPTY): Board {
        val nowS = now / 1000
        val rows = mutableListOf<Row>()
        for (repo in i.repos) {
            val declRead = reads[ghWorkflows(repo)]
            val declared = parseDeclaredActions(declRead?.body)
            val runs = parseGhRuns(reads[ghRuns(repo)]?.body).orEmpty().sortedByDescending { it.startS ?: 0L }
            val byFile = runs.groupBy { it.file }
            val main = headSha(runs)
            val items = declared ?: byFile.keys.map { DeclaredAction(it, it, "active") }
            for (d in items) {
                val head = byFile[d.file]?.firstOrNull()
                val active = d.state == "active"
                val st = if (!active || head == null) "idle" else currentState(head, main)
                val reason = when {
                    !active -> "disabled (${d.state})"
                    head == null -> "declared, never run"
                    superseded(head, main) -> "superseded ${head.conclusion}  ${head.title.take(60)}"
                    else -> "${head.conclusion.ifBlank { head.status }}  ${head.title.take(60)}"
                }
                val placed = tax.workflow(repo, d.file)
                rows += Row(
                    "action:$repo:${d.file}", listOf(repo, placed.groupWord, placed.category, tax.app(repo, d.file)).filter { it.isNotBlank() }.joinToString(GROUP_SEP), st, if (head == null || !active) Tone.NONE else stateTone(st), d.name.ifBlank { d.file }, reason, agoS(nowS, head?.startS), head?.startS ?: 0L,
                    listOf(
                        Fact("Repo", repo), Fact("Workflow file", d.file), Fact("Declared state", d.state.ifBlank { "-" }),
                        Fact("Last run", head?.let { "#${it.number}  ${dateTime(it.startS)}" } ?: "never"), Fact("Conclusion", head?.let { it.conclusion.ifBlank { it.status } } ?: "-"),
                        Fact("Duration", head?.let { ShipProgress.duration(runDurationS(it, nowS)) } ?: "-"), Fact("Commit", head?.let { ShipProgress.short(it.sha) } ?: "-"),
                    ) + (if (declared == null) listOf(Fact("Declaration", "not read (${declRead?.error ?: "reading"}): this file is listed because it ran")) else emptyList()),
                    url = head?.url.orEmpty(), meta = mapOf("chip" to chipId(placed)),
                )
            }
            if (items.isEmpty()) rows += Row("action:$repo:-", repo, "idle", Tone.NONE, repo, declRead?.error?.let { "declared actions not read: $it" } ?: if (declRead == null) "reading..." else "no declared action", facts = listOf(Fact("Repo", repo)))
        }
        val dagu = workflows(i, reads, now).rows.filter { it.group == "Dagu" }.map { r ->
            val placed = tax.dag(r.meta["dagu_file"].orEmpty().ifBlank { r.id.removePrefix("dagu:") })
            r.copy(group = listOf("Dagu", placed.groupWord, placed.category).joinToString(GROUP_SEP) + (if (placed.sub.isNotBlank()) "  ·  ${placed.sub}" else ""), meta = r.meta + ("chip" to chipId(placed)))
        }
        val failing = rows.count { it.state == "failed" } + dagu.count { it.state == "failed" }
        return Board("actions", "${rows.count { !it.id.endsWith(":-") }} declared actions in ${i.repos.size} repos, ${dagu.count { !it.id.endsWith(":-") }} Dagu DAGs${if (failing > 0) ", $failing failed" else ""}",
            WORKFLOW_STATES, rows + dagu, stamp(actionSources(i), reads), chips = actionChips(tax, rows + dagu), foldable = true)
    }

    fun chipId(p: ActionTaxonomy.Placed) = if (p.unclassified) "unclassified" else p.group

    /** The group chips: the groups the taxonomy declares in its order, then Unclassified only when an action has no entry. */
    fun actionChips(tax: ActionTaxonomy.Taxonomy, rows: List<Row>): List<Pair<String, String>> =
        tax.groupIds.map { it to it.lowercase().replaceFirstChar { c -> c.uppercase() } } + (if (rows.any { it.meta["chip"] == "unclassified" }) listOf("unclassified" to ActionTaxonomy.UNCLASSIFIED) else emptyList())

    // ══ Bin: the binaries by name, every kind and architecture on its lines (#2208) ═════════════

    /** Every page of a repo's releases (100 a page, newest first), each trimmed to what the Releases and Bin pages read, as one JSON array: the Bin page lists EVERY asset of every release. */
    fun releasesAll(repo: String) = "ghall:$repo"
    const val RELEASE_PAGE = 100

    /** A release as the pages read it: its assets whole (name, size, digest, downloads, updated, download URL), the changelog cut so a repo of hundreds of assets stays small. */
    fun trimRelease(r: JsonElement): JsonElement {
        val o = r as? JsonObject ?: return r
        fun keep(x: JsonObject, vararg keys: String) = JsonObject(keys.mapNotNull { k -> x[k]?.let { k to it } }.toMap())
        val assets = (o["assets"] as? JsonArray).orEmpty().map { a -> (a as? JsonObject)?.let { keep(it, "name", "size", "digest", "download_count", "updated_at", "browser_download_url") } ?: a }
        val body = (o["body"] as? JsonPrimitive)?.contentOrNull.orEmpty().take(4000)
        return JsonObject(keep(o, "tag_name", "name", "prerelease", "draft", "published_at", "created_at", "html_url", "target_commitish") + ("body" to JsonPrimitive(body)) + ("assets" to JsonArray(assets)))
    }

    /** One release asset read as an artifact: [name] without extension and architecture, its [kind] (the extension: apk, wasm, so, aar, ...) and [arch] (x86_64, arm64, ... or any). */
    data class Artifact(val name: String, val kind: String, val arch: String, val repo: String, val tag: String, val size: Long, val updatedS: Long?, val file: String, val url: String, val source: String = "")

    private val ARCHES = listOf(
        "x86_64" to listOf("x86_64", "x86-64", "amd64", "x64"), "arm64" to listOf("arm64-v8a", "arm64", "aarch64"),
        "armv7" to listOf("armeabi-v7a", "armv7", "armhf"), "x86" to listOf("i686", "x86"), "universal" to listOf("universal"),
    )
    private val SIDECARS = listOf(".sha256", ".sha512", ".source", ".sig", ".asc", ".md5", ".sbom", ".intoto.jsonl", ".pem", ".sha1")
    private val DOUBLE_EXT = listOf(".wasm.zip" to "wasm", ".tar.gz" to "tar.gz", ".tar.xz" to "tar.xz", ".tar.bz2" to "tar.bz2")
    private val EXT = Regex("\\.([A-Za-z0-9]{1,10})$")

    /** The kind of an asset file: its extension (wasm for .wasm.zip, tar.gz for .tar.gz), "file" for none; null for a sidecar (checksum, source stamp, signature) that is not an artifact. */
    fun artifactKind(file: String): String? {
        val f = file.lowercase()
        if (SIDECARS.any { f.endsWith(it) }) return null
        DOUBLE_EXT.firstOrNull { f.endsWith(it.first) }?.let { return it.second }
        return EXT.find(f)?.groupValues?.get(1) ?: "file"
    }

    private fun archToken(t: String) = Regex("(^|[^a-z0-9])${Regex.escape(t)}([^a-z0-9]|$)")

    fun artifactArch(file: String): String {
        val f = file.lowercase()
        return ARCHES.firstOrNull { (_, ts) -> ts.any { archToken(it).containsMatchIn(f) } }?.first ?: "any"
    }

    fun artifactName(file: String): String {
        var n = file
        val f = file.lowercase()
        val double = DOUBLE_EXT.firstOrNull { f.endsWith(it.first) }
        if (double != null) n = n.dropLast(double.first.length) else EXT.find(n)?.let { n = n.dropLast(it.value.length) }
        ARCHES.flatMap { it.second }.forEach { t -> n = n.replace(Regex("[-_.]?${Regex.escape(t)}(?=[^A-Za-z0-9]|$)", RegexOption.IGNORE_CASE), "") }
        return n.trim('-', '_', '.').ifBlank { file }
    }

    fun artifacts(repo: String, rels: List<Rel>): List<Artifact> = rels.flatMap { r ->
        r.assets.mapNotNull { a ->
            val kind = artifactKind(a.name) ?: return@mapNotNull null
            Artifact(artifactName(a.name), kind, artifactArch(a.name), repo, r.tag, a.size, a.updatedS, a.name, a.url, sourceOf(r, a.name))
        }
    }

    private val KIND_WORDS = mapOf("apk" to "APK", "aab" to "AAB", "aar" to "AAR", "wasm" to "Wasm", "so" to "SO", "deb" to "DEB", "iso" to "ISO", "appimage" to "AppImage", "zip" to "ZIP", "jar" to "JAR", "exe" to "EXE", "msi" to "MSI", "dmg" to "DMG", "file" to "No extension")
    fun kindWord(kind: String) = KIND_WORDS[kind] ?: kind

    /** The filters are the kinds the data has (APK and Wasm first, then A-Z), each with its true count: a line is one binary name of one kind with every architecture of it. */
    fun binStates(kinds: Collection<String>): List<Pair<String, String>> =
        kinds.distinct().sortedWith(compareBy({ if (it == "apk") 0 else if (it == "wasm") 1 else 2 }, { it })).map { it to kindWord(it) }

    fun binBoard(loaded: List<String>, reads: Map<String, Read>, now: Long): Board {
        val nowS = now / 1000
        val all = loaded.flatMap { repo -> artifacts(repo, parseReleases(repo, reads[releasesAll(repo)]?.body).orEmpty()) }
        // one line per (name, kind): every architecture of it, the newest asset of each kind and architecture carrying the line
        val rows = all.groupBy { it.name to it.kind }.map { (key, items) ->
            val (name, kind) = key
            val newest = items.groupBy { it.arch }.map { (_, v) -> v.maxByOrNull { it.updatedS ?: 0L }!! }.sortedBy { it.arch }
            val at = newest.maxOf { it.updatedS ?: 0L }
            Row("bin:$name:$kind", name, kind, Tone.NONE, name, kindWord(kind) + "  " + newest.joinToString(" ") { it.arch }, agoS(nowS, at), at,
                listOf(Fact("Name", name), Fact("Kind", kindWord(kind)), Fact("Repo", newest.map { it.repo }.distinct().joinToString(", ")), Fact("Architectures", newest.joinToString(", ") { it.arch })),
                listOf(Section("Artifacts", newest.map { a -> Line(Tone.NONE, "${a.arch}  ${OrchRegistries.size(a.size)}  ${a.tag}  ${dateTime(a.updatedS)}  ${a.file}  ${builtFrom(a.source, reads)}", a.url) })),
                url = newest.first().url, meta = mapOf("sources" to newest.map { it.source }.filter { it.isNotBlank() }.joinToString("\n")))
        }.sortedWith(compareBy({ it.group.lowercase() }, { it.state }))
        val unread = loaded.filter { reads[releasesAll(it)]?.body == null }
        val note = if (unread.isEmpty()) "" else "releases not read yet: ${unread.joinToString(", ")}"
        return Board("bin", "${all.map { it.name }.distinct().size} binaries, ${all.size} artifacts", binStates(all.map { it.kind }), rows, stamp(loaded.map { "$it releases (every page)" to releasesAll(it) }, reads), note = note)
    }

    // ══ Commits ════════════════════════════════════════════════════════════

    fun short(repo: String) = repo.removePrefix("cloudy-")

    fun commitStates(repos: List<String> = StoresPipeline.COMMIT_REPOS): List<Pair<String, String>> = repos.map { short(it) to short(it).replaceFirstChar { c -> c.uppercase() } }

    /** The views of the Commits page: one list of every commit (each line names its repo), or one table per repo. */
    val COMMIT_VIEWS = listOf("all" to "All", "repo" to "By repo")

    /** Every repo's commits (the pages [1..pages] of each, newest first, a commit once), one row each; a repo the read could not see says why on its own row. */
    fun commitsBoard(reads: Map<String, Read>, ship: ShipProgress.Feed?, now: Long, repos: List<String> = StoresPipeline.COMMIT_REPOS, pages: Int = 1, size: Int = 30, pagesMax: Int = 5): Board {
        val nowS = now / 1000
        val rows = repos.flatMap { repo ->
            val cs = (1..pages).flatMap { pg -> StoresPipeline.parseCommits(repo, reads[commits(repo, pg, size)]?.body ?: "").orEmpty() }.distinctBy { it.sha }
            val rd = reads[commits(repo, 1, size)]
            if (cs.isEmpty() && rd != null && rd.body == null) listOf(Row("commit:$repo:-", "", short(repo), Tone.NONE, repo, "not read: ${rd.error ?: "no answer"}", facts = listOf(Fact("Repo", repo), Fact("Reason", rd.error ?: "no answer")), meta = mapOf("repo" to repo)))
            else cs.map { c ->
                val runs = StoresPipeline.runsOf(c, ship)
                val det = reads[commit(repo, c.sha)]
                val cd = StoresPipeline.parseCommitDetail(det?.body ?: "")
                val tone = when {
                    runs.any { it.conclusion == "failure" } -> Tone.BAD
                    runs.any { it.status != "completed" } -> Tone.WARN
                    runs.any { it.conclusion == "success" } -> Tone.OK
                    else -> Tone.NONE
                }
                Row(
                    "commit:$repo:${c.short}", "", short(repo), tone, c.title.ifBlank { "(no title)" }, "${short(repo)}  ${c.short}  ${c.author.ifBlank { "unknown author" }}", agoS(nowS, c.atS), c.atS ?: 0L,
                    listOf(Fact("Commit", c.sha), Fact("Repo", repo), Fact("Author", c.author.ifBlank { "unknown" }), Fact("Time", dateTime(c.atS)), Fact("Built by", if (runs.isEmpty()) "no Ship run in the recent runs" else runs.joinToString { "#${it.number} ${it.conclusion.ifBlank { it.status }}" })),
                    listOf(
                        Section("Files", when {
                            cd != null -> listOf(Line(Tone.NONE, "${cd.files.size} file(s)  +${cd.additions}  -${cd.deletions}")) + cd.files.take(60).map { f -> Line(Tone.NONE, "${f.status.take(1).uppercase()} +${f.additions} -${f.deletions}  ${f.name}") } +
                                (if (cd.files.size > 60) listOf(Line(Tone.NONE, "... ${cd.files.size - 60} more file(s) on GitHub")) else emptyList())
                            det?.error != null -> listOf(Line(Tone.BAD, "files not read: ${det.error}"))
                            else -> listOf(Line(Tone.NONE, "reading the files..."))
                        }),
                        Section("Ship runs", runs.map { Line(stateTone(if (it.conclusion == "success") "success" else if (it.conclusion == "failure") "failed" else "running"), "built in Ship run #${it.number}  ${it.conclusion.ifBlank { it.status }}", it.url) }),
                    ),
                    url = c.url, meta = mapOf("repo" to repo, "sha" to c.sha),
                )
            }
        }.sortedByDescending { it.atS }
        val src = repos.flatMap { r -> (1..pages).map { pg -> "$r commits" + (if (pg > 1) " p$pg" else "") to commits(r, pg, size) } }
        return Board("commits", "Commits  ${rows.count { !it.id.endsWith(":-") }} in ${repos.size} repos", commitStates(repos), rows, stamp(src, reads), more = pages < pagesMax, views = COMMIT_VIEWS)
    }

    // ══ Queues ═════════════════════════════════════════════════════════════

    val QUEUE_STATES = listOf("running" to "Running", "queued" to "Queued")

    const val CI_QUEUES = "gp:/git/ci/queues"

    /** One lane (a concurrency group) of a queue. */
    data class CiLane(val group: String, val running: Int, val queued: Int)
    data class CiJob(val name: String, val status: String, val runner: String, val labels: List<String>)
    data class CiRun(val id: Long, val number: Long, val name: String, val title: String, val status: String, val createdS: Long, val startedS: Long, val waitS: Long, val lane: String, val labels: List<String>, val jobs: List<CiJob>, val url: String)
    data class CiRunner(val name: String, val status: String, val busy: Boolean, val labels: List<String>)
    /** One runner queue of GET /git/ci/queues (git-proxy-api, which holds the GitHub credential): a repo's GitHub-hosted queue, the self-hosted runner, or Dagu. */
    data class CiQueue(val id: String, val kind: String, val label: String, val repo: String, val runner: CiRunner?, val running: Int, val queued: Int, val oldestWaitS: Long, val lanes: List<CiLane>, val runs: List<CiRun>)
    data class CiQueues(val readError: String, val queues: List<CiQueue>)

    fun parseCiQueues(body: String?): CiQueues? {
        val o = obj(body) ?: return null
        if (!o.containsKey("queues")) return null
        fun strs(x: JsonObject, k: String) = (x[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        return CiQueues(o.s("read_error"), o.a("queues").map { q ->
            CiQueue(q.s("id"), q.s("kind"), q.s("label").ifBlank { q.s("id") }, q.s("repo"),
                (q["runner"] as? JsonObject)?.let { r -> CiRunner(r.s("name"), r.s("status"), r.b("busy"), strs(r, "labels")) },
                (q.l("running") ?: 0L).toInt(), (q.l("queued") ?: 0L).toInt(), q.l("oldest_wait_s") ?: 0L,
                q.a("lanes").map { CiLane(it.s("group"), (it.l("running") ?: 0L).toInt(), (it.l("queued") ?: 0L).toInt()) },
                q.a("runs").map { r -> CiRun(r.l("id") ?: 0L, r.l("number") ?: 0L, r.s("name"), r.s("title"), r.s("status"), r.l("created_at") ?: 0L, r.l("started_at") ?: 0L, r.l("wait_s") ?: 0L, r.s("lane"), strs(r, "labels"),
                    r.a("jobs").map { j -> CiJob(j.s("name"), j.s("status"), j.s("runner_name"), strs(j, "labels")) }, r.s("url")) })
        })
    }

    val QUEUE_STATES_ALL = listOf("running" to "Running", "queued" to "Queued", "idle" to "Idle")

    /**
     * EACH runner queue (GET /ci/queues): per repo the GitHub-hosted queue unfolding into its concurrency lanes, the self-hosted runner (online / busy / idle, the job it runs) and the Dagu queue,
     * one summary line each (running, queued, the oldest wait) and the runs under it; then the Ship jobs of GET /ship/progress as their own group. Without the answer it says why.
     */
    fun queuesBoard(ship: ShipProgress.Feed?, read: Read?, now: Long, key: String, ci: Read? = null): Board {
        val base = shipQueueBoard(ship, read, now, key)
        val parsed = ci?.body?.let { parseCiQueues(it) }
        val rows = mutableListOf<Row>()
        if (parsed != null) for (q in parsed.queues) {
            val state = when { q.running > 0 -> "running"; q.queued > 0 -> "queued"; else -> "idle" }
            val runner = q.runner?.let { r -> "${r.name} ${if (!r.status.equals("online", true)) "offline" else if (r.busy) "busy" else "idle"}" }
            rows += Row("queue:${q.id}", "Queues", state, when (state) { "running" -> Tone.OK; "queued" -> Tone.WARN; else -> Tone.NONE }, q.label,
                listOfNotNull("${q.running} running, ${q.queued} queued", if (q.oldestWaitS > 0) "oldest wait ${ShipProgress.duration(q.oldestWaitS)}" else null, runner).joinToString("  -  "),
                "", 0L,
                listOfNotNull(Fact("Kind", q.kind), q.repo.takeIf { it.isNotBlank() }?.let { Fact("Repo", it) }, runner?.let { Fact("Runner", it + "  " + q.runner!!.labels.joinToString(",")) }),
                listOf(Section("Lanes", q.lanes.map { l -> Line(if (l.running > 0) Tone.OK else if (l.queued > 0) Tone.WARN else Tone.NONE, "${l.group}  ${l.running} running, ${l.queued} queued") }.ifEmpty { listOf(Line(Tone.NONE, "no lane has a run")) })),
                meta = mapOf("repo" to q.repo))
            for (r in q.runs) {
                val run = r.status == "in_progress"
                rows += Row("qrun:${q.id}:${r.id}", q.label + (if (r.lane.isNotBlank()) "  >  ${r.lane}" else ""), if (run) "running" else "queued", if (run) Tone.OK else Tone.WARN,
                    "#${r.number}  ${r.name.ifBlank { r.title }}", listOf(r.title.take(70), r.labels.joinToString(","), if (r.waitS > 0) "waited ${ShipProgress.duration(r.waitS)}" else "").filter { it.isNotBlank() }.joinToString("  -  "),
                    if (r.waitS > 0) "waited ${ShipProgress.duration(r.waitS)}" else "", r.createdS,
                    listOf(Fact("Queue", q.label), Fact("Lane", r.lane.ifBlank { "-" }), Fact("Status", r.status), Fact("Runner labels", r.labels.joinToString(", ").ifBlank { "-" }), Fact("Created", dateTime(r.createdS)), Fact("Started", dateTime(r.startedS.takeIf { it > 0 }))),
                    listOf(Section("Jobs", r.jobs.map { j -> Line(if (j.status == "in_progress") Tone.OK else Tone.WARN, "${j.name}  ${j.status}  ${j.runner.ifBlank { j.labels.joinToString(",") }}") }.ifEmpty { listOf(Line(Tone.NONE, "no job read")) })), url = r.url, meta = mapOf("repo" to q.repo))
            }
        } else rows += Row("queue:-", "Queues", "idle", Tone.NONE, "Runner queues", "not read: ${ci?.error ?: if (ci == null) "reading..." else "no answer"}", facts = listOf(Fact("Source", "git-proxy-api GET /git/ci/queues (mesh, no token)")))
        val ship = base.rows.map { it.copy(group = "Ship (c3 API feed)") }
        val running = parsed?.queues?.sumOf { it.running } ?: 0
        val queued = parsed?.queues?.sumOf { it.queued } ?: 0
        val head = if (parsed == null) base.headline else "${parsed.queues.size} queues, $running running, $queued queued" + (if (ship.isNotEmpty()) ", ${ship.size} Ship jobs" else "")
        val st = stamp(listOf("/ci/queues" to CI_QUEUES, "/ship/progress" to key), mapOf(key to (read ?: Read(null, 0L)), CI_QUEUES to (ci ?: Read(null, 0L))))
        return base.copy(headline = head, states = QUEUE_STATES_ALL, rows = rows + ship, foldable = true, stamp = if (read == null || ci == null) st.copy(pending = true) else st,
            note = parsed?.readError?.takeIf { it.isNotBlank() }?.let { "the queue read was partial: $it" } ?: base.note)
    }

    fun shipQueueBoard(ship: ShipProgress.Feed?, read: Read?, now: Long, key: String): Board {
        val nowS = now / 1000
        val q = StoresPipeline.queue(ship, nowS)
        val rows = q.map { x ->
            val st = if (x.running) "running" else "queued"
            Row(
                "queue:${x.run.number}:${x.job.id}", "", st, if (x.running) Tone.OK else Tone.WARN, "Run #${x.run.number}  ${x.job.name}", StoresPipeline.queueLine(x).take(110),
                "waited ${ShipProgress.duration(x.waitS)}", x.job.createdAt ?: 0L,
                listOf(
                    Fact("Position", x.position?.let { "#$it in the queue" } ?: "running"), Fact("Waited", ShipProgress.duration(x.waitS)), Fact("Runner", x.runner), Fact("Steps", if (x.stepsTotal > 0) "${x.stepsDone}/${x.stepsTotal}" else "-"),
                    Fact("Now", x.job.stepNow.ifBlank { "-" }), Fact("Run", "#${x.run.number}  ${x.run.title.take(70)}"), Fact("Commit", ShipProgress.short(x.run.sha)), Fact("Event", x.run.event),
                    Fact("Created", dateTime(x.job.createdAt)), Fact("Started", dateTime(x.job.startedAt)),
                ),
                emptyList(), url = x.job.url,
            )
        }
        val headline = if (ship == null) "Queues  reading..." else "${rows.count { it.state == "running" }} running, ${rows.count { it.state == "queued" }} queued"
        return Board("queues", headline, QUEUE_STATES, rows, stamp(listOf("/ship/progress" to key), mapOf(key to (read ?: Read(null, 0L)))).let { if (read == null) it.copy(pending = true) else it },
            note = if (ship != null && rows.isEmpty()) "no Ship job is queued or running (the last ${ship.runs.size} runs are all finished)" else "")
    }

    // ══ Builds: the history ═════════════════════════════════════════════════

    /**
     * One past build. [jobLevel] = the c3 API could not read the job's log (it has no GitHub token, GitHub refuses the log download), so the entry is the whole
     * `Build -> <vm>` job; a service-level entry comes from the parsed log of the job. [runLevel] = an older run read from GitHub's run list (jobs not read).
     */
    data class BuildEvent(
        val key: String, val service: String, val vm: String, val jobName: String, val state: String, val atS: Long, val durationS: Long?, val queuedS: Long?, val runNumber: Long,
        val sha: String, val runUrl: String, val jobUrl: String, val failedStep: String, val reason: String, val errorLines: List<String>, val jobLevel: Boolean, val event: String,
        val stepNow: String = "", val steps: List<ShipProgress.Step> = emptyList(), val runLevel: Boolean = false, val slotWaitS: Long? = null,
    )

    val BUILD_STATES = listOf("building" to "Building", "queued" to "Queued", "failed" to "Failed", "pushed" to "Pushed", "skipped" to "Skipped", "cancelled" to "Cancelled")

    private fun jobBuildState(s: String) = when (s) { "queued" -> "queued"; "running" -> "building"; "success" -> "pushed"; "failure" -> "failed"; "cancelled" -> "cancelled"; else -> "skipped" }
    private fun svcBuildState(p: String) = when (p) { "pushed" -> "pushed"; "failed" -> "failed"; "skipped" -> "skipped"; else -> "building" }
    fun buildTone(state: String): Tone = when (state) { "failed" -> Tone.BAD; "building", "queued", "cancelled" -> Tone.WARN; "pushed" -> Tone.OK; else -> Tone.NONE }

    /** Every past build of the feed's runs, newest first: a service entry for each service of a readable log, else the job as one entry. Never empty for a feed that has build jobs. */
    fun buildEvents(f: ShipProgress.Feed): List<BuildEvent> {
        val out = mutableListOf<BuildEvent>()
        for (r in f.runs) {
            val runAt = StoresPipeline.isoS(r.startedAt.ifBlank { r.createdAt }) ?: 0L
            for (j in r.jobs) {
                if (j.kind != "build") continue
                val step = (j.steps.firstOrNull { it.name.startsWith("Ship via") } ?: j.steps.firstOrNull { it.state == "failure" })?.let { "step ${it.n}: ${it.name}" } ?: j.name
                val l = j.log
                val at = j.startedAt ?: j.createdAt ?: runAt
                if (l != null && l.services.isNotEmpty()) {
                    for (s in l.services) {
                        val st = svcBuildState(s.phase)
                        out += BuildEvent("${r.number}/${j.id}/${s.name}", s.name, j.vm, j.name, st, s.startedAt ?: at, s.runS, j.queuedS, r.number, r.sha, r.url, j.url,
                            if (st == "failed") step else "", s.reason, s.errorLines, false, r.event, j.stepNow, j.steps, slotWaitS = s.slotWaitS)
                    }
                    if (j.state == "running" && l.pending > 0) out += BuildEvent("${r.number}/${j.id}/pending", "${l.pending} more service(s)", j.vm, j.name, "queued", at, null, j.queuedS, r.number, r.sha, r.url, j.url, "",
                        "waiting for one of ${l.parallel} parallel slots", emptyList(), false, r.event, j.stepNow, j.steps)
                } else {
                    val st = jobBuildState(j.state)
                    out += BuildEvent("${r.number}/${j.id}", "", j.vm, j.name, st, at, j.runS, j.queuedS, r.number, r.sha, r.url, j.url, if (st == "failed") step else "",
                        if (st == "failed") "the job failed; its per-service log was not read" else "", emptyList(), true, r.event, j.stepNow, j.steps)
                }
            }
        }
        return out.sortedByDescending { it.atS }
    }

    /** WHY a history used to read empty: build jobs exist but none carries a parsed log (the c3 API has no GitHub token, so GitHub refuses the job log download and the API's read swallowed the failure). "" when logs are read or there is nothing to explain. */
    fun logCause(f: ShipProgress.Feed?): String {
        if (f == null) return ""
        val builds = f.runs.flatMap { r -> r.jobs.filter { it.kind == "build" && it.state != "queued" } }
        if (builds.isEmpty() || builds.any { it.log != null && it.log.services.isNotEmpty() }) return ""
        return "the c3 API could not read the job logs (it holds no GitHub token, so GitHub refuses the download): the history is job level per VM, each row is a whole Build job"
    }

    /** Older runs from GitHub's run list that the feed does not reach: run level, newest first. [feed] bounds them (only runs older than its oldest run). */
    fun olderRuns(feed: ShipProgress.Feed?, ghBody: String?): List<BuildEvent> {
        val runs = parseGhRuns(ghBody).orEmpty()
        val oldest = feed?.runs?.minOfOrNull { it.number } ?: Long.MAX_VALUE
        return runs.filter { it.number < oldest }.sortedByDescending { it.startS ?: 0L }.map { r ->
            val st = when (runState(r)) { "running" -> "building"; "queued" -> "queued"; "failed" -> if (r.conclusion == "cancelled") "cancelled" else "failed"; "success" -> "pushed"; else -> "skipped" }
            BuildEvent("run/${r.number}", "", "", "Ship run #${r.number}", st, r.startS ?: 0L, runDurationS(r, r.updatedS ?: 0L), null, r.number, r.sha, r.url, "", "", "", emptyList(), true, r.event, runLevel = true)
        }
    }

    private fun buildRow(e: BuildEvent, nowS: Long): Row {
        val title = if (e.service.isNotBlank()) e.service else e.jobName
        val grain = when { e.runLevel -> "run level (jobs not read)"; e.jobLevel -> "job level (service log not read)"; else -> "service level (from the job log)" }
        return Row(
            "build:${e.key}", "", e.state, buildTone(e.state), title,
            listOf(e.state, e.vm, "#${e.runNumber}", ShipProgress.short(e.sha), agoS(nowS, e.atS)).filter { it.isNotBlank() && it != "-" }.joinToString("  "), ShipProgress.duration(e.durationS), e.atS,
            listOf(
                Fact("Service", e.service.ifBlank { "(whole job)" }), Fact("VM", e.vm.ifBlank { "-" }), Fact("State", e.state), Fact("Run", "#${e.runNumber}"), Fact("Commit", e.sha.ifBlank { "-" }),
                Fact("Started", dateTime(e.atS)), Fact("Build time", ShipProgress.duration(e.durationS)), Fact("Queued", ShipProgress.duration(e.queuedS)), Fact("Slot wait", ShipProgress.duration(e.slotWaitS)),
                Fact("Event", e.event.ifBlank { "-" }), Fact("Failed in", e.failedStep.ifBlank { "-" }), Fact("Reason", e.reason.ifBlank { "-" }), Fact("Now", e.stepNow.ifBlank { "-" }), Fact("Granularity", grain),
            ),
            listOfNotNull(
                e.errorLines.takeIf { it.isNotEmpty() }?.let { Section("Error lines", it.map { l -> Line(Tone.BAD, l) }) },
                e.steps.takeIf { it.isNotEmpty() }?.let { Section("Job steps", it.map { s -> Line(if (s.state == "failure") Tone.BAD else if (s.state == "running") Tone.WARN else Tone.NONE, "${s.n}. ${s.name}  ${s.state}") }) },
            ),
            url = e.jobUrl.ifBlank { e.runUrl },
        )
    }

    fun buildsBoard(feed: ShipProgress.Feed?, read: Read?, key: String, ghRead: Read?, now: Long, olderShown: Boolean, limit: Int): Board {
        val nowS = now / 1000
        val events = (feed?.let { buildEvents(it) }.orEmpty()) + (if (olderShown) olderRuns(feed, ghRead?.body) else emptyList())
        val rows = events.map { buildRow(it, nowS) }
        val more = feed != null && (feed.runs.size >= limit && limit < SHIP_LIMITS_MAX || (limit >= SHIP_LIMITS_MAX && !olderShown))
        val cause = logCause(feed)
        val c = BUILD_STATES.map { s -> s.first to rows.count { it.state == s.first } }.toMap()
        val head = if (feed == null) "Builds  reading..." else "Builds  ${c["building"]} building, ${c["queued"]} queued, ${c["pushed"]} pushed, ${c["failed"]} failed"
        val labels = listOf("/ship/progress" to key) + (if (olderShown) listOf("older Ship runs" to SHIP_RUNS) else emptyList())
        val st = stamp(labels, mapOf(key to (read ?: Read(null, 0L))) + (if (olderShown && ghRead != null) mapOf(SHIP_RUNS to ghRead) else emptyMap())).let { if (read == null) it.copy(pending = true) else it }
        return Board("builds", head, BUILD_STATES, rows, st, more, cause)
    }

    // ══ Containers ═════════════════════════════════════════════════════════

    val CONTAINER_STATES = listOf("building" to "Building", "queued" to "Queued", "failed" to "Failed", "built" to "Built", "not seen" to "Not seen")

    data class Cat(val name: String, val service: String, val host: String, val image: String, val role: String)

    /** The status of one container: building / queued / failed (the last failed build is newer than the last success) / built / not seen, with the evidence behind it. */
    data class CStatus(val state: String, val success: BuildEvent?, val failed: BuildEvent?, val active: BuildEvent?, val serviceLevel: Boolean, val history: List<BuildEvent>)

    fun containerStatus(c: Cat, events: List<BuildEvent>, lastBuilds: Map<String, ShipProgress.LastBuild>): CStatus {
        val mine = events.filter { !it.runLevel && it.service.isNotBlank() && (it.service == c.name || it.service == c.service) }
        val vmJobs = events.filter { !it.runLevel && it.jobLevel && it.vm == c.host }
        val serviceLevel = mine.isNotEmpty()
        val src = if (serviceLevel) mine else vmJobs
        val active = src.firstOrNull { it.state == "building" || it.state == "queued" }
        val lb = lastBuilds[c.name] ?: lastBuilds[c.service]
        val success = src.firstOrNull { it.state == "pushed" } ?: lb?.let {
            BuildEvent("last/${c.name}", c.name, it.vm, "last successful build", "pushed", it.at, it.runS, it.queuedS, it.runNumber, it.sha, "", "", "", "", emptyList(), false, "")
        }
        val failed = src.firstOrNull { it.state == "failed" }
        val state = when {
            active?.state == "building" -> "building"
            active?.state == "queued" -> "queued"
            failed != null && (success == null || failed.atS > success.atS) -> "failed"
            success != null -> "built"
            else -> "not seen"
        }
        return CStatus(state, success, failed, active, serviceLevel, src)
    }

    fun containersBoard(cat: List<Cat>, feed: ShipProgress.Feed?, read: Read?, key: String, now: Long): Board {
        val nowS = now / 1000
        val events = feed?.let { buildEvents(it) }.orEmpty()
        val lb = feed?.lastBuilds.orEmpty()
        val rows = cat.map { c ->
            val s = containerStatus(c, events, lb)
            val grain = if (s.serviceLevel) "its own log" else "its VM's Build job (the per-service log was not read)"
            val reason = when (s.state) {
                "building" -> "building: run #${s.active?.runNumber}  ${s.active?.stepNow.orEmpty()}".trim()
                "queued" -> "queued: run #${s.active?.runNumber}"
                "failed" -> "failed ${agoS(nowS, s.failed?.atS)}" + (s.success?.let { ", last success ${agoS(nowS, it.atS)} ${ShipProgress.short(it.sha)}" } ?: ", no success seen")
                "built" -> "built ${dateTime(s.success?.atS)}  ${ShipProgress.short(s.success?.sha.orEmpty())}  run #${s.success?.runNumber}"
                else -> "no build in the recent runs"
            }
            val ok = s.success; val bad = s.failed
            Row(
                "container:${c.host}/${c.name}", c.host.ifBlank { "(no VM)" }, s.state, when (s.state) { "failed" -> Tone.BAD; "building", "queued" -> Tone.WARN; "built" -> Tone.OK; else -> Tone.NONE }, c.name, reason,
                agoS(nowS, ok?.atS), (s.active ?: bad ?: ok)?.atS ?: 0L,
                listOf(
                    Fact("Container", c.name), Fact("VM", c.host.ifBlank { "-" }), Fact("Image", c.image.ifBlank { "-" }), Fact("Role", c.role.ifBlank { "-" }), Fact("Status", s.state),
                    Fact("Last successful build", ok?.let { "${dateTime(it.atS)}  sha ${ShipProgress.short(it.sha)}  run #${it.runNumber}  ${ShipProgress.duration(it.durationS)}" } ?: "none in the recent runs"),
                    Fact("Last failed build", bad?.let { "${dateTime(it.atS)}  sha ${ShipProgress.short(it.sha)}  run #${it.runNumber}  ${it.failedStep}" } ?: "none in the recent runs"),
                    Fact("Evidence", grain),
                ),
                listOf(Section("Build history", s.history.take(30).map { e -> Line(buildTone(e.state), "${e.state}  #${e.runNumber}  ${ShipProgress.short(e.sha)}  ${dateTime(e.atS)}  ${ShipProgress.duration(e.durationS)}", e.jobUrl.ifBlank { e.runUrl }) }.ifEmpty { listOf(Line(Tone.NONE, "no build of this container in the recent runs")) })),
                url = (s.active ?: bad ?: ok)?.let { it.jobUrl.ifBlank { it.runUrl } }.orEmpty(),
            )
        }.sortedWith(compareBy({ it.group }, { containerRank(it.state) }, { it.title }))
        val c = CONTAINER_STATES.associate { s -> s.first to rows.count { it.state == s.first } }
        return Board("containers", "${rows.size} containers  ${c["building"]} building, ${c["queued"]} queued, ${c["failed"]} failed", CONTAINER_STATES, rows,
            stamp(listOf("/ship/progress" to key), mapOf(key to (read ?: Read(null, 0L)))).let { if (read == null) it.copy(pending = true) else it }, note = logCause(feed))
    }

    private fun containerRank(s: String) = when (s) { "failed" -> 0; "building" -> 1; "queued" -> 2; "built" -> 3; else -> 4 }

    // ══ Releases ═══════════════════════════════════════════════════════════

    data class RelAsset(val name: String, val size: Long, val digest: String, val downloads: Long, val updatedS: Long?, val url: String)
    data class Rel(val repo: String, val tag: String, val name: String, val body: String, val prerelease: Boolean, val draft: Boolean, val publishedS: Long?, val url: String, val commitish: String, val assets: List<RelAsset>)

    fun parseReleases(repo: String, body: String?): List<Rel>? = arr(body)?.map { r ->
        Rel(repo, r.s("tag_name"), r.s("name"), r.s("body"), r.b("prerelease"), r.b("draft"), iso(r.s("published_at")) ?: iso(r.s("created_at")), r.s("html_url"), r.s("target_commitish"),
            r.a("assets").map { a -> RelAsset(a.s("name"), a.l("size") ?: 0L, a.s("digest"), a.l("download_count") ?: 0L, iso(a.s("updated_at")), a.s("browser_download_url")) })
    }

    private val HEX = Regex("^[0-9a-f]{7,40}$")
    private val HEX_IN = Regex("\\b[0-9a-f]{7,40}\\b")

    fun channel(r: Rel): String = when {
        r.draft -> "draft"
        r.prerelease -> "pre-release"
        Regex("nightly|latest|rolling", RegexOption.IGNORE_CASE).containsMatchIn(r.tag) -> "rolling"
        else -> "stable"
    }

    /** The commit a release is of: target_commitish when it is a sha, else a sha named in the tag or the changelog, else "-". */
    fun relSha(r: Rel): String = r.commitish.takeIf { HEX.matches(it) } ?: Regex("sha-([0-9a-f]{7,40})").find(r.tag)?.groupValues?.get(1) ?: HEX_IN.find(r.body)?.value ?: "-"

    fun abis(r: Rel): List<String> {
        val names = r.assets.joinToString(" ") { it.name.lowercase() }
        val out = mutableListOf<String>()
        if ("arm64" in names || "aarch64" in names) out += "arm64-v8a"
        if ("armeabi" in names || "armv7" in names) out += "armeabi-v7a"
        if ("x86_64" in names || "x64" in names) out += "x86_64"
        if (Regex("x86(?!_64)").containsMatchIn(names)) out += "x86"
        if ("universal" in names) out += "universal"
        return out.distinct()
    }

    val RELEASE_STATES = listOf("stable" to "Stable", "pre-release" to "Pre-release", "rolling" to "Rolling", "draft" to "Draft", "not loaded" to "Not loaded")

    fun releaseSources(repos: List<String>) = repos.map { "$it releases" to releases(it) }

    fun releasesBoard(loaded: List<String>, declared: List<String>, reads: Map<String, Read>, phones: Map<String, PR.Report>, now: Long): Board {
        val nowS = now / 1000
        val rows = loaded.flatMap { repo ->
            val rd = reads[releases(repo)]
            val rels = parseReleases(repo, rd?.body)
            if (rels == null) listOf(Row("rel:$repo:-", repo, "not loaded", Tone.NONE, repo, rd?.error?.let { "releases not read: $it" } ?: "reading...", facts = listOf(Fact("Repo", repo))))
            else rels.map { r ->
                val size = r.assets.sumOf { it.size }
                val ch = channel(r)
                val abi = abis(r)
                val sources = r.assets.map { sourceOf(r, it.name) }.filter { it.isNotBlank() }.takeIf { it.size <= SIDECARS_PER_ROW }.orEmpty()
                Row(
                    "rel:$repo:${r.tag}", repo, ch, when (ch) { "stable" -> Tone.OK; "draft" -> Tone.NONE; else -> Tone.WARN },
                    "${r.name.ifBlank { r.tag }}".let { if (r.name.isNotBlank() && r.name != r.tag) "${r.tag}  ${r.name}" else r.tag },
                    listOf(ShipProgress.short(relSha(r)).takeIf { it != "-" } ?: "no sha", dateTime(r.publishedS), OrchRegistries.size(size), abi.joinToString("/").ifBlank { "no ABI in the file names" }, ch).joinToString("  "),
                    agoS(nowS, r.publishedS), r.publishedS ?: 0L,
                    listOf(
                        Fact("Repo", repo), Fact("Version", r.tag), Fact("Name", r.name.ifBlank { "-" }), Fact("Commit", relSha(r)), Fact("Date", dateTime(r.publishedS)), Fact("Size", OrchRegistries.size(size)),
                        Fact("ABI", abi.joinToString(", ").ifBlank { "not in the file names" }), Fact("Channel", ch), Fact("Assets", "${r.assets.size}"), Fact("Downloads", "${r.assets.sumOf { it.downloads }}"),
                    ),
                    listOf(
                        Section("Changelog", r.body.lineSequence().map { it.trimEnd() }.filter { it.isNotBlank() }.take(80).map { Line(Tone.NONE, it) }.toList().ifEmpty { listOf(Line(Tone.NONE, "no changelog text on this release")) }),
                        Section("Assets", r.assets.map { a ->
                            val running = StoresPipeline.phonesRunning(a.name, phones)
                            Line(Tone.NONE, "${a.name}  ${OrchRegistries.size(a.size)}  ${a.digest.ifBlank { "no digest" }.take(30)}  ${a.downloads} downloads  ${dateTime(a.updatedS)}" + (sourceOf(r, a.name).let { if (it in sources) "  ${builtFrom(it, reads)}" else "" }) + if (running.isNotEmpty()) "  runs on: ${running.joinToString(", ")}" else "", a.url)
                        }.ifEmpty { listOf(Line(Tone.NONE, "no asset on this release")) }),
                    ),
                    url = r.url, meta = if (sources.isEmpty()) emptyMap() else mapOf("sources" to sources.joinToString("\n")),
                )
            }
        }.sortedWith(compareBy<Row> { it.state == "not loaded" }.thenByDescending { it.atS })
        val other = declared.filter { it !in loaded }
        val more = if (other.isEmpty()) emptyList() else listOf(Row("rel:more", "More repos", "not loaded", Tone.NONE, "${other.size} declared repo(s) not loaded", "tap a repo to read its releases (kept with its time)",
            facts = listOf(Fact("Why lazy", "GitHub's anonymous quota is 60 requests per hour: a repo is read when asked")), sections = listOf(Section("Declared repos", other.map { Line(Tone.NONE, it, act = "load:$it") }))))
        return Board("releases", "${rows.count { it.state != "not loaded" }} releases of ${loaded.size} repos", RELEASE_STATES, rows + more, stamp(releaseSources(loaded), reads))
    }

    // ══ Images (GHCR) ══════════════════════════════════════════════════════

    val IMAGE_STATES = listOf("running" to "Running", "not running" to "Not running")

    fun encodeTags(t: StoresNet.Tags): String = kotlinx.serialization.json.buildJsonObject {
        put("image", JsonPrimitive(t.image)); put("total", JsonPrimitive(t.total)); put("error", JsonPrimitive(t.error))
        put("tags", JsonArray(t.tags.map { x -> kotlinx.serialization.json.buildJsonObject { put("tag", JsonPrimitive(x.tag)); put("digest", JsonPrimitive(x.digest)); put("size", x.sizeBytes?.let { JsonPrimitive(it) } ?: JsonNull); put("created", JsonPrimitive(x.created)) } }))
    }.toString()

    fun decodeTags(body: String?): StoresNet.Tags? = obj(body)?.let { o ->
        StoresNet.Tags(o.s("image"), o.a("tags").map { x -> StoresNet.Tag(x.s("tag"), x.s("digest"), x.l("size"), x.s("created")) }, (o.l("total") ?: 0L).toInt(), o.s("error"))
    }

    fun imagesBoard(binaries: List<StoresPipeline.Binary>, packages: List<OrchRegistries.Pkg>, reads: Map<String, Read>, sources: List<Pair<String, String>>, now: Long): Board {
        val nowS = now / 1000
        val have = binaries.map { it.name }.toSet()
        fun tagsSection(image: String): Section {
            val rd = reads[ghcr(image)]
            val t = decodeTags(rd?.body)
            val lines = when {
                t != null && t.error.isBlank() -> listOf(Line(Tone.NONE, "${t.tags.size} of ${t.total} tag(s)  (as of ${clock(rd?.at ?: 0L)})")) + t.tags.map { x -> Line(Tone.NONE, "${x.tag}  ${x.digest.ifBlank { "-" }.take(26)}  ${x.sizeBytes?.let { OrchRegistries.size(it) } ?: "-"}  ${x.created.ifBlank { "-" }}") }
                t != null -> listOf(Line(Tone.WARN, "private or unreadable anonymously: ${t.error}"))
                rd?.error != null -> listOf(Line(Tone.BAD, "registry not read: ${rd.error}"))
                else -> listOf(Line(Tone.NONE, "reading the registry..."))
            }
            return Section("Tags", lines)
        }
        // #2149 the size before the image is opened: what the hosts hold on disk, else the registry size kept from an earlier read
        fun sizeOf(image: String, onDisk: Long?): String = onDisk?.let { "${OrchRegistries.size(it)} on disk" }
            ?: decodeTags(reads[ghcr(image)]?.body)?.tags?.firstOrNull { it.sizeBytes != null }?.let { "${OrchRegistries.size(it.sizeBytes!!)} in the registry" }
            ?: "size not read"
        val rows = binaries.map { b ->
            val running = b.hosts.isNotEmpty()
            Row(
                "image:${b.name}", "Images", if (running) "running" else "not running", if (running) Tone.OK else Tone.NONE, "${b.name}:${b.tag}",
                "digest ${b.digest.ifBlank { "-" }.take(19)}  ${if (b.runNumber > 0) "build #${b.runNumber}" else "no build seen"}  ${ShipProgress.short(b.sha).ifBlank { "-" }}  ${sizeOf(b.name, b.sizeBytes)}", agoS(nowS, b.atS), b.atS ?: 0L,
                listOf(Fact("Image", b.name), Fact("Tag", b.tag), Fact("Size", sizeOf(b.name, b.sizeBytes)), Fact("Newest digest", b.digest.ifBlank { "-" }), Fact("Last successful build", if (b.runNumber > 0) "run #${b.runNumber}  ${dateTime(b.atS)}" else "-"),
                    Fact("Source sha", b.sha.ifBlank { "-" }), Fact("Runs on", if (b.hosts.isEmpty()) "no host reported" else b.hosts.joinToString(", ")), Fact("Registry", b.source)),
                listOf(tagsSection(b.name)), url = b.url, meta = mapOf("image" to b.name),
            )
        } + packages.filter { "${it.owner}/${it.name}" !in have }.map { p ->
            val image = "${p.owner}/${p.name}"
            Row("pkg:$image", "GHCR packages", "not running", Tone.NONE, image, "package of ${p.repo.ifBlank { "the fleet" }}  ${sizeOf(image, null)}", facts = listOf(Fact("Package", image), Fact("Repo", p.repo.ifBlank { "-" }), Fact("Registry", "ghcr.io/$image")),
                sections = listOf(tagsSection(image)), url = "https://github.com/users/${p.owner}/packages/container/package/${p.name}", meta = mapOf("image" to image))
        }
        return Board("images", "${rows.size} images and packages", IMAGE_STATES, rows, stamp(sources, reads))
    }

    // ══ Deployments ════════════════════════════════════════════════════════

    val DEPLOY_STATES = listOf("outdated" to "Outdated", "failed" to "Failed", "missing" to "Missing", "extra" to "Extra", "not running" to "Not running", "not read" to "Not read", "held" to "Held", "up to date" to "Up to date")

    private fun driftState(d: StoresPipeline.Drift) = when (d) {
        StoresPipeline.Drift.UP_TO_DATE -> "up to date"; StoresPipeline.Drift.OUTDATED -> "outdated"; StoresPipeline.Drift.MISSING -> "missing"; StoresPipeline.Drift.EXTRA -> "extra"
        StoresPipeline.Drift.FAILED -> "failed"; StoresPipeline.Drift.NOT_RUNNING -> "not running"; StoresPipeline.Drift.UNKNOWN -> "not read"
    }

    fun deploymentSources(hosts: List<StoresPipeline.Host>, shipKey: String): List<Pair<String, String>> =
        listOf("/ship/progress" to shipKey, "phones" to PHONES) + hosts.filter { it.probed }.flatMap { listOf("${it.id} installed" to installed(it.id), "${it.id} history" to hostHistory(it.id)) }

    /** Rows per host: a host row (opens the VM sheet), then one row per service (VM) or app (phone). */
    fun deploymentsBoard(hosts: List<StoresPipeline.Host>, decls: List<StoresPipeline.Decl>, feed: ShipProgress.Feed?, reads: Map<String, Read>, phones: Map<String, PR.Report>, shipKey: String, now: Long, lifecycle: Map<String, FleetDown.Lifecycle> = emptyMap()): Board {
        val nowS = now / 1000
        val declaredVms = hosts.filter { it.kind == StoresPipeline.HostKind.VM }.map { it.id }
        val vmRows = feed?.let { ShipProgress.vmRows(it, declaredVms) }.orEmpty()
        val rows = mutableListOf<Row>()
        for (h in hosts) {
            val isVm = h.kind == StoresPipeline.HostKind.VM
            val inst = if (isVm) StoresHostApi.parseInstalled(reads[installed(h.id)]?.body ?: "") else null
            val store = if (isVm) StoresHostApi.parseStoreState(reads[storeState(h.id)]?.body ?: "").orEmpty() else emptyMap()
            val hist = if (isVm) StoresHostApi.parseHistory(reads[hostHistory(h.id)]?.body ?: "") else null
            val rep = if (isVm) null else phones.entries.firstOrNull { it.key in h.ids }?.value
            val items = if (isVm) StoresPipeline.vmDrift(h, inst, decls, feed, store) else StoresPipeline.phoneDrift(h, rep)
            val vmRow = vmRows.firstOrNull { it.vm in h.ids }
            val read = if (isVm) inst?.read == true else rep != null
            val hh = StoresPipeline.hostHealth(items, read)
            val group = "${h.label}  ${if (isVm) "VM" else "phone"}"
            val histLines = hist?.rows?.take(25)?.map { r -> Line(if (r.ok == false) Tone.BAD else if (r.ok == true) Tone.OK else Tone.NONE, "${agoS(nowS, r.at)}  ${r.item}  ${r.what}${r.durationMs?.let { "  ${ShipProgress.duration(it / 1000)}" } ?: ""}  ${r.detail.take(90)}") }.orEmpty()
            rows += Row(
                "host:${h.id}", group, "host", tone(hh), h.label, if (vmRow != null) ShipProgress.shaLine(vmRow).take(100) else if (isVm) (if (h.probed) reads[installed(h.id)]?.error?.let { "host not read: $it" } ?: "host not read" else StoresPipeline.NOT_PROBED) else if (rep != null) "Cloud Store reported ${rep.ageS?.let { ShipProgress.duration(it) + " ago" } ?: "just now"}${if (rep.stale) " (stale)" else ""}: ${rep.apps.size} apps" else StoresNotes.PHONE_NOT_REPORTED.take(100),
                StoresPipeline.counts(items).let { "${it.outdated} outdated ${it.failed} failed" }, 0L,
                listOfNotNull(
                    Fact("Host", h.label), Fact("Kind", if (isVm) "VM" else "phone"),
                    vmRow?.let { Fact("Deployed sha", ShipProgress.shaLine(it)) }, vmRow?.let { Fact("Disk", ShipProgress.diskLine(it)) },
                    vmRow?.lastDeploy?.let { Fact("Last deploy", "run #${it.runNumber}  ${dateTime(it.at)}  ${ShipProgress.short(it.sha)}") },
                    (vmRow?.deployJob ?: vmRow?.buildJob)?.let { j -> Fact("Ship job", "${j.name}  ${j.state}  queued ${ShipProgress.duration(j.queuedS)}  ran ${ShipProgress.duration(j.runS)}  ${j.stepNow}".trim()) },
                    Fact("Services", StoresPipeline.counts(items).line()),
                ),
                listOfNotNull(
                    vmRow?.refusals?.takeIf { it.isNotEmpty() }?.let { Section("Refusals", it.map { f -> Line(Tone.BAD, "REFUSED (${f.kind}): ${f.reason}") }) },
                    vmRow?.history?.takeIf { it.isNotEmpty() }?.let { Section("Ship deploy runs", it.take(8).map { (run, st) -> Line(tone(ShipProgress.vmHealth(st)), "run #${run.number}  ${st.label}  ${run.event}  ${ShipProgress.short(run.sha)}  ${run.title.take(60)}", run.url) }) },
                    Section("Host history", histLines.ifEmpty { listOf(Line(Tone.NONE, hist?.note?.takeIf { it.isNotBlank() } ?: reads[hostHistory(h.id)]?.error?.let { "history not read: $it" } ?: "no history read")) }),
                ),
                url = vmRow?.run?.url.orEmpty(),
            )
            items.forEach { it2 ->
                val svc = it2.service.ifBlank { it2.name }
                val lc = lifecycle[it2.name] ?: lifecycle[svc]
                // a held, on-demand or one-shot container that is not up is by design: grey, never drift
                val held = lc != null && it2.status in setOf(StoresPipeline.Drift.MISSING, StoresPipeline.Drift.NOT_RUNNING, StoresPipeline.Drift.FAILED)
                val st = if (held) "held" else driftState(it2.status)
                val dep = vmRow?.run
                val svcLog = feed?.runs.orEmpty().flatMap { r -> r.jobs.filter { it.kind == "deploy" && it.vm in h.ids }.mapNotNull { j -> j.log?.services?.firstOrNull { it.name == svc }?.let { s -> Triple(r, j, s) } } }.firstOrNull()
                val last = hist?.rows?.firstOrNull { it.item == svc || it.item == it2.name }
                val app = rep?.apps?.firstOrNull { it.id == it2.name }
                rows += Row(
                    "svc:${h.id}:${it2.name}", group, st, if (held) Tone.NONE else tone(it2.status.health), it2.name, (if (held) "${lc?.kind?.replace("_", " ")}: ${lc?.reason.orEmpty()}  " else "") + "${it2.line()}  running ${it2.running.ifBlank { "-" }}  latest ${it2.latest.ifBlank { "-" }}".take(110),
                    agoS(nowS, last?.at ?: svcLog?.third?.endedAt ?: vmRow?.lastDeploy?.at), last?.at ?: svcLog?.third?.endedAt ?: vmRow?.lastDeploy?.at ?: 0L,
                    listOfNotNull(
                        Fact("What", "${it2.name}  (${it2.kind})"), Fact("Where", h.label), Fact("Result", it2.line()),
                        Fact("When", dateTime(last?.at ?: svcLog?.third?.endedAt ?: vmRow?.lastDeploy?.at)),
                        Fact("Which run", svcLog?.let { "#${it.first.number}  ${it.second.name}  ${it.third.phase}" } ?: vmRow?.lastDeploy?.let { "#${it.runNumber} (the host's last deploy)" } ?: "no Ship run in the recent runs"),
                        svcLog?.let { l -> Fact("Pull > recreate > healthy", "${ShipProgress.deployTrail(l.third)}  ${ShipProgress.duration(l.third.runS)}") },
                        Fact("Provenance", it2.detail.ifBlank { "-" }), Fact("Running", it2.running.ifBlank { "-" }), Fact("Latest", it2.latest.ifBlank { "-" }),
                        it2.behindCommits?.let { c -> Fact("Behind main", "$c commit(s)") }, it2.behindBuilds?.let { b -> Fact("Builds behind", "$b build(s)") },
                        app?.let { a -> Fact("Cloud Store", "built ${a.builtVersionName ?: a.builtVersionCode?.toString() ?: "unknown"}  sha ${a.builtSha12 ?: "-"}  size ${a.builtSizeBytes?.let { s -> OrchRegistries.size(s) } ?: "-"}") },
                        app?.let { a -> Fact("Download / install", "${a.download.state} / ${a.install.state}  ${dateTime(a.install.at)}") },
                        app?.let { a -> Fact("Verify", PR.verifyText(a.verify)) },
                    ),
                    emptyList(),
                    url = dep?.url.orEmpty(),
                    meta = mapOf("hostId" to h.id, "hostLabel" to h.label, "hostKind" to h.kind.name, "item" to svc, "kind" to it2.kind, "pkg" to it2.pkg),
                )
            }
        }
        val c = DEPLOY_STATES.associate { s -> s.first to rows.count { it.state == s.first } }
        val head = "${rows.count { it.state != "host" }} deployments on ${hosts.size} hosts  ${c["outdated"]} outdated, ${c["failed"]} failed, ${c["missing"]} missing"
        return Board("deployments", head, DEPLOY_STATES, rows, stamp(deploymentSources(hosts, shipKey), reads))
    }

    /** #2210 The views of Deploys: the rows as grouped (host, then the event days), one table per source repo (meta["repo"]) or one per host (meta["host"]). */
    val DEPLOY_VIEWS = listOf("all" to "All", "repo" to "By repo", "host" to "By host")
    const val EMPTY_DEPLOY_LOG = "deploy log empty: no events recorded by the API"

    /** Deploys = the deployments rows (per host, per service) plus every deploy event; the empty deploy log is said, never a bare 0. */
    fun deploysBoard(hosts: List<StoresPipeline.Host>, decls: List<StoresPipeline.Decl>, feed: ShipProgress.Feed?, reads: Map<String, Read>, phones: Map<String, PR.Report>, shipKey: String, now: Long, lifecycle: Map<String, FleetDown.Lifecycle> = emptyMap(), deployRepos: Map<String, String> = emptyMap()): Board {
        val dep = deploymentsBoard(hosts, decls, feed, reads, phones, shipKey, now, lifecycle)
        val hist = historyBoard(hosts, reads, now)
        val hostOf = hosts.associate { it.label to it.label }
        val declared = decls.map { it.name }.toSet()
        fun repoOf(kind: String) = deployRepos[kind].orEmpty().ifBlank { "unknown repo" }
        /** a declared container is built in the containers repo; a phone app in the android repo; anything else a deploy touches (OS, home-manager, host config) is the infra repo. */
        fun repoFor(item: String, kind: String) = when {
            kind == "apk" -> repoOf("phone")
            kind == "desktop" || kind == "appimage" -> repoOf("desktop")
            item in declared || kind == "container" -> repoOf("container")
            else -> repoOf("host")
        }
        val depRows = dep.rows.map { it.copy(meta = it.meta + ("host" to it.group.substringBefore("  ")) + ("repo" to if (it.state == "host") repoOf("host") else repoFor(it.meta["item"].orEmpty().ifBlank { it.title }, it.meta["kind"].orEmpty()))) }
        val events = hist.rows.map { r ->
            val host = hostOf.keys.firstOrNull { r.reason.startsWith(it) } ?: "deploy log"
            val item = r.title.substringBefore("  ").trim()
            r.copy(group = "Events  ${r.group}", state = if (r.state == "failed") "event failed" else "event", meta = r.meta + ("host" to host) + ("repo" to repoFor(item, "")))
        }
        val logRead = reads[DEPLOYS]
        val logEmpty = logRead?.body != null && OrchFlow.parseDeploys(logRead.body).orEmpty().isEmpty()
        val states = DEPLOY_STATES + listOf("event failed" to "Event failed", "event" to "Events")
        val note = listOfNotNull(EMPTY_DEPLOY_LOG.takeIf { logEmpty }, dep.note.takeIf { it.isNotBlank() }).joinToString("; ")
        val head = dep.headline + "  ·  ${events.size} events (${events.count { it.state == "event failed" }} failed)"
        return Board("deployments", head, states, depRows + events, stamp(deploymentSources(hosts, shipKey) + listOf("deploy history" to DEPLOYS), reads), note = note, views = DEPLOY_VIEWS)
    }

    val DRIFT_BOARD_STATES = DEPLOY_STATES.filter { it.first != "up to date" }

    /** #2210 Drift = the Deploys rows that are not up to date (same rows, so the counts equal the Deploys chips); held rows are shown grey and are not drift. */
    fun driftBoard(hosts: List<StoresPipeline.Host>, decls: List<StoresPipeline.Decl>, feed: ShipProgress.Feed?, reads: Map<String, Read>, phones: Map<String, PR.Report>, shipKey: String, now: Long, lifecycle: Map<String, FleetDown.Lifecycle> = emptyMap()): Board {
        val dep = deploymentsBoard(hosts, decls, feed, reads, phones, shipKey, now, lifecycle)
        val rows = dep.rows.filter { it.state != "host" && it.state != "up to date" }
        val drift = rows.count { it.state != "held" }
        val head = if (drift == 0) "No drift" + (if (rows.isEmpty()) "" else "  ${rows.size} held") else "$drift drifted  ${rows.count { it.state == "outdated" }} outdated, ${rows.count { it.state == "missing" }} missing, ${rows.count { it.state == "failed" }} failed"
        return Board("drift", head, DRIFT_BOARD_STATES, rows, dep.stamp, note = if (drift == 0) "No drift: every declared container runs the latest image." else "")
    }

    // ══ Deploy history ═════════════════════════════════════════════════════

    val HISTORY_STATES = listOf("failed" to "Failed", "ok" to "Ok", "info" to "Info")

    fun historyBoard(hosts: List<StoresPipeline.Host>, reads: Map<String, Read>, now: Long): Board {
        val nowS = now / 1000
        val day = { s: Long -> com.diegonmarcos.cloudc3.cloud.C3Clock.dMonY(s * 1000) }
        val deploys = OrchFlow.parseDeploys(reads[DEPLOYS]?.body ?: "").orEmpty().map { d ->
            Row("deploy:${d.tsMillis}:${d.service}:${d.step}", day(d.tsMillis / 1000), if (d.ok) "ok" else "failed", if (d.ok) Tone.OK else Tone.BAD, "${d.service}  ${d.step}".trim(),
                (d.output.lineSequence().firstOrNull().orEmpty()).take(110), ShipProgress.duration(d.durationMs / 1000), d.tsMillis / 1000,
                listOf(Fact("Service", d.service), Fact("Step", d.step.ifBlank { "-" }), Fact("Result", if (d.ok) "ok" else "FAILED"), Fact("Time", dateTime(d.tsMillis / 1000)), Fact("Duration", "${d.durationMs} ms"), Fact("Source", "c3-infra-api deploy_log")),
                listOf(Section("Output", d.output.lineSequence().take(60).map { Line(Tone.NONE, it) }.toList().ifEmpty { listOf(Line(Tone.NONE, "no output recorded")) })))
        }
        val host = hosts.filter { it.kind == StoresPipeline.HostKind.VM }.flatMap { h ->
            StoresHostApi.parseHistory(reads[hostHistory(h.id)]?.body ?: "")?.rows.orEmpty().map { r ->
                Row("hosthist:${h.id}:${r.at}:${r.item}:${r.what}", day(r.at), if (r.ok == false) "failed" else if (r.ok == true) "ok" else "info", if (r.ok == false) Tone.BAD else if (r.ok == true) Tone.OK else Tone.NONE,
                    "${r.item}  ${r.what}".trim(), "${h.label}  ${r.detail.take(90)}", r.durationMs?.let { ShipProgress.duration(it / 1000) } ?: "", r.at,
                    listOf(Fact("Host", h.label), Fact("Item", r.item), Fact("What", r.what), Fact("Source", r.source), Fact("Time", dateTime(r.at)), Fact("Duration", r.durationMs?.let { ShipProgress.duration(it / 1000) } ?: "-")),
                    listOf(Section("Detail", listOf(Line(Tone.NONE, r.detail.ifBlank { "no detail" })))))
            }
        }
        val rows = (deploys + host).sortedByDescending { it.atS }
        val src = listOf("deploy history" to DEPLOYS) + hosts.filter { it.probed }.map { "${it.id} history" to hostHistory(it.id) }
        return Board("deploy_history", "${rows.size} deploy events  ${rows.count { it.state == "failed" }} failed", HISTORY_STATES, rows, stamp(src, reads))
    }
}
