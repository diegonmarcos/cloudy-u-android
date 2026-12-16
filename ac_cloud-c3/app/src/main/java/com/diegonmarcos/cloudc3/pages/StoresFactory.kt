package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.pages.TopologyModel.Health as H
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport as PR

/**
 * #2149 Stores as a FACTORY FLOOR, as pure functions. One model for both host kinds: an artifact (a container image, an APK) is BUILT once, lands in the
 * REGISTRY (GHCR image, GitHub Release APK), and from there fans out into one rollout per target host through FETCH, DOWNLOAD, INSTALL and VERIFY.
 *
 * Every state is one a source read, never a proxy:
 *  - Build and Registry come from the Ship run's build jobs ([ShipProgress.buildRows]); queued time and build time stay two figures.
 *  - VM hosts have no pull agent: CI's deploy job triggers the pull, so Fetch is "deploy triggered" (the deploy job's start), never a separate fake step.
 *    Download = the service's image pull, Install = recreate then healthy, Verify = healthy and the host's deployed sha against main.
 *  - Phone hosts: Cloud Store's own check for new builds is the real Fetch, its download and PackageInstaller session are Download and Install, and Verify is
 *    installed versionCode == built. Cloud Store REPORTS that state to the c3 API (#2149 P4, libs:updater PhoneStoreReport, the one model both apps use) and
 *    [phoneRollout] draws it; a phone that never reported says [PHONE_NOT_REPORTED] instead of a guess.
 *  - A deploy the disk-headroom or consent gate stopped is REFUSED with the gate's own reason.
 */
object StoresFactory {

    enum class Stage(val id: String, val label: String) {
        BUILD("build", "Build"), REGISTRY("registry", "Registry"), FETCH("fetch", "Fetch"), DOWNLOAD("download", "Download"), INSTALL("install", "Install"), VERIFY("verify", "Verify")
    }

    enum class HostKind { VM, PHONE }

    /** [ids] are every name the sources use for this host (Ship job alias, fleet id, catalog host, device id). */
    data class Host(val id: String, val label: String, val kind: HostKind, val ids: Set<String> = setOf(id))

    const val PHONE_NOT_REPORTED = "not reported: Cloud Store has not posted its install state for this phone to the c3 API (it reports over the mesh, or the public route with the fleet bearer)"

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

    /** A phone's rollout of [appId] from what Cloud Store reported: Fetch = its update check, Download with progress and size, Install with the installer result, Verify = installed versionCode == built. A report older than its heartbeat allows says so on every cell. */
    fun phoneRollout(host: Host, report: PR.Report?, appId: String): Rollout {
        if (report == null) return phoneRollout(host)
        val app = report.apps.firstOrNull { it.id == appId }
            ?: return phoneRollout(host).let { r -> r.copy(cells = r.cells.map { it.copy(detail = "not reported: Cloud Store's report from ${host.label} does not list $appId") }) }
        val stale = if (report.stale) "stale (${report.ageS?.let { ShipProgress.duration(it) } ?: "old"}): " else ""
        val warn = if (report.stale) H.WARN else H.OK
        val fetch = when (app.fetch.state) {
            "ok" -> Cell(Stage.FETCH, St.DONE, app.fetch.at, stale + PR.fetchText(app.fetch), warn)
            "error" -> Cell(Stage.FETCH, St.FAILED, app.fetch.at, PR.fetchText(app.fetch), H.BAD)
            "checking" -> Cell(Stage.FETCH, St.ACTIVE, app.fetch.at, PR.fetchText(app.fetch), H.WARN)
            else -> Cell(Stage.FETCH, St.UNREPORTED, null, PR.fetchText(app.fetch), H.UNKNOWN)
        }
        val current = app.verify.state == "ok"
        val download = when (app.download.state) {
            "downloading" -> Cell(Stage.DOWNLOAD, St.ACTIVE, app.download.at, PR.downloadText(app.download), H.WARN)
            "cached" -> Cell(Stage.DOWNLOAD, St.DONE, app.download.at, stale + PR.downloadText(app.download), warn)
            "failed" -> Cell(Stage.DOWNLOAD, St.FAILED, app.download.at, PR.downloadText(app.download), H.BAD)
            "queued", "waiting" -> Cell(Stage.DOWNLOAD, St.PENDING, app.download.at, PR.downloadText(app.download), H.NONE)
            else -> if (current) Cell(Stage.DOWNLOAD, St.DONE, null, "nothing to download: the phone runs the built version", warn)
                    else Cell(Stage.DOWNLOAD, St.PENDING, null, PR.downloadText(app.download), H.NONE)
        }
        val install = when (app.install.state) {
            "installing" -> Cell(Stage.INSTALL, St.ACTIVE, app.install.at, PR.installText(app.install), H.WARN)
            "handed_off" -> Cell(Stage.INSTALL, St.ACTIVE, app.install.at, PR.installText(app.install), H.WARN)
            "installed" -> Cell(Stage.INSTALL, St.DONE, app.install.at, stale + PR.installText(app.install), warn)
            "failed" -> Cell(Stage.INSTALL, St.FAILED, app.install.at, PR.installText(app.install), H.BAD)
            "ready" -> Cell(Stage.INSTALL, St.PENDING, null, PR.installText(app.install), H.NONE)
            else -> if (current) Cell(Stage.INSTALL, St.DONE, null, "installed: the phone runs the built version", warn) else Cell(Stage.INSTALL, St.PENDING, null, PR.installText(app.install), H.NONE)
        }
        val blocked = download.st == St.FAILED || install.st == St.FAILED
        val verify = when (app.verify.state) {
            "ok" -> Cell(Stage.VERIFY, St.DONE, app.verify.at, stale + PR.verifyText(app.verify), warn)
            "mismatch" -> Cell(Stage.VERIFY, if (blocked) St.FAILED else St.PENDING, null, PR.verifyText(app.verify), if (blocked) H.BAD else H.WARN)
            else -> Cell(Stage.VERIFY, St.UNREPORTED, null, PR.verifyText(app.verify), H.UNKNOWN)
        }
        return Rollout(host, listOf(fetch, download, install, verify), 0, "", null, emptyList())
    }

    /**
     * One artifact card per app Cloud Store reports (an APK is built once, lands in the GitHub Release, and fans out to every phone that reports it). Build is the
     * cloudy-u-android release workflow, not part of /ship/progress, so it says so; Registry is the Release APK as Cloud Store sees it (versionCode, sha, size).
     */
    fun apkArtifacts(phones: Map<String, PR.Report>, hosts: List<Host>): List<Artifact> {
        val ids = phones.values.flatMap { r -> r.apps.map { it.id } }.distinct().sorted()
        return ids.map { id ->
            val seen = phones.values.flatMap { r -> r.apps.filter { it.id == id } }
            val built = seen.firstOrNull { it.builtVersionCode != null } ?: seen.first()
            val registry = if (built.builtVersionCode != null || built.builtSha12 != null) Cell(Stage.REGISTRY, St.DONE, null,
                "GitHub Release APK" + (built.builtVersionCode?.let { " versionCode $it" } ?: "") + (built.builtSha12?.let { " ($it)" } ?: "") + (built.builtSizeBytes?.let { " ${PR.human(it)}" } ?: ""), H.OK)
            else Cell(Stage.REGISTRY, St.NONE, null, "the built versionCode is not known to Cloud Store until the APK is downloaded", H.UNKNOWN)
            val build = Cell(Stage.BUILD, St.NONE, null, "built by the cloudy-u-android release workflow (not part of /ship/progress)", H.NONE)
            val rollouts = phones.entries.sortedBy { it.key }.mapNotNull { (hostId, rep) ->
                val h = hosts.firstOrNull { hostId in it.ids } ?: return@mapNotNull null
                if (rep.apps.none { it.id == id }) null else phoneRollout(h, rep, id)
            }
            Artifact(id, "apk", "", build, registry, null, rollouts, "", emptyList())
        }
    }

    /** One artifact card per built service of the Ship runs (build once), each with one rollout per declared target host and per host a deploy job reached. */
    fun floor(feed: ShipProgress.Feed, hosts: List<Host>, decls: List<Decl>, running: Map<String, List<Running>?>, phones: Map<String, PR.Report> = emptyMap()): List<Artifact> =
        ShipProgress.buildRows(feed).filter { !it.service.startsWith("~") && !Regex("^\\d+ more").containsMatchIn(it.service) }.map { b ->
            val declared = decls.filter { it.name == b.service }.flatMap { targetHosts(it, hosts) }
            val reached = feed.runs.flatMap { it.jobs }.filter { it.kind == "deploy" && it.log?.services?.any { s -> s.name == b.service } == true }.mapNotNull { hostOf(it.vm, hosts) }
            val targets = (declared + reached).distinctBy { it.id }
            Artifact(b.service, "container", decls.firstOrNull { it.name == b.service }?.image.orEmpty(), buildCell(b), registryCell(b), b,
                targets.map { h -> if (h.kind == HostKind.PHONE) phoneRollout(h) else vmRollout(b.service, h, feed, h.ids.firstNotNullOfOrNull { running[it] }) },
                b.failedStep, b.errorLines)
        } + apkArtifacts(phones, hosts)

    // ── the fleet matrix ──────────────────────────────────────────────────

    enum class Colour(val label: String) { GREEN("latest build"), AMBER("behind"), RED("failed"), GREY("not declared"), UNREAD("not read") }

    data class MatrixCell(val service: String, val host: Host, val colour: Colour, val version: String, val why: String)

    /** Rows = services, columns = hosts; green latest build, amber behind, red failed, grey not declared (UNREAD while the host answered nothing). */
    fun matrix(hosts: List<Host>, decls: List<Decl>, floor: List<Artifact>, running: Map<String, List<Running>?>, feed: ShipProgress.Feed?, phones: Map<String, PR.Report> = emptyMap()): List<MatrixCell> {
        val services = decls.filter { it.role != "repo" }.map { it.name }.distinct().sorted()
        val byName = decls.groupBy { it.name }
        return services.flatMap { svc -> matrixRow(svc, hosts, byName, floor, running, feed) } + apkMatrix(hosts, floor, phones)
    }

    /** #2149 P4 the rows of the apps Cloud Store reports: green = the phone runs the built version, amber = behind or moving, red = a failed stage, dim = no report; a VM does not run an APK (grey). */
    fun apkMatrix(hosts: List<Host>, floor: List<Artifact>, phones: Map<String, PR.Report>): List<MatrixCell> =
        floor.filter { it.kind == "apk" }.flatMap { a ->
            hosts.map { h ->
                val rep = phones.entries.firstOrNull { it.key in h.ids }?.value
                val app = rep?.apps?.firstOrNull { it.id == a.name }
                val roll = a.rollouts.firstOrNull { it.host.id == h.id }
                when {
                    h.kind != HostKind.PHONE -> MatrixCell(a.name, h, Colour.GREY, "", "an APK is not deployed to ${h.label}")
                    rep == null -> MatrixCell(a.name, h, Colour.UNREAD, "", PHONE_NOT_REPORTED)
                    app == null || roll == null -> MatrixCell(a.name, h, Colour.GREY, "", "Cloud Store on ${h.label} does not list ${a.name}")
                    roll.failed -> MatrixCell(a.name, h, Colour.RED, app.installedVersionName.orEmpty(), roll.cells.first { it.st == St.FAILED || it.st == St.REFUSED }.detail)
                    app.verify.state == "ok" -> MatrixCell(a.name, h, if (rep.stale) Colour.AMBER else Colour.GREEN, app.installedVersionName ?: app.installedVersionCode?.toString().orEmpty(), PR.verifyText(app.verify))
                    app.verify.state == "mismatch" || roll.active -> MatrixCell(a.name, h, Colour.AMBER, app.installedVersionName ?: app.installedVersionCode?.toString().orEmpty(), PR.verifyText(app.verify))
                    else -> MatrixCell(a.name, h, Colour.UNREAD, app.installedVersionName.orEmpty(), PR.verifyText(app.verify))
                }
            }
        }

    private fun matrixRow(svc: String, hosts: List<Host>, byName: Map<String, List<Decl>>, floor: List<Artifact>, running: Map<String, List<Running>?>, feed: ShipProgress.Feed?): List<MatrixCell> {
        return run {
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

    fun hostBar(hosts: List<Host>, cells: List<MatrixCell>, feed: ShipProgress.Feed?, running: Map<String, List<Running>?>, phones: Map<String, PR.Report> = emptyMap()): List<HostStatus> = hosts.map { h ->
        val mine = cells.filter { it.host.id == h.id }
        val rep = if (h.kind == HostKind.PHONE) phones.entries.firstOrNull { it.key in h.ids }?.value else null
        val behind = mine.count { it.colour == Colour.AMBER }
        val failing = mine.count { it.colour == Colour.RED }
        val info = feed?.vms?.entries?.firstOrNull { it.key in h.ids }?.value
        val gate = info?.gate ?: feed?.runs.orEmpty().flatMap { it.jobs }.firstOrNull { j -> j.kind == "deploy" && j.vm in h.ids && j.log?.diskGate != null }?.log?.diskGate
        val read = h.ids.any { running[it] != null }
        val health = when {
            rep != null -> when { failing > 0 -> H.BAD; rep.stale || behind > 0 -> H.WARN; else -> H.OK }
            h.kind == HostKind.PHONE -> H.UNKNOWN
            failing > 0 -> H.BAD
            gate != null && !gate.ok -> H.BAD
            behind > 0 -> H.WARN
            read -> H.OK
            else -> H.UNKNOWN
        }
        HostStatus(h, health, gate?.freeGb, behind, failing, when {
            rep != null -> "Cloud Store reported ${rep.ageS?.let { ShipProgress.duration(it) + " ago" } ?: "just now"}${if (rep.stale) " (stale)" else ""}: ${rep.apps.size} apps"
            h.kind == HostKind.PHONE -> PHONE_NOT_REPORTED
            !read -> "host not read"
            else -> ""
        })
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
