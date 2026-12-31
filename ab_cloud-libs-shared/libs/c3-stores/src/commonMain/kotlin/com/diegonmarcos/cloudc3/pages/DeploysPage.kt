package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import com.diegonmarcos.superapp.uikit.KitStoreRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.cloudc3.cloud.C3Data
import com.diegonmarcos.cloudc3.cloud.C3Doc
import com.diegonmarcos.cloudc3.cloud.FleetDown
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What the two pages need from where they run: the phone and the web page give their own. */
data class DeploysPlatform(
    /** The API for the container logs of a drift row. */
    val src: FleetLive,
    val loadView: (DeploysModel.Page) -> String?,
    val saveView: (DeploysModel.Page, String) -> Unit,
    val export: (DeploysExport) -> Unit,
    val openUrl: (String) -> Unit,
    /** #2464 one HTTP check of a webapp page, the deployed half of the Webapps pages. */
    val probe: suspend (url: String) -> DeployWebapps.Probe = { DeployWebapps.Probe(null, "no HTTP check on this platform") },
    /** #2464 Run now: POST /workflows/dispatch with [body], answering what happened; null on a platform that holds no credential to send. */
    val runWorkflow: (suspend (body: String, what: String) -> String)? = null,
    /** #2496 the published containers declaration, read when the API cannot answer; null = not read on this platform. */
    val published: (suspend () -> String?)? = null,
    /** #2481 small settings of the pages (theme, subpage). */
    val loadPref: (String) -> String? = { null },
    val savePref: (String, String) -> Unit = { _, _ -> },
)

/** The sources of the two pages and the page they make of the answers. */
object DeploysPage {
    const val EVERY_MS = 60_000L
    val ANSI = Regex("\u001B\\[[0-9;]*m")
    private val shipKey = StoresBoard.ship(StoresBoard.SHIP_LIMITS_MAX)

    fun hosts(reads: Map<String, StoresBoard.Read>): List<StoresPipeline.Host> {
        StoresBoard.apiHostId = { h -> StoresDecls.fleet.vms.firstOrNull { it.alias == h || it.id == h }?.id ?: h }
        return StoresLive.hosts(StoresBoard.parsePhones(reads[StoresBoard.PHONES]?.body).keys)
    }

    fun keys(hosts: List<StoresPipeline.Host>): List<String> = StoresBoard.deploymentSources(hosts, shipKey).map { it.second } +
        hosts.filter { it.probed }.map { StoresBoard.storeState(it.id) } + StoresBoard.DEPLOYS

    /** The "phones" source as the board reads it (a JSON object, host to the raw state text); StoresStore builds the same on the phone. */
    suspend fun phones(src: FleetLive): Pair<String?, String?> {
        val list = when (val r = src.get("/stores/phone")) {
            is FleetLive.Result.Body -> r.text
            is FleetLive.Result.Failed -> return null to r.why
        }
        val hosts = (StoresBoard.obj(list)?.get("phones") as? JsonArray)?.mapNotNull { ((it as? JsonObject)?.get("host") as? JsonPrimitive)?.content } ?: return null to "unreadable answer"
        val out = linkedMapOf<String, JsonPrimitive>()
        val errs = mutableListOf<String>()
        for (h in hosts) when (val r = src.get("/stores/phone/$h/state")) {
            is FleetLive.Result.Body -> out[h] = JsonPrimitive(r.text)
            is FleetLive.Result.Failed -> errs += "$h: ${r.why}"
        }
        return JsonObject(out).toString() to errs.joinToString("; ").ifBlank { null }
    }

    fun input(reads: Map<String, StoresBoard.Read>, hosts: List<StoresPipeline.Host>, catalog: ContainersModel.Catalog, now: Long): DeploysModel.Input {
        val vms = hosts.filter { it.kind == StoresPipeline.HostKind.VM }
        val feed = reads[shipKey]?.body?.let { ShipProgress.parse(it) }
        val phones = StoresBoard.parsePhones(reads[StoresBoard.PHONES]?.body)
        // data/container_lifecycle.json, baked beside the projects declaration: what is meant not to run
        val lifecycle = FleetDown.lifecycleFrom(StoresBoard.obj(C3Data.document(C3Doc.CONTAINER_PROJECTS))?.get("lifecycle")?.toString().orEmpty())
        val projects = StoresDecls.containerProjects
        val projectOf = { e: ContainersModel.Entry -> projects.projectOf(e)?.label ?: DeploysModel.UNASSIGNED }
        // Cat1 is the group the Projects page draws the container in (group_remap, registry families)
        val groups = ContainerProjects.full(projects, catalog).entries.filter { it.role != "repo" }.associate { it.name to it.group }
        return DeploysModel.Input(
            catalog, hosts, StoresDecls.fleet.vms,
            vms.mapNotNull { h -> StoresHostApi.parseInstalled(reads[StoresBoard.installed(h.id)]?.body ?: "")?.let { h.id to it } }.toMap(),
            vms.mapNotNull { h -> (if (h.probed) reads[StoresBoard.installed(h.id)]?.error else StoresPipeline.NOT_PROBED)?.let { h.id to it } }.toMap(),
            vms.flatMap { h -> DeploysModel.wakers(reads[StoresBoard.installed(h.id)]?.body).entries }.associate { it.key to it.value },
            StoresBoard.deploysBoard(hosts, catalog.entries.map { StoresPipeline.Decl(it.name, it.image, it.host, it.role) }, feed, reads, phones, shipKey, now, lifecycle, StoresDecls.orchFlow.deployRepos),
            feed, phones, lifecycle, projectOf,
            // the VM rows sit under the project most infra containers belong to (no project is named in code)
            catalog.entries.filter { it.group == ContainersModel.INFRA }.groupingBy(projectOf).eachCount().maxByOrNull { it.value }?.key ?: DeploysModel.UNASSIGNED,
            now, { groups[it.name] ?: it.group }, CategoryTree.current,
        )
    }

    fun ui(page: DeploysModel.Page, i: DeploysModel.Input, reads: Map<String, StoresBoard.Read>, busy: Boolean): DeploysUi {
        val items = DeploysModel.items(page, i)
        val used = if (page == DeploysModel.Page.DECLARED) listOf(shipKey, StoresBoard.DEPLOYS) else i.hosts.filter { it.probed }.map { StoresBoard.installed(it.id) }
        val stamp = StoresBoard.stamp(used.map { it to it }, reads)
        val asOf = if (stamp.asOf > 0) "${StoresBoard.clock(stamp.asOf)} (${StoresBoard.agoMs(i.now, stamp.asOf)})" else if (stamp.pending) "reading..." else "not read"
        return DeploysUi(
            page, items, DeploysModel.summary(page, items, i) + health(i, items), asOf,
            if (page == DeploysModel.Page.DECLARED) "from cloudy-u-containers build.json" else "docker on each VM over the mesh \u00B7 every ${EVERY_MS / 1000} s",
            i.catalog.sourceCommit, busy, stamp.errors.joinToString("; "), nowS = i.now / 1000,
            sources = SourceStatus.of(used.map { key -> label(key, i.hosts) to key }, reads),
        )
    }

    private fun label(key: String, hosts: List<StoresPipeline.Host>) = when (key) {
        shipKey -> "ship progress"
        StoresBoard.DEPLOYS -> "deploy log"
        else -> "docker on " + (hosts.firstOrNull { StoresBoard.installed(it.id) == key }?.label ?: key)
    }

    /** #2481 counts by state, the last deploy and the failures of the last 24 h, from the deploy log rows. */
    fun health(i: DeploysModel.Input, items: List<DeploysModel.Item>): List<Pair<String, String>> {
        val nowS = i.now / 1000
        val events = i.old.rows.filter { it.state.startsWith("event") && it.atS > 0 }
        val states = items.filter { it.kind != DeploysModel.Kind.EVENT }.groupingBy { DeployConsole.stateWord(it.tone, it.flags) }.eachCount()
        return listOf("drift", "not deployed", "failed", "ok").map { "State $it" to (states[it] ?: 0).toString() } + listOf(
            "Last deploy" to (events.maxOfOrNull { it.atS }?.let { "${DeploysModel.age(nowS, it)} ago" } ?: "no deploy log"),
            "Failed 24 h" to if (events.isEmpty()) "no deploy log" else events.count { it.state == "event failed" && nowS - it.atS < DeployConsole.DAY_S }.toString(),
        )
    }

    /** #2481 Containers > Declared vs Deployed. */
    fun compareUi(i: DeploysModel.Input, reads: Map<String, StoresBoard.Read>, busy: Boolean): DeploysUi {
        val declared = ui(DeploysModel.Page.DECLARED, i, reads, busy)
        val deployed = ui(DeploysModel.Page.DEPLOYED, i, reads, busy)
        val items = DeploysModel.compare(declared.items, deployed.items)
        return deployed.copy(
            items = items, summary = DeploysModel.summary(DeploysModel.Page.DEPLOYED, items, i) + health(i, items), source = "declaration against docker on each VM",
            note = listOf(declared.note, deployed.note).filter { it.isNotBlank() }.distinct().joinToString("; "),
            sources = (declared.sources + deployed.sources).distinctBy { it.label },
            cols = DeploysModel.compareColumns(DeploysModel.urlCount(items)), chips = DeploysModel.compareChips(), title = "Declared vs Deployed",
        )
    }
}

/**
 * One page over [reads] (kept by the platform, a failed refresh keeps the previous answer): asks for its sources when shown, Deployed again every
 * [DeploysPage.EVERY_MS] while visible, and draws [DeploysScreen].
 */
@Composable
fun DeploysHost(
    page: DeploysModel.Page,
    reads: Map<String, StoresBoard.Read>,
    busy: Boolean,
    visible: Boolean,
    platform: DeploysPlatform,
    refresh: suspend (keys: List<String>, force: Boolean) -> Unit,
    actions: @Composable (StoresBoard.Row) -> Unit = {},
    compare: Boolean = false,
    /** #2481 Containers > Overview draws the same reads as a summary. */
    overview: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var view by remember(page) { mutableStateOf(platform.loadView(page) ?: DeploysModel.VIEWS.first().first) }
    // drift-row logs: container key -> the lines read
    val logs = remember { mutableStateMapOf<String, List<String>>() }
    val version = ContainersSource.version
    val now = remember(reads, tick) { C3Clock.nowMs() }
    val hosts = remember(reads, version) { DeploysPage.hosts(reads) }
    val keys = DeploysPage.keys(hosts)
    LaunchedEffect(page, keys, visible) {
        if (!visible) return@LaunchedEffect
        ContainersSource.refresh(platform.src, platform.published)
        refresh(keys, false)
        while (true) {
            delay(DeploysPage.EVERY_MS)
            refresh(keys, true)
            tick++
        }
    }
    val input = remember(reads, version, now) { DeploysPage.input(reads, hosts, ContainersSource.current(), now) }
    val declaration = ContainersSource.status
    val ui = remember(page, input, busy, compare, declaration) {
        (if (compare) DeploysPage.compareUi(input, reads, busy) else DeploysPage.ui(page, input, reads, busy)).let { it.copy(sources = listOfNotNull(declaration) + it.sources) }
    }
    if (overview) return DeployOverview(ui) { scope.launch { ContainersSource.refresh(platform.src, platform.published); refresh(keys, true); tick++ } }
    DeploysScreen(
        ui, view,
        onView = { view = it; platform.saveView(page, it) },
        onRefresh = { scope.launch { ContainersSource.refresh(platform.src, platform.published); refresh(keys, true); tick++ } },
        hostNote = { DeploysModel.hostNote(input.installed, input.hosts, it) },
        onExport = platform.export,
        onLine = { act ->
            // "logs:<host>/<container>": the route the Containers sheet reads
            if (act.startsWith("logs:")) {
                val at = act.removePrefix("logs:")
                logs[at] = listOf("reading...")
                scope.launch {
                    logs[at] = when (val r = platform.src.get("/files/logs/${StoresBoard.apiHostId(at.substringBefore('/'))}/${at.substringAfter('/')}?lines=80")) {
                        is FleetLive.Result.Body -> (StoresBoard.obj(r.text)?.get("content")?.let { (it as? JsonPrimitive)?.content } ?: r.text).replace(DeploysPage.ANSI, "").lines()
                        is FleetLive.Result.Failed -> listOf("logs not read: ${r.why}")
                    }
                }
            }
        },
        onOpenUrl = platform.openUrl,
        detailSections = { item ->
            if ((page != DeploysModel.Page.DEPLOYED && !compare) || item.kind !in setOf(DeploysModel.Kind.CONTAINER, DeploysModel.Kind.UNDECLARED)) emptyList()
            else listOfNotNull(
                StoresBoard.Section("Open", listOfNotNull(
                    StoresBoard.Line(StoresBoard.Tone.NONE, "Open logs", act = "logs:${item.host}/${item.name}"),
                    item.detail.url.takeIf { it.isNotBlank() }?.let { StoresBoard.Line(StoresBoard.Tone.NONE, "Open declaration", url = it) },
                )),
                logs["${item.host}/${item.name}"]?.let { l -> StoresBoard.Section("Logs", l.map { StoresBoard.Line(StoresBoard.Tone.NONE, it) }) },
            )
        },
        // Stop now / Start and the other gated actions of a container: the same paths Deploys offered
        detailExtra = actions,
    )
}

/**
 * #2464 Webapps-Wasm / Webapps-JS: the Declared | Deployed switch over [DeploysScreen]. Declared rows come from the declaration, the
 * live column from one HTTP check per page, again every [DeploysPage.EVERY_MS] on Deployed and on Check now.
 */
@Composable
fun DeployWebappsHost(shelf: DeployWebapps.Shelf, visible: Boolean, platform: DeploysPlatform) {
    val scope = rememberCoroutineScope()
    var page by remember(shelf) { mutableStateOf(DeploysModel.Page.DECLARED) }
    var view by remember(shelf, page) { mutableStateOf(platform.loadView(page)?.substringBefore('|') ?: DeploysModel.VIEWS.first().first) }
    var probes by remember(shelf) { mutableStateOf<Map<String, DeployWebapps.Probe>>(emptyMap()) }
    var checked by remember(shelf) { mutableLongStateOf(0L) }
    var busy by remember(shelf) { mutableStateOf(false) }
    val doc = remember { DeployWebapps.parse(C3Data.document(C3Doc.WEBAPPS_DECLARED)) }
    suspend fun check() {
        busy = true
        DeployWebapps.probeUrls(doc.of(shelf)).forEach { u -> probes = probes + (u to platform.probe(u)) }
        checked = C3Clock.nowMs()
        busy = false
    }
    LaunchedEffect(shelf, page, visible) {
        if (!visible) return@LaunchedEffect
        if (checked == 0L) check()
        while (true) { delay(DeploysPage.EVERY_MS); check() }
    }
    val items = DeployWebapps.items(page, shelf, doc, probes)
    val ui = DeploysUi(
        page, items, DeployWebapps.summary(page, items), if (checked > 0) StoresBoard.clock(checked) else "checking...",
        "from the web declarations \u00B7 HTTP check per page", "", busy, shelf = shelf, nowS = C3Clock.nowMs() / 1000,
    )
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH)) {
            DeploysModel.Page.entries.forEach { p -> DeployChip(if (p == DeploysModel.Page.DECLARED) "Declared" else "Deployed", page == p, DeploysTags.mode(p.id)) { page = p } }
        }
        DeploysScreen(ui, view, onView = { view = it }, onRefresh = { scope.launch { check() } }, hostNote = { "" }, onExport = platform.export, onOpenUrl = platform.openUrl)
    }
}
