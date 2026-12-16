package com.diegonmarcos.superapp.appstore

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * #2141 THE DRIVE SUB-PAGE of the Cloud page: Overview (three tiles for the phone and three for the cloud: Storage, Memory, CPU) and
 * Processes (one table of apps, Cloud and Phone, sortable by every column, with the [All | Running | Idle] and [All | Cloud | Phone]
 * segments). The rules are [DriveModel]; the phone reads are [DrivePhone]; the cloud reads are [DriveCloud] (stored on disk, drawn at once
 * with "as of HH:MM", kept with the real error when a refresh fails). A figure that needs a grant says "needs <grant>", never 0.
 */
internal class DriveState {
    var tab by mutableStateOf(OVERVIEW)
    var phone by mutableStateOf<DrivePhone.Snapshot?>(null)
    var phoneBusy by mutableStateOf(false)
    var phoneError by mutableStateOf<String?>(null)
    var cloud by mutableStateOf(StoreStale.Shown<DriveModel.Cloud>())
    var run by mutableStateOf(DriveModel.RunFilter.ALL)
    var kind by mutableStateOf(DriveModel.KindFilter.ALL)
    var column by mutableStateOf(DriveModel.Column.TOTAL)
    var descending by mutableStateOf(true)
    var fleetOnly by mutableStateOf(true)
    var limit by mutableStateOf(DrivePage.PAGE_ROWS)
    var tick by mutableStateOf(0)
    /** #2141 what the fleet apps reported about themselves (process/self), and why the others did not; filled by Measure, never by a timer. */
    var reports by mutableStateOf<Map<String, DriveModel.Report>>(emptyMap())
    var silent by mutableStateOf<Map<String, String>>(emptyMap())
    var measuring by mutableStateOf(false)
    var measuredAt by mutableStateOf<Long?>(null)
    var terminalBusy by mutableStateOf(false)
    var terminalNote by mutableStateOf<String?>(null)
    companion object { const val OVERVIEW = "overview"; const val PROCESSES = "processes" }
}

internal object DrivePage {
    const val PAGE_ROWS = 150
    private const val CLOUD_REFRESH_MS = 60_000L
    private val GREEN = 0xFF68D391.toInt()
    private val RED = 0xFFF56565.toInt()
    private val AMBER = 0xFFED8936.toInt()
    private val BLUE = 0xFF63B3ED.toInt()

    fun tag(s: String) = "store-drive:$s"

    /** Column widths in Store dp steps (before SCALE), in [DriveModel.Column] order. */
    private val WIDTH = mapOf(
        DriveModel.Column.NAME to 150, DriveModel.Column.TYPE to 52, DriveModel.Column.STATE to 150, DriveModel.Column.TOTAL to 84,
        DriveModel.Column.APK to 90, DriveModel.Column.DATA to 84, DriveModel.Column.CACHE to 84, DriveModel.Column.MEMORY to 112,
        DriveModel.Column.CPU to 72, DriveModel.Column.LAST_USED to 100)

    @Composable
    private fun Tx(text: String, color: Int = Ink.WHITE, size: Float = StoreDensity.T_META, bold: Boolean = false, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) =
        Text(text, color = color.ink(), fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, modifier = modifier, maxLines = lines, overflow = TextOverflow.Ellipsis)

    @Composable
    private fun Chip(label: String, on: Boolean, tag: String, onTap: () -> Unit) {
        Text(label, color = (if (on) Ink.WHITE else Ink.DIM).ink(), fontSize = StoreDensity.T_CAPTION.sp, maxLines = 1,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.testTag(tag).tap(onTap).background((if (on) Ink.BLUE_FILL else Ink.GREY_FILL).ink())
                .padding(horizontal = sdp(StoreDensity.S8), vertical = sdp(StoreDensity.S4)))
    }

    @Composable
    private fun <T> Segment(title: String, options: List<T>, selected: T, label: (T) -> String, tag: String, onSelect: (T) -> Unit) {
        Row(horizontalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S2))) {
            Tx(title, Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.padding(end = sdp(StoreDensity.S6), top = sdp(StoreDensity.S4)))
            for (o in options) Chip(label(o), o == selected, "$tag:${label(o).lowercase()}") { onSelect(o) }
        }
    }

    @Composable
    fun Content(st: DriveState, fleetPkgs: Set<String>) {
        val ctx = LocalContext.current
        // The phone read (IO) and the cloud read: the stored answer first, then live; again on Refresh and every minute while this page is open.
        LaunchedEffect(st.tick) {
            st.phoneBusy = true
            withContext(Dispatchers.IO) { runCatching { DrivePhone.collect(ctx.applicationContext, fleetPkgs) } }.fold(
                { st.phone = it; st.phoneError = null }, { st.phoneError = "${it.javaClass.simpleName}: ${it.message.orEmpty()}" })
            st.phoneBusy = false
        }
        LaunchedEffect(st.tick) {
            while (true) {
                st.cloud = st.cloud.copy(busy = true)
                if (st.cloud.value == null) {
                    val c = withContext(Dispatchers.IO) { runCatching { DriveCloud.cached() } }.getOrNull()
                    st.cloud = StoreStale.cached(st.cloud, c)
                }
                val live = withContext(Dispatchers.IO) { runCatching { DriveCloud.live(ctx.applicationContext) } }
                st.cloud = StoreStale.live(st.cloud, live, FeedViewer::explain)
                delay(CLOUD_REFRESH_MS)
            }
        }
        Column(Modifier.fillMaxWidth().testTag("store-drive"), verticalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S6))) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S4))) {
                Tx(if (st.phoneBusy) "reading the phone…" else "", Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.weight(1f).padding(start = sdp(StoreDensity.S8), top = sdp(StoreDensity.S4)))
                Tx("refresh", BLUE, StoreDensity.T_CAPTION, bold = true, modifier = Modifier.testTag(tag("refresh")).tap { GhActions.clearBlock(); st.tick++ }.padding(vertical = sdp(StoreDensity.S4)))
            }
            st.phoneError?.let { Tx("Phone read failed: $it", AMBER, StoreDensity.T_CAPTION, modifier = Modifier.testTag(tag("phone-error"))) }
            if (st.tab == DriveState.OVERVIEW) Overview(ctx, st) else Processes(st)
        }
    }

    /** The cloud half's status: as-of time, which leg served it, the banner with the real errors, and the user-initiated terminal fallback. */
    @Composable
    private fun CloudStatus(ctx: Context, st: DriveState, now: Long) {
        val c = st.cloud
        Tx(StoreStale.line(c, now) + (DriveCloud.servedBy?.takeIf { c.value != null }?.let { " · via $it" } ?: ""), Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.testTag(tag("cloud:asof")))
        StoreStale.banner(c, now)?.let { Tx(it, AMBER, StoreDensity.T_CAPTION, modifier = Modifier.testTag(tag("cloud:banner"))) }
        if (c.error != null) {
            Tx(if (st.terminalBusy) "asking a fleet terminal to fetch it…" else "Fetch via Cloud Terminal", BLUE, StoreDensity.T_CAPTION, bold = true,
                modifier = Modifier.testTag(tag("cloud:terminal")).tap {
                    if (!st.terminalBusy) {
                        st.terminalBusy = true; st.terminalNote = null
                        kotlin.concurrent.thread(name = "drive-terminal") {
                            val r = runCatching { DriveCloud.viaTerminal(ctx.applicationContext) }
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                r.onSuccess { st.cloud = StoreStale.Shown(it.value, it.at, null, false, false) }
                                r.onFailure { st.terminalNote = it.message }
                                st.terminalBusy = false
                            }
                        }
                    }
                }.padding(vertical = sdp(StoreDensity.S4)))
            st.terminalNote?.let { Tx(it, RED, StoreDensity.T_CAPTION, modifier = Modifier.testTag(tag("cloud:terminal-note"))) }
        }
    }

    /** Measure: ask the fleet apps for their own memory and CPU (on demand: it starts their processes), with who answered and who did not. */
    @Composable
    private fun MeasureLine(st: DriveState, fleetPkgs: Set<String>) {
        val ctx = LocalContext.current
        Tx(if (st.measuring) "asking the fleet apps…" else "Measure fleet apps", BLUE, StoreDensity.T_CAPTION, bold = true,
            modifier = Modifier.testTag(tag("measure")).tap {
                if (!st.measuring) {
                    st.measuring = true
                    kotlin.concurrent.thread(name = "drive-measure") {
                        val m = runCatching { DrivePhone.measure(ctx.applicationContext, fleetPkgs) }
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            m.onSuccess { st.reports = it.reports; st.silent = it.silent; st.measuredAt = System.currentTimeMillis() }
                            st.measuring = false
                        }
                    }
                }
            }.padding(vertical = sdp(StoreDensity.S4)))
        st.measuredAt?.let { at ->
            Tx("${st.reports.size} of ${fleetPkgs.size} fleet apps reported at ${StoreStale.clockText(at / 1000)}; each app reports itself, no ADB" +
                if (st.silent.isNotEmpty()) ". No report: " + st.silent.entries.take(4).joinToString("; ") { "${it.key.substringAfterLast('.')} (${it.value})" } + if (st.silent.size > 4) " and ${st.silent.size - 4} more" else "" else "",
                Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.testTag(tag("measured")))
        }
    }

    // ── Overview ─────────────────────────────────────────────────────────────

    @Composable
    private fun TileView(t: DriveModel.Tile, modifier: Modifier) {
        val pct = t.percent
        val color = when { pct == null -> Ink.DIM; pct >= 90 -> RED; pct >= 70 -> AMBER; else -> GREEN }
        Column(modifier.testTag(tag("tile:${t.id}")).background(Ink.CARD.ink()).padding(sdp(StoreDensity.S8)), verticalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S2))) {
            Tx(t.title.uppercase(), Ink.DIM, StoreDensity.T_MICRO, bold = true)
            Tx(t.headline(), if (t.needs != null) AMBER else color, if (t.needs != null) StoreDensity.T_BODY else StoreDensity.T_HEAD, bold = true, lines = 2)
            Box(Modifier.fillMaxWidth().height(sdp(StoreDensity.S4)).background(Ink.GREY_FILL.ink())) {
                if (pct != null) Box(Modifier.fillMaxWidth((pct / 100.0).toFloat().coerceIn(0f, 1f)).height(sdp(StoreDensity.S4)).background(color.ink()))
            }
            val f = t.figures()
            if (f.isNotEmpty()) Tx(f, Ink.WHITE, StoreDensity.T_CAPTION, lines = 2)
            if (t.used != null && t.detail.isNotEmpty()) Tx(t.detail, Ink.DIM, StoreDensity.T_MICRO, lines = 3)
        }
    }

    @Composable
    private fun Tiles(tiles: List<DriveModel.Tile>) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S6))) { for (t in tiles) TileView(t, Modifier.weight(1f)) }
    }

    @Composable
    private fun Overview(ctx: Context, st: DriveState) {
        val now by rememberNowState()
        Tx("Phone", Ink.WHITE, StoreDensity.T_TITLE, bold = true)
        val p = st.phone
        if (p == null) Tx(if (st.phoneBusy) "reading the phone…" else "not read yet", Ink.DIM, StoreDensity.T_CAPTION) else {
            Tiles(p.tiles.map { if (it.id == "phone-cpu") DriveModel.phoneCpuTile(st.reports.values, p.fleetPkgs.size, Runtime.getRuntime().availableProcessors()) else it })
            Tx("Usage access: " + if (p.usageAccess) "granted (storage of every app and last used are read)" else "not granted: other apps' storage and last used need it",
                if (p.usageAccess) GREEN else AMBER, StoreDensity.T_CAPTION, modifier = Modifier.testTag(tag("usage-access")))
            if (!p.usageAccess) Tx("Grant usage access", BLUE, StoreDensity.T_CAPTION, bold = true,
                modifier = Modifier.testTag(tag("usage-grant")).tap { runCatching { ctx.startActivity(DrivePhone.usageAccessIntent(ctx)) } }.padding(vertical = sdp(StoreDensity.S4)))
            MeasureLine(st, p.fleetPkgs)
            Tx("read ${StoreStale.clockText(p.at / 1000)}", Ink.DIM, StoreDensity.T_MICRO)
        }
        Tx("Cloud (the fleet's VMs)", Ink.WHITE, StoreDensity.T_TITLE, bold = true, modifier = Modifier.padding(top = sdp(StoreDensity.S8)))
        val c = st.cloud
        CloudStatus(ctx, st, now)
        c.value?.let { cloud ->
            Tiles(DriveModel.cloudTiles(cloud))
            for (v in cloud.vms) {
                Row(Modifier.fillMaxWidth().testTag(tag("vm:${v.vm}")).background(Ink.CARD.ink()).padding(horizontal = sdp(StoreDensity.S8), vertical = sdp(StoreDensity.S4))) {
                    Tx(v.vm, Ink.WHITE, bold = true, modifier = Modifier.weight(1f), lines = 1)
                    Tx(if (!v.reachable) "unreachable: ${v.error ?: "no answer"}" else
                        "CPU ${v.cpuPct?.let(DriveModel::percent) ?: "—"} · RAM ${figure(v.memUsed, v.memTotal)} · disk ${figure(v.diskUsed, v.diskTotal)}",
                        if (v.reachable) Ink.DIM else RED, StoreDensity.T_CAPTION, lines = 2)
                }
            }
        }
    }

    private fun figure(used: Long?, total: Long?) = if (used == null || total == null) "—" else "${DriveModel.bytes(used)} / ${DriveModel.bytes(total)}"

    @Composable
    private fun rememberNowState(): androidx.compose.runtime.State<Long> {
        val now = remember { mutableStateOf(System.currentTimeMillis() / 1000) }
        LaunchedEffect(Unit) { while (true) { delay(15_000); now.value = System.currentTimeMillis() / 1000 } }
        return now
    }

    // ── Processes ────────────────────────────────────────────────────────────

    @Composable
    private fun Processes(st: DriveState) {
        val now by rememberNowState()
        val rows = DriveModel.applyReports(st.phone?.rows.orEmpty(), st.reports) + (st.cloud.value?.rows.orEmpty())
        val shown = DriveModel.view(rows, st.run, st.kind, st.column, st.descending, st.fleetOnly)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S12))) {
            Segment("State", DriveModel.RunFilter.values().toList(), st.run, { it.label }, tag("run")) { st.run = it; st.limit = PAGE_ROWS }
            Segment("Type", DriveModel.KindFilter.values().toList(), st.kind, { it.label }, tag("kind")) { st.kind = it; st.limit = PAGE_ROWS }
            Segment("Phone apps", listOf(true, false), st.fleetOnly, { if (it) "Fleet" else "All installed" }, tag("scope")) { st.fleetOnly = it; st.limit = PAGE_ROWS }
        }
        val c = st.cloud
        val ctx = LocalContext.current
        CloudStatus(ctx, st, now)
        val p = st.phone
        if (p != null && !p.usageAccess) Tx("Storage, standby state and last used of other apps need usage access (Overview > Grant usage access).",
            AMBER, StoreDensity.T_CAPTION, modifier = Modifier.testTag(tag("grants")))
        if (p != null) MeasureLine(st, p.fleetPkgs)
        Tx("${shown.size} of ${rows.size} apps · sorted by ${st.column.label} ${if (st.descending) "descending" else "ascending"}", Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.testTag(tag("count")))
        Column(Modifier.horizontalScroll(rememberScrollState()).testTag(tag("table"))) {
            Row(Modifier.background(Ink.RULE.ink())) {
                for (col in DriveModel.Column.values()) {
                    val on = st.column == col
                    Tx(col.label + if (on) (if (st.descending) " ▼" else " ▲") else "", if (on) Ink.WHITE else Ink.DIM, StoreDensity.T_CAPTION, bold = true,
                        modifier = Modifier.width(sdp(WIDTH.getValue(col))).testTag(tag("col:${col.name.lowercase()}"))
                            .tap { if (st.column == col) st.descending = !st.descending else { st.column = col; st.descending = col.numeric }; st.limit = PAGE_ROWS }
                            .padding(horizontal = sdp(StoreDensity.S4), vertical = sdp(StoreDensity.S6)), lines = 1)
                }
            }
            for (r in shown.take(st.limit)) Row(Modifier.testTag(tag("row:${r.id}")).background(Ink.CARD.ink())) {
                for (col in DriveModel.Column.values()) {
                    val t = DriveModel.cellText(r, col, now * 1000)
                    val needs = t.startsWith("needs ")
                    val color = when {
                        needs -> AMBER
                        col == DriveModel.Column.STATE -> if (r.run.v == DriveModel.Run.RUNNING) GREEN else Ink.DIM
                        col == DriveModel.Column.NAME -> Ink.WHITE
                        t == DriveModel.DASH -> Ink.DIM
                        else -> Ink.WHITE
                    }
                    Tx(t, color, StoreDensity.T_CAPTION, bold = col == DriveModel.Column.NAME, modifier = Modifier.width(sdp(WIDTH.getValue(col))).padding(horizontal = sdp(StoreDensity.S4), vertical = sdp(StoreDensity.S4)), lines = 2)
                }
            }
        }
        if (shown.size > st.limit) Tx("show ${shown.size - st.limit} more", BLUE, StoreDensity.T_CAPTION, bold = true,
            modifier = Modifier.testTag(tag("more")).tap { st.limit += PAGE_ROWS }.padding(vertical = sdp(StoreDensity.S6)))
        if (rows.isEmpty()) Tx(if (st.phoneBusy || c.busy) "reading…" else "No rows yet: nothing was read from the phone or the cloud.", Ink.DIM, StoreDensity.T_CAPTION)
    }
}
