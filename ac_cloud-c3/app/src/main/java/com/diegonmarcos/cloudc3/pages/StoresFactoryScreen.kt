package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.cloudc3.pages.StoresFactory.Colour
import com.diegonmarcos.cloudc3.pages.StoresFactory.Stage
import com.diegonmarcos.cloudc3.pages.TopologyModel.Health as H
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** #2149 test tags of the Stores factory floor. */
object FactoryTags {
    const val ROOT = "stores_factory"
    const val HOSTBAR = "stores_factory_hostbar"
    const val STAGES = "stores_factory_stages"
    const val STALE = "stores_factory_stale"
    fun host(id: String) = "stores_factory_host_$id"
    fun view(id: String) = "stores_factory_view_$id"
    fun artifact(name: String) = "stores_factory_artifact_$name"
    fun rollout(name: String, host: String) = "stores_factory_rollout_${name}_$host"
    fun cell(name: String, host: String, stage: String) = "stores_factory_cell_${name}_${host}_$stage"
    fun matrix(service: String, host: String) = "stores_factory_matrix_${service}_$host"
    fun registry(name: String) = "stores_factory_registry_$name"
    fun hostTab(id: String) = "stores_factory_hosttab_$id"
    fun legacy(page: String) = "stores_factory_legacy_$page"
}

/** Everything the screen draws, read once: the Ship feed (with its real error and read time), the declared containers, what each host runs, the deploy history. */
data class FactoryData(
    val feed: ShipProgress.Feed?, val error: String, val at: Long, val loading: Boolean,
    val hosts: List<StoresFactory.Host>, val decls: List<StoresFactory.Decl>, val running: Map<String, List<StoresFactory.Running>?>,
    val deploys: List<OrchFlow.Deploy>, val deployError: String,
)

/** The page ids of the factory, all declared Stores pages drawn by the shared top nav (build.json::ui.sections stores); [view] is the content a page shows. */
object FactoryViews {
    const val FLOOR = "floor"
    const val REGISTRY = "registry"
    const val MATRIX = "matrix"
    const val ARTIFACT = "artifact"
    const val CATALOG = "catalog"
    const val INSTALLED = "installed"
    const val HISTORY = "history"
    val PAGE_VIEW: Map<String, String> = linkedMapOf(
        "stores_factory" to FLOOR, "stores_registry" to REGISTRY, "stores_matrix" to MATRIX, "stores_artifact" to ARTIFACT,
        "stores_host_catalog" to CATALOG, "stores_host_installed" to INSTALLED, "stores_host_history" to HISTORY,
    )
}

/** What the factory pages share between them: the host filter of the host bar and the artifact a drill-down is on. One per process (the pages are siblings of one section). */
class FactoryUi {
    var hostFilter by mutableStateOf("")
    var artifact by mutableStateOf("")
    companion object { val shared = FactoryUi() }
}

@Composable
private fun fColor(h: H): Color {
    val p = LocalKitPalette.current
    return when (h) { H.OK -> p.ok; H.WARN -> p.warn; H.BAD -> p.bad; else -> p.textSecondary }
}

@Composable
private fun colourOf(c: Colour): Color {
    val p = LocalKitPalette.current
    return when (c) { Colour.GREEN -> p.ok; Colour.AMBER -> p.warn; Colour.RED -> p.bad; Colour.GREY -> p.hairline; Colour.UNREAD -> p.textSecondary }
}

private fun stGlyph(s: StoresFactory.St): String = when (s) {
    StoresFactory.St.DONE -> "o"; StoresFactory.St.ACTIVE -> ">"; StoresFactory.St.PENDING -> "."; StoresFactory.St.FAILED -> "x"
    StoresFactory.St.REFUSED -> "!"; StoresFactory.St.NONE -> "-"; StoresFactory.St.UNREPORTED -> "?"
}

private fun fClock(ms: Long) = if (ms <= 0) "" else java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(ms))

/**
 * Stores > Factory (#2149): ONE factory line drawn as declared Stores pages (shared top nav, no tab row of its own): Floor (Build, Registry, Fetch, Download, Install, Verify; one card per
 * artifact, fanned out per host after Registry), Registry (the warehouse), Matrix (services x hosts), By artifact (its build then its rollout on every host, its deploys), By host with
 * Catalog, Installed and History as nested pages. The host bar above each page is a filter (the Containers Chip pattern). Every older Stores page stays its own page and is linked from
 * the place it maps to ([StoresFactory.PAGE_MAP]).
 */
@Composable
fun StoresFactoryScreen(d: FactoryData, decl: OrchFlow.Decl?, view: String, ui: FactoryUi, onOpen: (String) -> Unit, onUrl: (String) -> Unit, onRefresh: () -> Unit) {
    val p = LocalKitPalette.current
    val hostFilter = ui.hostFilter
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val floor = remember(d.feed, d.hosts, d.decls, d.running) { d.feed?.let { StoresFactory.floor(it, d.hosts, d.decls, d.running) }.orEmpty() }
    val cells = remember(floor, d.running, d.feed) { StoresFactory.matrix(d.hosts, d.decls, floor, d.running, d.feed) }
    val bar = remember(cells, d.feed, d.running) { StoresFactory.hostBar(d.hosts, cells, d.feed, d.running) }
    val shownHosts = if (hostFilter.isBlank()) d.hosts else d.hosts.filter { it.id == hostFilter }
    val shownFloor = if (hostFilter.isBlank()) floor else floor.filter { a -> a.rollouts.any { it.host.id == hostFilter } }

    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp).testTag(FactoryTags.ROOT)) {
        // freshness: the real error beside the stale answer, never one without the other
        Row(Modifier.fillMaxWidth()) {
            Text(if (d.feed == null) "Factory  reading..." else "Factory  ${floor.size} artifacts  ${d.hosts.size} hosts  as of ${fClock(d.at)}", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.weight(1f))
            Text(if (d.loading) "Reading..." else "Refresh", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable(enabled = !d.loading, onClick = onRefresh).padding(6.dp))
        }
        if (d.error.isNotBlank()) Text((if (d.feed != null) "stale since ${fClock(d.at)}: " else "") + "x /ship/progress: ${d.error}", color = p.bad, fontSize = KitDensity.caption, modifier = Modifier.testTag(FactoryTags.STALE))
        // host bar: a filter over every page, All plus every declared host (the Containers filter chip pattern)
        Box(Modifier.testTag(FactoryTags.HOSTBAR)) {
            ChipRow("Host") {
                Chip("All", hostFilter.isBlank(), FactoryTags.host("all")) { ui.hostFilter = "" }
                bar.forEach { s ->
                    val disk = s.freeGb?.let { " ${it} GB free" } ?: ""
                    Chip("${orchGlyph(s.health)} ${s.host.label}$disk  ${s.badge()}", hostFilter == s.host.id, FactoryTags.host(s.host.id)) { ui.hostFilter = s.host.id }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (d.feed == null && d.error.isBlank()) Text("reading...", color = p.textSecondary, fontSize = KitDensity.caption)
            when (view) {
                FactoryViews.FLOOR -> {
                    // the floor header: the six stages with how many artifacts are in each; the declared Home flow is one tap away
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag(FactoryTags.STAGES)) {
                        Stage.values().forEach { st ->
                            val n = when (st) {
                                Stage.BUILD -> shownFloor.count { it.build.st == StoresFactory.St.ACTIVE || it.build.st == StoresFactory.St.PENDING }
                                Stage.REGISTRY -> shownFloor.count { it.registry.st == StoresFactory.St.DONE }
                                else -> shownFloor.sumOf { a -> a.rollouts.count { r -> r.cell(st).st == StoresFactory.St.ACTIVE } }
                            }
                            val bad = when (st) {
                                Stage.BUILD -> shownFloor.count { it.build.st == StoresFactory.St.FAILED }
                                Stage.REGISTRY -> 0
                                else -> shownFloor.sumOf { a -> a.rollouts.count { r -> r.cell(st).st == StoresFactory.St.FAILED || r.cell(st).st == StoresFactory.St.REFUSED } }
                            }
                            Column(Modifier.width(96.dp).padding(2.dp).border(1.dp, if (bad > 0) p.bad else p.hairline, RoundedCornerShape(6.dp)).padding(4.dp)) {
                                Text("${st.ordinal + 1} ${st.label}", color = p.textPrimary, fontSize = KitDensity.caption)
                                Text(if (st == Stage.REGISTRY) "$n published" else "$n active", color = p.textSecondary, fontSize = KitDensity.caption)
                                if (bad > 0) Text("$bad failed", color = p.bad, fontSize = KitDensity.caption)
                            }
                        }
                    }
                    Row {
                        Text("Pipeline flow" + (decl?.let { " (${it.stages.size} stages, ${it.pipelines.size} pipelines)" } ?: ""), color = p.accent, fontSize = KitDensity.caption,
                            modifier = Modifier.clickable { onOpen("stores_home") }.padding(vertical = 4.dp, horizontal = 2.dp).testTag(FactoryTags.legacy("stores_home")))
                    }
                    if (d.feed != null && shownFloor.isEmpty()) Text("no built artifact in the last ${ShipLiveState.LIMIT} Ship runs" + if (hostFilter.isNotBlank()) " reaches this host" else "", color = p.textSecondary, fontSize = KitDensity.caption)
                    shownFloor.forEach { a -> ArtifactCard(a, shownHosts.map { it.id }.toSet(), open, onUrl) { ui.artifact = a.name; onOpen("stores_artifact") } }
                }
                FactoryViews.REGISTRY -> {
                    Text("Registry: what the builds published, and which hosts took it", color = p.textSecondary, fontSize = KitDensity.caption)
                    Row {
                        Text("GH Releases", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onOpen("stores_gh_releases") }.padding(6.dp).testTag(FactoryTags.legacy("stores_gh_releases")))
                        Text("GHCR", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onOpen("stores_ghcr") }.padding(6.dp).testTag(FactoryTags.legacy("stores_ghcr")))
                    }
                    shownFloor.forEach { a ->
                        val took = a.rollouts.filter { it.verified }.map { it.host.label }
                        val c = a.registry
                        Column(Modifier.fillMaxWidth().padding(vertical = 2.dp).testTag(FactoryTags.registry(a.name))) {
                            Text("${stGlyph(c.st)} ${a.name}  ${a.image.ifBlank { "image not in the catalog" }}", color = fColor(c.health), fontSize = KitDensity.caption)
                            Text("${c.detail}  ${ShipProgress.dateTime(c.at)}", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 14.dp))
                            Text("taken by: ${if (took.isEmpty()) "no host verified yet" else took.joinToString(", ")}  (${a.rollouts.size} target hosts)", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 14.dp))
                        }
                    }
                }
                FactoryViews.MATRIX -> {
                    Text("services x hosts: green latest build, amber behind, red failed, grey not declared, dim not read. Tap a cell to open that item.", color = p.textSecondary, fontSize = KitDensity.caption)
                    val services = cells.map { it.service }.distinct()
                    Column(Modifier.horizontalScroll(rememberScrollState())) {
                        Row {
                            Text("service", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.width(120.dp).padding(2.dp))
                            shownHosts.forEach { h -> Text(h.label, color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.width(78.dp).padding(2.dp)) }
                        }
                        services.forEach { svc ->
                            val row = cells.filter { it.service == svc && shownHosts.any { h -> h.id == it.host.id } }
                            if (hostFilter.isBlank() || row.any { it.colour != Colour.GREY }) Row {
                                Text(svc, color = p.textPrimary, fontSize = KitDensity.caption, maxLines = 1, modifier = Modifier.width(120.dp).padding(2.dp))
                                row.forEach { c ->
                                    Box(Modifier.width(78.dp).padding(1.dp).background(colourOf(c.colour).copy(alpha = if (c.colour == Colour.GREY) 0.35f else 0.28f), RoundedCornerShape(3.dp))
                                        .clickable { ui.artifact = svc; ui.hostFilter = c.host.id; onOpen("stores_artifact") }.padding(2.dp).testTag(FactoryTags.matrix(svc, c.host.id))) {
                                        Text(if (c.colour == Colour.GREY) "" else c.version.ifBlank { c.colour.label }, color = p.textPrimary, fontSize = KitDensity.caption, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
                FactoryViews.ARTIFACT -> {
                    val sel = ui.artifact
                    val a = floor.firstOrNull { it.name == sel }
                    if (sel.isBlank()) {
                        Text("every built artifact: its build, then its rollout on every host. Tap one to see its deploys.", color = p.textSecondary, fontSize = KitDensity.caption)
                        shownFloor.forEach { x -> ArtifactCard(x, shownHosts.map { it.id }.toSet(), open, onUrl) { ui.artifact = x.name } }
                    } else {
                        Text("< all artifacts", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { ui.artifact = "" }.padding(vertical = 4.dp).testTag(FactoryTags.artifact("all")))
                        if (a == null) {
                            val dd = d.decls.filter { it.name == sel }
                            Text("${sel}: not built in the last ${ShipLiveState.LIMIT} Ship runs; declared on ${dd.joinToString(", ") { it.host }.ifBlank { "no host" }}", color = p.textSecondary, fontSize = KitDensity.caption)
                        } else {
                            ArtifactCard(a, shownHosts.map { it.id }.toSet(), open, onUrl, forceOpen = true, onFocus = null)
                            Text("Deploys of ${a.name}", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.padding(top = 4.dp))
                            val dep = d.deploys.filter { it.service == a.name }.sortedByDescending { it.tsMillis }
                            if (d.deployError.isNotBlank()) Text("deploy history unavailable: ${d.deployError}", color = p.warn, fontSize = KitDensity.caption)
                            dep.take(20).forEach { x -> Text("${if (x.ok) "o" else "x"} ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(x.tsMillis))}  ${x.step}  ${if (x.ok) "ok" else "FAILED"}  ${x.durationMs} ms", color = if (x.ok) p.textSecondary else p.bad, fontSize = KitDensity.caption) }
                            if (dep.isEmpty() && d.deployError.isBlank()) Text("no deploy recorded for ${a.name}", color = p.textSecondary, fontSize = KitDensity.caption)
                            Row {
                                Text("Workflows", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onOpen("stores_workflows") }.padding(6.dp).testTag(FactoryTags.legacy("stores_workflows")))
                                Text("Deploy history", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onOpen("stores_deploys") }.padding(6.dp).testTag(FactoryTags.legacy("stores_deploys")))
                            }
                        }
                    }
                }
                else -> {
                    // By host: Catalog, Installed, History are nested declared pages; the host is the one picked in the host bar
                    val h = d.hosts.firstOrNull { it.id == hostFilter }
                    if (h == null) Text("pick a host in the host bar above", color = p.textSecondary, fontSize = KitDensity.caption)
                    else {
                        val mine = d.decls.filter { h in StoresFactory.targetHosts(it, d.hosts) }
                        val live = h.ids.firstNotNullOfOrNull { d.running[it] }
                        val st = bar.firstOrNull { it.host.id == h.id }
                        Text("${h.label}  ${h.kind.name.lowercase()}  ${st?.badge().orEmpty()}  ${st?.freeGb?.let { "$it GB free" } ?: "disk free not read"}${st?.note?.takeIf { it.isNotBlank() }?.let { "  ($it)" } ?: ""}", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(vertical = 2.dp))
                        when (view) {
                            FactoryViews.CATALOG -> {
                                mine.forEach { x -> Text("${x.name}  ${x.image.ifBlank { "-" }}  desired latest", color = p.textPrimary, fontSize = KitDensity.caption) }
                                if (mine.isEmpty()) Text("nothing declared for this host", color = p.textSecondary, fontSize = KitDensity.caption)
                                Row {
                                    Text("Dagu", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onOpen("stores_dagu") }.padding(6.dp).testTag(FactoryTags.legacy("stores_dagu")))
                                    Text("Agents", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onOpen("stores_agents") }.padding(6.dp).testTag(FactoryTags.legacy("stores_agents")))
                                }
                            }
                            FactoryViews.INSTALLED -> {
                                if (h.kind == StoresFactory.HostKind.PHONE) Text(StoresFactory.PHONE_NOT_REPORTED, color = p.warn, fontSize = KitDensity.caption)
                                else if (live == null) Text("host not read: nothing is claimed about what runs", color = p.warn, fontSize = KitDensity.caption)
                                else {
                                    mine.forEach { x ->
                                        val b = live.firstOrNull { it.name == x.name }
                                        val c = cells.firstOrNull { it.service == x.name && it.host.id == h.id }
                                        Text("${if (b == null) "x" else "o"} ${x.name}  running ${b?.tag ?: "-"}  declared latest  ${b?.status ?: "declared, not running"}  ${c?.colour?.label.orEmpty()}",
                                            color = c?.let { colourOf(it.colour) } ?: p.textSecondary, fontSize = KitDensity.caption)
                                    }
                                    live.filter { b -> mine.none { it.name == b.name } }.forEach { b -> Text("? ${b.name}  running ${b.tag}  running, not declared  ${b.status}", color = p.warn, fontSize = KitDensity.caption) }
                                }
                            }
                            else -> {
                                val names = mine.map { it.name }.toSet()
                                val rows = d.deploys.filter { it.service in names }.sortedByDescending { it.tsMillis }
                                if (d.deployError.isNotBlank()) Text("deploy history unavailable: ${d.deployError}", color = p.warn, fontSize = KitDensity.caption)
                                rows.take(60).forEach { x -> Text("${if (x.ok) "o" else "x"} ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(x.tsMillis))}  ${x.service}  ${x.step}  ${if (x.ok) "ok" else "FAILED"}  ${x.durationMs} ms", color = if (x.ok) p.textSecondary else p.bad, fontSize = KitDensity.caption) }
                                d.feed?.let { f -> ShipProgress.vmRows(f, listOf(h.id)).filter { it.vm in h.ids }.forEach { r -> r.history.take(8).forEach { (run, s) -> Text("run #${run.number}  ${s.label}  ${ShipProgress.short(run.sha)}  ${run.title.take(50)}", color = p.textSecondary, fontSize = KitDensity.caption) } } }
                                if (rows.isEmpty() && d.deployError.isBlank()) Text("no deploy recorded for this host's services", color = p.textSecondary, fontSize = KitDensity.caption)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One artifact: build once, then the fan-out. Collapsed it is one line, open it shows every stage of every host with its time and detail. */
@Composable
private fun ArtifactCard(a: StoresFactory.Artifact, hostIds: Set<String>, open: MutableMap<String, Boolean>, onUrl: (String) -> Unit, forceOpen: Boolean = false, onFocus: (() -> Unit)? = {}) {
    val p = LocalKitPalette.current
    val failed = a.health == H.BAD
    val expanded = forceOpen || open[a.name] == true || failed
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp).border(1.dp, if (failed) p.bad else p.hairline, RoundedCornerShape(6.dp)).testTag(FactoryTags.artifact(a.name))) {
        Column(Modifier.fillMaxWidth().clickable { open[a.name] = open[a.name] != true }.padding(6.dp)) {
            Text("${orchGlyph(a.health)} ${a.name}  ${a.kind}", color = fColor(a.health), fontSize = KitDensity.body)
            Text(a.line(), color = p.textSecondary, fontSize = KitDensity.caption)
        }
        if (expanded) Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, bottom = 6.dp)) {
            Text("${stGlyph(a.build.st)} Build  ${a.build.st.label}  ${a.build.detail}  ${ShipProgress.dateTime(a.build.at)}", color = fColor(a.build.health), fontSize = KitDensity.caption)
            a.errorLines.forEach { Text(it, color = p.bad, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 12.dp)) }
            a.buildRow?.takeIf { it.reason.isNotBlank() && a.build.st != StoresFactory.St.DONE }?.let { Text(it.reason, color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 12.dp)) }
            a.buildRow?.takeIf { it.runUrl.isNotBlank() }?.let { b -> Text("open run #${b.runNumber}", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onUrl(b.runUrl) }.padding(start = 12.dp, top = 2.dp, bottom = 2.dp)) }
            Text("${stGlyph(a.registry.st)} Registry  ${a.registry.st.label}  ${a.registry.detail}", color = fColor(a.registry.health), fontSize = KitDensity.caption)
            a.rollouts.filter { hostIds.isEmpty() || it.host.id in hostIds }.forEach { r ->
                Column(Modifier.fillMaxWidth().padding(top = 3.dp).testTag(FactoryTags.rollout(a.name, r.host.id))) {
                    Text("${orchGlyph(r.health)} ${r.host.label}" + if (r.runNumber > 0) "  run #${r.runNumber}" else "", color = fColor(r.health), fontSize = KitDensity.caption)
                    r.cells.forEach { c ->
                        Text("${stGlyph(c.st)} ${StoresFactory.stageLabel(c.stage, r.host.kind)}  ${c.st.label}  ${c.detail}", color = fColor(c.health), fontSize = KitDensity.caption,
                            modifier = Modifier.padding(start = 12.dp).testTag(FactoryTags.cell(a.name, r.host.id, c.stage.id)))
                    }
                    r.failedLines.forEach { Text(it, color = p.bad, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 24.dp)) }
                    if (r.runUrl.isNotBlank()) Text("open run #${r.runNumber}", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onUrl(r.runUrl) }.padding(start = 12.dp, top = 2.dp))
                }
            }
            if (onFocus != null) Text("By artifact", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onFocus() }.padding(top = 4.dp))
        }
    }
}

private object FactoryLive {
    fun hosts(): List<StoresFactory.Host> {
        val s = Declarations.fleet
        val vms = s.vms.map { v -> val a = v.alias.ifBlank { v.id }; StoresFactory.Host(a, a, StoresFactory.HostKind.VM, setOf(a, v.id)) }
        // the declared devices: an Android device is a phone host (Cloud Store installs its APKs), a notebook is a host with no Ship deploy job
        val devs = s.devices.filter { it.os.orEmpty().contains("Android", ignoreCase = true) || it.kind.equals("notebook", ignoreCase = true) }
            .map { StoresFactory.Host(it.id, it.short?.takeIf { x -> x.isNotBlank() } ?: it.id, if (it.os.orEmpty().contains("Android", ignoreCase = true)) StoresFactory.HostKind.PHONE else StoresFactory.HostKind.VM, setOf(it.id)) }
        return (vms + devs).distinctBy { it.id }
    }

    fun decls(): List<StoresFactory.Decl> = ContainersSource.current().entries.map { StoresFactory.Decl(it.name, it.image, it.host, it.role) }

    fun running(): Map<String, List<StoresFactory.Running>?> =
        TopologyLiveState.shared.live.deployed.mapValues { (_, dep) ->
            (dep as? TopologyModel.Deployed.Seen)?.boxes?.map { StoresFactory.Running(it.name, TopologyModel.imageTag(it.image), it.status) }
        }
}

class StoresFactoryFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val ship = ShipLiveState.shared
        val orch = OrchLiveState.shared
        val scope = rememberCoroutineScope()
        val isVisible = visible
        val view = arguments?.getString(ARG_VIEW) ?: FactoryViews.FLOOR
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { ship.refresh(ctx, force = true) }
                runCatching { orch.refresh(ctx) }
                delay(if (ship.active) ShipLiveState.ACTIVE_POLL_MS else ShipLiveState.IDLE_POLL_MS)
            }
        }
        val deploys = orch.inputs?.deploys
        val data = FactoryData(ship.feed, ship.error, ship.at, ship.loading, FactoryLive.hosts(), FactoryLive.decls(), FactoryLive.running(),
            deploys?.let { OrchFlow.okOrNull(it) }.orEmpty(), (deploys as? HomeLive.Live.Failed)?.why.orEmpty())
        StoresFactoryScreen(data, Declarations.orchFlow, view, FactoryUi.shared, { openDeclaredPage(parentFragment as? PagedFragment, activity, it) },
            { (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(it) }) {
            scope.launch { runCatching { ship.refresh(ctx, force = true) }; runCatching { orch.refresh(ctx, force = true) } }
        }
    }

    companion object {
        const val ARG_VIEW = "factory_view"
        fun newInstance(view: String = FactoryViews.FLOOR) = StoresFactoryFragment().also { it.arguments = android.os.Bundle().apply { putString(ARG_VIEW, view) } }
    }
}
