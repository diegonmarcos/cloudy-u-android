package com.diegonmarcos.superapp.appstore

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.updater.Fleet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * #2131 THE SECOND ROW of the Cloud page: Repos, Commits, Actions, drawn under the first row (the fleet's group tabs). None selected
 * is the page as it always was (nothing of the first row or the page below it is replaced or removed); a tap opens that view in
 * place of the group's list, and a second tap on the same tab closes it again.
 *
 *  - Repos   the repo tree (cloudy-u-android) with file preview, rooted at the chosen app's module folder.
 *  - Commits the commit feed newest first, 30 a page, filtered to the chosen app's folder; a row opens its detail and diff stats.
 *  - Actions the live Actions view: the queue, the running jobs' steps, and each app's latest Ship run with its errors.
 *
 * All reads are [GhActions] (GitHub API, conditional requests, persisted in [RemoteCache]); a failure says which failure it was
 * ([FeedViewer.explain]) and a view never draws a failed read as an empty one.
 * #2141 The three views are the Cloud section's declared Workflow sub-pages (build.json, drawn by the shared top navigation, see [StoreCloudNav]), and EVERY view is stale-while-revalidate ([StoreStale]):
 * the last answer is drawn at once from disk with "as of HH:MM (age)", refreshed in the background, and a failed refresh (rate limit,
 * offline, doze) keeps that data and adds a banner with the real error and when the quota refills.
 */
internal object StoreSubRow {
    const val APPS = "apps"
    const val RUNNING = "running"
    const val BUILDS = "builds"
    const val COMMIT = "commit"
    const val REPOS = "repos"
    /** The Workflow sub-pages, in order: id to label. The #2131 views map onto them: Repos = Repos; Commits = Commit; Actions = Apps (per-app latest Ship run) + Running (queue and jobs); Builds is new. */
    val TABS: List<Pair<String, String>> = listOf(APPS to "Apps", RUNNING to "Running", BUILDS to "Builds", COMMIT to "Commit", REPOS to "Repos")

    fun tabTag(id: String) = "store-subrow:$id"
    fun pageTag(id: String) = "store-subrow:page:$id"
    private const val REFRESH_MS = 30_000L
    /** The per-app Ship list moves slower than the running/queue view. */
    private const val APPS_CYCLE_MS = 120_000L

    private val GREEN = 0xFF68D391.toInt()
    private val RED = 0xFFF56565.toInt()
    private val AMBER = 0xFFED8936.toInt()
    private val BLUE = 0xFF63B3ED.toInt()

    /** The app whose folder the three views are scoped to (null = the whole repo); kept while the row is open. */
    private var scopeDir by mutableStateOf<String?>(null)

    /** One app of the scope chips: its label, module folder and Ship workflow file. */
    class AppRef(val label: String, val dir: String, val workflow: String)

    /** The apps with a module folder, one per Ship workflow, in fleet order. */
    fun appRefs(fleet: List<Fleet.App>): List<AppRef> =
        fleet.mapNotNull { a ->
            val dir = GhActions.moduleDir(a.repoUrl) ?: return@mapNotNull null
            val wf = GhActions.shipWorkflow(a.repoUrl) ?: return@mapNotNull null
            AppRef(a.label, dir, wf)
        }.distinctBy { it.workflow }

    /** The open view. */
    @Composable
    fun Page(id: String, apps: List<AppRef>) {
        Column(Modifier.fillMaxWidth().testTag(pageTag(id)), verticalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S4))) {
            ScopeChips(apps)
            when (id) {
                REPOS -> ReposView()
                COMMIT -> { CommitTable(); CommitsView() }
                APPS, RUNNING, BUILDS -> ActionsView(apps, id)
            }
        }
    }

    // ── shared bits ──────────────────────────────────────────────────────────

    /**
     * One read as a stale-while-revalidate holder ([StoreStale.Shown]): the persisted answer first, then the live one; a failed live read
     * keeps the data and records the explained error (never an empty value standing in for one).
     */
    private class Load<T> {
        var s by mutableStateOf(StoreStale.Shown<T>())
        val value: T? get() = s.value
        val error: String? get() = s.error
        val busy: Boolean get() = s.busy
        /** [onValue] is called with the data of each stage (persisted, then live) so a view that copies it into its own state follows both. */
        suspend fun fetch(onValue: (T) -> Unit = {}, f: () -> T) {
            s = s.copy(busy = true)
            if (s.value == null) {
                val c = withContext(Dispatchers.IO) { runCatching { GhActions.reading(true, f) } }.getOrNull()
                s = StoreStale.cached(s, c)
                s.value?.let(onValue)
            }
            val live = withContext(Dispatchers.IO) { runCatching { GhActions.reading(false, f) } }
            s = StoreStale.live(s, live, FeedViewer::explain)
            s.value?.let(onValue)
        }
    }

    /** A clock that ticks every 15 s so "(5 min ago)" stays true while a view is open. */
    @Composable
    private fun rememberNow(): State<Long> {
        val now = remember { mutableStateOf(nowS()) }
        LaunchedEffect(Unit) { while (true) { delay(15_000); now.value = nowS() } }
        return now
    }

    /** The status line and the non-blocking banner of one [Load]: as-of time and age, and the real error with the last good data kept below. */
    @Composable
    private fun Stale(load: Load<*>, tag: String) {
        val now by rememberNow()
        val s = load.s
        if (s.value != null || s.busy) Tx(StoreStale.line(s, now), Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.testTag("$tag:asof"))
        StoreStale.banner(s, now)?.let { SubNotice(it, true) }
    }

    private val MONO = FontFamily.Monospace

    @Composable
    private fun Tx(text: String, color: Int = Ink.WHITE, size: Float = StoreDensity.T_META, bold: Boolean = false, mono: Boolean = false,
              modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) {
        Text(text, color = color.ink(), fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            fontFamily = if (mono) MONO else null, modifier = modifier, maxLines = lines, overflow = TextOverflow.Ellipsis)
    }

    @Composable
    private fun ScopeChip(label: String, on: Boolean, tag: String, onTap: () -> Unit) {
        Text(label, color = (if (on) Ink.WHITE else Ink.DIM).ink(), fontSize = StoreDensity.T_CAPTION.sp, maxLines = 1,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.testTag(tag).tap(onTap).background((if (on) Ink.BLUE_FILL else Ink.GREY_FILL).ink())
                .padding(horizontal = sdp(StoreDensity.S8), vertical = sdp(StoreDensity.S4)))
    }

    @Composable
    private fun SubLink(label: String, tag: String, onTap: () -> Unit) {
        Tx(label, BLUE, StoreDensity.T_CAPTION, bold = true, modifier = Modifier.testTag(tag).tap(onTap).padding(vertical = sdp(StoreDensity.S4)))
    }

    @Composable
    private fun RowBox(tag: String, onTap: (() -> Unit)? = null, content: @Composable () -> Unit) {
        Column(Modifier.fillMaxWidth().testTag(tag).tap(onTap).background(Ink.CARD.ink())
            .padding(horizontal = sdp(StoreDensity.S12), vertical = sdp(StoreDensity.S6))) { content() }
    }

    @Composable
    private fun SubNotice(text: String, error: Boolean = false) =
        Tx(text, if (error) AMBER else Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.padding(vertical = sdp(StoreDensity.S4)))

    /** The scope: All, or one app (its folder for Repos and Commits, its workflow for Actions). */
    @Composable
    private fun ScopeChips(apps: List<AppRef>) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S4))) {
            ScopeChip("All apps", scopeDir == null, "store-subrow:scope:all") { scopeDir = null }
            for (a in apps) ScopeChip(a.label, scopeDir == a.dir, "store-subrow:scope:${a.dir}") { scopeDir = a.dir }
        }
    }

    private fun nowS() = System.currentTimeMillis() / 1000

    // ── Repos ────────────────────────────────────────────────────────────────

    @Composable
    private fun ReposView() {
        val ctx = LocalContext.current
        val open = remember(ctx) { FeedViewer.opener(ctx) }
        val dir = scopeDir
        var path by remember(dir) { mutableStateOf(dir.orEmpty()) }
        var file by remember(dir) { mutableStateOf<String?>(null) }
        var tick by remember { mutableStateOf(0) }
        val tree = remember(path, tick) { Load<List<GhActions.TreeEntry>>() }
        val preview = remember(file) { Load<GhActions.FilePreview>() }
        LaunchedEffect(path, tick) { tree.fetch { GhActions.tree(path) } }
        LaunchedEffect(file) { file?.let { f -> preview.fetch { GhActions.file(f) } } }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S4))) {
            SubLink(GhActions.REPO.substringAfter('/'), "store-subrow:crumb:root") { path = ""; file = null }
            var acc = ""
            for (seg in path.split('/').filter { it.isNotEmpty() }) {
                acc = if (acc.isEmpty()) seg else "$acc/$seg"
                val to = acc
                Tx("/", Ink.DIM, modifier = Modifier.padding(top = sdp(StoreDensity.S4)))
                SubLink(seg, "store-subrow:crumb:$to") { path = to; file = null }
            }
            SubLink("refresh", "store-subrow:repos:refresh") { tick++ }
        }
        Stale(tree, "store-subrow:repos")
        if (tree.busy && tree.value == null) SubNotice("loading…")
        tree.value?.let { entries ->
            Tx("${entries.count { it.dir }} folders · ${entries.count { !it.dir }} files", Ink.DIM, StoreDensity.T_CAPTION)
            if (path.isNotEmpty()) RowBox("store-subrow:up", { path = path.substringBeforeLast('/', ""); file = null }) { Tx("‹ ..", Ink.DIM) }
            for (e in entries) RowBox("store-subrow:entry:${e.path}", { if (e.dir) { path = e.path; file = null } else file = e.path }) {
                Row(Modifier.fillMaxWidth()) {
                    Tx((if (e.dir) "▸ " else "   ") + e.name, if (e.dir) Ink.WHITE else if (file == e.path) BLUE else Ink.WHITE, bold = e.dir, modifier = Modifier.weight(1f), lines = 1)
                    if (!e.dir) Tx(sizeText(e.size), Ink.DIM, StoreDensity.T_CAPTION)
                }
            }
        }
        file?.let { f ->
            RowBox("store-subrow:preview") {
                Row(Modifier.fillMaxWidth()) {
                    Tx(f, Ink.WHITE, bold = true, modifier = Modifier.weight(1f), lines = 2)
                    SubLink("close", "store-subrow:preview:close") { file = null }
                }
                Stale(preview, "store-subrow:preview")
                if (preview.busy && preview.value == null) SubNotice("loading…")
                preview.value?.let { p ->
                    Tx("${sizeText(p.size)}${if (p.truncated) " · first ${sizeText(GhActions.PREVIEW_BYTES.toLong())} shown" else ""}", Ink.DIM, StoreDensity.T_CAPTION)
                    p.note?.let { SubNotice(it) }
                    p.text?.let { txt ->
                        Column(Modifier.fillMaxWidth().heightIn(max = sdp(StoreDensity.SHEET)).verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState()).testTag("store-subrow:preview:text")) {
                            Tx(txt, Ink.WHITE, StoreDensity.T_CAPTION, mono = true)
                        }
                    }
                    SubLink("open on GitHub", "store-subrow:preview:open") { open(p.url) }
                }
            }
        }
    }

    private fun sizeText(b: Long) = when {
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> "${b / 1024} KB"
        else -> "${"%.1f".format(java.util.Locale.ROOT, b / 1048576.0)} MB"
    }

    // ── Commits ──────────────────────────────────────────────────────────────

    @Composable
    private fun CommitsView() {
        val ctx = LocalContext.current
        val open = remember(ctx) { FeedViewer.opener(ctx) }
        val dir = scopeDir
        val rows = remember(dir) { mutableStateListOf<GhActions.Commit>() }
        var page by remember(dir) { mutableStateOf(0) }
        var more by remember(dir) { mutableStateOf(true) }
        var tick by remember(dir) { mutableStateOf(0) }
        val feed = remember(dir) { Load<List<GhActions.Commit>>() }
        var sel by remember(dir) { mutableStateOf<String?>(null) }
        val detail = remember(sel) { Load<GhActions.CommitDetail>() }
        // First page (and every refresh), then one more page per "load more".
        LaunchedEffect(dir, tick) {
            page = 1
            feed.fetch({ rows.clear(); rows.addAll(it); more = it.size >= 30 }) { GhActions.commits(dir, 1) }
        }
        LaunchedEffect(sel) { sel?.let { s -> detail.fetch { GhActions.commitDetail(s) } } }
        val loadMore = remember(dir) { Load<List<GhActions.Commit>>() }
        var wantMore by remember(dir) { mutableStateOf(0) }
        LaunchedEffect(wantMore) {
            if (wantMore == 0) return@LaunchedEffect
            val next = page + 1
            loadMore.fetch { GhActions.commits(dir, next) }
            loadMore.value?.let { rows.addAll(it); page = next; more = it.size >= 30 }
        }
        val now = nowS()
        Row(Modifier.fillMaxWidth()) {
            Tx("${rows.size} commits · newest first${dir?.let { " · $it" } ?: ""}", Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.weight(1f))
            SubLink("refresh", "store-subrow:commits:refresh") { tick++ }
        }
        GhActions.routeLine().takeIf { it.isNotEmpty() }?.let { Tx("via $it", Ink.DIM, StoreDensity.T_CAPTION, lines = 2) }   // #2140 P6 which leg answered: the fleet git-proxy or GitHub (and why)
        Stale(feed, "store-subrow:commits")
        if (feed.busy && rows.isEmpty()) SubNotice("loading…")
        if (!feed.busy && feed.error == null && rows.isEmpty()) SubNotice("No commits for this folder.")
        for (c in rows) RowBox("store-subrow:commit:${c.sha.take(7)}", { sel = if (sel == c.sha) null else c.sha }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S6))) {
                Tx(c.sha.take(7), BLUE, mono = true)
                Tx(c.title, Ink.WHITE, bold = true, modifier = Modifier.weight(1f), lines = 2)
            }
            Tx("${GhActions.REPO.substringAfter('/')} · ${c.author} · ${GhActions.ago(now, c.date)} · ${c.date?.let { GhActions.dateTime(it) } ?: "—"}", Ink.DIM, StoreDensity.T_CAPTION, lines = 1)
            if (sel == c.sha) {
                Stale(detail, "store-subrow:commit")
                if (detail.busy && detail.value == null) SubNotice("loading…")
                detail.value?.let { d ->
                    if (d.commit.message.contains('\n')) Tx(d.commit.message.substringAfter('\n').trim(), Ink.WHITE, StoreDensity.T_CAPTION, modifier = Modifier.padding(top = sdp(StoreDensity.S4)))
                    Tx("${d.files.size} files · +${d.additions} −${d.deletions} · ${d.total} lines changed", GREEN, StoreDensity.T_CAPTION, bold = true,
                        modifier = Modifier.padding(top = sdp(StoreDensity.S4)))
                    for (f in d.files.take(40)) Row(Modifier.fillMaxWidth()) {
                        Tx(f.name, Ink.WHITE, StoreDensity.T_CAPTION, mono = true, modifier = Modifier.weight(1f), lines = 1)
                        Tx("+${f.additions}", GREEN, StoreDensity.T_CAPTION); Tx(" −${f.deletions}", RED, StoreDensity.T_CAPTION)
                    }
                    if (d.files.size > 40) Tx("… ${d.files.size - 40} more files", Ink.DIM, StoreDensity.T_CAPTION)
                    SubLink("open on GitHub", "store-subrow:commit:open") { open(d.commit.url) }
                }
            }
        }
        StoreStale.banner(loadMore.s, now)?.let { SubNotice(it, true) }
        if (more && rows.isNotEmpty()) SubLink(if (loadMore.busy) "loading…" else "load more", "store-subrow:commits:more") { if (!loadMore.busy) wantMore++ }
    }

    // ── Actions ──────────────────────────────────────────────────────────────

    private class Snap(val queued: List<GhActions.Run>, val running: List<Pair<GhActions.Run, List<GhActions.Job>>>,
                       val latest: Map<String, GhActions.Run>, val recent: List<GhActions.Run>, val lastOk: Map<String, GhActions.Run>)

    @Composable
    private fun ActionsView(apps: List<AppRef>, part: String) {
        val ctx = LocalContext.current
        val open = remember(ctx) { FeedViewer.opener(ctx) }
        val load = remember { Load<Snap>() }
        var reload by remember { mutableStateOf(0) }
        val clock = remember { mutableStateOf(nowS()) }
        // Auto-refresh while this view is composed; ETag-conditional, so an unchanged answer spends nothing.
        LaunchedEffect(reload) {
            while (true) {
                load.fetch {
                    val queued = GhActions.runsByStatus("queued")
                    val running = GhActions.runsByStatus("in_progress")
                    val jobs = running.take(10).map { r -> r to GhActions.jobs(r.id) }
                    val recent = GhActions.recentRuns(1) + GhActions.recentRuns(2)
                    Snap(GhActions.queueOrder(queued), jobs, GhActions.latestByWorkflow(recent), recent, GhActions.lastSuccessByWorkflow(recent))
                }
                delay(REFRESH_MS)
            }
        }
        LaunchedEffect(Unit) { while (true) { delay(1000); clock.value = nowS() } }
        // #2141 Apps: each app's own Ship workflow, cache-first. The persisted rows paint at once; a slow cycle (APPS_CYCLE_MS, and on refresh)
        // revalidates the ones older than AppShip.TTL_S, one by one, conditionally; a failure only adds a note beside the cached row.
        val shipRows = remember { mutableStateMapOf<String, AppShip.Row>() }
        var shipForce by remember { mutableStateOf(0) }
        if (part == APPS) LaunchedEffect(apps, shipForce) {
            val files = apps.map { it.workflow }
            withContext(Dispatchers.IO) { for (f in files) if (f !in shipRows) AppShip.cached(f)?.let { shipRows[f] = it } }
            var forced = shipForce > 0
            while (true) {
                var closed: String? = null
                for (f in files) {
                    if (closed != null) { shipRows[f] = AppShip.withError(shipRows[f], closed); continue }
                    if (!forced && AppShip.fresh(f, nowS())) continue
                    val row = withContext(Dispatchers.IO) { AppShip.refresh(shipRows[f], f) }
                    shipRows[f] = row
                    if (row.error?.startsWith("Rate limit") == true) closed = row.error
                    else delay(300)   // spread the requests
                }
                forced = false
                delay(APPS_CYCLE_MS)
            }
        }

        val snap = load.value
        val now by rememberNow()
        Row(Modifier.fillMaxWidth()) {
            Tx(if (snap == null) "reading Actions…" else "${StoreStale.line(load.s, now)} · refreshes every ${REFRESH_MS / 1000} s",
                Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.weight(1f).testTag("store-subrow:actions:asof"))
            SubLink("refresh", "store-subrow:actions:refresh") { GhActions.clearBlock(); reload++; shipForce++ }
        }
        StoreStale.banner(load.s, now)?.let { SubNotice(it, true) }
        if (part == APPS) { AppsSection(apps, snap, shipRows, clock, open); return }
        if (snap == null) return
        when (part) {
            RUNNING -> { QueueSection(snap, clock, open); RunningSection(snap, clock, open) }
            BUILDS -> BuildsSection(apps, snap, open)
            else -> {}
        }
    }

    @Composable
    private fun QueueSection(snap: Snap, clock: State<Long>, open: (String) -> Unit) {
        Tx("Queue · ${snap.queued.size} queued · ${snap.running.size} running", Ink.WHITE, StoreDensity.T_TITLE, bold = true)
        if (snap.queued.isEmpty()) SubNotice("Nothing is waiting for a runner.")
        snap.queued.forEachIndexed { i, r ->
            RowBox("store-subrow:queued:${r.id}", { open(r.url) }) {
                Row(Modifier.fillMaxWidth()) {
                    Tx("${i + 1}/${snap.queued.size}", AMBER, bold = true, mono = true)
                    Tx("  " + r.name, Ink.WHITE, bold = true, modifier = Modifier.weight(1f), lines = 1)
                    Tx("waiting ${GhActions.duration(r.createdAt?.let { clock.value - it })}", AMBER, StoreDensity.T_CAPTION)
                }
                Tx("#${r.number} · ${r.title} · ${r.event} · runner: none yet (waiting for a free runner)", Ink.DIM, StoreDensity.T_CAPTION, lines = 2)
            }
        }
    }

    @Composable
    private fun RunningSection(snap: Snap, clock: State<Long>, open: (String) -> Unit) {
        Tx("Running", Ink.WHITE, StoreDensity.T_TITLE, bold = true)
        if (snap.running.isEmpty()) SubNotice("No run is in progress.")
        for ((r, jobs) in snap.running) RowBox("store-subrow:running:${r.id}", { open(r.url) }) {
            Row(Modifier.fillMaxWidth()) {
                Tx(r.name, Ink.WHITE, bold = true, modifier = Modifier.weight(1f), lines = 1)
                Tx("elapsed ${GhActions.duration(r.startedAt?.let { clock.value - it })}", BLUE, StoreDensity.T_CAPTION)
            }
            Tx("#${r.number} · ${r.title} · queued before start ${GhActions.duration(if (r.createdAt != null && r.startedAt != null) r.startedAt - r.createdAt else null)}", Ink.DIM, StoreDensity.T_CAPTION, lines = 2)
            for (j in jobs) {
                val live = j.status == "in_progress"
                Row(Modifier.fillMaxWidth().padding(top = sdp(StoreDensity.S4))) {
                    Tx(j.name, jobColor(j), StoreDensity.T_CAPTION, bold = true, modifier = Modifier.weight(1f), lines = 1)
                    Tx(when {
                        live -> "${GhActions.progress(j)} · ${GhActions.duration(j.startedAt?.let { clock.value - it })}"
                        j.status == "queued" -> "queued ${GhActions.duration(j.createdAt?.let { clock.value - it })}"
                        else -> "${j.conclusion ?: j.status} · ${GhActions.duration(if (j.startedAt != null && j.completedAt != null) j.completedAt - j.startedAt else null)}"
                    }, Ink.DIM, StoreDensity.T_CAPTION)
                }
                Tx("runner: ${j.runner ?: "not assigned yet"}", Ink.DIM, StoreDensity.T_MICRO)
                if (live) for (s in j.steps.filter { it.status == "in_progress" || it.conclusion == "failure" })
                    Tx("   ▶ ${s.number}. ${s.name} · ${GhActions.duration(s.startedAt?.let { clock.value - it })}", BLUE, StoreDensity.T_MICRO, lines = 1)
            }
        }
    }

    private fun jobColor(j: GhActions.Job) = when {
        j.conclusion == "failure" -> RED
        j.status == "in_progress" -> BLUE
        j.status == "queued" -> AMBER
        j.conclusion == "success" -> GREEN
        else -> Ink.DIM
    }

    private fun runColor(r: GhActions.Run?) = when {
        r == null -> Ink.DIM
        r.status == "in_progress" -> BLUE
        r.status == "queued" || r.status == "waiting" || r.status == "pending" -> AMBER
        r.conclusion == "success" -> GREEN
        r.conclusion == "failure" || r.conclusion == "timed_out" || r.conclusion == "startup_failure" -> RED
        else -> Ink.DIM
    }

    private fun runWord(r: GhActions.Run) = if (r.status == "completed") r.conclusion ?: "completed" else r.status

    @Composable
    private fun AppsSection(apps: List<AppRef>, snap: Snap?, rows: Map<String, AppShip.Row>, clock: State<Long>, open: (String) -> Unit) {
        val shown = scopeDir?.let { d -> apps.filter { it.dir == d } } ?: apps
        Tx("Apps · latest Ship run (${shown.size})", Ink.WHITE, StoreDensity.T_TITLE, bold = true)
        var errorsOf by remember { mutableStateOf<Long?>(null) }
        for (a in shown) {
            val row = rows[a.workflow]
            val r = row?.latest
            val failed = r != null && runColor(r) == RED
            RowBox("store-subrow:app:${a.dir}", {
                if (failed && r != null) { errorsOf = if (errorsOf == r.id) null else r.id }
                else if (r != null) open(r.url)
            }) {
                Row(Modifier.fillMaxWidth()) {
                    Tx(a.label, Ink.WHITE, bold = true, modifier = Modifier.weight(1f), lines = 1)
                    Tx(AppShip.headline(row), runColor(r), StoreDensity.T_CAPTION, bold = true)
                }
                // #2141 what the app is doing right now: building (its run in progress) or waiting in the queue, and the last successful build
                val buildingRun = snap?.running?.firstOrNull { it.first.path.substringAfterLast('/') == a.workflow }?.first
                val queuedRun = snap?.queued?.firstOrNull { it.path.substringAfterLast('/') == a.workflow }
                if (buildingRun != null) Tx("building now · elapsed ${GhActions.duration(buildingRun.startedAt?.let { clock.value - it })} · queued before start ${GhActions.duration(if (buildingRun.createdAt != null && buildingRun.startedAt != null) buildingRun.startedAt - buildingRun.createdAt else null)}",
                    BLUE, StoreDensity.T_CAPTION, bold = true, modifier = Modifier.testTag("store-subrow:app:${a.dir}:building"))
                if (queuedRun != null && snap != null) Tx("in queue ${snap.queued.indexOf(queuedRun) + 1} of ${snap.queued.size} · waiting ${GhActions.duration(queuedRun.createdAt?.let { clock.value - it })}",
                    AMBER, StoreDensity.T_CAPTION, bold = true, modifier = Modifier.testTag("store-subrow:app:${a.dir}:queued"))
                Tx(AppShip.lastOkText(row), Ink.DIM, StoreDensity.T_CAPTION, lines = 2, modifier = Modifier.testTag("store-subrow:app:${a.dir}:lastok"))
                if (r != null) Tx("#${r.number} · ${GhActions.ago(clock.value, r.updatedAt)} · took ${GhActions.duration(if (r.status == "completed" && r.startedAt != null && r.updatedAt != null) r.updatedAt - r.startedAt else null)} · ${r.event} · ${r.sha.take(7)}" +
                    (if (failed) " · tap for errors" else ""), Ink.DIM, StoreDensity.T_CAPTION, lines = 1)
                AppShip.note(row)?.let { Tx(it, if (row?.error != null) AMBER else Ink.DIM, StoreDensity.T_CAPTION, lines = 3, modifier = Modifier.testTag("store-subrow:app:${a.dir}:asof")) }
                if (failed && r != null && errorsOf == r.id) RunErrors(r, open)
            }
        }
    }

    // ── Builds (#2141): the feed of builds by time, filtered by status, app, workflow and date ──

    private var buildStatus by mutableStateOf(GhActions.BuildStatus.ALL)
    private var buildWorkflow by mutableStateOf<String?>(null)
    private var buildDays by mutableStateOf(0)

    @Composable
    private fun BuildsSection(apps: List<AppRef>, snap: Snap, open: (String) -> Unit) {
        val now = nowS()
        val appWorkflow = scopeDir?.let { d -> apps.firstOrNull { it.dir == d }?.workflow }
        val since = if (buildDays <= 0) 0L else now - buildDays * 86_400L
        val wf = buildWorkflow ?: appWorkflow
        // Load more (as on Commit): older pages are appended below, the filters stay; a workflow filter pages that workflow's own runs.
        val extra = remember(wf) { mutableStateListOf<GhActions.Run>() }
        var page by remember(wf) { mutableStateOf(if (wf == null) 3 else 1) }
        var more by remember(wf) { mutableStateOf(true) }
        val loadMore = remember(wf) { Load<List<GhActions.Run>>() }
        var wantMore by remember(wf) { mutableStateOf(0) }
        LaunchedEffect(wantMore) {
            if (wantMore == 0) return@LaunchedEffect
            val p = page
            loadMore.fetch { if (wf == null) GhActions.recentRuns(p) else GhActions.workflowRunsPage(wf, p) }
            if (loadMore.error == null) loadMore.value?.let { got ->
                val merged = GhActions.appendPage(snap.recent + extra, got)
                extra.addAll(merged.drop(snap.recent.size + extra.size)); page = p + 1; more = got.size >= if (wf == null) 100 else 50
            }
        }
        val all = snap.recent + extra
        val workflows = all.map { it.path.substringAfterLast('/') }.distinct()
        val rows = GhActions.filterBuilds(all, buildStatus, wf, since)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S4))) {
            Tx("status", Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.padding(top = sdp(StoreDensity.S4)))
            for (st in GhActions.BuildStatus.values()) ScopeChip(st.label, buildStatus == st, "store-subrow:builds:status:${st.name.lowercase()}") { buildStatus = st }
            Tx("date", Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.padding(top = sdp(StoreDensity.S4), start = sdp(StoreDensity.S8)))
            for ((d, l) in listOf(1 to "Today", 7 to "7 days", 0 to "All")) ScopeChip(l, buildDays == d, "store-subrow:builds:date:$d") { buildDays = d }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sdp(StoreDensity.S4))) {
            Tx("workflow", Ink.DIM, StoreDensity.T_CAPTION, modifier = Modifier.padding(top = sdp(StoreDensity.S4)))
            ScopeChip("Every workflow", buildWorkflow == null, "store-subrow:builds:workflow:all") { buildWorkflow = null }
            for (w in workflows) ScopeChip(w.removePrefix("ship-").removeSuffix(".yml"), buildWorkflow == w, "store-subrow:builds:workflow:$w") { buildWorkflow = w }
        }
        Tx("${rows.size} of ${all.size} builds · newest first" + (appWorkflow?.let { " · app filter: ${it.removePrefix("ship-").removeSuffix(".yml")}" } ?: ""), Ink.DIM, StoreDensity.T_CAPTION)
        var errorsOf by remember { mutableStateOf<Long?>(null) }
        if (rows.isEmpty()) SubNotice("No build matches these filters.")
        for (r in rows) {
            val failed = GhActions.buildStatusOf(r) == GhActions.BuildStatus.FAILED
            RowBox("store-subrow:build:${r.id}", { if (failed) errorsOf = if (errorsOf == r.id) null else r.id else open(r.url) }) {
                Row(Modifier.fillMaxWidth()) {
                    Tx(r.name, Ink.WHITE, bold = true, modifier = Modifier.weight(1f), lines = 1)
                    Tx(runWord(r), runColor(r), StoreDensity.T_CAPTION, bold = true)
                }
                Tx("#${r.number} · ${r.createdAt?.let { GhActions.dateTime(it) } ?: "—"} · queued ${GhActions.duration(if (r.createdAt != null && r.startedAt != null) r.startedAt - r.createdAt else null)} · ran ${GhActions.duration(if (r.status == "completed" && r.startedAt != null && r.updatedAt != null) r.updatedAt - r.startedAt else null)} · ${r.event} · ${r.sha.take(7)}" +
                    (if (failed) " · tap for error lines" else ""), Ink.DIM, StoreDensity.T_CAPTION, lines = 2)
                if (failed && errorsOf == r.id) RunErrors(r, open)
            }
        }
        StoreStale.banner(loadMore.s, now)?.let { SubNotice(it, true) }
        if (more) SubLink(if (loadMore.busy) "loading…" else "load more", "store-subrow:builds:more") { if (!loadMore.busy) wantMore++ }
        else SubNotice("no more builds")
    }

    // ── Commit (#2141): the declared Commits feed TABLE (sortable, groupable, filterable) above the commit detail list ──

    /** The Commits feed as the table it always was on the Cloud page ([StoreFeedPanels]'s full page, [StoreFeedTable]), without its Back row. */
    @Composable
    private fun CommitTable() {
        StoreFeedPanels.Page("commits", onBack = {}, back = false)
    }

    /** The failed jobs of [r]: the failed step, and the error lines of its log (or, when GitHub withholds the log, its failure annotations). */
    @Composable
    private fun RunErrors(r: GhActions.Run, open: (String) -> Unit) {
        val got = remember(r.id) { Load<List<Triple<GhActions.Job, String, List<String>>>>() }
        LaunchedEffect(r.id) {
            got.fetch {
                GhActions.jobs(r.id).filter { it.conclusion == "failure" }.map { j ->
                    val lines = try { GhActions.jobLogErrors(j.id) } catch (e: Exception) {
                        val notes = runCatching { GhActions.jobAnnotations(j.id) }.getOrDefault(emptyList())
                        val why = if (e is SourceResolver.HttpStatus && (e.code == 401 || e.code == 403 || e.code == 404))
                            "GitHub serves job logs only to a signed-in reader (HTTP ${e.code}); this app holds no GitHub token, so the failure annotations are shown instead."
                        else FeedViewer.explain(e)
                        listOf("(log not read: $why)") + notes
                    }
                    Triple(j, GhActions.failedStep(j)?.let { "${it.number}. ${it.name}" } ?: "(no failed step recorded)", lines)
                }
            }
        }
        Stale(got, "store-subrow:errors")
        if (got.busy && got.value == null) SubNotice("reading the failed jobs…")
        for ((j, step, lines) in got.value.orEmpty()) {
            Tx("${j.name} · failed step: $step", RED, StoreDensity.T_CAPTION, bold = true, modifier = Modifier.padding(top = sdp(StoreDensity.S4)))
            for (l in lines) Tx(l, Ink.WHITE, StoreDensity.T_MICRO, mono = true)
        }
        SubLink("open the run on GitHub", "store-subrow:run:open") { open(r.url) }
    }
}
