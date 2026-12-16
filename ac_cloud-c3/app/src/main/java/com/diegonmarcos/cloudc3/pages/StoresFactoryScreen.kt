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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport as PR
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
    /** #2149 P5 an action button of one item on one host, and the confirmation dialog with its dry run, confirm, close and result. */
    fun action(item: String, host: String, kind: String) = "stores_factory_action_${item}_${host}_$kind"
    const val ACTION_DIALOG = "stores_factory_action_dialog"
    const val ACTION_DRY = "stores_factory_action_dry"
    const val ACTION_CONFIRM = "stores_factory_action_confirm"
    const val ACTION_CLOSE = "stores_factory_action_close"
    const val ACTION_RESULT = "stores_factory_action_result"
    /** #2149 P6 one container row of the Installed page (with its memory) and one app row of a phone's Installed page. */
    fun installed(name: String) = "stores_factory_installed_$name"
    fun mem(name: String) = "stores_factory_mem_$name"
    fun phoneApp(host: String, app: String) = "stores_factory_phone_${host}_$app"
}

/** Everything the screen draws, read once: the Ship feed (with its real error and read time), the declared containers, what each host runs, the deploy history. */
data class FactoryData(
    val feed: ShipProgress.Feed?, val error: String, val at: Long, val loading: Boolean,
    val hosts: List<StoresFactory.Host>, val decls: List<StoresFactory.Decl>, val running: Map<String, List<StoresFactory.Running>?>,
    val deploys: List<OrchFlow.Deploy>, val deployError: String,
    /** #2149 P4 what Cloud Store reported per phone (by host id) and the real error of the last read; #2149 P6 the Installed answers of the VM hosts (memory from docker stats) and their errors. */
    val phones: Map<String, PR.Report> = emptyMap(), val phoneError: String = "",
    val installed: Map<String, StoresHostApi.Installed> = emptyMap(), val installedError: Map<String, String> = emptyMap(),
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
    /** #2149 P5 the action the user is confirming (null = none) and the executor the host screen wires: dry run or run, through the gated paths only. */
    var action by mutableStateOf<StoresActions.Request?>(null)
    var runAction: suspend (StoresActions.Request, Boolean) -> StoresActions.Outcome = { _, _ -> StoresActions.Outcome.unavailable() }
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
    val floor = remember(d.feed, d.hosts, d.decls, d.running, d.phones) { d.feed?.let { StoresFactory.floor(it, d.hosts, d.decls, d.running, d.phones) } ?: StoresFactory.apkArtifacts(d.phones, d.hosts) }
    val cells = remember(floor, d.running, d.feed, d.phones) { StoresFactory.matrix(d.hosts, d.decls, floor, d.running, d.feed, d.phones) }
    val bar = remember(cells, d.feed, d.running, d.phones) { StoresFactory.hostBar(d.hosts, cells, d.feed, d.running, d.phones) }
    val shownHosts = if (hostFilter.isBlank()) d.hosts else d.hosts.filter { it.id == hostFilter }
    val shownFloor = if (hostFilter.isBlank()) floor else floor.filter { a -> a.rollouts.any { it.host.id == hostFilter } }

    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp).testTag(FactoryTags.ROOT)) {
        // freshness: the real error beside the stale answer, never one without the other
        Row(Modifier.fillMaxWidth()) {
            Text(if (d.feed == null) "Factory  reading..." else "Factory  ${floor.size} artifacts  ${d.hosts.size} hosts  as of ${fClock(d.at)}", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.weight(1f))
            Text(if (d.loading) "Reading..." else "Refresh", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable(enabled = !d.loading, onClick = onRefresh).padding(6.dp))
        }
        if (d.error.isNotBlank()) Text((if (d.feed != null) "stale since ${fClock(d.at)}: " else "") + "x /ship/progress: ${d.error}", color = p.bad, fontSize = KitDensity.caption, modifier = Modifier.testTag(FactoryTags.STALE))
        if (d.phoneError.isNotBlank()) Text("x phone reports: ${d.phoneError}", color = p.bad, fontSize = KitDensity.caption)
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
                    shownFloor.forEach { a -> ArtifactCard(a, shownHosts.map { it.id }.toSet(), open, onUrl, ui, d.phones) { ui.artifact = a.name; onOpen("stores_artifact") } }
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
                            Text("${stGlyph(c.st)} ${a.name}  ${a.image.ifBlank { if (a.kind == "apk") "Release APK" else "image not in the catalog" }}", color = fColor(c.health), fontSize = KitDensity.caption)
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
                        shownFloor.forEach { x -> ArtifactCard(x, shownHosts.map { it.id }.toSet(), open, onUrl, ui, d.phones) { ui.artifact = x.name } }
                    } else {
                        Text("< all artifacts", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { ui.artifact = "" }.padding(vertical = 4.dp).testTag(FactoryTags.artifact("all")))
                        if (a == null) {
                            val dd = d.decls.filter { it.name == sel }
                            Text("${sel}: not built in the last ${ShipLiveState.LIMIT} Ship runs; declared on ${dd.joinToString(", ") { it.host }.ifBlank { "no host" }}", color = p.textSecondary, fontSize = KitDensity.caption)
                        } else {
                            ArtifactCard(a, shownHosts.map { it.id }.toSet(), open, onUrl, ui, d.phones, forceOpen = true, onFocus = null)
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
                                if (h.kind == StoresFactory.HostKind.PHONE) d.phones.entries.firstOrNull { it.key in h.ids }?.value?.apps?.forEach { a -> Text("${a.name}  ${a.pkg}  desired latest build${a.builtVersionCode?.let { " (versionCode $it)" }.orEmpty()}", color = p.textPrimary, fontSize = KitDensity.caption) }
                                if (mine.isEmpty() && (h.kind != StoresFactory.HostKind.PHONE || d.phones.entries.none { it.key in h.ids })) Text("nothing declared for this host", color = p.textSecondary, fontSize = KitDensity.caption)
                                Row {
                                    Text("Dagu", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onOpen("stores_dagu") }.padding(6.dp).testTag(FactoryTags.legacy("stores_dagu")))
                                    Text("Agents", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onOpen("stores_agents") }.padding(6.dp).testTag(FactoryTags.legacy("stores_agents")))
                                }
                            }
                            FactoryViews.INSTALLED -> {
                                if (h.kind == StoresFactory.HostKind.PHONE) {
                                    // #2149 P4 what Cloud Store reported for this phone: per app the installed and built version, and the four stages with the installer's own result
                                    val rep = d.phones.entries.firstOrNull { it.key in h.ids }?.value
                                    if (rep == null) Text(StoresFactory.PHONE_NOT_REPORTED, color = p.warn, fontSize = KitDensity.caption)
                                    else {
                                        Text("Cloud Store ${rep.model.orEmpty()} reported ${rep.ageS?.let { ShipProgress.duration(it) + " ago" } ?: "just now"}${if (rep.stale) " (STALE)" else ""}; its update check: ${PR.fetchText(PR.Fetch(rep.check.state, rep.check.at, rep.check.detail))}",
                                            color = if (rep.stale) p.warn else p.textSecondary, fontSize = KitDensity.caption)
                                        rep.apps.forEach { a ->
                                            val c = when (a.verify.state) { "ok" -> p.ok; "mismatch" -> p.warn; else -> p.textSecondary }
                                            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp).testTag(FactoryTags.phoneApp(h.id, a.id))) {
                                                Text("${when (a.verify.state) { "ok" -> "o"; "mismatch" -> "!"; else -> "?" }} ${a.name}  installed ${a.installedVersionName ?: a.installedVersionCode?.toString() ?: "-"}  built ${a.builtVersionCode?.toString() ?: "unknown"}  ${a.pkg}", color = c, fontSize = KitDensity.caption)
                                                Text("Fetch: ${PR.fetchText(a.fetch)}", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 14.dp))
                                                Text("Download: ${PR.downloadText(a.download)}", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 14.dp))
                                                Text("Install: ${PR.installText(a.install)}", color = if (a.install.state == "failed") p.bad else p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 14.dp))
                                                Text("Verify: ${PR.verifyText(a.verify)}", color = c, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 14.dp))
                                                ActionRow("apk", h, a.id, a.pkg, ui)
                                            }
                                        }
                                    }
                                } else {
                                    val api = d.installed[h.id]
                                    d.installedError[h.id]?.let { Text("x $it" + if (api != null) " (showing the last answer)" else "", color = p.bad, fontSize = KitDensity.caption) }
                                    api?.let { Text(StoresHostApi.hostMemText(it), color = p.textSecondary, fontSize = KitDensity.caption) }
                                    fun memOf(name: String) = api?.items?.firstOrNull { it.name == name }
                                    if (live == null && api == null) Text("host not read: nothing is claimed about what runs", color = p.warn, fontSize = KitDensity.caption)
                                    else if (live == null && api != null) {
                                        // the topology read is missing but the per-host API answered: its rows are real (docker ps and docker stats on the host)
                                        api.items.forEach { i ->
                                            Column(Modifier.fillMaxWidth().testTag(FactoryTags.installed(i.name))) {
                                                Text("${if (i.state == "running") "o" else "x"} ${i.name}  ${i.state}  ${if (i.declared) "declared" else "running, not declared"}  mem ${StoresHostApi.memText(i)}  ${i.status}", color = if (i.state == "running") p.textSecondary else p.warn, fontSize = KitDensity.caption,
                                                    modifier = Modifier.testTag(FactoryTags.mem(i.name)))
                                                if (i.state == "running" || i.declared) ActionRow("container", h, i.name, "", ui)
                                            }
                                        }
                                    } else if (live != null) {
                                        mine.forEach { x ->
                                            val b = live.firstOrNull { it.name == x.name }
                                            val c = cells.firstOrNull { it.service == x.name && it.host.id == h.id }
                                            val m = memOf(x.name)
                                            Column(Modifier.fillMaxWidth().testTag(FactoryTags.installed(x.name))) {
                                                Text("${if (b == null) "x" else "o"} ${x.name}  running ${b?.tag ?: "-"}  declared latest  ${b?.status ?: "declared, not running"}  ${c?.colour?.label.orEmpty()}  mem ${m?.let { StoresHostApi.memText(it) } ?: "-"}",
                                                    color = c?.let { colourOf(it.colour) } ?: p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.testTag(FactoryTags.mem(x.name)))
                                                if (m != null && m.note.isNotBlank()) Text(m.note, color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 14.dp))
                                                ActionRow("container", h, x.name, "", ui)
                                            }
                                        }
                                        live.filter { b -> mine.none { it.name == b.name } }.forEach { b ->
                                            val m = memOf(b.name)
                                            Text("? ${b.name}  running ${b.tag}  running, not declared  ${b.status}  mem ${m?.let { StoresHostApi.memText(it) } ?: "-"}", color = p.warn, fontSize = KitDensity.caption, modifier = Modifier.testTag(FactoryTags.mem(b.name)))
                                        }
                                    }
                                }
                            }
                            else -> {
                                val names = mine.map { it.name }.toSet()
                                val rows = d.deploys.filter { it.service in names }.sortedByDescending { it.tsMillis }
                                if (d.deployError.isNotBlank()) Text("deploy history unavailable: ${d.deployError}", color = p.warn, fontSize = KitDensity.caption)
                                rows.take(60).forEach { x -> Text("${if (x.ok) "o" else "x"} ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(x.tsMillis))}  ${x.service}  ${x.step}  ${if (x.ok) "ok" else "FAILED"}  ${x.durationMs} ms", color = if (x.ok) p.textSecondary else p.bad, fontSize = KitDensity.caption) }
                                d.feed?.let { f -> ShipProgress.vmRows(f, listOf(h.id)).filter { it.vm in h.ids }.forEach { r -> r.history.take(8).forEach { (run, s) -> Text("run #${run.number}  ${s.label}  ${ShipProgress.short(run.sha)}  ${run.title.take(50)}", color = p.textSecondary, fontSize = KitDensity.caption) } } }
                                if (h.kind == StoresFactory.HostKind.PHONE) d.phones.entries.firstOrNull { it.key in h.ids }?.value?.apps?.forEach { a ->
                                    // the stage outcomes Cloud Store reports for the app are the history a phone can state (install result first)
                                    Text("${a.name}: install ${PR.installText(a.install)} ${ShipProgress.dateTime(a.install.at)}; download ${PR.downloadText(a.download)}; fetch ${PR.fetchText(a.fetch)}", color = if (a.install.state == "failed" || a.download.state == "failed") p.bad else p.textSecondary, fontSize = KitDensity.caption)
                                }
                                if (rows.isEmpty() && d.deployError.isBlank() && h.kind != StoresFactory.HostKind.PHONE) Text("no deploy recorded for this host's services", color = p.textSecondary, fontSize = KitDensity.caption)
                            }
                        }
                    }
                }
            }
        }
        ui.action?.let { ActionDialog(it, ui) }
    }
}

/** #2149 P5 the action buttons of one item on one host (what its host kind and item kind offer); a tap opens the confirmation, nothing is sent from here. */
@Composable
private fun ActionRow(itemKind: String, host: StoresFactory.Host, item: String, pkg: String, ui: FactoryUi) {
    val p = LocalKitPalette.current
    val kinds = StoresActions.available(host.kind, itemKind)
    if (kinds.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, top = 2.dp)) {
        kinds.forEach { k ->
            Text(k.label, color = if (k.destructive) p.warn else p.accent, fontSize = KitDensity.caption,
                modifier = Modifier.clickable { ui.action = StoresActions.Request(k, host.id, host.label, item, pkg) }.padding(horizontal = 6.dp, vertical = 4.dp).testTag(FactoryTags.action(item, host.id, k.id)))
        }
    }
}

/**
 * #2149 P5 The confirmation of one action: the path it takes, what it sends and which gates apply, a Dry run (the gated path's own answer where it has one, the plan only
 * where not), and Confirm. The gate decision and the run id are shown as the answer; nothing here can skip a gate, it only calls the paths StoresActions names.
 */
@Composable
private fun ActionDialog(req: StoresActions.Request, ui: FactoryUi) {
    val p = LocalKitPalette.current
    val plan = StoresActions.plan(req)
    var result by remember(req) { mutableStateOf<StoresActions.Outcome?>(null) }
    var busy by remember(req) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun go(dry: Boolean) {
        busy = true
        scope.launch {
            result = try { ui.runAction(req, dry) } catch (t: Throwable) { StoresActions.Outcome(false, dry, "failed: ${t.javaClass.simpleName}: ${t.message.orEmpty()}") }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) ui.action = null },
        containerColor = p.surface, titleContentColor = p.textPrimary, textContentColor = p.textSecondary,
        title = { Text("${req.kind.label}: ${req.item} on ${req.hostLabel}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag(FactoryTags.ACTION_DIALOG)) {
                Text("Path: ${plan.via}", fontSize = KitDensity.caption)
                Text("Sends: ${plan.sends}", fontSize = KitDensity.caption)
                Text("Gates: ${plan.gates}", fontSize = KitDensity.caption)
                if (!plan.hasDryRun) Text("This path has no dry run: Dry run shows the plan only.", color = p.warn, fontSize = KitDensity.caption)
                if (req.kind.destructive) Text("This changes a running item: confirm only if you mean it.", color = p.warn, fontSize = KitDensity.caption)
                if (busy) Text("working...", color = p.accent, fontSize = KitDensity.caption)
                result?.let { r -> Column(Modifier.padding(top = 6.dp).testTag(FactoryTags.ACTION_RESULT)) { r.lines().forEach { Text(it, color = if (r.ok) p.ok else p.bad, fontSize = KitDensity.caption) } } }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = { go(false) }, modifier = Modifier.testTag(FactoryTags.ACTION_CONFIRM)) { Text("Confirm: ${req.kind.label}") } },
        dismissButton = {
            Row {
                TextButton(enabled = !busy, onClick = { go(true) }, modifier = Modifier.testTag(FactoryTags.ACTION_DRY)) { Text("Dry run") }
                TextButton(enabled = !busy, onClick = { ui.action = null }, modifier = Modifier.testTag(FactoryTags.ACTION_CLOSE)) { Text("Close") }
            }
        },
    )
}

/** One artifact: build once, then the fan-out. Collapsed it is one line, open it shows every stage of every host with its time and detail. */
@Composable
private fun ArtifactCard(a: StoresFactory.Artifact, hostIds: Set<String>, open: MutableMap<String, Boolean>, onUrl: (String) -> Unit, ui: FactoryUi, phones: Map<String, PR.Report>, forceOpen: Boolean = false, onFocus: (() -> Unit)? = {}) {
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
                    val pkg = phones.entries.firstOrNull { it.key in r.host.ids }?.value?.apps?.firstOrNull { it.id == a.name }?.pkg.orEmpty()
                    ActionRow(a.kind, r.host, a.name, pkg, ui)
                }
            }
            if (onFocus != null) Text("By artifact", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onFocus() }.padding(top = 4.dp))
        }
    }
}

private object FactoryLive {
    fun hosts(reporting: Set<String> = emptySet()): List<StoresFactory.Host> {
        val s = Declarations.fleet
        val vms = s.vms.map { v -> val a = v.alias.ifBlank { v.id }; StoresFactory.Host(a, a, StoresFactory.HostKind.VM, setOf(a, v.id)) }
        // the declared devices: an Android device is a phone host (Cloud Store installs its APKs), a notebook is a host with no Ship deploy job
        val devs = s.devices.filter { it.os.orEmpty().contains("Android", ignoreCase = true) || it.kind.equals("notebook", ignoreCase = true) }
            .map { StoresFactory.Host(it.id, it.short?.takeIf { x -> x.isNotBlank() } ?: it.id, if (it.os.orEmpty().contains("Android", ignoreCase = true)) StoresFactory.HostKind.PHONE else StoresFactory.HostKind.VM, setOf(it.id)) }
        val declared = (vms + devs).distinctBy { it.id }
        // #2149 P4 a phone that reports under an id the topology does not declare is still a phone host: it is listed, never dropped
        val extra = reporting.filter { r -> declared.none { r in it.ids } }.sorted().map { StoresFactory.Host(it, it, StoresFactory.HostKind.PHONE) }
        return declared + extra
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
        val hostLive = HostLiveState.shared
        val client = remember(ctx) { StoresActionClient(ctx.applicationContext) }
        val scope = rememberCoroutineScope()
        val isVisible = visible
        val view = arguments?.getString(ARG_VIEW) ?: FactoryViews.FLOOR
        FactoryUi.shared.runAction = { r, dry -> client.run(r, dry) }
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { ship.refresh(ctx, force = true) }
                runCatching { orch.refresh(ctx) }
                runCatching { hostLive.refreshPhones(ctx) }
                // #2149 P6 the Installed page reads the selected VM host's per-host answer (memory from docker stats): one probe on the API, cached there 30 s
                val sel = FactoryLive.hosts(hostLive.phones.keys).firstOrNull { it.id == FactoryUi.shared.hostFilter }
                if (view == FactoryViews.INSTALLED && sel != null && sel.kind == StoresFactory.HostKind.VM) runCatching { hostLive.refreshInstalled(ctx, sel.id) }
                delay(if (ship.active) ShipLiveState.ACTIVE_POLL_MS else ShipLiveState.IDLE_POLL_MS)
            }
        }
        val deploys = orch.inputs?.deploys
        val data = FactoryData(ship.feed, ship.error, ship.at, ship.loading, FactoryLive.hosts(hostLive.phones.keys), FactoryLive.decls(), FactoryLive.running(),
            deploys?.let { OrchFlow.okOrNull(it) }.orEmpty(), (deploys as? HomeLive.Live.Failed)?.why.orEmpty(),
            hostLive.phones, hostLive.phoneError, hostLive.installed.toMap(), hostLive.installedError.toMap())
        StoresFactoryScreen(data, Declarations.orchFlow, view, FactoryUi.shared, { openDeclaredPage(parentFragment as? PagedFragment, activity, it) },
            { (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(it) }) {
            scope.launch { runCatching { ship.refresh(ctx, force = true) }; runCatching { orch.refresh(ctx, force = true) }; runCatching { hostLive.refreshPhones(ctx) } }
        }
    }

    companion object {
        const val ARG_VIEW = "factory_view"
        fun newInstance(view: String = FactoryViews.FLOOR) = StoresFactoryFragment().also { it.arguments = android.os.Bundle().apply { putString(ARG_VIEW, view) } }
    }
}
