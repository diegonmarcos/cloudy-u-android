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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.cloudc3.cloud.OpsOutcome
import com.diegonmarcos.cloudc3.cloud.Services
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.launch

/** Everything one Health page draws: the built board, the clock its ages are told against, the refresh in flight and the last action's answer. */
data class HealthPageUi(val board: HealthBoard.Board, val now: Long, val busy: Boolean = false, val note: String = "")

/** Where a row's detail is drawn: the bottom sheet on the phone, inline in a render test. */
typealias HealthDetailHost = @Composable (onDismiss: () -> Unit, content: @Composable () -> Unit) -> Unit

private val DOT = 10.dp

@Composable
private fun ink(t: HealthBoard.Tone): Color {
    val p = LocalKitPalette.current
    return when (t) {
        HealthBoard.Tone.DOWN -> p.bad
        HealthBoard.Tone.WARN -> p.warn
        HealthBoard.Tone.UP -> p.ok
        HealthBoard.Tone.UNKNOWN -> p.textSecondary
    }
}

/** The status dot: filled in the state's colour, a hollow ring when the state was not read; the state's word is its description. */
@Composable
private fun StateDot(t: HealthBoard.Tone, tag: String? = null, word: String = t.word) {
    val c = ink(t)
    Box(
        Modifier.padding(end = KitStoreRow.gap).size(DOT).clip(CircleShape)
            .then(if (t == HealthBoard.Tone.UNKNOWN) Modifier.border(1.5.dp, c, CircleShape) else Modifier.background(c))
            .semantics { contentDescription = word }
            .then(if (tag == null) Modifier else Modifier.testTag(tag)),
    )
}

/** A count that is also the state filter: lit when it is the chosen state; [onClick] null draws the count only. */
@Composable
private fun StatePill(label: String, on: Boolean, tag: String, onClick: (() -> Unit)?) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Text(
        label, color = if (on) p.tileInk else p.textPrimary, fontSize = KitStoreRow.caption, maxLines = 1,
        modifier = Modifier.padding(end = KitStoreRow.tight).background(if (on) p.accent else p.surface, shape).border(1.dp, p.hairline, shape)
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight).testTag(tag),
    )
}

@Composable
private fun Caption(text: String, color: Color = LocalKitPalette.current.textSecondary, tag: String? = null) {
    Text(text, color = color, fontSize = KitStoreRow.caption, modifier = Modifier.padding(top = 2.dp).then(if (tag == null) Modifier else Modifier.testTag(tag)))
}

/** The ONE header of every Health page: verdict or page name, as-of stamp, the real refresh errors, the counts (the state filter), Refresh. */
@Composable
private fun HealthHeader(ui: HealthPageUi, filter: HealthBoard.Tone?, onFilter: ((HealthBoard.Tone?) -> Unit)?, onRefresh: () -> Unit, report: ReportController?) {
    val p = LocalKitPalette.current
    val b = ui.board
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Column(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.padV)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateDot(b.tone)
            Text(b.headline, color = if (b.page == HealthBoard.SUMMARY) ink(b.tone) else p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.weight(1f).testTag(HealthPageTags.HEADLINE))
            Text(if (ui.busy) "Refreshing..." else "Refresh", color = p.tileInk, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(if (ui.busy) p.textSecondary else p.accent, shape).clickable(enabled = !ui.busy, onClick = onRefresh)
                    .padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(HealthPageTags.REFRESH))
        }
        Caption(HealthBoard.stampText(b.stamp, ui.now), tag = HealthPageTags.STAMP)
        if (b.probe.isNotBlank()) Caption(b.probe, tag = HealthPageTags.PROBE)
        if (b.stamp.errors.isNotEmpty()) Column(Modifier.testTag(HealthPageTags.ERRORS)) {
            b.stamp.errors.take(MAX_ERRORS).forEach { Caption("refresh failed, $it", p.warn) }
            if (b.stamp.errors.size > MAX_ERRORS) Caption("and ${b.stamp.errors.size - MAX_ERRORS} more sources failed", p.warn)
        }
        if (ui.note.isNotBlank()) Caption(ui.note, p.warn, HealthPageTags.NOTE)
        // Summary only: the report of ALL five pages (Export .md, Copy)
        if (b.page == HealthBoard.SUMMARY && report != null) ReportBar(report, Modifier.padding(top = KitStoreRow.tight))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = KitStoreRow.gap)) {
            if (onFilter != null) StatePill("All ${b.counts.values.sum()}", filter == null, HealthPageTags.filter(null)) { onFilter(null) }
            HealthBoard.Tone.values().forEach { t ->
                StatePill("${t.word} ${b.counts[t] ?: 0}", onFilter != null && filter == t, HealthPageTags.filter(t), onFilter?.let { f -> { f(t) } })
            }
        }
    }
}

private const val MAX_ERRORS = 3

@Composable
private fun GroupHeader(group: String, rows: List<HealthBoard.Row>) {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().background(p.surfaceSelected).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(HealthPageTags.group(group)),
        verticalAlignment = Alignment.CenterVertically) {
        Text(group, color = p.accent, fontSize = KitStoreRow.meta, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(HealthBoard.countsText(HealthBoard.counts(rows)), color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1)
    }
}

/** The ONE row of every Health page: status dot, title, one-line reason, right-aligned time or metric, chevron. */
@Composable
fun HealthRow(r: HealthBoard.Row, onClick: () -> Unit) {
    val p = LocalKitPalette.current
    val loud = r.tone == HealthBoard.Tone.DOWN || r.tone == HealthBoard.Tone.WARN
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(HealthPageTags.row(r.id))) {
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.padV), verticalAlignment = Alignment.CenterVertically) {
            StateDot(r.tone, HealthPageTags.dot(r.id), r.stateWord)
            Column(Modifier.weight(1f)) {
                Text(r.title, color = p.textPrimary, fontSize = KitStoreRow.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(r.reason, color = if (loud) ink(r.tone) else p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (r.metric.isNotBlank()) Text(r.metric, color = p.textSecondary, fontSize = KitStoreRow.caption, maxLines = 1, modifier = Modifier.padding(start = KitStoreRow.gap))
            Text("\u203A", color = p.textSecondary, fontSize = KitStoreRow.title, modifier = Modifier.padding(start = KitStoreRow.gap))
        }
        Box(Modifier.fillMaxWidth().padding(start = KitStoreRow.padH).height(1.dp).background(p.hairline))
    }
}

/** The ONE detail of every row: state, the whole reason, every fact of the row, and the row's action or link when it has one. */
@Composable
fun HealthDetail(r: HealthBoard.Row, onAction: () -> Unit, onOpenUrl: (String) -> Unit, onClose: () -> Unit) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.gap)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp).testTag(HealthPageTags.DETAIL)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateDot(r.tone, null, r.stateWord)
            Text(r.title, color = p.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("Close", color = p.accent, fontSize = KitStoreRow.body, modifier = Modifier.clickable(onClick = onClose).padding(KitStoreRow.tight).testTag(HealthPageTags.DETAIL_CLOSE))
        }
        Caption(listOf(r.stateWord, HealthBoard.label(r.page), r.group, r.metric).filter { it.isNotBlank() }.distinct().joinToString(" · "), ink(r.tone))
        Text(r.reason, color = p.textPrimary, fontSize = KitStoreRow.body, modifier = Modifier.padding(top = KitStoreRow.tight, bottom = KitStoreRow.gap))
        r.facts.forEach { f ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).testTag(HealthPageTags.fact(f.key))) {
                Text(f.key, color = p.textSecondary, fontSize = KitStoreRow.caption, modifier = Modifier.width(120.dp).padding(end = KitStoreRow.gap))
                Text(f.value, color = p.textPrimary, fontSize = KitStoreRow.caption, modifier = Modifier.weight(1f))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.hairline))
        }
        Row(Modifier.padding(top = KitStoreRow.padV, bottom = 24.dp)) {
            if (r.action.isNotBlank()) Text(r.action, color = p.tileInk, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(end = KitStoreRow.gap).background(p.accent, shape).clickable(onClick = onAction).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(HealthPageTags.DETAIL_ACTION))
            if (r.url.isNotBlank()) Text("Open", color = p.accent, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold,
                modifier = Modifier.border(1.dp, p.accent, shape).clickable { onOpenUrl(r.url) }.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight).testTag(HealthPageTags.DETAIL_OPEN))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val p = LocalKitPalette.current
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface, contentColor = p.textPrimary) { content() }
}

/**
 * One Health page (#2155): the header, then the rows by group. Navigation between the five pages is the shared navbar's (they are declared
 * pages); this screen holds only the state filter (the header counts) and the detail of the tapped row. On Summary a tap opens the row's own
 * page through [onOpen] (an area row opens the page, a problem row opens its detail there); on the four area pages it opens the detail here.
 */
@Composable
fun HealthPageScreen(
    ui: HealthPageUi,
    onRefresh: () -> Unit,
    onOpen: (page: String, rowId: String?) -> Unit,
    onAction: (HealthBoard.Row) -> Unit = {},
    onOpenUrl: (String) -> Unit = {},
    focus: String? = null,
    onFocusTaken: () -> Unit = {},
    detailHost: HealthDetailHost = { onDismiss, content -> HealthSheet(onDismiss, content) },
    report: ReportController? = null,
    /** #2248 what a view draws above the rows (Infra > Overview, Network > Topology); the rows, the header and the detail are unchanged. */
    top: LazyListScope.() -> Unit = {},
) {
    val b = ui.board
    val summary = b.page == HealthBoard.SUMMARY
    var filter by remember(b.page) { mutableStateOf<HealthBoard.Tone?>(null) }
    var open by remember(b.page) { mutableStateOf<String?>(null) }
    LaunchedEffect(focus, b.rows.size) {
        if (!summary && focus != null && b.rows.any { it.id == focus }) { open = focus; onFocusTaken() }
    }
    val shown = remember(b.rows, filter, summary) { HealthBoard.grouped(HealthBoard.filter(b.rows, if (summary) null else filter)) }
    val onFilter: ((HealthBoard.Tone?) -> Unit)? = if (summary) null else ({ t: HealthBoard.Tone? -> filter = t })
    Column(Modifier.fillMaxSize().testTag(HealthPageTags.ROOT)) {
        HealthHeader(ui, filter, onFilter, onRefresh, report)
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag(HealthPageTags.LIST)) {
            top()
            shown.forEach { (group, rows) ->
                if (group.isNotBlank()) item { GroupHeader(group, rows) }
                items(rows.size) { n ->
                    val r = rows[n]
                    HealthRow(r) {
                        if (!summary) { open = r.id } else if (r.id == HealthBoard.areaRowId(r.page)) { onOpen(r.page, null) } else { onOpen(r.page, r.id) }
                    }
                }
            }
            if (shown.isEmpty()) item {
                Text(if (b.rows.isEmpty()) "Nothing is declared for this page." else "No row is in this state.", color = LocalKitPalette.current.textSecondary, fontSize = KitStoreRow.body,
                    modifier = Modifier.padding(KitStoreRow.padH).testTag(HealthPageTags.EMPTY))
            }
        }
    }
    val row = open?.let { id -> b.rows.firstOrNull { it.id == id } }
    if (row != null) detailHost({ open = null }) { HealthDetail(row, onAction = { onAction(row) }, onOpenUrl = onOpenUrl, onClose = { open = null }) }
}

/** What a row's action sends. Engines only: the allow-listed run of [EnginesModel] (a report kind, the full X-ray, or a test workflow), nothing else. */
object HealthActions {
    fun engineOf(row: HealthBoard.Row): EnginesModel.Engine? = EnginesModel.ENGINES.firstOrNull { "engine:${it.id}" == row.id }

    fun say(what: String, r: OpsOutcome): String = when (r) {
        is OpsOutcome.Ok -> "the API accepted $what: ${r.message.take(160)}"
        is OpsOutcome.Failed -> "the API refused $what: ${r.kind}: ${r.message.lineSequence().first().take(160)}"
    }
}

/** What the Health pages ask of the app around them: the phone's fragment (HealthPageFragment) and the web page each give one. */
interface HealthHost {
    val store: HealthReads
    val keep: HealthKeep
    fun openPage(pageId: String)
    fun openUrl(url: String)
    fun copy(text: String)
    /** The API's answer to a row's Run, as a line to print. */
    suspend fun run(row: HealthBoard.Row): String
    /** The declared containers that run only when asked. */
    fun onDemand(): Set<String>
    /** This device as a source of the path matrix; null where nothing can be measured. */
    suspend fun phoneSource(vms: List<FleetModel.Vm>, publicUrl: String): HealthHeadroom.Source?
    /** The hop-by-hop trace of one public name. */
    suspend fun trace(host: String): List<HealthHeadroom.Hop>
}

/** #2250 the down-containers report above the Containers rows: the phone measures over its ops client, the web page over its fetch. */
@Composable
expect fun DownContainersCard()

/** The public edge the phone times: the C3 API's own declared public route (api_providers.json, service c3-infra-api),
 *  read from the declaration so no fleet host is named here (FleetHostGuardTest). Empty when not declared: the probe then
 *  reports the public leg as not reached instead of timing an undeclared address. */
private val PUBLIC_EDGE: String by lazy {
    Declarations.fleetEndpoints.services.firstOrNull { it.id == "c3-infra-api" }?.publicUrl?.trimEnd('/')?.let { "$it/health" } ?: ""
}

/** One Obsv > Health page over [host]: [page] one of [HealthBoard.PAGES], [view] the #2248 second-row view of Infra or Network ("" = the page itself). */
@Composable
fun HealthBoardPage(page: String, view: String, host: HealthHost) {
    val store = host.store
    val keep = host.keep
    val scope = rememberCoroutineScope()
    val vms = remember { Declarations.fleet.vms.filter { it.wgIp != null } }
    val paths = remember(page) { HealthBoard.sources(page, vms.map { it.id }).map { it.second } }
    LaunchedEffect(page) {
        store.prime(keep, paths)
        store.refresh(keep, paths, force = false)
    }
    val reads = store.reads
    val version = ContainersSource.version
    val now = remember(reads) { C3Clock.nowMs() }
    val board = remember(page, reads, version) { HealthBoard.build(page, HealthBoard.In(vms, ContainersSource.current().entries, reads, now, Declarations.meshPeers, postChannels())) }
    // the report of all five pages: loads what is not loaded (or keeps the cached copy, marked with its as-of), then reads exactly what the pages read
    val report = rememberReport(HealthReport.KIND) {
        val all = HealthBoard.sources(HealthBoard.SUMMARY, vms.map { it.id }).map { it.second }
        store.prime(keep, all)
        store.refresh(keep, all, force = false)
        HealthReport.build(HealthBoard.In(vms, ContainersSource.current().entries, store.reads, C3Clock.nowMs(), Declarations.meshPeers, postChannels()))
    }
    if (page == HealthBoard.INFRA && view in listOf("host", "consumers", "profiler") || page == HealthBoard.NETWORK && view in listOf("paths", "layers", "profiler")) {
        HeadroomView(page, view, vms, host)
        return
    }
    // #2248 Summary (the page Health opens on), Overview (Infra) and Topology (Network) keep every row and draw the redesign above them
    val extra = when (page) {
        HealthBoard.SUMMARY -> HealthHeadroom.infraSources(store.hours) + HealthHeadroom.PATHS
        HealthBoard.INFRA -> HealthHeadroom.infraSources(store.hours)
        HealthBoard.NETWORK -> listOf(HealthHeadroom.PATHS, HealthBoard.WIREGUARD)
        else -> emptyList()
    }
    val top: LazyListScope.() -> Unit = when (page) {
        HealthBoard.SUMMARY -> summaryTop(vms, host)
        HealthBoard.INFRA -> infraTop(vms, "Infra", "Overview", host)
        HealthBoard.NETWORK -> networkTop(vms, reads, host)
        HealthBoard.CONTAINERS -> ({ item { DownContainersCard() } })   // #2250 the down-containers report, moved here from Home
        else -> ({})
    }
    HealthPageScreen(
        HealthPageUi(board, now, store.busy, if (page == HealthBoard.ENGINES) store.note else ""),
        onRefresh = { scope.launch { store.refresh(keep, (paths + extra).distinct(), force = true) } },
        onOpen = { target, rowId -> store.focus = rowId; host.openPage(HealthBoard.pageId(target)) },
        onAction = { row -> scope.launch { store.note = "asking the API to run ${row.title}..."; store.note = host.run(row) } },
        onOpenUrl = host::openUrl,
        focus = store.focus,
        onFocusTaken = { store.focus = null },
        report = report,
        top = top,
    )
}

/** Reads the extra sources a headroom view needs, cache first, like the page's own. */
@Composable
private fun Load(paths: List<String>, host: HealthHost) {
    val store = host.store
    val keep = host.keep
    LaunchedEffect(paths) {
        store.prime(keep, paths)
        store.refresh(keep, paths, force = false)
    }
}

/** The as-of stamp, the real refresh errors and Refresh of a view's own sources. */
@Composable
private fun ViewHeader(paths: List<String>, host: HealthHost) {
    val store = host.store
    val keep = host.keep
    val scope = rememberCoroutineScope()
    val reads = paths.map { it to store.reads[it] }
    val asOf = reads.mapNotNull { it.second?.takeIf { r -> r.body != null }?.at }.minOrNull() ?: 0L
    Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            HrNote(HealthBoard.stampText(HealthBoard.Stamp(asOf, emptyList(), reads.any { it.second == null }), C3Clock.nowMs()), HealthPageTags.STAMP)
            reads.mapNotNull { (p, r) -> r?.error?.let { "${p.substringBefore('?')}: $it" } }.take(3).forEach { HrNote("refresh failed, $it", color = LocalKitPalette.current.warn) }
        }
        HrPill(if (store.busy) "Refreshing..." else "Refresh", false, HealthPageTags.REFRESH) { scope.launch { store.refresh(keep, paths, force = true) } }
    }
}

/** Health's landing page: the incident banners and the fleet headroom above every Summary row. */
@Composable
private fun summaryTop(vms: List<FleetModel.Vm>, host: HealthHost): LazyListScope.() -> Unit {
    val store = host.store
    fun body(path: String) = store.reads[path]?.body
    val infra = infraTop(vms, "Summary", "", host)
    val paths = remember { listOf(HealthHeadroom.PATHS) }
    Load(paths, host)
    val broken = HealthHeadroom.brokenPaths(HealthHeadroom.parsePaths(body(HealthHeadroom.PATHS))) { id -> vms.firstOrNull { it.id == id }?.alias ?: id }
    val now = C3Clock.nowMs()
    return {
        item { NetBanner(broken, store.netSilencedUntil, now, { store.netSilencedUntil = it }) { host.openPage("ops_health_network_profiler") } }
        infra()
    }
}

@Composable
private fun infraTop(vms: List<FleetModel.Vm>, area: String, view: String, host: HealthHost): LazyListScope.() -> Unit {
    val store = host.store
    fun body(path: String) = store.reads[path]?.body
    val hours = store.hours
    val paths = remember(hours) { HealthHeadroom.infraSources(hours) }
    Load(paths, host)
    val limits = remember { HealthHeadroom.limits(Declarations.uiSectionsJson) }
    val hosts = HealthHeadroom.parseHosts(body(HealthHeadroom.hosts(hours)))
    val problemsOnly = store.problemsOnly
    val now = C3Clock.nowMs()
    return {
        item { Crumb(area, view) }
        item { InfraBanner(hosts.orEmpty(), limits, store.infraSilencedUntil, now, { store.infraSilencedUntil = it }, { host.copy(it) }) { host.openPage("ops_health_infra_profiler") } }
        item { RangeRow(hours, { store.hours = it }, problemsOnly, { store.problemsOnly = it }, { store.problemsOnly = false; store.host = null }) }
        item { HrTitle("Fleet headroom", "headroom, not just up \u00B7 tick = declared floor or limit") }
        if (hosts == null) item { HrNote("No data: host headroom is not read.", HeadroomTags.EMPTY) }
        hosts.orEmpty().filter { !problemsOnly || HealthHeadroom.status(it, limits) !in listOf(HealthHeadroom.Level.OK, HealthHeadroom.Level.UNREAD) }.forEach { h ->
            item { HostCard(h, limits, vms.firstOrNull { it.id == h.vm }?.arch.orEmpty(), h.vm == store.host) { store.host = h.vm; host.openPage("ops_health_infra_host") } }
        }
        item { HrNote("Each bar shows used against capacity with the declared floor or limit tick; the line is the worst metric over the range.") }
    }
}

@Composable
private fun networkTop(vms: List<FleetModel.Vm>, reads: Map<String, HealthBoard.Read>, host: HealthHost): LazyListScope.() -> Unit {
    val store = host.store
    val sources = remember { listOf(HealthHeadroom.PATHS, HealthBoard.WIREGUARD) }
    Load(sources, host)
    val wg = reads[HealthBoard.WIREGUARD]?.body?.let { NetLive.parseWireguard(it) }
    val paths = HealthHeadroom.parsePaths(reads[HealthHeadroom.PATHS]?.body)
    val links = meshLinks(vms, wg, paths)
    val others = deviceLinks(vms, Declarations.meshPeers, wg) + listOfNotNull(edgeLink(vms, paths))
    val broken = HealthHeadroom.brokenPaths(paths) { id -> vms.firstOrNull { it.id == id }?.alias ?: id }
    val now = C3Clock.nowMs()
    val problemsOnly = store.problemsOnly
    return {
        item { Crumb("Network", "Topology") }
        item { NetBanner(broken, store.netSilencedUntil, now, { store.netSilencedUntil = it }) { host.openPage("ops_health_network_profiler") } }
        item { RangeRow(store.hours, { store.hours = it }, problemsOnly, { store.problemsOnly = it }, { store.problemsOnly = false }) }
        item { TopologyMap(links, others, problemsOnly) }
    }
}

/** #2248 the views that are not a row list: Infra > Host detail, Consumers, Profiler; Network > Paths, Layers, Profiler. */
@Composable
private fun HeadroomView(page: String, view: String, vms: List<FleetModel.Vm>, host: HealthHost) {
    val store = host.store
    fun body(path: String) = store.reads[path]?.body
    val hours = store.hours
    val paths = remember(page, hours) { if (page == HealthBoard.INFRA) HealthHeadroom.infraSources(hours) else HealthHeadroom.networkSources() + HealthHeadroom.svcEvents(hours) }
    Load(paths, host)
    val header: @Composable () -> Unit = {
        Column {
            Crumb(HealthBoard.label(page), view.replaceFirstChar { it.uppercase() }.let { if (view == "host") "Host detail" else it })
            ViewHeader(paths, host)
            RangeRow(hours, { store.hours = it }, store.problemsOnly, { store.problemsOnly = it }, { store.problemsOnly = false; store.host = null })
        }
    }
    val events = HealthHeadroom.events(body(HealthHeadroom.EVENTS), body(HealthHeadroom.svcEvents(hours)))
    val now = C3Clock.nowMs()
    if (page == HealthBoard.INFRA) {
        val limits = remember { HealthHeadroom.limits(Declarations.uiSectionsJson) }
        val all = HealthHeadroom.parseHosts(body(HealthHeadroom.hosts(hours)))
        val hosts = if (!store.problemsOnly) all else all?.filter { HealthHeadroom.status(it, limits) !in listOf(HealthHeadroom.Level.OK, HealthHeadroom.Level.UNREAD) }
        val onDemand = remember { host.onDemand() }
        val rows = HealthHeadroom.consumers(body(HealthHeadroom.RESOURCES), body(HealthBoard.SVC_UPTIME), onDemand)
        val folders = ContainersSource.current().entries
        when (view) {
            "host" -> HostDetailScreen(hosts, store.host, events, limits, { store.host = it }, header)
            "consumers" -> ConsumersScreen(hosts, rows, store.host, { store.host = it }, limits, header)
            else -> ProfilerScreen(hosts, rows, events, limits, now, remember { HealthHeadroom.remedies(Declarations.uiSectionsJson) },
                { name -> folders.firstOrNull { it.name == name }?.folder?.takeIf { it.isNotBlank() } }, host::openUrl,
                host::copy, header)
        }
        return
    }
    val netHosts = HealthHeadroom.parseHosts(body(HealthHeadroom.hosts(24)))
    // the range picks how far back the change events of the path suspects go
    val netPaths = HealthHeadroom.parsePaths(body(HealthHeadroom.PATHS))
    when (view) {
        "paths" -> {
            var phone by remember { mutableStateOf<HealthHeadroom.Source?>(null) }
            LaunchedEffect(store.reads[HealthHeadroom.PATHS]?.at) { phone = host.phoneSource(vms, PUBLIC_EDGE) }
            PathsScreen(vms, netPaths, phone, Declarations.meshPeers.peers.filter { it.cls == "device" }.map { it.id }, header)
        }
        "layers" -> LayersScreen(
            HealthHeadroom.layers(body(HealthBoard.WIREGUARD)?.let { NetLive.parseWireguard(it) }, netHosts, netPaths, body(HealthHeadroom.TLS), body(HealthBoard.SVC_UPTIME), body(HealthHeadroom.EDGE)), store.problemsOnly, header)
        else -> {
            val targets = remember { Services.publicServices().map { it.publicUrl.substringBefore('/') }.filter { it.isNotBlank() }.distinct() }
            val target = store.target
            var hops by remember(target) { mutableStateOf<List<HealthHeadroom.Hop>?>(null) }
            LaunchedEffect(target) { if (target != null) hops = host.trace(target) }
            val suspects = if (target == null) emptyList() else HealthHeadroom.pathSuspects(target, events, now, hours * 3_600_000L)
            NetProfilerScreen(targets, target, hops, target != null && hops == null, suspects, { store.target = it }, header)
        }
    }
}

/** #2206 the alert channels the declared layout puts under Network, Stores and Obsv: the c3_* channels when the catalogue carries them, else the legacy topics the layout maps there (the apps and websites post their own state through the prober). */
internal fun postChannels(): List<HealthBoard.PostChannel> {
    val placed = Alerts.parseBaked(Declarations.alertChannels, "").channels.filter { it.section != "apps" && it.section != "websites" && it.section != "infra" }
    return (placed.filter { it.kind == "c3-channel" }.ifEmpty { placed }).map { HealthBoard.PostChannel(it.name, it.section, it.group) }
}
