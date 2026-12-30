package com.diegonmarcos.cloudc3.pages

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * #2464 Stores > Deploys > Actions, the pure half: every deploy engine and script of data/deploy_engines.json (derived from the CI
 * taxonomy, the workflow and DAG files and the apps) with its last run, and the run watcher that this page (deploys) and
 * Pipeline > Actions (builds) share, both read from GitHub's run lists and Dagu's.
 */
object DeployActions {
    data class Engine(
        val name: String, val repo: String, val file: String, val group: String, val type: String, val kind: String, val build: Boolean,
        val deploy: Boolean, val trigger: String, val cron: List<String>, val hosts: String, val changes: String, val source: String,
        /** The workflow can be run by hand, with [inputs]: its publish inputs, every one "true" (data/gen_deploy_engines.py). */
        val dispatch: Boolean = false, val inputs: Map<String, String> = emptyMap(),
    )

    /** GET: whether the c3 API can dispatch at all. */
    const val DISPATCH_STATE = "api:/workflows/dispatch"
    /** The repos the c3 API dispatches into (routes/workflows.ts DISPATCH_REPOS). */
    val DISPATCH_REPOS = setOf("cloudy-t-infra", "cloudy-u-containers", "cloudy-u-android")
    private val PUBLISH_INPUTS = setOf("create_release", "push_oras", "publish", "push")

    fun runnable(e: Engine): Boolean = e.dispatch && e.file.endsWith(".yml") && e.repo in DISPATCH_REPOS

    /** The body of POST /workflows/dispatch. A publish input is sent "true" whatever the declaration says: publishing off is never dispatched. */
    fun runBody(e: Engine): String = JsonObject(buildMap<String, kotlinx.serialization.json.JsonElement> {
        put("repo", JsonPrimitive("${StoresBoard.OWNER}/${e.repo}"))
        put("workflow", JsonPrimitive(e.file))
        put("ref", JsonPrimitive("main"))
        val inputs = e.inputs.mapValues { (k, v) -> if (k in PUBLISH_INPUTS) "true" else v }
        if (inputs.isNotEmpty()) put("inputs", JsonObject(inputs.mapValues { JsonPrimitive(it.value) }))
    }).toString()

    /** null = not read yet; false = the API answers 501 to every dispatch. */
    fun dispatchConfigured(body: String?): Boolean? = body?.let { t ->
        (runCatching { Json.parseToJsonElement(t) as? JsonObject }.getOrNull()?.get("dispatchConfigured") as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()
    }

    fun parse(text: String): List<Engine> {
        val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return emptyList()
        return (root["engines"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            Engine(s("name"), s("repo"), s("file"), s("group"), s("type"), s("kind"), s("build") == "true", s("deploy") == "true", s("trigger"),
                (o["cron"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }, s("hosts"), s("changes"), s("source"),
                s("dispatch") == "true", (o["inputs"] as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }.toMap())
        }
    }

    fun repos(engines: List<Engine>): List<String> = engines.filter { it.file.endsWith(".yml") }.map { it.repo }.distinct()

    /** The reads the page needs: each repo's run list and Dagu's. */
    fun sources(engines: List<Engine>): List<String> = repos(engines).map { StoresBoard.ghRuns(it) } + StoresBoard.DAGU

    const val OK = "ok"
    const val FAILED = "failed"
    const val WAITING = "waiting: consent"
    const val RUNNING = "running"
    const val NONE = "no run read"

    data class Row(val engine: Engine, val result: String, val lastRunAt: Long?, val runId: String, val commit: String, val url: String, val nextS: Long?,
        /** #2481 the recent runs of the engine (epoch seconds to tone). */
        val history: List<Pair<Long, StoresBoard.Tone>> = emptyList())

    private fun result(status: String, conclusion: String) = when {
        status == "waiting" -> WAITING
        status != "completed" -> RUNNING
        conclusion == "success" -> OK
        else -> FAILED
    }

    fun tone(result: String): StoresBoard.Tone = when (result) { OK -> StoresBoard.Tone.OK; FAILED -> StoresBoard.Tone.BAD; NONE -> StoresBoard.Tone.NONE; else -> StoresBoard.Tone.WARN }

    /** #2481 the sortable columns of the Actions table: id to label. */
    val SORTS = listOf("name" to "Engine", "type" to "Type", "last" to "Last run", "result" to "Result")

    fun sorted(rows: List<Row>, sort: String, now: Long): List<Row> = if (sort.isEmpty()) rows else DeploySort.byText(rows, sort.startsWith("-")) { r ->
        when (sort.removePrefix("-")) {
            "name" -> r.engine.name
            "type" -> r.engine.type
            // by time: the age in seconds, so ascending puts the latest run first
            "last" -> r.lastRunAt?.let { "${now / 1000 - it} s" }.orEmpty()
            else -> "${DeployConsole.severity(tone(r.result))}"
        }
    }

    /** #2481 the summary strip of the Actions page. */
    fun summary(rows: List<Row>, running: List<Running>, now: Long): List<Pair<String, String>> {
        val nowS = now / 1000
        val last = rows.mapNotNull { it.lastRunAt }.maxOrNull()
        return listOf(
            "State ok" to rows.count { it.result == OK }.toString(), "State failed" to rows.count { it.result == FAILED }.toString(),
            "In progress" to running.count { it.status == "in progress" }.toString(), "Queued" to running.count { it.status == "queued" }.toString(),
            "Last deploy" to (last?.let { "${DeploysModel.age(nowS, it)} ago" } ?: "no run read"),
            "Failed 24 h" to rows.sumOf { r -> r.history.count { it.second == StoresBoard.Tone.BAD && nowS - it.first < DeployConsole.DAY_S } }.toString(),
        )
    }

    /** repo -> its recent runs; a repo that was not read is not in the map. */
    fun runs(engines: List<Engine>, reads: Map<String, StoresBoard.Read>): Map<String, List<StoresBoard.GhRun>> =
        repos(engines).mapNotNull { r -> StoresBoard.parseGhRuns(reads[StoresBoard.ghRuns(r)]?.body)?.let { r to it } }.toMap()

    fun rows(engines: List<Engine>, reads: Map<String, StoresBoard.Read>, now: Long): List<Row> {
        val runs = runs(engines, reads)
        val dagu = StoresBoard.parseDagu(reads[StoresBoard.DAGU]?.body)
        val nowS = now / 1000
        return engines.map { e ->
            val next = e.cron.mapNotNull { nextRun(it, nowS) }.minOrNull()
            if (e.file.startsWith("dagu:")) {
                val dag = dagu?.dags?.firstOrNull { it.file.removeSuffix(".yaml") == e.name || it.name == e.name }
                val res = when (StoresBoard.daguState(dag?.status)) { "success" -> OK; "failed" -> FAILED; "running", "queued" -> RUNNING; else -> NONE }
                Row(e, res, dag?.startedMs?.takeIf { it > 0 }?.div(1000), "", "", "", next)
            } else {
                val run = runs[e.repo]?.filter { it.file == e.file }?.maxByOrNull { it.startS ?: 0L }
                Row(e, run?.let { result(it.status, it.conclusion) } ?: NONE, run?.startS, run?.id?.toString().orEmpty(), run?.sha?.take(7).orEmpty(), run?.url.orEmpty(), next,
                    runs[e.repo]?.filter { it.file == e.file }.orEmpty().mapNotNull { r -> r.startS?.let { it to tone(result(r.status, r.conclusion)) } })
            }
        }
    }

    /** The next time (epoch seconds, UTC) a five-field cron fires; null when it is not one this reads. Looks eight days ahead. */
    fun nextRun(cron: String, nowS: Long): Long? {
        val f = cron.trim().split(Regex("\\s+"))
        if (f.size != 5) return null
        fun field(spec: String, lo: Int, hi: Int): Set<Int>? {
            val out = mutableSetOf<Int>()
            for (part in spec.split(',')) {
                val step = part.substringAfter('/', "1").toIntOrNull()?.takeIf { it > 0 } ?: return null
                val range = part.substringBefore('/')
                val (a, b) = when {
                    range == "*" -> lo to hi
                    '-' in range -> (range.substringBefore('-').toIntOrNull() ?: return null) to (range.substringAfter('-').toIntOrNull() ?: return null)
                    else -> (range.toIntOrNull() ?: return null).let { it to if ('/' in part) hi else it }
                }
                out += (a..b step step)
            }
            return out
        }
        val min = field(f[0], 0, 59) ?: return null
        val hour = field(f[1], 0, 23) ?: return null
        val dom = field(f[2], 1, 31) ?: return null
        val month = field(f[3], 1, 12) ?: return null
        val dow = (field(f[4], 0, 7) ?: return null).map { it % 7 }.toSet()
        var t = (nowS / 60 + 1) * 60
        repeat(8 * 24 * 60) {
            val days = t / 86_400
            val (m, d) = monthDay(days)
            val weekDay = ((days + 4) % 7).toInt()
            val dayOk = if (f[2] != "*" && f[4] != "*") d in dom || weekDay in dow else d in dom && weekDay in dow
            if ((t / 60 % 60).toInt() in min && (t / 3600 % 24).toInt() in hour && m in month && dayOk) return t
            t += 60
        }
        return null
    }

    /** (month, day of month) of a day count since 1970-01-01 (Howard Hinnant's civil-from-days). */
    private fun monthDay(days: Long): Pair<Int, Int> {
        val z = days + 719_468
        val doe = z - (z / 146_097) * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        return (if (mp < 10) mp + 3 else mp - 9).toInt() to (doy - (153 * mp + 2) / 5 + 1).toInt()
    }

    // ── the watcher ──────────────────────────────────────────────────────────

    enum class Watch { DEPLOYS, BUILDS }

    data class Running(
        val title: String, val repo: String, val kind: String, val host: String, val status: String, val queue: Int, val ageS: Long?,
        val runId: Long, val commit: String, val url: String,
    )

    /** The runs in progress, queued or waiting of the watched engines, queued ones numbered oldest first. */
    fun watch(engines: List<Engine>, reads: Map<String, StoresBoard.Read>, now: Long, what: Watch): List<Running> {
        val watched = engines.filter { it.file.endsWith(".yml") && if (what == Watch.BUILDS) it.build else it.deploy }.associateBy { it.repo to it.file }
        val nowS = now / 1000
        val open = runs(engines, reads).flatMap { (repo, rs) -> rs.filter { it.status != "completed" && it.status.isNotBlank() }.mapNotNull { r -> watched[repo to r.file]?.let { it to r } } }
            .sortedBy { it.second.startS ?: 0L }
        var queued = 0
        return open.map { (e, r) ->
            val status = when (r.status) { "in_progress" -> "in progress"; "waiting" -> "waiting consent"; else -> "queued" }
            Running(
                r.title.ifBlank { r.name }.let { "${e.name} \u00B7 $it" }, e.repo, if (what == Watch.BUILDS) "build" else e.kind, e.hosts,
                status, if (status == "queued") ++queued else 0, r.startS?.let { (nowS - it).coerceAtLeast(0) }, r.id, r.sha.take(7), r.url,
            )
        }
    }

    fun age(s: Long?): String = when {
        s == null -> "-"
        s >= 3600 -> "${s / 3600}h ${s % 3600 / 60}m"
        else -> "${s / 60}m ${(s % 60).toString().padStart(2, '0')}s"
    }

    // ── filters and export ───────────────────────────────────────────────────

    fun filter(rows: List<Row>, type: String, result: String, query: String): List<Row> = rows.filter { r ->
        (type.isEmpty() || r.engine.type == type) && (result.isEmpty() || r.result == result) &&
            (query.isBlank() || listOf(r.engine.name, r.engine.group, r.engine.trigger, r.engine.hosts, r.engine.changes, r.engine.source, r.runId).joinToString(" ").contains(query, ignoreCase = true))
    }

    data class Filter(val repo: String = "", val kind: String = "", val host: String = "", val status: String = "")

    fun filter(runs: List<Running>, f: Filter) = runs.filter {
        (f.repo.isEmpty() || it.repo == f.repo) && (f.kind.isEmpty() || it.kind == f.kind) && (f.host.isEmpty() || it.host == f.host) && (f.status.isEmpty() || it.status == f.status)
    }

    val COLUMNS = listOf("Engine / script", "Type", "Trigger", "Target hosts", "What it changes", "Last run", "Result", "Run id", "Commit", "Next run", "Source")

    fun cells(r: Row, now: Long): List<String> = listOf(
        r.engine.name, r.engine.type, r.engine.trigger.ifBlank { DeploysModel.na2("trigger not read") } + r.engine.cron.joinToString("") { " ($it)" }, r.engine.hosts.ifBlank { DeploysModel.na2("no host declared") },
        r.engine.changes.ifBlank { DeploysModel.na2("not described") }, r.lastRunAt?.let { "${DeploysModel.age(now / 1000, it)} ago" } ?: DeploysModel.na2("no run in the lists read"),
        r.result, r.runId.ifBlank { DeploysModel.na2("no run id") }, r.commit.ifBlank { DeploysModel.na2("no commit") },
        r.nextS?.let { StoresBoard.dateTime(it) } ?: DeploysModel.na2("not scheduled"), r.engine.source,
    )

    /** The engine rows, then the running runs under the same columns. */
    fun grid(rows: List<Row>, running: List<Running>, now: Long): List<List<String>> = listOf(COLUMNS) + rows.map { cells(it, now) } +
        running.map { listOf(it.title, "gha run", it.status, it.host, it.kind, age(it.ageS), if (it.queue > 0) "queue #${it.queue}" else it.status, it.runId.toString(), it.commit, "-", it.url) }

    fun export(id: String, name: String, grid: List<List<String>>): DeploysExport {
        val g = grid
        return when (id) {
            "csv" -> DeploysExport("$name.csv", "text/csv", RoutesExport.csv(g))
            "json" -> DeploysExport("$name.json", "application/json", JsonArray(g.drop(1).map { r -> JsonObject(g.first().zip(r).associate { (k, v) -> k to JsonPrimitive(v) }) }).toString())
            else -> DeploysExport("$name.md", "text/markdown", RoutesExport.markdown(g))
        }
    }
}
