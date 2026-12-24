package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.os.Bundle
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.cloudc3.cloud.OpsClient
import com.diegonmarcos.cloudc3.cloud.OpsOutcome
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Test tags of the Health pages (#2155): one screen draws all five. */
object HealthPageTags {
    const val ROOT = "health_page"
    const val HEADLINE = "health_headline"
    const val STAMP = "health_stamp"
    const val ERRORS = "health_errors"
    const val REFRESH = "health_refresh"
    const val PROBE = "health_probe"
    const val NOTE = "health_note"
    const val LIST = "health_list"
    const val EMPTY = "health_empty"
    const val DETAIL = "health_detail"
    const val DETAIL_ACTION = "health_detail_action"
    const val DETAIL_OPEN = "health_detail_open"
    const val DETAIL_CLOSE = "health_detail_close"
    /** Summary's Export .md and Copy are [ReportTags] of kind [HealthReport.KIND]. */
    fun filter(tone: HealthBoard.Tone?) = "health_filter_${tone?.id ?: "all"}"
    fun row(id: String) = "health_row_$id"
    fun dot(id: String) = "health_dot_$id"
    fun group(name: String) = "health_group_$name"
    fun fact(key: String) = "health_fact_$key"
}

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

    private fun say(what: String, r: OpsOutcome): String = when (r) {
        is OpsOutcome.Ok -> "the API accepted $what: ${r.message.take(160)}"
        is OpsOutcome.Failed -> "the API refused $what: ${r.kind}: ${r.message.lineSequence().first().take(160)}"
    }

    suspend fun run(ctx: Context, row: HealthBoard.Row): String {
        val e = engineOf(row) ?: return "refused here: ${row.title} has no action"
        val kind = e.kind
        val xray = EnginesModel.xrayRun(kind, EnginesModel.XRAY_FULL_SUBJECT, emptyList())
        val workflow = EnginesModel.dispatchArgs(e.dispatch)
        return withContext(Dispatchers.IO) {
            val bearer = com.diegonmarcos.cloudc3.cloud.C3Bearer.token(ctx)
            when {
                xray != null -> say("${xray.first} (${xray.second})", OpsClient.runReport(xray.first, xray.second, bearer))
                kind != null && EnginesModel.runBody(kind) != null -> say("${e.dir} ($kind)", OpsClient.runEngine(kind, bearer))
                workflow != null -> say("the dispatch of ${workflow.second}", OpsClient.dispatchCard(workflow.second, bearer))
                else -> "refused here: ${e.id} has no allow-listed trigger"
            }
        }
    }
}

/** Obsv > Health > Summary | Infra | Services | Containers | Engines: one fragment, the declared page picks which. */
class HealthPageFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    private fun pager(): PagedFragment? {
        var f: Fragment? = parentFragment
        while (f != null && f !is PagedFragment) f = f.parentFragment
        return f as? PagedFragment
    }

    @Composable
    override fun Content() {
        val page = remember { arguments?.getString(ARG_PAGE)?.takeIf { it in HealthBoard.PAGES } ?: HealthBoard.SUMMARY }
        val ctx = LocalContext.current.applicationContext
        val scope = rememberCoroutineScope()
        val vms = remember { Declarations.fleet.vms.filter { it.wgIp != null } }
        val paths = remember(page) { HealthBoard.sources(page, vms.map { it.id }).map { it.second } }
        LaunchedEffect(page) {
            HealthStore.prime(ctx, paths)
            HealthStore.refresh(ctx, paths, force = false)
        }
        val reads = HealthStore.reads
        val version = ContainersSource.version
        val now = remember(reads) { com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() }
        val board = remember(page, reads, version) { HealthBoard.build(page, HealthBoard.In(vms, ContainersSource.current().entries, reads, now, Declarations.meshPeers, postChannels())) }
        // the report of all five pages: loads what is not loaded (or keeps the cached copy, marked with its as-of), then reads exactly what the pages read
        val report = rememberReport(HealthReport.KIND) {
            val all = HealthBoard.sources(HealthBoard.SUMMARY, vms.map { it.id }).map { it.second }
            HealthStore.prime(ctx, all)
            HealthStore.refresh(ctx, all, force = false)
            HealthReport.build(HealthBoard.In(vms, ContainersSource.current().entries, HealthStore.reads, com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs(), Declarations.meshPeers, postChannels()))
        }
        val view = remember { arguments?.getString(ARG_VIEW).orEmpty() }
        if (page == HealthBoard.INFRA && view in listOf("host", "consumers", "profiler") || page == HealthBoard.NETWORK && view in listOf("paths", "layers", "profiler")) {
            HeadroomView(page, view, vms)
            return
        }
        // #2248 Summary (the page Health opens on), Overview (Infra) and Topology (Network) keep every row and draw the redesign above them
        val extra = when (page) {
            HealthBoard.SUMMARY -> HealthHeadroom.infraSources(HealthStore.hours) + HealthHeadroom.PATHS
            HealthBoard.INFRA -> HealthHeadroom.infraSources(HealthStore.hours)
            HealthBoard.NETWORK -> listOf(HealthHeadroom.PATHS, HealthBoard.WIREGUARD)
            else -> emptyList()
        }
        val top: LazyListScope.() -> Unit = when (page) {
            HealthBoard.SUMMARY -> summaryTop(vms)
            HealthBoard.INFRA -> infraTop(vms, "Infra", "Overview")
            HealthBoard.NETWORK -> networkTop(vms, reads)
            HealthBoard.CONTAINERS -> ({ item { DownContainersCard() } })   // #2250 the down-containers report, moved here from Home
            else -> ({})
        }
        HealthPageScreen(
            HealthPageUi(board, now, HealthStore.busy, if (page == HealthBoard.ENGINES) HealthStore.note else ""),
            onRefresh = { scope.launch { HealthStore.refresh(ctx, (paths + extra).distinct(), force = true) } },
            onOpen = { target, rowId -> HealthStore.focus = rowId; pager()?.openPage(HealthBoard.pageId(target)) },
            onAction = { row -> scope.launch { HealthStore.note = "asking the API to run ${row.title}..."; HealthStore.note = HealthActions.run(ctx, row) } },
            onOpenUrl = { url -> (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(url) },
            focus = HealthStore.focus,
            onFocusTaken = { HealthStore.focus = null },
            report = report,
            top = top,
        )
    }

    private fun openUrl(url: String) { (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(url) }

    /** Reads the extra sources a headroom view needs, cache first, like the page's own. */
    @Composable
    private fun Load(paths: List<String>) {
        val ctx = LocalContext.current.applicationContext
        LaunchedEffect(paths) {
            HealthStore.prime(ctx, paths)
            HealthStore.refresh(ctx, paths, force = false)
        }
    }

    /** The as-of stamp, the real refresh errors and Refresh of a view's own sources. */
    @Composable
    private fun ViewHeader(paths: List<String>) {
        val ctx = LocalContext.current.applicationContext
        val scope = rememberCoroutineScope()
        val reads = paths.map { it to HealthStore.reads[it] }
        val asOf = reads.mapNotNull { it.second?.takeIf { r -> r.body != null }?.at }.minOrNull() ?: 0L
        Row(Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                HrNote(HealthBoard.stampText(HealthBoard.Stamp(asOf, emptyList(), reads.any { it.second == null }), com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()), HealthPageTags.STAMP)
                reads.mapNotNull { (p, r) -> r?.error?.let { "${p.substringBefore('?')}: $it" } }.take(3).forEach { HrNote("refresh failed, $it", color = LocalKitPalette.current.warn) }
            }
            HrPill(if (HealthStore.busy) "Refreshing..." else "Refresh", false, HealthPageTags.REFRESH) { scope.launch { HealthStore.refresh(ctx, paths, force = true) } }
        }
    }

    private fun body(path: String) = HealthStore.reads[path]?.body

    private fun limits() = HealthHeadroom.limits(Declarations.uiSectionsJson)

    private fun copy(ctx: Context, text: String) =
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("evidence", text))

    /** Health's landing page: the incident banners and the fleet headroom above every Summary row. */
    @Composable
    private fun summaryTop(vms: List<FleetModel.Vm>): LazyListScope.() -> Unit {
        val infra = infraTop(vms, "Summary", "")
        val paths = remember { listOf(HealthHeadroom.PATHS) }
        Load(paths)
        val broken = HealthHeadroom.brokenPaths(HealthHeadroom.parsePaths(body(HealthHeadroom.PATHS))) { id -> vms.firstOrNull { it.id == id }?.alias ?: id }
        val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        return {
            item { NetBanner(broken, HealthStore.netSilencedUntil, now, { HealthStore.netSilencedUntil = it }) { pager()?.openPage("ops_health_network_profiler") } }
            infra()
        }
    }

    @Composable
    private fun infraTop(vms: List<FleetModel.Vm>, area: String, view: String): LazyListScope.() -> Unit {
        val ctx = LocalContext.current.applicationContext
        val hours = HealthStore.hours
        val paths = remember(hours) { HealthHeadroom.infraSources(hours) }
        Load(paths)
        val limits = remember { limits() }
        val hosts = HealthHeadroom.parseHosts(body(HealthHeadroom.hosts(hours)))
        val problemsOnly = HealthStore.problemsOnly
        val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        return {
            item { Crumb(area, view) }
            item { InfraBanner(hosts.orEmpty(), limits, HealthStore.infraSilencedUntil, now, { HealthStore.infraSilencedUntil = it }, { copy(ctx, it) }) { pager()?.openPage("ops_health_infra_profiler") } }
            item { RangeRow(hours, { HealthStore.hours = it }, problemsOnly, { HealthStore.problemsOnly = it }, { HealthStore.problemsOnly = false; HealthStore.host = null }) }
            item { HrTitle("Fleet headroom", "headroom, not just up \u00B7 tick = declared floor or limit") }
            if (hosts == null) item { HrNote("No data: host headroom is not read.", HeadroomTags.EMPTY) }
            hosts.orEmpty().filter { !problemsOnly || HealthHeadroom.status(it, limits) !in listOf(HealthHeadroom.Level.OK, HealthHeadroom.Level.UNREAD) }.forEach { h ->
                item { HostCard(h, limits, vms.firstOrNull { it.id == h.vm }?.arch.orEmpty(), h.vm == HealthStore.host) { HealthStore.host = h.vm; pager()?.openPage("ops_health_infra_host") } }
            }
            item { HrNote("Each bar shows used against capacity with the declared floor or limit tick; the line is the worst metric over the range.") }
        }
    }

    @Composable
    private fun networkTop(vms: List<FleetModel.Vm>, reads: Map<String, HealthBoard.Read>): LazyListScope.() -> Unit {
        val sources = remember { listOf(HealthHeadroom.PATHS, HealthBoard.WIREGUARD) }
        Load(sources)
        val wg = reads[HealthBoard.WIREGUARD]?.body?.let { NetLive.parseWireguard(it) }
        val paths = HealthHeadroom.parsePaths(reads[HealthHeadroom.PATHS]?.body)
        val links = meshLinks(vms, wg, paths)
        val others = deviceLinks(vms, Declarations.meshPeers, wg) + listOfNotNull(edgeLink(vms, paths))
        val broken = HealthHeadroom.brokenPaths(paths) { id -> vms.firstOrNull { it.id == id }?.alias ?: id }
        val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        val problemsOnly = HealthStore.problemsOnly
        return {
            item { Crumb("Network", "Topology") }
            item { NetBanner(broken, HealthStore.netSilencedUntil, now, { HealthStore.netSilencedUntil = it }) { pager()?.openPage("ops_health_network_profiler") } }
            item { RangeRow(HealthStore.hours, { HealthStore.hours = it }, problemsOnly, { HealthStore.problemsOnly = it }, { HealthStore.problemsOnly = false }) }
            item { TopologyMap(links, others, problemsOnly) }
        }
    }

    /** #2248 the views that are not a row list: Infra > Host detail, Consumers, Profiler; Network > Paths, Layers, Profiler. */
    @Composable
    private fun HeadroomView(page: String, view: String, vms: List<FleetModel.Vm>) {
        val ctx = LocalContext.current.applicationContext
        val hours = HealthStore.hours
        val paths = remember(page, hours) { if (page == HealthBoard.INFRA) HealthHeadroom.infraSources(hours) else HealthHeadroom.networkSources() + HealthHeadroom.svcEvents(hours) }
        Load(paths)
        val header: @Composable () -> Unit = {
            Column {
                Crumb(HealthBoard.label(page), view.replaceFirstChar { it.uppercase() }.let { if (view == "host") "Host detail" else it })
                ViewHeader(paths)
                RangeRow(hours, { HealthStore.hours = it }, HealthStore.problemsOnly, { HealthStore.problemsOnly = it }, { HealthStore.problemsOnly = false; HealthStore.host = null })
            }
        }
        val events = HealthHeadroom.events(body(HealthHeadroom.EVENTS), body(HealthHeadroom.svcEvents(hours)))
        val now = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
        if (page == HealthBoard.INFRA) {
            val limits = remember { limits() }
            val all = HealthHeadroom.parseHosts(body(HealthHeadroom.hosts(hours)))
            val hosts = if (!HealthStore.problemsOnly) all else all?.filter { HealthHeadroom.status(it, limits) !in listOf(HealthHeadroom.Level.OK, HealthHeadroom.Level.UNREAD) }
            val onDemand = remember {
                runCatching { com.diegonmarcos.cloudc3.cloud.FleetDownLoad.lifecycle() }.getOrDefault(emptyMap()).filterValues { it.kind == "on_demand" }.keys
            }
            val rows = HealthHeadroom.consumers(body(HealthHeadroom.RESOURCES), body(HealthBoard.SVC_UPTIME), onDemand)
            val folders = ContainersSource.current().entries
            when (view) {
                "host" -> HostDetailScreen(hosts, HealthStore.host, events, limits, { HealthStore.host = it }, header)
                "consumers" -> ConsumersScreen(hosts, rows, HealthStore.host, { HealthStore.host = it }, limits, header)
                else -> ProfilerScreen(hosts, rows, events, limits, now, remember { HealthHeadroom.remedies(Declarations.uiSectionsJson) },
                    { name -> folders.firstOrNull { it.name == name }?.folder?.takeIf { it.isNotBlank() } }, ::openUrl,
                    { text -> (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("evidence", text)) }, header)
            }
            return
        }
        val netHosts = HealthHeadroom.parseHosts(body(HealthHeadroom.hosts(24)))
        // the range picks how far back the change events of the path suspects go
        val netPaths = HealthHeadroom.parsePaths(body(HealthHeadroom.PATHS))
        when (view) {
            "paths" -> {
                var phone by remember { mutableStateOf<HealthHeadroom.Source?>(null) }
                LaunchedEffect(HealthStore.reads[HealthHeadroom.PATHS]?.at) { phone = HealthNetProbe.phoneSource(vms, PUBLIC_EDGE) }
                PathsScreen(vms, netPaths, phone, Declarations.meshPeers.peers.filter { it.cls == "device" }.map { it.id }, header)
            }
            "layers" -> LayersScreen(
                HealthHeadroom.layers(body(HealthBoard.WIREGUARD)?.let { NetLive.parseWireguard(it) }, netHosts, netPaths, body(HealthHeadroom.TLS), body(HealthBoard.SVC_UPTIME)), HealthStore.problemsOnly, header)
            else -> {
                val targets = remember { com.diegonmarcos.cloudc3.cloud.Services.publicServices().map { it.publicUrl.substringBefore('/') }.filter { it.isNotBlank() }.distinct() }
                val target = HealthStore.target
                var hops by remember(target) { mutableStateOf<List<HealthHeadroom.Hop>?>(null) }
                LaunchedEffect(target) { if (target != null) hops = HealthNetProbe.trace(target) }
                val suspects = if (target == null) emptyList() else HealthHeadroom.pathSuspects(target, events, now, hours * 3_600_000L)
                NetProfilerScreen(targets, target, hops, target != null && hops == null, suspects, { HealthStore.target = it }, header)
            }
        }
    }

    companion object {
        private const val ARG_PAGE = "page"
        private const val ARG_VIEW = "view"
        /** The public edge the phone times: the C3 API's own declared public route (api_providers.json, service c3-infra-api),
         *  read from the declaration so no fleet host is named here (FleetHostGuardTest). Empty when not declared: the probe then
         *  reports the public leg as not reached instead of timing an undeclared address. */
        private val PUBLIC_EDGE: String by lazy {
            com.diegonmarcos.cloudc3.Declarations.fleetEndpoints.services.firstOrNull { it.id == "c3-infra-api" }?.publicUrl
                ?.trimEnd('/')?.let { "$it/health" } ?: ""
        }

        /** [page] is one of [HealthBoard.PAGES]: the declared page ops_health_<page>; [view] the #2248 second-row view of Infra or Network ("" = the page itself). */
        fun newInstance(page: String, view: String = "") = HealthPageFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, page); putString(ARG_VIEW, view) } }
    }
}

/** #2206 the alert channels the declared layout puts under Network, Stores and Obsv: the c3_* channels when the catalogue carries them, else the legacy topics the layout maps there (the apps and websites post their own state through the prober). */
internal fun postChannels(): List<HealthBoard.PostChannel> {
    val placed = Alerts.parseBaked(Declarations.alertChannels, "").channels.filter { it.section != "apps" && it.section != "websites" && it.section != "infra" }
    return (placed.filter { it.kind == "c3-channel" }.ifEmpty { placed }).map { HealthBoard.PostChannel(it.name, it.section, it.group) }
}
