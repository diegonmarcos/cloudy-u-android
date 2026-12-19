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
        HealthPageScreen(
            HealthPageUi(board, now, HealthStore.busy, if (page == HealthBoard.ENGINES) HealthStore.note else ""),
            onRefresh = { scope.launch { HealthStore.refresh(ctx, paths, force = true) } },
            onOpen = { target, rowId -> HealthStore.focus = rowId; pager()?.openPage(HealthBoard.pageId(target)) },
            onAction = { row -> scope.launch { HealthStore.note = "asking the API to run ${row.title}..."; HealthStore.note = HealthActions.run(ctx, row) } },
            onOpenUrl = { url -> (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(url) },
            focus = HealthStore.focus,
            onFocusTaken = { HealthStore.focus = null },
            report = report,
        )
    }

    companion object {
        private const val ARG_PAGE = "page"

        /** [page] is one of [HealthBoard.PAGES]: the declared page ops_health_<page>. */
        fun newInstance(page: String) = HealthPageFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, page) } }
    }
}

/** #2206 the alert channels the declared layout puts under Network, Stores and Obsv: the c3_* channels when the catalogue carries them, else the legacy topics the layout maps there (the apps and websites post their own state through the prober). */
internal fun postChannels(): List<HealthBoard.PostChannel> {
    val placed = Alerts.parseBaked(Declarations.alertChannels, "").channels.filter { it.section != "apps" && it.section != "websites" && it.section != "infra" }
    return (placed.filter { it.kind == "c3-channel" }.ifEmpty { placed }).map { HealthBoard.PostChannel(it.name, it.section, it.group) }
}
