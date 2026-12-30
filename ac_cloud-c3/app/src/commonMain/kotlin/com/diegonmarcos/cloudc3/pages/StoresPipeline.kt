package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.cloud.sortedByKey
import com.diegonmarcos.cloudc3.pages.TopologyModel.Health as H
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport as PR
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * #2151 Stores, redesigned from zero on the structure of Cloud Store (Releases | Workflow | Drive) as pure functions: the page models of the three top pages.
 *
 *  - WORKFLOW (the pipeline in order): [Commit] feed, the [QueueRow] queue, the [BuildEntry] builds with their filters, the per-service [AppRow] state.
 *  - RELEASES: the full list of [Binary] rows (GHCR images and GitHub Release assets), sortable and filterable.
 *  - DEPLOYMENTS: per host [DriftItem] (every declared service against what is installed or running), the host's history and gate refusals.
 *
 * Every state is one a source read, never a proxy: a field no source gave stays null or blank and the page says why. Sources: GitHub's commits and releases (anonymous),
 * c3-infra-api GET /ship/progress, GET /hosts/:host/installed | history and GET /stores/phone/:host/state (Cloud Store's own report), the GHCR registry.
 */
object StoresPipeline {

    enum class HostKind { VM, PHONE }

    /** [ids] are every name the sources use for this host (Ship job alias, fleet id, catalog host, device id). */
    /** [probed]: c3-infra-api answers /hosts/:id/... for it (#2482: a fleet VM; a laptop in the device list is not one). */
    data class Host(val id: String, val label: String, val kind: HostKind, val ids: Set<String> = setOf(id), val probed: Boolean = kind == HostKind.VM)
    const val NOT_PROBED = "a device, not a fleet VM: c3-infra-api does not probe it"

    /** A declared container: [host] is a host id or "all". */
    data class Decl(val name: String, val image: String, val host: String, val role: String = "")

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.l(k: String): Long? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull
    private fun JsonObject.i(k: String): Int = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull ?: 0
    private fun JsonObject.o(k: String) = this[k] as? JsonObject
    private fun JsonObject.a(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    /** ISO 8601 ("2026-12-16T08:25:12Z") to epoch seconds; null when blank or unreadable. */
    fun isoS(t: String): Long? = if (t.isBlank()) null else runCatching { kotlin.time.Instant.parse(t).epochSeconds }.getOrNull()

    /** "12s ago", "3m ago", "5h ago", "2d ago"; "-" when unknown. */
    fun ago(atS: Long?, nowS: Long): String {
        if (atS == null || atS <= 0) return "-"
        val d = (nowS - atS).coerceAtLeast(0)
        return when {
            d < 60 -> "${d}s ago"
            d < 3600 -> "${d / 60}m ago"
            d < 86400 -> "${d / 3600}h ago"
            else -> "${d / 86400}d ago"
        }
    }

    // ── Workflow > Commits ────────────────────────────────────────────────

    /** The repos whose commits the feed lists: the infra (Ship workflow, hosts) and the containers (services) repos. */
    val COMMIT_REPOS: List<String> = listOf("cloudy-t-infra", "cloudy-u-containers")

    data class Commit(val repo: String, val sha: String, val title: String, val author: String, val atS: Long?, val url: String) {
        val short: String get() = sha.take(7)
    }
    data class FileStat(val name: String, val status: String, val additions: Int, val deletions: Int)
    data class CommitDetail(val sha: String, val files: List<FileStat>, val additions: Int, val deletions: Int)

    /** GitHub GET /repos/:o/:r/commits answer; null when it is not a commit list. */
    fun parseCommits(repo: String, body: String): List<Commit>? = runCatching {
        val arr = json.parseToJsonElement(body) as JsonArray
        arr.mapNotNull { it as? JsonObject }.map { o ->
            val c = o.o("commit")
            Commit(repo, o.s("sha"), c?.s("message").orEmpty().lineSequence().firstOrNull().orEmpty(), c?.o("author")?.s("name").orEmpty().ifBlank { o.o("author")?.s("login").orEmpty() },
                isoS(c?.o("author")?.s("date").orEmpty()), o.s("html_url"))
        }
    }.getOrNull()

    /** GitHub GET /repos/:o/:r/commits/:sha answer: the files with their diff stats. */
    fun parseCommitDetail(body: String): CommitDetail? = runCatching {
        val o = json.parseToJsonElement(body) as JsonObject
        val files = o.a("files").map { FileStat(it.s("filename"), it.s("status"), it.i("additions"), it.i("deletions")) }
        val st = o.o("stats")
        CommitDetail(o.s("sha"), files, st?.i("additions") ?: files.sumOf { it.additions }, st?.i("deletions") ?: files.sumOf { it.deletions })
    }.getOrNull()

    /** Newest first across the repos. */
    fun mergeCommits(lists: List<List<Commit>>): List<Commit> = lists.flatten().sortedByDescending { it.atS ?: 0L }

    fun commitLine(c: Commit, nowS: Long): String = "${c.short}  ${c.title}  -  ${c.author.ifBlank { "unknown author" }}  ${ago(c.atS, nowS)}"

    /** Which Ship build of a commit: the runs the feed knows for that sha (a sha prefix match), so a commit row can say "built in run #n". */
    fun runsOf(c: Commit, feed: ShipProgress.Feed?): List<ShipProgress.Run> = feed?.runs.orEmpty().filter { c.sha.isNotBlank() && it.sha.isNotBlank() && (it.sha.startsWith(c.sha.take(7)) || c.sha.startsWith(it.sha.take(7))) }

    // ── Workflow > Queue ──────────────────────────────────────────────────

    /** A Ship job that is queued or running: [position] counts the queued ones in the order they will be picked up (oldest first); [waitS] is the time it has waited (queued) or waited before it started (running). */
    data class QueueRow(
        val run: ShipProgress.Run, val job: ShipProgress.Job, val position: Int?, val waitS: Long?, val runner: String, val stepsDone: Int, val stepsTotal: Int, val health: H,
    ) { val running: Boolean get() = job.state == "running" }

    const val RUNNER_UNREPORTED = "runner not reported by /ship/progress"

    fun queue(feed: ShipProgress.Feed?, nowS: Long): List<QueueRow> {
        if (feed == null) return emptyList()
        val live = feed.runs.flatMap { r -> r.jobs.filter { it.state == "queued" || it.state == "running" }.map { r to it } }
        val queued = live.filter { it.second.state == "queued" }.sortedBy { it.second.createdAt ?: Long.MAX_VALUE }
        val running = live.filter { it.second.state == "running" }.sortedBy { it.second.startedAt ?: Long.MAX_VALUE }
        fun row(r: ShipProgress.Run, j: ShipProgress.Job, pos: Int?): QueueRow {
            val wait = if (j.state == "queued") j.createdAt?.let { (nowS - it).coerceAtLeast(0) } else j.queuedS
            return QueueRow(r, j, pos, wait, j.runner.ifBlank { RUNNER_UNREPORTED }, j.steps.count { it.state != "running" && it.state != "queued" }, j.steps.size, if (j.state == "queued") H.WARN else H.OK)
        }
        return running.map { (r, j) -> row(r, j, null) } + queued.mapIndexed { n, (r, j) -> row(r, j, n + 1) }
    }

    fun queueLine(q: QueueRow): String =
        (if (q.position != null) "#${q.position} in the queue  " else "running  ") + "run #${q.run.number}  ${q.job.name}  waited ${ShipProgress.duration(q.waitS)}" +
            (if (q.stepsTotal > 0) "  step ${q.stepsDone}/${q.stepsTotal}" else "") + if (q.job.stepNow.isNotBlank()) "  ${q.job.stepNow}" else ""

    // ── Workflow > Builds ─────────────────────────────────────────────────

    data class BuildEntry(val row: ShipProgress.BuildRow, val atS: Long?, val event: String)

    /** The filter ids of the Builds page: status (all / queued / building / success / error), workflow (the run's event), window (all / 24h / 7d). */
    val BUILD_STATUS = listOf("all" to "All", "queued" to "Queued", "building" to "Building", "success" to "Success", "error" to "Error")
    val BUILD_WINDOW = listOf("all" to "Any date", "24h" to "24 h", "7d" to "7 days")

    fun buildEntries(feed: ShipProgress.Feed): List<BuildEntry> = ShipProgress.buildRows(feed).filter { !it.service.startsWith("~") && !Regex("^\\d+ more").containsMatchIn(it.service) }.map { r ->
        BuildEntry(r, r.startedAt ?: r.lastSuccess?.at?.takeIf { it > 0 }, feed.runs.firstOrNull { it.number == r.runNumber }?.event.orEmpty())
    }

    fun statusOf(s: ShipProgress.BuildState): String = when (s) {
        ShipProgress.BuildState.QUEUED, ShipProgress.BuildState.WAITING -> "queued"
        ShipProgress.BuildState.BUILDING -> "building"
        ShipProgress.BuildState.PUSHED -> "success"
        ShipProgress.BuildState.FAILED -> "error"
        ShipProgress.BuildState.SKIPPED, ShipProgress.BuildState.NOT_SEEN -> "other"
    }

    /** Filter and order: newest first; a window keeps the entries whose time is inside it (an entry with no time is outside any window). */
    fun filterBuilds(all: List<BuildEntry>, status: String, service: String, workflow: String, window: String, nowS: Long): List<BuildEntry> {
        val span = when (window) { "24h" -> 86_400L; "7d" -> 604_800L; else -> null }
        return all.filter { e ->
            (status == "all" || statusOf(e.row.state) == status) &&
                (service.isBlank() || e.row.service.contains(service.trim(), ignoreCase = true)) &&
                (workflow == "all" || e.event == workflow) &&
                (span == null || (e.atS != null && nowS - e.atS <= span))
        }.sortedByDescending { it.atS ?: 0L }
    }

    /** The distinct workflow events of the runs ("push", "workflow_dispatch", ...), for the workflow filter. */
    fun workflows(all: List<BuildEntry>): List<String> = all.map { it.event }.filter { it.isNotBlank() }.distinct().sorted()

    // ── Workflow > Apps ───────────────────────────────────────────────────

    data class AppRow(val name: String, val kind: String, val state: String, val health: H, val lastResult: String, val lastSuccessAt: Long?, val runNumber: Long, val detail: String)

    /** Per service: building / queued / last result and the last successful build date, from the Ship build rows. */
    fun serviceRows(feed: ShipProgress.Feed?): List<AppRow> = feed?.let { f ->
        buildEntries(f).map { e ->
            val r = e.row
            val last = r.lastSuccess?.at?.takeIf { it > 0 } ?: if (r.state == ShipProgress.BuildState.PUSHED) r.startedAt else null
            val result = when (r.state) {
                ShipProgress.BuildState.PUSHED -> "pushed by run #${r.runNumber}"
                ShipProgress.BuildState.FAILED -> "failed in run #${r.runNumber}" + if (r.failedStep.isNotBlank()) " (${r.failedStep})" else ""
                ShipProgress.BuildState.SKIPPED -> "skipped in run #${r.runNumber}"
                ShipProgress.BuildState.NOT_SEEN -> r.lastSuccess?.let { "last success run #${it.runNumber}" } ?: "no build in the recent runs"
                else -> "run #${r.runNumber} in progress"
            }
            AppRow(r.service, "service", r.state.label, r.health, result, last, r.runNumber, ShipProgress.timesLine(r))
        }
    }.orEmpty()

    /** Per APK app Cloud Store reports (across phones): downloading / installing / current / behind, with the newest install time. */
    fun apkRows(phones: Map<String, PR.Report>): List<AppRow> =
        phones.values.flatMap { r -> r.apps }.groupBy { it.id }.sortedByKey().map { (id, apps) ->
            val state = when {
                apps.any { it.install.state == "installing" || it.install.state == "handed_off" } -> "installing"
                apps.any { it.download.state == "downloading" } -> "downloading"
                apps.any { it.install.state == "failed" || it.download.state == "failed" } -> "failed"
                apps.all { it.verify.state == "ok" } -> "current"
                apps.any { it.verify.state == "mismatch" } -> "behind"
                else -> "not verified"
            }
            val h = when (state) { "failed" -> H.BAD; "installing", "downloading", "behind" -> H.WARN; "current" -> H.OK; else -> H.UNKNOWN }
            val built = apps.firstOrNull { it.builtVersionName != null }
            AppRow(id, "apk", state, h, "built ${built?.builtVersionName ?: built?.builtVersionCode?.toString() ?: "unknown"}", apps.mapNotNull { it.install.at }.maxOrNull(), 0,
                "${apps.size} phone(s) report it: " + apps.joinToString(", ") { it.installedVersionName ?: "not installed" })
        }

    // ── Releases > Binaries ───────────────────────────────────────────────

    /** One binary: a GHCR image or a GitHub Release asset. A figure no source gave is null / blank and the page prints "-". */
    data class Binary(
        val kind: String, val name: String, val tag: String, val digest: String, val sizeBytes: Long?, val runNumber: Long, val runUrl: String, val atS: Long?,
        val sha: String, val hosts: List<String>, val source: String, val url: String,
    )

    val BINARY_KINDS = listOf("all" to "All", "image" to "Images", "asset" to "Assets")
    val BINARY_SORTS = listOf("newest" to "Newest", "name" to "Name", "size" to "Size")

    fun filterBinaries(all: List<Binary>, kind: String, query: String, sort: String, host: String = ""): List<Binary> =
        all.filter { b ->
            (kind == "all" || b.kind == kind) &&
                (query.isBlank() || listOf(b.name, b.tag, b.digest, b.source, b.sha).any { it.contains(query.trim(), ignoreCase = true) }) &&
                (host.isBlank() || host in b.hosts)
        }.let { rows ->
            when (sort) {
                "name" -> rows.sortedBy { it.name.lowercase() }
                "size" -> rows.sortedByDescending { it.sizeBytes ?: -1L }
                else -> rows.sortedByDescending { it.atS ?: 0L }
            }
        }

    /** "ghcr.io/diegonmarcos/svc:latest" to "diegonmarcos/svc" (no registry host, no tag, no digest). */
    fun imageRepo(image: String): String {
        val noDigest = image.substringBefore('@')
        val colon = noDigest.indexOf(':', noDigest.lastIndexOf('/') + 1)
        return (if (colon >= 0) noDigest.substring(0, colon) else noDigest).removePrefix("ghcr.io/")
    }

    /** The image binaries of the fleet: one per declared image, with the newest digest any host's registry check saw, the last successful build of its service and the hosts running it. */
    fun imageBinaries(decls: List<Decl>, feed: ShipProgress.Feed?, installed: Map<String, StoresHostApi.Installed>): List<Binary> {
        val items = installed.values.flatMap { inst -> inst.items.map { inst.host to it } }
        return decls.filter { it.image.isNotBlank() }.groupBy { imageRepo(it.image) }.map { (repo, ds) ->
            val d = ds.first()
            val mine = items.filter { (_, i) -> imageRepo(i.image) == repo }
            val lb = feed?.lastBuilds?.get(d.name)
            val digest = mine.map { it.second.latestDigest }.firstOrNull { it.isNotBlank() }.orEmpty()
            Binary("image", repo, TopologyModel.imageTag(d.image), digest, mine.mapNotNull { it.second.imageBytes }.maxOrNull(), lb?.runNumber ?: 0, feed?.runs?.firstOrNull { it.number == lb?.runNumber }?.url.orEmpty(), lb?.at?.takeIf { it > 0 },
                lb?.sha.orEmpty(), mine.filter { (_, i) -> i.state == "running" }.map { it.first }.distinct().sorted(), "ghcr.io/$repo", "https://github.com/users/diegonmarcos/packages/container/package/${repo.substringAfterLast('/')}")
        }.sortedBy { it.name }
    }

    data class AssetIn(val repo: String, val tag: String, val name: String, val size: Long, val updatedS: Long?, val digest: String, val url: String)

    /** GitHub GET /repos/:o/:r/releases answer as asset rows (every asset of every release); null when it is not a release list. */
    fun parseAssets(repo: String, body: String): List<AssetIn>? = runCatching {
        (json.parseToJsonElement(body) as JsonArray).mapNotNull { it as? JsonObject }.flatMap { rel ->
            val tag = rel.s("tag_name")
            rel.a("assets").map { a -> AssetIn(repo, tag, a.s("name"), a.l("size") ?: 0L, isoS(a.s("updated_at")) ?: isoS(rel.s("published_at")), a.s("digest"), a.s("browser_download_url").ifBlank { rel.s("html_url") }) }
        }
    }.getOrNull()

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /** The phones that report an app whose id or package matches the asset's file stem ("Cloud-C3.apk" = "cloud-c3"). */
    fun phonesRunning(asset: String, phones: Map<String, PR.Report>): List<String> {
        if (!asset.endsWith(".apk", ignoreCase = true)) return emptyList()
        val stem = norm(asset.removeSuffix(".apk").removeSuffix(".APK"))
        return phones.filter { (_, r) -> r.apps.any { a -> a.installedVersionCode != null && (norm(a.id) == stem || norm(a.name) == stem || norm(a.pkg.substringAfterLast('.')) == stem) } }.keys.sorted()
    }

    fun assetBinaries(assets: List<AssetIn>, phones: Map<String, PR.Report>): List<Binary> =
        assets.map { a -> Binary("asset", a.name, a.tag, a.digest, a.size, 0, "", a.updatedS, "", phonesRunning(a.name, phones), "github.com/diegonmarcos/${a.repo}", a.url) }

    // ── Deployments: per-host drift ───────────────────────────────────────

    enum class Drift(val label: String, val health: H) {
        UP_TO_DATE("up to date", H.OK), OUTDATED("OUTDATED", H.WARN), MISSING("missing", H.BAD), EXTRA("extra", H.WARN), FAILED("failed", H.BAD), NOT_RUNNING("not running", H.WARN), UNKNOWN("not read", H.UNKNOWN)
    }

    val DRIFT_FILTERS = listOf("all" to "All", "OUTDATED" to "Outdated", "MISSING" to "Missing", "EXTRA" to "Extra", "FAILED" to "Failed", "UP_TO_DATE" to "Up to date")

    data class DriftItem(
        val host: String, val name: String, val service: String, val kind: String, val status: Drift, val running: String, val latest: String,
        val behindCommits: Long?, val behindBuilds: Int?, val detail: String, val pkg: String = "",
    ) {
        /** "OUTDATED by 3 commits, 2 builds" / "up to date". */
        fun line(): String = status.label + if (status == Drift.OUTDATED) buildString {
            val parts = listOfNotNull(behindCommits?.takeIf { it > 0 }?.let { "$it commit(s)" }, behindBuilds?.takeIf { it > 0 }?.let { "$it build(s)" })
            if (parts.isNotEmpty()) append(" by ").append(parts.joinToString(", "))
        } else ""
    }

    fun targets(d: Decl, host: Host): Boolean = if (d.host == "all") host.kind == HostKind.VM else d.host in host.ids

    /** Successful builds of [service] newer than the host's last deploy run (runs the feed knows): how many builds the host is behind. Null when no deploy of the host is known. */
    fun buildsBehind(feed: ShipProgress.Feed?, host: Host, service: String): Int? {
        val f = feed ?: return null
        val last = f.vms.entries.firstOrNull { it.key in host.ids }?.value?.lastDeploy?.runNumber ?: return null
        return f.runs.count { r -> r.number > last && r.jobs.any { j -> j.kind == "build" && j.log?.services?.any { s -> s.name == service && s.phase == "pushed" } == true } }
    }

    private fun failedInFeed(feed: ShipProgress.Feed?, host: Host, service: String): Boolean {
        val svc = feed?.runs.orEmpty().firstNotNullOfOrNull { r -> r.jobs.firstOrNull { it.kind == "deploy" && it.vm in host.ids && it.log?.services?.any { s -> s.name == service } == true } }
            ?.log?.services?.firstOrNull { it.name == service }
        return svc?.phase == "failed"
    }

    /** One VM's drift: every declared service against what the host says it runs (GET /hosts/:host/installed); a host that was not read lists the declared services as not read. */
    fun vmDrift(host: Host, inst: StoresHostApi.Installed?, decls: List<Decl>, feed: ShipProgress.Feed?, store: Map<String, StoresHostApi.StoreItem> = emptyMap()): List<DriftItem> {
        val behind = feed?.vms?.entries?.firstOrNull { it.key in host.ids }?.value?.behindMain
        if (inst == null || !inst.read) {
            val why = inst?.error?.takeIf { it.isNotBlank() } ?: "host not read"
            return decls.filter { targets(it, host) }.map { DriftItem(host.id, it.name, it.name, "container", Drift.UNKNOWN, "", TopologyModel.imageTag(it.image), behind, null, why) }.sortedBy { it.name }
        }
        return inst.items.map { i ->
            val svc = i.service.ifBlank { i.name }
            val tag = TopologyModel.imageTag(i.image)
            val bb = buildsBehind(feed, host, svc)
            val cmp = i.runningDigest.isNotBlank() && i.latestDigest.isNotBlank()
            val unhealthy = i.status.contains("unhealthy", ignoreCase = true) || i.status.startsWith("Restarting", ignoreCase = true)
            val (st, why) = when {
                !i.declared -> Drift.EXTRA to "running, not declared for this host"
                i.state.contains("not present") -> Drift.MISSING to "declared, no such container on the host"
                i.state == "not read" -> Drift.UNKNOWN to "host not read"
                i.state != "running" -> (if (Regex("exited|dead|restarting|removing", RegexOption.IGNORE_CASE).containsMatchIn(i.state + " " + i.status)) Drift.FAILED else Drift.NOT_RUNNING) to "state ${i.state} ${i.status}".trim()
                unhealthy -> Drift.FAILED to i.status
                failedInFeed(feed, host, svc) -> Drift.FAILED to "the newest deploy of this service on the host failed"
                cmp && i.runningDigest != i.latestDigest -> Drift.OUTDATED to "running ${i.runningDigest.take(19)}, registry ${i.latestDigest.take(19)}"
                cmp -> Drift.UP_TO_DATE to "running the registry's digest"
                store[svc]?.state == "behind" || store[i.name]?.state == "behind" -> Drift.OUTDATED to "c3-store reports it behind the registry"
                behind != null && behind > 0 -> Drift.OUTDATED to "digest not read; the host deployed ${behind} commit(s) before main"
                behind == 0L -> Drift.UP_TO_DATE to "digest not read; the host deployed main"
                else -> Drift.UNKNOWN to "no digest and no deployed-sha comparison"
            }
            DriftItem(host.id, i.name, svc, "container", st, tag, if (cmp) i.latestDigest.take(19) else "", behind.takeIf { st == Drift.OUTDATED }, bb.takeIf { st == Drift.OUTDATED }, why + (i.note.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") + (store[svc] ?: store[i.name])?.let { c -> "; c3-store: ${c.state.ifBlank { "?" }}${if (c.reason.isNotBlank()) " (${c.reason})" else ""}${if (c.download.isNotBlank()) ", download ${c.download}" else ""}" }.orEmpty())
        }.sortedWith(compareBy({ driftRank(it.status) }, { it.name }))
    }

    /** One phone's drift, from Cloud Store's own report: verify ok = up to date, mismatch = outdated (installed against built), no installed version = missing, a failed download or install = failed. */
    fun phoneDrift(host: Host, report: PR.Report?): List<DriftItem> {
        if (report == null) return emptyList()
        return report.apps.map { a ->
            val failed = a.download.state == "failed" || a.install.state == "failed"
            val st = when {
                failed -> Drift.FAILED
                a.installedVersionCode == null -> Drift.MISSING
                a.verify.state == "ok" -> Drift.UP_TO_DATE
                a.verify.state == "mismatch" -> Drift.OUTDATED
                else -> Drift.UNKNOWN
            }
            val inst = a.installedVersionCode
            val built = a.builtVersionCode
            val behindBy = if (st == Drift.OUTDATED && inst != null && built != null) (built - inst).takeIf { it > 0 } else null
            DriftItem(host.id, a.id, a.id, "apk", st, a.installedVersionName ?: a.installedVersionCode?.toString().orEmpty(), a.builtVersionName ?: a.builtVersionCode?.toString().orEmpty(), null, behindBy?.toInt(),
                (if (report.stale) "report stale; " else "") + PR.verifyText(a.verify) + if (failed) "; " + PR.installText(a.install) else "", a.pkg)
        }.sortedWith(compareBy({ driftRank(it.status) }, { it.name }))
    }

    private fun driftRank(s: Drift) = when (s) { Drift.FAILED -> 0; Drift.MISSING -> 1; Drift.OUTDATED -> 2; Drift.EXTRA -> 3; Drift.NOT_RUNNING -> 4; Drift.UNKNOWN -> 5; Drift.UP_TO_DATE -> 6 }

    fun filterDrift(items: List<DriftItem>, filter: String, query: String): List<DriftItem> =
        items.filter { (filter == "all" || it.status.name == filter) && (query.isBlank() || it.name.contains(query.trim(), ignoreCase = true)) }

    data class DriftCounts(val upToDate: Int, val outdated: Int, val missing: Int, val extra: Int, val failed: Int, val other: Int) {
        fun line(): String = "$outdated outdated, $missing missing, $extra extra, $failed failed, $upToDate up to date" + if (other > 0) ", $other not read / not running" else ""
    }
    fun counts(items: List<DriftItem>) = DriftCounts(items.count { it.status == Drift.UP_TO_DATE }, items.count { it.status == Drift.OUTDATED }, items.count { it.status == Drift.MISSING },
        items.count { it.status == Drift.EXTRA }, items.count { it.status == Drift.FAILED }, items.count { it.status == Drift.NOT_RUNNING || it.status == Drift.UNKNOWN })

    fun hostHealth(items: List<DriftItem>, read: Boolean): H = when {
        !read -> H.UNKNOWN
        items.any { it.status == Drift.FAILED || it.status == Drift.MISSING } -> H.BAD
        items.any { it.status == Drift.OUTDATED || it.status == Drift.EXTRA || it.status == Drift.NOT_RUNNING } -> H.WARN
        else -> H.OK
    }

    // ── hosts ─────────────────────────────────────────────────────────────

    /** The declared VMs, every Android device as a phone host, and every phone that reports under an id the topology does not declare. */
    fun hosts(vms: List<Pair<String, String>>, devices: List<Triple<String, String, Boolean>>, reporting: Set<String>): List<Host> {
        val v = vms.map { (id, alias) -> val a = alias.ifBlank { id }; Host(a, a, HostKind.VM, setOf(a, id)) }
        val d = devices.map { (id, label, android) -> Host(id, label.ifBlank { id }, if (android) HostKind.PHONE else HostKind.VM, setOf(id), probed = false) }
        val declared = (v + d).distinctBy { it.id }
        return declared + reporting.filter { r -> declared.none { r in it.ids } }.sorted().map { Host(it, it, HostKind.PHONE) }
    }

    // ── old -> new ────────────────────────────────────────────────────────

    /** Where every page of the previous Stores layouts lives now (page id to the new group and page); the old ids are also ui.aliases.pages (#2168). */
    val OLD_TO_NEW: Map<String, String> = linkedMapOf(
        "stores_factory" to "Deployments > Deployments", "stores_registry" to "Releases > Releases", "stores_matrix" to "Deployments > Deployments", "stores_artifact" to "Workflows > Containers",
        "stores_host" to "Deployments > Deployments", "stores_host_catalog" to "Deployments > Deployments", "stores_host_installed" to "Deployments > Deployments", "stores_host_history" to "Deployments > Deployments",
        "stores_workflow" to "Workflows > Workflows", "stores_workflow_commits" to "Workflows > Commits", "stores_workflow_queue" to "Workflows > Queues", "stores_workflow_apps" to "Workflows > Containers",
        "stores_releases_binaries" to "Releases > Releases", "stores_installs" to "Deployments > Deployments", "stores_home" to "Workflows > Workflows", "stores_deployments_drift" to "Deployments > Deployments",
        "stores_deploys" to "Deployments > History", "stores_gh_releases" to "Releases > Releases", "stores_ghcr" to "Releases > Images", "stores_dagu" to "Workflows > Workflows", "stores_agents" to "Workflows > Workflows",
    )
}
