package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.cloudc3.pages.DeploysModel.Cell
import com.diegonmarcos.cloudc3.pages.DeploysModel.Col
import com.diegonmarcos.cloudc3.pages.DeploysModel.Item
import com.diegonmarcos.cloudc3.pages.StoresBoard.Fact
import com.diegonmarcos.cloudc3.pages.StoresBoard.Line
import com.diegonmarcos.cloudc3.pages.StoresBoard.Section
import com.diegonmarcos.cloudc3.pages.StoresBoard.Tone
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport as PR
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * #2481 Stores > Deploys > Bin-Apk and Bin-Deb: what was published as a binary, read at run time from the GitHub Releases, the release's
 * `.source` sidecar (the commit), the repo's run list (the Ship run), GHCR and the phones' Cloud Store reports. Nothing is shipped in the
 * APK; a value no source gave reads "n/a: <why>".
 */
object DeployBins {
    enum class Kind(val id: String, val title: String, val ext: String, val repos: List<String>) {
        APK("apk", "Bin-Apk", "apk", listOf("cloudy-u-android")),
        DEB("deb", "Bin-Deb", "deb", listOf("cloudy-u-desktop", "cloudy-u-linux", "cloudy-u-containers", "cloudy-t-infra")),
    }

    const val RELEASED = "released"

    fun columns(kind: Kind): List<Col> = listOf(Col("version", "Version", 100), Col("arch", if (kind == Kind.APK) "ABIs" else "Arch", 110)) +
        (if (kind == Kind.APK) listOf(Col("commit", "Commit", 70), Col("sha256", "SHA-256", 110)) else listOf(Col("commit", "Commit", 70), Col("tag", "Release tag", 160))) +
        listOf(Col("asset", "Release asset", 200)) +
        (if (kind == Kind.APK) listOf(Col("ghcr", "GHCR tag", 190), Col("run", "Ship run", 90), Col("installed", "Installed", 130), Col("drift", "Published vs installed", 170))
        else listOf(Col("run", "Build run", 90), Col("installed", "Installed", 130), Col("drift", "Published vs installed", 170), Col("repo", "Repo", 130))) +
        listOf(Col("size", "Size", 70), Col(RELEASED, "Released", 120))

    fun chips(kind: Kind): List<Pair<String, String>> = listOf("" to "All") +
        (if (kind == Kind.APK) listOf("installed" to "Installed", "drift" to "Behind") else emptyList()) + listOf("nocommit" to "No commit", "failed_run" to "Failed run")

    /** The last build's asset of one (repo, name, arch), and the release it is in. */
    data class Pick(val repo: String, val name: String, val version: String, val arch: String, val rel: StoresBoard.Rel, val asset: StoresBoard.RelAsset)

    private val DEB = Regex("^(.+?)_([^_]+)_([^_]+)\\.deb$")

    fun picks(kind: Kind, reads: Map<String, StoresBoard.Read>): List<Pick> = kind.repos.flatMap { repo ->
        StoresBoard.parseReleases(repo, reads[StoresBoard.releasesAll(repo)]?.body).orEmpty().flatMap { r ->
            r.assets.filter { StoresBoard.artifactKind(it.name) == kind.ext }.map { a ->
                val deb = if (kind == Kind.DEB) DEB.find(a.name) else null
                Pick(repo, deb?.groupValues?.get(1) ?: StoresBoard.artifactName(a.name), deb?.groupValues?.get(2).orEmpty(),
                    deb?.groupValues?.get(3) ?: StoresBoard.artifactArch(a.name).let { if (it == "any") "arm64-v8a" else it }, r, a)
            }
        }
    }.groupBy { Triple(it.repo, it.name, it.arch) }.map { (_, v) -> v.maxByOrNull { it.asset.updatedS ?: 0L }!! }

    /** The sidecars the page reads on open: one per app, of the arm64 (else first) asset. */
    fun sidecars(picks: List<Pick>): List<String> = picks.groupBy { it.repo to it.name }.values.mapNotNull { v -> StoresBoard.sourceOf(primary(v).rel, primary(v).asset.name).ifBlank { null } }.map { StoresBoard.sidecar(it) }

    private fun primary(v: List<Pick>): Pick = v.firstOrNull { it.arch == "arm64-v8a" || it.arch == "amd64" } ?: v.first()

    fun keys(kind: Kind, reads: Map<String, StoresBoard.Read>): List<String> = kind.repos.map { StoresBoard.releasesAll(it) } +
        kind.repos.map { StoresBoard.ghRuns(it) } + (if (kind == Kind.APK) listOf(StoresBoard.PHONES) else emptyList()) + sidecars(picks(kind, reads))

    /** The ghcr image of an app: its release asset name, lower case (cloud-c3 for Cloud-C3.apk). */
    fun image(name: String) = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private val FULL_SHA = Regex("^[0-9a-f]{40}$")

    private fun na(why: String) = DeploysModel.na2(why)

    fun items(kind: Kind, reads: Map<String, StoresBoard.Read>, now: Long): List<Item> {
        val phones: Map<String, PR.Report> = StoresBoard.parsePhones(reads[StoresBoard.PHONES]?.body)
        val runs = kind.repos.associateWith { StoresBoard.parseGhRuns(reads[StoresBoard.ghRuns(it)]?.body) }
        val releases = kind.repos.associateWith { StoresBoard.parseReleases(it, reads[StoresBoard.releasesAll(it)]?.body).orEmpty() }
        val nowS = now / 1000
        return picks(kind, reads).groupBy { it.repo to it.name }.map { (key, v) ->
            val (repo, name) = key
            val p = primary(v)
            val source = StoresBoard.sourceOf(p.rel, p.asset.name)
            val sidecar = reads[StoresBoard.sidecar(source)]
            val commit = sidecar?.body?.lines()?.getOrNull(1)?.trim()?.takeIf { FULL_SHA.matches(it) } ?: StoresBoard.relSha(p.rel).takeIf { it != "-" }.orEmpty()
            val run = runs[repo]?.filter { commit.isNotEmpty() && it.sha.startsWith(commit.take(7)) }?.let { of ->
                of.filter { r -> plain(r.file.removeSuffix(".yml").removePrefix("ship-")) == plain(name) }.ifEmpty { of }.maxByOrNull { it.startS ?: 0L }
            }
            // every phone that names this app
            val on = phones.entries.mapNotNull { (host, rep) -> rep.apps.firstOrNull { plain(it.name) == plain(name) }?.let { host to it } }
            val built = on.firstNotNullOfOrNull { it.second.builtVersionName }
            val version = p.version.ifBlank { built.orEmpty() }
            val behind = on.filter { (_, a) -> a.installedVersionCode != null && a.builtVersionCode != null && a.installedVersionCode!! < a.builtVersionCode!! }
            val installed = on.filter { it.second.installedVersionName != null }
            val arches = v.map { it.arch }.distinct().sorted()
            val history = releases.getValue(repo).filter { r -> r.assets.any { StoresBoard.artifactKind(it.name) == kind.ext && (if (kind == Kind.DEB) it.name.startsWith("${name}_") else StoresBoard.artifactName(it.name) == name) } }
                .mapNotNull { r -> r.publishedS?.let { it to Tone.OK } }
            val runTone = when { run == null -> Tone.NONE; run.status != "completed" -> Tone.WARN; run.conclusion == "success" -> Tone.OK; else -> Tone.BAD }
            val flags = mutableSetOf<String>()
            if (commit.isEmpty()) flags += "nocommit"
            if (runTone == Tone.BAD) flags += "failed_run"
            if (installed.isNotEmpty()) flags += "installed"
            if (behind.isNotEmpty()) flags += "drift"
            val drift = when {
                behind.isNotEmpty() -> Cell("DRIFT: behind on ${behind.joinToString { it.first }}", Tone.BAD)
                installed.isNotEmpty() -> Cell(DeploysModel.MATCHES, Tone.OK)
                kind == Kind.DEB -> Cell(na("no host reports installed .deb packages"))
                else -> Cell(na("no phone report names it installed"))
            }
            val released = p.asset.updatedS ?: p.rel.publishedS
            val cells = linkedMapOf(
                "version" to Cell(version.ifBlank { na("no phone report names a version") }),
                "arch" to Cell(arches.joinToString(", ")),
                "commit" to Cell(commit.take(7).ifEmpty { na(sidecar?.error ?: "no .source sidecar read") }),
                "sha256" to Cell(p.asset.digest.removePrefix("sha256:").take(16).ifEmpty { na("the release gives no digest") }),
                "tag" to Cell(p.rel.tag),
                "asset" to Cell(p.asset.name),
                "ghcr" to Cell("ghcr.io/${StoresBoard.OWNER}/${image(name)}"),
                "run" to (run?.let { Cell(it.id.toString(), runTone) } ?: Cell(na(if (runs[repo] == null) "run list not read" else "no run of this commit in the list read"))),
                "installed" to Cell(installed.joinToString { "${it.first} ${it.second.installedVersionName}" }.ifEmpty { na(if (kind == Kind.DEB) "no host reports it" else "not on a reporting phone") }),
                "drift" to drift, "repo" to Cell(repo), "size" to Cell(DeploysModel.bytes(p.asset.size)),
                DeployBins.RELEASED to Cell(released?.let { "${DeploysModel.age(nowS, it).ifBlank { "0 m" }} ago" } ?: na("no publish time")),
            )
            val tone = if (drift.tone == Tone.BAD || runTone == Tone.BAD) Tone.BAD else if (runTone == Tone.WARN) Tone.WARN else Tone.OK
            val facts = listOf(Fact("Package", name), Fact("Repo", repo), Fact("Version", cells.getValue("version").text), Fact("Commit", commit.ifEmpty { cells.getValue("commit").text }),
                Fact("SHA-256", p.asset.digest.ifEmpty { "not given" }), Fact("Release tag", p.rel.tag), Fact("Ship run", cells.getValue("run").text), Fact("Installed", cells.getValue("installed").text))
            val assets = v.sortedBy { it.arch }.map { Line(Tone.NONE, "${it.arch}  ${it.asset.name}  ${DeploysModel.bytes(it.asset.size)}  ${it.rel.tag}", it.asset.url) }
            val links = listOfNotNull(run?.takeIf { it.url.isNotBlank() }?.let { Line(runTone, "Ship run ${it.id}", it.url) })
            val rowKey = "bin:${kind.id}:$repo:$name"
            Item(
                rowKey, name, DeploysModel.Kind.APP, installed.firstOrNull()?.first ?: "not installed", "BIN", listOf(repo), cells, flags, tone,
                StoresBoard.Row(rowKey, repo, drift.text, tone, name, p.asset.name, p.rel.tag, facts = facts, sections = listOf(Section("Runs", links), Section("Assets", assets)), url = p.rel.url),
                (listOf(name, repo, p.rel.tag, commit) + cells.values.map { it.text }).joinToString(" ").lowercase(), repo = repo,
                history = history,
            )
        }.sortedBy { it.name.lowercase() }
    }

    fun summary(kind: Kind, items: List<Item>, now: Long): List<Pair<String, String>> {
        val nowS = now / 1000
        val last = items.flatMap { it.history }.maxOfOrNull { it.first }
        return listOf("Packages" to items.size.toString()) +
            (if (kind == Kind.APK) listOf("Installed" to items.count { "installed" in it.flags }.toString(), "Behind" to items.count { "drift" in it.flags }.toString()) else emptyList()) + listOf(
            "Released 24 h" to items.count { i -> i.history.any { nowS - it.first < DeployConsole.DAY_S } }.toString(),
            "Failed runs" to items.count { "failed_run" in it.flags }.toString(),
            "Last release" to (last?.let { "${DeploysModel.age(nowS, it)} ago" } ?: "not read"),
        )
    }
}

/** #2481 one of the two binary pages over the kept reads, drawn by [DeploysScreen]; releases again every [DeploysPage.EVERY_MS] while visible. */
@Composable
fun DeployBinsHost(kind: DeployBins.Kind, reads: Map<String, StoresBoard.Read>, busy: Boolean, visible: Boolean, platform: DeploysPlatform, refresh: suspend (keys: List<String>, force: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var view by remember(kind) { mutableStateOf("category") }
    var tick by remember { mutableStateOf(0) }
    val keys = DeployBins.keys(kind, reads)
    LaunchedEffect(kind, keys, visible) {
        if (!visible) return@LaunchedEffect
        refresh(keys, false)
        while (true) { delay(DeploysPage.EVERY_MS); refresh(keys, true); tick++ }
    }
    val now = remember(reads, tick) { C3Clock.nowMs() }
    val items = remember(reads, now) { DeployBins.items(kind, reads, now) }
    val stamp = StoresBoard.stamp(kind.repos.map { "$it releases" to StoresBoard.releasesAll(it) }, reads)
    DeploysScreen(
        DeploysUi(
            DeploysModel.Page.DEPLOYED, items, DeployBins.summary(kind, items, now), if (stamp.asOf > 0) StoresBoard.clock(stamp.asOf) else if (stamp.pending) "reading..." else "not read",
            "from the GitHub Releases, their .source sidecars and the phones' reports", "", busy, stamp.errors.joinToString("; "),
            cols = DeployBins.columns(kind), chips = DeployBins.chips(kind), title = kind.title, nowS = now / 1000, map = false,
        ),
        view, onView = { view = it }, onRefresh = { scope.launch { refresh(keys, true); tick++ } }, hostNote = { "" }, onExport = platform.export, onOpenUrl = platform.openUrl,
        panelLines = { item ->
            // the registry is asked only for an opened row
            if (kind != DeployBins.Kind.APK) emptyList() else {
                val image = DeployBins.image(item.name)
                val key = StoresBoard.ghcr(image)
                LaunchedEffect(key) { refresh(listOf(key), false) }
                val rd = reads[key]
                val tags = StoresBoard.decodeTags(rd?.body)
                listOf(Line(Tone.NONE, "GHCR $image: " + when {
                    tags == null -> rd?.error ?: "reading..."
                    tags.tags.isEmpty() -> tags.error.ifBlank { "no tag published" }
                    else -> tags.tags.take(4).joinToString { it.tag }
                }))
            }
        },
    )
}
