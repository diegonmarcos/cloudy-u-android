package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.pages.TopologyModel.Health as H

/**
 * #2149 Stores as a FACTORY FLOOR, as pure functions. One model for both host kinds: an artifact (a container image, an APK) is BUILT once, lands in the
 * REGISTRY (GHCR image, GitHub Release APK), and from there fans out into one rollout per target host through FETCH, DOWNLOAD, INSTALL and VERIFY.
 *
 * Every state is one a source read, never a proxy:
 *  - Build and Registry come from the Ship run's build jobs ([ShipProgress.buildRows]); queued time and build time stay two figures.
 *  - VM hosts have no pull agent: CI's deploy job triggers the pull, so Fetch is "deploy triggered" (the deploy job's start), never a separate fake step.
 *    Download = the service's image pull, Install = recreate then healthy, Verify = healthy and the host's deployed sha against main.
 *  - Phone hosts: Cloud Store's own check for new builds is the real Fetch, its download and PackageInstaller session are Download and Install. C3 has no
 *    cross-app source for that session state yet, so a phone's cells say [PHONE_NOT_REPORTED] instead of a guess.
 *  - A deploy the disk-headroom or consent gate stopped is REFUSED with the gate's own reason.
 */
object StoresFactory {

    enum class Stage(val id: String, val label: String) {
        BUILD("build", "Build"), REGISTRY("registry", "Registry"), FETCH("fetch", "Fetch"), DOWNLOAD("download", "Download"), INSTALL("install", "Install"), VERIFY("verify", "Verify")
    }

    enum class HostKind { VM, PHONE }

    /** [ids] are every name the sources use for this host (Ship job alias, fleet id, catalog host, device id). */
    data class Host(val id: String, val label: String, val kind: HostKind, val ids: Set<String> = setOf(id))

    const val PHONE_NOT_REPORTED = "not reported: Cloud Store keeps its install-session state on the phone and Cloud C3 has no cross-app source for it yet"

    /** The column heading of a stage for a host kind (the same six stages, honest names per kind). */
    fun stageLabel(stage: Stage, kind: HostKind): String = when (kind) {
        HostKind.VM -> when (stage) { Stage.FETCH -> "Deploy triggered"; Stage.DOWNLOAD -> "Pull"; Stage.INSTALL -> "Recreate > healthy"; else -> stage.label }
        HostKind.PHONE -> when (stage) { Stage.FETCH -> "Fetch (Cloud Store check)"; Stage.DOWNLOAD -> "Download"; Stage.INSTALL -> "Install (Cloud Store)"; else -> stage.label }
    }

    enum class St(val label: String) { DONE("done"), ACTIVE("active"), PENDING("pending"), FAILED("failed"), REFUSED("refused"), NONE("not in the recent runs"), UNREPORTED("not reported") }

    /** One stage of one artifact (or of one artifact on one host). [at] is epoch seconds. */
    data class Cell(val stage: Stage, val st: St, val at: Long?, val detail: String, val health: H)

    data class Rollout(val host: Host, val cells: List<Cell>, val runNumber: Long, val runUrl: String, val refusal: ShipProgress.Refusal?, val failedLines: List<String>) {
        val health: H get() = cells.map { it.health }.filter { it != H.NONE }.minOrNull() ?: H.NONE
        fun cell(s: Stage) = cells.first { it.stage == s }
        val verified: Boolean get() = cell(Stage.VERIFY).st == St.DONE
        val failed: Boolean get() = cells.any { it.st == St.FAILED || it.st == St.REFUSED }
        val settled: Boolean get() = cells.all { it.st == St.DONE }
        /** Something of this rollout is still moving or waiting (a cell that was never seen is not in progress). */
        val active: Boolean get() = cells.any { it.st == St.ACTIVE || it.st == St.PENDING }
    }

    data class Artifact(
        val name: String, val kind: String, val image: String, val build: Cell, val registry: Cell, val buildRow: ShipProgress.BuildRow?,
        val rollouts: List<Rollout>, val failedStep: String, val errorLines: List<String>,
    ) {
        val health: H get() = (listOf(build.health, registry.health) + rollouts.map { it.health }).filter { it != H.NONE }.minOrNull() ?: H.NONE
        /** One line: "built, published, oci-apps installed, oci-mail downloading". */
        fun line(): String {
            val parts = mutableListOf("build ${build.st.label}", "registry ${registry.st.label}")
            for (r in rollouts) {
                val last = r.cells.lastOrNull { it.st == St.DONE || it.st == St.ACTIVE || it.st == St.FAILED || it.st == St.REFUSED }
                parts += r.host.label + " " + (if (last == null) "waiting" else last.stage.id + " " + last.st.label)
            }
            return parts.joinToString(", ")
        }
    }

    /** A declared container: [host] is a host id or "all". */
    data class Decl(val name: String, val image: String, val host: String, val role: String = "")

    /** What a host's `docker ps` said: null = not read, else the running containers (name to image tag, status text). */
    data class Running(val name: String, val tag: String, val status: String)

    fun targetHosts(d: Decl, hosts: List<Host>): List<Host> =
        if (d.host == "all") hosts.filter { it.kind == HostKind.VM } else hosts.filter { d.host in it.ids }

    private fun hostOf(vm: String, hosts: List<Host>): Host? = hosts.firstOrNull { vm in it.ids }

    // ── the floor ─────────────────────────────────────────────────────────

    private fun buildCell(b: ShipProgress.BuildRow): Cell {
        val st = when (b.state) {
            ShipProgress.BuildState.PUSHED -> St.DONE
            ShipProgress.BuildState.FAILED -> St.FAILED
            ShipProgress.BuildState.BUILDING -> St.ACTIVE
            ShipProgress.BuildState.QUEUED, ShipProgress.BuildState.WAITING -> St.PENDING
            ShipProgress.BuildState.SKIPPED -> St.PENDING
            ShipProgress.BuildState.NOT_SEEN -> St.DONE
        }
        val detail = ShipProgress.timesLine(b) + if (b.state == ShipProgress.BuildState.FAILED && b.failedStep.isNotBlank()) "  failed in ${b.failedStep}" else ""
        return Cell(Stage.BUILD, st, b.startedAt ?: b.lastSuccess?.at, detail, b.health)
    }

    private fun registryCell(b: ShipProgress.BuildRow): Cell = when (b.state) {
        ShipProgress.BuildState.PUSHED -> Cell(Stage.REGISTRY, St.DONE, b.startedAt?.let { it + (b.buildS ?: 0L) }, "pushed by run #${b.runNumber} (${ShipProgress.short(b.sha)})", H.OK)
        ShipProgress.BuildState.NOT_SEEN -> Cell(Stage.REGISTRY, St.DONE, b.lastSuccess?.at, ShipProgress.lastSuccessLine(b.lastSuccess), H.OK)
        ShipProgress.BuildState.FAILED -> Cell(Stage.REGISTRY, St.PENDING, null, "nothing new published: the build failed", H.NONE)
        else -> Cell(Stage.REGISTRY, St.PENDING, null, "waiting for the build", H.NONE)
    }

    private val NO_DEPLOY = "no deploy of this service to this host in the recent runs"

    /** The rollout of [name] to a VM host: the newest run whose deploy job for that host logged the service. */
    fun vmRollout(name: String, host: Host, feed: ShipProgress.Feed, running: List<Running>?): Rollout {
        var run: ShipProgress.Run? = null; var job: ShipProgress.Job? = null; var svc: ShipProgress.Svc? = null
        outer@ for (r in feed.runs) for (j in r.jobs) {
            if (j.kind != "deploy" || j.vm !in host.ids) continue
            val s = j.log?.services?.firstOrNull { it.name == name }
            if (s != null) { run = r; job = j; svc = s; break@outer }
        }
        val info = feed.vms.entries.firstOrNull { it.key in host.ids }?.value
        val refusal = job?.log?.refusals?.firstOrNull { it.vm.isBlank() || it.vm in host.ids }
        if (job == null || svc == null) {
            // a deploy the gate refused logs no service lines: the refusal still belongs to every service that was due on the host in the newest run
            val newest = feed.runs.firstOrNull { r -> host.ids.any { it in r.vms } }
            val refJob = newest?.jobs?.firstOrNull { it.kind == "deploy" && it.vm in host.ids && it.log?.refusals?.isNotEmpty() == true }
            if (newest != null && refJob != null && refusal == null) {
                val ref = refJob.log!!.refusals.first()
                return Rollout(host, listOf(
                    Cell(Stage.FETCH, St.DONE, refJob.startedAt, "deploy job ${refJob.name} started ${ShipProgress.dateTime(refJob.startedAt)}", H.OK),
                    Cell(Stage.DOWNLOAD, St.REFUSED, null, "REFUSED (${ref.kind}): ${ref.reason}", H.BAD),
                    Cell(Stage.INSTALL, St.PENDING, null, "nothing was touched", H.NONE),
                    Cell(Stage.VERIFY, St.PENDING, null, "waits for the install", H.NONE)), newest.number, newest.url, ref, emptyList())
            }
            // no deploy in the recent runs: what the host runs is the only fact, and Verify says so
            val live = running?.firstOrNull { it.name == name }
            val none = Cell(Stage.FETCH, St.NONE, null, NO_DEPLOY, H.UNKNOWN)
            val verify = when {
                running == null -> Cell(Stage.VERIFY, St.NONE, null, "host not read", H.UNKNOWN)
                live == null -> Cell(Stage.VERIFY, St.FAILED, null, "declared, not running", H.BAD)
                else -> Cell(Stage.VERIFY, St.DONE, null, "running ${live.tag} (${live.status})", if (live.status.contains("unhealthy")) H.BAD else H.OK)
            }
            return Rollout(host, listOf(none, none.copy(stage = Stage.DOWNLOAD), none.copy(stage = Stage.INSTALL), verify), 0, "", refusal, emptyList())
        }
        val fetch = Cell(Stage.FETCH, if (job.startedAt != null) St.DONE else St.PENDING, job.startedAt ?: job.createdAt,
            "deploy job ${job.name}: queued ${ShipProgress.duration(job.queuedS)}" + (if (job.startedAt != null) ", started ${ShipProgress.dateTime(job.startedAt)}" else ", waiting for a runner"), if (job.startedAt != null) H.OK else H.WARN)
        val phase = svc.phase
        val pulled = svc.recreateAt != null || phase == "healthy" || phase == "recreating"
        val download = when {
            phase == "refused" || refusal != null && phase != "healthy" && phase != "pulling" && phase != "recreating" ->
                Cell(Stage.DOWNLOAD, St.REFUSED, null, "REFUSED (${refusal?.kind ?: "gate"}): ${refusal?.reason ?: svc.reason}", H.BAD)
            phase == "failed" && !pulled -> Cell(Stage.DOWNLOAD, St.FAILED, svc.pullAt, "failed before the pull finished" + svc.reason.let { if (it.isBlank()) "" else ": $it" }, H.BAD)
            pulled -> Cell(Stage.DOWNLOAD, St.DONE, svc.pullAt, "image pulled" + (svc.pullAt?.let { " ${ShipProgress.dateTime(it)}" } ?: ""), H.OK)
            phase == "pulling" -> Cell(Stage.DOWNLOAD, St.ACTIVE, svc.pullAt ?: svc.startedAt, "pulling", H.WARN)
            else -> Cell(Stage.DOWNLOAD, St.PENDING, null, "waiting", H.NONE)
        }
        val install = when {
            phase == "healthy" -> Cell(Stage.INSTALL, St.DONE, svc.healthyAt, "recreated${svc.recreateAt?.let { " ${ShipProgress.dateTime(it)}" } ?: ""}, healthy ${ShipProgress.dateTime(svc.healthyAt)}  (${ShipProgress.duration(svc.runS)})", H.OK)
            phase == "failed" && pulled -> Cell(Stage.INSTALL, St.FAILED, svc.endedAt, "failed" + svc.reason.let { if (it.isBlank()) "" else ": $it" }, H.BAD)
            phase == "recreating" -> Cell(Stage.INSTALL, St.ACTIVE, svc.recreateAt, "recreating", H.WARN)
            else -> Cell(Stage.INSTALL, St.PENDING, null, "waiting", H.NONE)
        }
        val behind = info?.behindMain
        val verify = when {
            phase != "healthy" -> Cell(Stage.VERIFY, St.PENDING, null, "waits for healthy", H.NONE)
            behind == null -> Cell(Stage.VERIFY, St.DONE, svc.healthyAt, "healthy; deployed sha against main: comparison unavailable", H.WARN)
            behind == 0L -> Cell(Stage.VERIFY, St.DONE, svc.healthyAt, "healthy, deployed ${ShipProgress.short(info?.deployedSha.orEmpty())} = main", H.OK)
            else -> Cell(Stage.VERIFY, St.DONE, svc.healthyAt, "healthy, but main is $behind commit(s) ahead of ${ShipProgress.short(info?.deployedSha.orEmpty())}", H.WARN)
        }
        val r = run!!
        return Rollout(host, listOf(fetch, download, install, verify), r.number, r.url, refusal, svc.errorLines)
    }

    /** A phone's rollout: every post-Registry cell is "not reported" until Cloud Store's session state has a source ([PHONE_NOT_REPORTED]). */
    fun phoneRollout(host: Host): Rollout = Rollout(host,
        listOf(Stage.FETCH, Stage.DOWNLOAD, Stage.INSTALL, Stage.VERIFY).map { Cell(it, St.UNREPORTED, null, PHONE_NOT_REPORTED, H.UNKNOWN) }, 0, "", null, emptyList())

    /** One artifact card per built service of the Ship runs (build once), each with one rollout per declared target host and per host a deploy job reached. */
    fun floor(feed: ShipProgress.Feed, hosts: List<Host>, decls: List<Decl>, running: Map<String, List<Running>?>): List<Artifact> =
        ShipProgress.buildRows(feed).filter { !it.service.startsWith("~") && !Regex("^\\d+ more").containsMatchIn(it.service) }.map { b ->
            val declared = decls.filter { it.name == b.service }.flatMap { targetHosts(it, hosts) }
            val reached = feed.runs.flatMap { it.jobs }.filter { it.kind == "deploy" && it.log?.services?.any { s -> s.name == b.service } == true }.mapNotNull { hostOf(it.vm, hosts) }
            val targets = (declared + reached).distinctBy { it.id }
            Artifact(b.service, "container", decls.firstOrNull { it.name == b.service }?.image.orEmpty(), buildCell(b), registryCell(b), b,
                targets.map { h -> if (h.kind == HostKind.PHONE) phoneRollout(h) else vmRollout(b.service, h, feed, h.ids.firstNotNullOfOrNull { running[it] }) },
                b.failedStep, b.errorLines)
        }

    // ── the fleet matrix ──────────────────────────────────────────────────

    enum class Colour(val label: String) { GREEN("latest build"), AMBER("behind"), RED("failed"), GREY("not declared"), UNREAD("not read") }

    data class MatrixCell(val service: String, val host: Host, val colour: Colour, val version: String, val why: String)

    /** Rows = services, columns = hosts; green latest build, amber behind, red failed, grey not declared (UNREAD while the host answered nothing). */
    fun matrix(hosts: List<Host>, decls: List<Decl>, floor: List<Artifact>, running: Map<String, List<Running>?>, feed: ShipProgress.Feed?): List<MatrixCell> {
        val services = decls.filter { it.role != "repo" }.map { it.name }.distinct().sorted()
        val byName = decls.groupBy { it.name }
        return services.flatMap { svc ->
            hosts.map { h ->
                val declared = byName[svc].orEmpty().any { d -> h in targetHosts(d, hosts) }
                val live = h.ids.firstNotNullOfOrNull { id -> running[id] }
                val box = live?.firstOrNull { it.name == svc }
                val roll = floor.firstOrNull { it.name == svc }?.rollouts?.firstOrNull { it.host.id == h.id }
                val behind = feed?.vms?.entries?.firstOrNull { it.key in h.ids }?.value?.behindMain
                when {
                    !declared -> MatrixCell(svc, h, Colour.GREY, "", "not declared for ${h.label}")
                    roll != null && roll.failed -> MatrixCell(svc, h, Colour.RED, box?.tag.orEmpty(), roll.cells.first { it.st == St.FAILED || it.st == St.REFUSED }.detail)
                    h.kind == HostKind.PHONE -> MatrixCell(svc, h, Colour.UNREAD, "", PHONE_NOT_REPORTED)
                    live == null -> MatrixCell(svc, h, Colour.UNREAD, "", "host not read")
                    box == null -> MatrixCell(svc, h, Colour.RED, "", "declared, not running")
                    box.status.contains("unhealthy") || box.status.startsWith("Restarting") -> MatrixCell(svc, h, Colour.RED, box.tag, box.status)
                    roll != null && roll.active -> MatrixCell(svc, h, Colour.AMBER, box.tag, "rollout in progress")
                    behind != null && behind > 0 -> MatrixCell(svc, h, Colour.AMBER, box.tag, "main is $behind commit(s) ahead of what this host deployed")
                    behind == null && roll == null -> MatrixCell(svc, h, Colour.UNREAD, box.tag, "deployed sha against main: comparison unavailable")
                    else -> MatrixCell(svc, h, Colour.GREEN, box.tag, "running ${box.tag}, ${box.status}")
                }
            }
        }
    }

    // ── the host bar ──────────────────────────────────────────────────────

    data class HostStatus(val host: Host, val health: H, val freeGb: Long?, val behind: Int, val failing: Int, val note: String) {
        fun badge(): String = "$behind behind / $failing failing"
    }

    fun hostBar(hosts: List<Host>, cells: List<MatrixCell>, feed: ShipProgress.Feed?, running: Map<String, List<Running>?>): List<HostStatus> = hosts.map { h ->
        val mine = cells.filter { it.host.id == h.id }
        val behind = mine.count { it.colour == Colour.AMBER }
        val failing = mine.count { it.colour == Colour.RED }
        val info = feed?.vms?.entries?.firstOrNull { it.key in h.ids }?.value
        val gate = info?.gate ?: feed?.runs.orEmpty().flatMap { it.jobs }.firstOrNull { j -> j.kind == "deploy" && j.vm in h.ids && j.log?.diskGate != null }?.log?.diskGate
        val read = h.ids.any { running[it] != null }
        val health = when {
            h.kind == HostKind.PHONE -> H.UNKNOWN
            failing > 0 -> H.BAD
            gate != null && !gate.ok -> H.BAD
            behind > 0 -> H.WARN
            read -> H.OK
            else -> H.UNKNOWN
        }
        HostStatus(h, health, gate?.freeGb, behind, failing, if (h.kind == HostKind.PHONE) PHONE_NOT_REPORTED else if (!read) "host not read" else "")
    }

    // ── mapping of every old Stores page ──────────────────────────────────

    /** Where each page of the previous Stores lives in the factory structure; the pages themselves stay reachable under their own ids. */
    val PAGE_MAP: Map<String, String> = linkedMapOf(
        "stores_builds" to "Floor: Build and Registry columns; By artifact: its build",
        "stores_installs" to "Floor: Fetch, Download, Install, Verify columns per host; By host: Installed",
        "stores_home" to "Floor header: the declared pipeline stages and lanes",
        "stores_workflows" to "By artifact: its workflow runs; Floor header",
        "stores_deploys" to "By artifact: its deploys; By host: History",
        "stores_gh_releases" to "Registry: GitHub Release APKs",
        "stores_ghcr" to "Registry: GHCR images",
        "stores_dagu" to "By host: items that run on the host (Dagu)",
        "stores_agents" to "By host: items that run on the host (Agents)",
    )
}
