package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.pages.TopologyModel.Health as H
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * #2137 Stores > Builds and Installs, as pure functions: what c3-infra-api GET /ship/progress answered in, the rows the two pages draw out.
 * The server reads the Ship workflow (cloudy-t-infra ship.yml: jobs `Build -> <vm>` and `Deploy -> <vm>` and their logs) and does the arithmetic from
 * GitHub's own timestamps; this file only parses and arranges, so every state shown is one the server read, never a proxy:
 *  - queued time is a job's started - created (the runner wait) plus a service's wait for one of the parallel slots; build time is the service's own
 *    header-to-OK span in the log; they are never summed into one figure (the definition Cloud Store's About card uses, appstore GhActions).
 *  - a deploy the disk-headroom gate or the consent gate stopped is the state REFUSED with the gate's reason, not failed and not pending.
 */
object ShipProgress {

    // ── the answer ────────────────────────────────────────────────────────

    data class Step(val n: Int, val name: String, val state: String, val startedAt: Long?, val completedAt: Long?)
    data class Svc(
        val name: String, val dir: String, val verb: String, val phase: String, val startedAt: Long?, val endedAt: Long?, val runS: Long?, val slotWaitS: Long?,
        val pullAt: Long?, val recreateAt: Long?, val healthyAt: Long?, val reason: String, val errorLines: List<String>,
    )
    data class Refusal(val kind: String, val reason: String, val vm: String, val freeGb: Long?, val minGb: Long?)
    data class DiskGate(val vm: String, val freeGb: Long, val minGb: Long, val ok: Boolean, val pruned: Boolean, val at: Long?, val runId: Long?)
    data class Log(val total: Int, val parallel: Int, val services: List<Svc>, val pending: Int, val refusals: List<Refusal>, val diskGate: DiskGate?)
    data class Job(
        val id: Long, val kind: String, val vm: String, val name: String, val state: String, val url: String, val createdAt: Long?, val startedAt: Long?,
        val completedAt: Long?, val queuedS: Long?, val runS: Long?, val steps: List<Step>, val stepNow: String, val log: Log?,
        /** the runner that took the job (GitHub's runner_name), blank until the server reports it */ val runner: String = "",
    )
    data class Run(
        val id: Long, val number: Long, val title: String, val status: String, val conclusion: String, val event: String, val sha: String, val url: String,
        val createdAt: String, val startedAt: String, val updatedAt: String, val vms: Map<String, String>, val jobs: List<Job>,
    )
    data class LastDeploy(val vm: String, val runId: Long, val runNumber: Long, val sha: String, val at: Long)
    data class Vm(val vm: String, val lastDeploy: LastDeploy?, val deployedSha: String, val mainSha: String, val behindMain: Long?, val gate: DiskGate?, val diskPercent: String)
    data class LastBuild(val service: String, val vm: String, val runId: Long, val runNumber: Long, val sha: String, val at: Long, val runS: Long?, val queuedS: Long?, val slotWaitS: Long?)
    data class Feed(val repo: String, val fetchedAt: Long, val mainSha: String, val runs: List<Run>, val vms: Map<String, Vm>, val lastBuilds: Map<String, LastBuild>)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun JsonElement?.obj() = this as? JsonObject
    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.lng(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull
    private fun JsonObject.arr(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    private fun JsonObject.strs(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    private fun gate(o: JsonObject?): DiskGate? = o?.let { DiskGate(it.str("vm"), it.lng("freeGb") ?: return null, it.lng("minGb") ?: 0, it.str("ok") == "true", it.str("pruned") == "true", it.lng("at"), it.lng("runId")) }

    private fun log(o: JsonObject?): Log? = o?.let { l ->
        val b = l["banner"].obj()
        Log(
            b?.lng("total")?.toInt() ?: 0, b?.lng("parallel")?.toInt() ?: 0,
            l.arr("services").map { s ->
                val st = s["stages"].obj()
                Svc(s.str("name"), s.str("dir"), s.str("verb"), s.str("phase"), s.lng("startedAt"), s.lng("endedAt"), s.lng("runS"), s.lng("slotWaitS"),
                    st?.lng("pull"), st?.lng("recreate"), st?.lng("healthy"), s.str("reason"), s.strs("errorLines"))
            },
            l.lng("pending")?.toInt() ?: 0,
            l.arr("refusals").map { Refusal(it.str("kind"), it.str("reason"), it.str("vm"), it.lng("freeGb"), it.lng("minGb")) },
            gate(l["diskGate"].obj()),
        )
    }

    /** Null when [body] is not a /ship/progress answer; the caller says why. */
    fun parse(body: String): Feed? {
        val o = runCatching { json.parseToJsonElement(body).obj() }.getOrNull() ?: return null
        if (o["runs"] !is JsonArray) return null
        val runs = o.arr("runs").map { r ->
            Run(r.lng("id") ?: 0, r.lng("number") ?: 0, r.str("title"), r.str("status"), r.str("conclusion"), r.str("event"), r.str("sha"), r.str("url"),
                r.str("createdAt"), r.str("startedAt"), r.str("updatedAt"),
                r["vms"].obj()?.entries?.associate { it.key to ((it.value as? JsonPrimitive)?.contentOrNull.orEmpty()) }.orEmpty(),
                r.arr("jobs").map { j ->
                    Job(j.lng("id") ?: 0, j.str("kind"), j.str("vm"), j.str("name"), j.str("state"), j.str("url"), j.lng("createdAt"), j.lng("startedAt"), j.lng("completedAt"),
                        j.lng("queuedS"), j.lng("runS"),
                        j.arr("steps").map { s -> Step(s.lng("n")?.toInt() ?: 0, s.str("name"), s.str("state"), s.lng("startedAt"), s.lng("completedAt")) },
                        j.str("stepNow"), log(j["log"].obj()), j.str("runner"))
                })
        }
        val vms = o["vms"].obj()?.entries?.mapNotNull { (k, v) ->
            val x = v.obj() ?: return@mapNotNull null
            val d = x["lastDeploy"].obj()?.let { LastDeploy(it.str("vm"), it.lng("runId") ?: 0, it.lng("runNumber") ?: 0, it.str("sha"), it.lng("at") ?: 0) }
            k to Vm(k, d, x.str("deployedSha"), x.str("mainSha"), x.lng("behindMain"), gate(x["gate"].obj()), x.str("diskPercent"))
        }?.toMap().orEmpty()
        val lb = o["lastBuilds"].obj()?.entries?.mapNotNull { (k, v) ->
            val x = v.obj() ?: return@mapNotNull null
            k to LastBuild(k, x.str("vm"), x.lng("runId") ?: 0, x.lng("runNumber") ?: 0, x.str("sha"), x.lng("at") ?: 0, x.lng("runS"), x.lng("queuedS"), x.lng("slotWaitS"))
        }?.toMap().orEmpty()
        return Feed(o.str("repo"), o.lng("fetchedAt") ?: 0, o.str("mainSha"), runs, vms, lb)
    }

    // ── text ──────────────────────────────────────────────────────────────

    /** "40s", "12m 40s", "1h 02m 05s"; "-" when unknown. Same shape as Cloud Store's duration. */
    fun duration(s: Long?): String = when {
        s == null || s < 0 -> "-"
        s < 60 -> "${s}s"
        s < 3600 -> "${s / 60}m ${(s % 60).toString().padStart(2, '0')}s"
        else -> "${s / 3600}h ${(s % 3600 / 60).toString().padStart(2, '0')}m ${(s % 60).toString().padStart(2, '0')}s"
    }

    fun dateTime(epochS: Long?, tz: java.util.TimeZone = java.util.TimeZone.getDefault()): String =
        if (epochS == null || epochS <= 0) "-" else java.text.SimpleDateFormat("d MMM yyyy HH:mm", java.util.Locale.ENGLISH).also { it.timeZone = tz }.format(java.util.Date(epochS * 1000))

    fun short(sha: String) = sha.take(7)

    // ── builds: one row per service ───────────────────────────────────────

    /** The states of a service's build, in the order a build moves through them; FAILED and SKIPPED end it. */
    enum class BuildState(val label: String) {
        QUEUED("queued"), WAITING("waiting for a slot"), BUILDING("building"), PUSHED("pushed"), FAILED("failed"), SKIPPED("skipped"), NOT_SEEN("not in the recent runs")
    }

    data class BuildRow(
        val service: String, val vm: String, val state: BuildState, val runNumber: Long, val runUrl: String, val sha: String,
        /** runner wait of the job (created to started) */ val queuedS: Long?, /** wait for a parallel slot inside the job */ val slotWaitS: Long?,
        /** this service's own build time */ val buildS: Long?, val lastSuccess: LastBuild?,
        val failedStep: String, val reason: String, val errorLines: List<String>, val health: H, val startedAt: Long?,
    )

    fun buildHealth(s: BuildState): H = when (s) {
        BuildState.FAILED -> H.BAD
        BuildState.QUEUED, BuildState.WAITING, BuildState.BUILDING -> H.WARN
        BuildState.PUSHED -> H.OK
        BuildState.SKIPPED -> H.NONE
        BuildState.NOT_SEEN -> H.UNKNOWN
    }

    /** Build jobs of a run that are not yet reading a log (queued): the page lists them as a job row, their services are not known yet. */
    fun queuedBuildJobs(f: Feed): List<Pair<Run, Job>> =
        f.runs.flatMap { r -> r.jobs.filter { it.kind == "build" && (it.state == "queued" || (it.state == "running" && it.log == null)) }.map { r to it } }

    /** The service rows: the newest run that touched each service gives its state; a service seen only as an older success keeps NOT_SEEN with its last success. */
    fun buildRows(f: Feed): List<BuildRow> {
        val out = LinkedHashMap<String, BuildRow>()
        for (r in f.runs) for (j in r.jobs) {
            if (j.kind != "build") continue
            val l = j.log ?: continue
            // the step the service ran in: the engine step ("Ship via cloud-builder", where every service log lives), else the job's failing step, else the job
            val failedStep = (j.steps.firstOrNull { it.name.startsWith("Ship via") } ?: j.steps.firstOrNull { it.state == "failure" })?.let { "step ${it.n}: ${it.name}" } ?: j.name
            for (s in l.services) {
                if (out.containsKey(s.name)) continue
                val st = when (s.phase) {
                    "pushed" -> BuildState.PUSHED
                    "failed" -> BuildState.FAILED
                    "skipped" -> BuildState.SKIPPED
                    "building" -> BuildState.BUILDING
                    else -> BuildState.BUILDING
                }
                out[s.name] = BuildRow(s.name, j.vm, st, r.number, r.url, r.sha, j.queuedS, s.slotWaitS, s.runS, f.lastBuilds[s.name],
                    if (st == BuildState.FAILED) failedStep else "", s.reason, s.errorLines, buildHealth(st), s.startedAt)
            }
            // the services the banner counted but whose header the log has not reached: they wait for one of the parallel slots
            if (j.state == "running" && l.pending > 0) out.putIfAbsent("~${r.number}/${j.vm}", BuildRow("${l.pending} more service(s)", j.vm, BuildState.WAITING, r.number, r.url, r.sha,
                j.queuedS, null, null, null, "", "waiting for one of ${l.parallel} parallel slots", emptyList(), H.WARN, null))
        }
        for ((name, lb) in f.lastBuilds) if (!out.containsKey(name))
            out[name] = BuildRow(name, lb.vm, BuildState.NOT_SEEN, lb.runNumber, "", lb.sha, lb.queuedS, lb.slotWaitS, lb.runS, lb, "", "", emptyList(), H.UNKNOWN, null)
        return out.values.sortedWith(compareBy<BuildRow>({ rank(it.state) }, { it.service }))
    }

    private fun rank(s: BuildState) = when (s) {
        BuildState.FAILED -> 0; BuildState.BUILDING -> 1; BuildState.WAITING -> 2; BuildState.QUEUED -> 3; BuildState.PUSHED -> 4; BuildState.SKIPPED -> 5; BuildState.NOT_SEEN -> 6
    }

    /** "Build 4m 10s - Queued 31s" and, when a slot wait was measured, " + 12s slot". Queued and build stay two figures. */
    fun timesLine(r: BuildRow): String {
        val q = buildString {
            append("queued ").append(duration(r.queuedS))
            if (r.slotWaitS != null && r.slotWaitS > 0) append(" + ").append(duration(r.slotWaitS)).append(" slot")
        }
        return "$q  -  build ${duration(r.buildS)}"
    }

    fun lastSuccessLine(lb: LastBuild?): String =
        if (lb == null) "no successful build in the recent runs"
        else "last successful build ${dateTime(lb.at)} (run #${lb.runNumber}, build ${duration(lb.runS)}, queued ${duration(lb.queuedS)})"

    data class BuildSummary(val building: Int, val waiting: Int, val queuedJobs: Int, val pushed: Int, val failed: Int, val skipped: Int)

    fun buildSummary(f: Feed): BuildSummary {
        val rows = buildRows(f)
        return BuildSummary(rows.count { it.state == BuildState.BUILDING }, rows.filter { it.state == BuildState.WAITING }.sumOf { r -> Regex("^(\\d+)").find(r.service)?.groupValues?.get(1)?.toInt() ?: 1 },
            queuedBuildJobs(f).count { it.second.state == "queued" }, rows.count { it.state == BuildState.PUSHED }, rows.count { it.state == BuildState.FAILED }, rows.count { it.state == BuildState.SKIPPED })
    }

    // ── installs: one block per VM ────────────────────────────────────────

    enum class VmState(val label: String) {
        QUEUED("queued"), BUILDING("building"), BUILT("built, deploy not started"), DEPLOYING("deploying"), DEPLOYED("deployed"),
        FAILED("failed"), REFUSED("refused"), SKIPPED("skipped"), CANCELLED("cancelled"), IDLE("no Ship run in the recent runs"),
    }

    fun vmState(s: String?): VmState = when (s) {
        "queued" -> VmState.QUEUED; "building" -> VmState.BUILDING; "built" -> VmState.BUILT; "deploying" -> VmState.DEPLOYING; "deployed" -> VmState.DEPLOYED
        "failed" -> VmState.FAILED; "refused" -> VmState.REFUSED; "skipped" -> VmState.SKIPPED; "cancelled" -> VmState.CANCELLED; else -> VmState.IDLE
    }

    fun vmHealth(s: VmState): H = when (s) {
        VmState.DEPLOYED -> H.OK
        VmState.FAILED, VmState.REFUSED -> H.BAD
        VmState.QUEUED, VmState.BUILDING, VmState.BUILT, VmState.DEPLOYING, VmState.CANCELLED -> H.WARN
        VmState.SKIPPED -> H.NONE
        VmState.IDLE -> H.UNKNOWN
    }

    /** The per-service line of a deploy: a stage is "ok" once the log has moved past it, "..." while it is the stage the service is in, "-" before it. */
    fun deployTrail(s: Svc): String {
        val healthy = s.phase == "healthy"
        val rec = healthy || s.recreateAt != null
        fun m(name: String, done: Boolean, active: Boolean) = "$name " + (if (done) "ok" else if (active) "..." else "-")
        return listOf(m("pull", rec, s.phase == "pulling"), m("recreate", healthy, s.phase == "recreating"), m("healthy", healthy, false)).joinToString(" > ")
    }

    fun svcHealth(s: Svc): H = when (s.phase) {
        "healthy", "pushed" -> H.OK
        "failed", "refused" -> H.BAD
        "skipped" -> H.NONE
        else -> H.WARN
    }

    data class VmRow(
        val vm: String, val declared: Boolean, val state: VmState, val health: H, val run: Run?, val deployJob: Job?, val buildJob: Job?, val services: List<Svc>,
        val refusals: List<Refusal>, val deployedSha: String, val mainSha: String, val behindMain: Long?, val lastDeploy: LastDeploy?, val gate: DiskGate?, val diskPercent: String,
        val history: List<Pair<Run, VmState>>, val queuedS: Long?, val runS: Long?, val stepNow: String,
    )

    /** One row per VM: every declared VM (even idle) and every VM a recent Ship run named; its newest run is the headline, the others its history. */
    fun vmRows(f: Feed, declared: List<String>): List<VmRow> {
        val names = (declared + f.runs.flatMap { it.vms.keys } + f.vms.keys).filter { it.isNotBlank() }.distinct().sorted()
        return names.map { vm ->
            val hist = f.runs.filter { vm in it.vms }
            val head = hist.firstOrNull()
            val deploy = head?.jobs?.firstOrNull { it.kind == "deploy" && it.vm == vm }
            val build = head?.jobs?.firstOrNull { it.kind == "build" && it.vm == vm }
            val st = vmState(head?.vms?.get(vm))
            val info = f.vms[vm]
            val refusals = (deploy?.log?.refusals.orEmpty() + head?.jobs.orEmpty().flatMap { it.log?.refusals.orEmpty() }.filter { it.vm == vm || it.vm.isBlank() }).distinct()
            VmRow(vm, vm in declared, st, vmHealth(st), head, deploy, build, deploy?.log?.services.orEmpty(), refusals, info?.deployedSha.orEmpty(), info?.mainSha ?: f.mainSha,
                info?.behindMain, info?.lastDeploy, info?.gate ?: deploy?.log?.diskGate, info?.diskPercent.orEmpty(),
                hist.drop(1).map { it to vmState(it.vms[vm]) }, (deploy ?: build)?.queuedS, (deploy ?: build)?.runS, (deploy ?: build)?.stepNow.orEmpty())
        }.sortedWith(compareBy<VmRow>({ vmRank(it.state) }, { it.vm }))
    }

    private fun vmRank(s: VmState) = when (s) {
        VmState.REFUSED -> 0; VmState.FAILED -> 1; VmState.DEPLOYING -> 2; VmState.BUILDING -> 3; VmState.QUEUED -> 4; VmState.BUILT -> 5; VmState.CANCELLED -> 6
        VmState.DEPLOYED -> 7; VmState.SKIPPED -> 8; VmState.IDLE -> 9
    }

    /** "deployed 3a1b2c3, main d4e5f6a: 3 commits behind" - the comparison GitHub made, or why there is none. */
    fun shaLine(r: VmRow): String = when {
        r.deployedSha.isBlank() -> "no successful deploy in the recent runs"
        r.behindMain == null -> "deployed ${short(r.deployedSha)}, main ${short(r.mainSha)}: comparison unavailable"
        r.behindMain == 0L -> "deployed ${short(r.deployedSha)} = main"
        else -> "deployed ${short(r.deployedSha)}, main ${short(r.mainSha)}: ${r.behindMain} commit(s) behind"
    }

    /** The VM's disk: the gate's last measured free GB (what blocks a deploy) and the poller's used percent. */
    fun diskLine(r: VmRow): String {
        val g = r.gate
        val gate = if (g == null) "gate: no reading in the recent runs" else "free ${g.freeGb} GB at the gate (min ${g.minGb} GB, ${if (g.ok) "passed" else "REFUSED"}${if (g.pruned) ", pruned" else ""})"
        return gate + if (r.diskPercent.isNotBlank()) "  -  used ${r.diskPercent} (poller)" else ""
    }

    // ── notification ──────────────────────────────────────────────────────

    /** What the progress notification says; the Android side only posts it. [ongoing] is true while any Ship job is queued or running. */
    data class Card(val title: String, val text: String, val progress: Int, val max: Int, val ongoing: Boolean, val runNumber: Long)

    fun card(f: Feed): Card? {
        val active = f.runs.filter { r -> r.jobs.any { it.state == "queued" || it.state == "running" } }
        val run = active.firstOrNull() ?: f.runs.firstOrNull() ?: return null
        val jobs = run.jobs.filter { it.kind == "build" || it.kind == "deploy" }
        val isActive = run in active
        val svcs = jobs.flatMap { j -> j.log?.services.orEmpty().map { j to it } }
        val total = jobs.sumOf { it.log?.let { l -> maxOf(l.total, l.services.size) } ?: 0 }
        val done = svcs.count { (_, s) -> s.phase in setOf("pushed", "healthy", "failed", "skipped", "refused") }
        val failed = svcs.count { (_, s) -> s.phase == "failed" }
        val refused = jobs.flatMap { it.log?.refusals.orEmpty() }.firstOrNull { it.kind == "disk-headroom" || it.kind == "consent" }
        val vms = run.vms.entries.joinToString(", ") { "${it.key} ${vmState(it.value).label}" }
        val text = (if (total > 0) "$done/$total services" else if (isActive) "queued" else "no per-service log") + (if (failed > 0) ", $failed failed" else "") + (refused?.let { ", refused: ${it.reason.take(90)}" } ?: "") + (if (vms.isNotBlank()) " | $vms" else "")
        return Card(if (isActive) "Ship #${run.number} in progress" else "Ship #${run.number} ${if (run.conclusion == "success") "finished" else run.conclusion.ifBlank { run.status }}", text, done, total.coerceAtLeast(1), isActive, run.number)
    }
}
