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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.cloudc3.pages.TopologyModel.Health as H
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport as PR
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** #2151 test tags of the redesigned Stores pages (Workflow, Releases, Deployments). */
object StoresTags {
    const val COMMITS = "stores_commits"
    const val QUEUE = "stores_queue"
    const val APPS = "stores_apps"
    const val BINARIES = "stores_binaries"
    const val DRIFT = "stores_drift"
    const val REFRESH = "stores_page_refresh"
    const val ERROR = "stores_page_error"
    const val SUMMARY = "stores_page_summary"
    const val QUERY = "stores_page_query"
    fun filter(group: String, id: String) = "stores_filter_${group}_$id"
    fun commit(sha: String) = "stores_commit_$sha"
    fun commitFile(sha: String, n: Int) = "stores_commit_file_${sha}_$n"
    fun queueRow(run: Long, job: Long) = "stores_queue_${run}_$job"
    fun app(name: String) = "stores_app_$name"
    fun binary(kind: String, name: String, tag: String) = "stores_binary_${kind}_${name}_$tag"
    fun binaryTag(name: String, tag: String) = "stores_binary_tag_${name}_$tag"
    fun host(id: String) = "stores_drift_host_$id"
    fun item(host: String, name: String) = "stores_drift_item_${host}_$name"
    fun history(host: String) = "stores_drift_history_$host"
    fun refusal(host: String) = "stores_drift_refusal_$host"
    fun action(item: String, host: String, kind: String) = "stores_action_${item}_${host}_$kind"
    const val ACTION_DIALOG = "stores_action_dialog"
    const val ACTION_DRY = "stores_action_dry"
    const val ACTION_CONFIRM = "stores_action_confirm"
    const val ACTION_CLOSE = "stores_action_close"
    const val ACTION_RESULT = "stores_action_result"
}

@Composable
internal fun sColor(h: H): Color {
    val p = LocalKitPalette.current
    return when (h) { H.OK -> p.ok; H.WARN -> p.warn; H.BAD -> p.bad; else -> p.textSecondary }
}

/** A thin determinate bar: [fraction] of the width filled. */
@Composable
internal fun FractionBar(fraction: Float, color: Color) {
    val p = LocalKitPalette.current
    Box(Modifier.fillMaxWidth().height(4.dp).background(p.hairline, RoundedCornerShape(2.dp))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).background(color, RoundedCornerShape(2.dp)))
    }
}

/** A row of filter chips (a filter of THIS page's rows, never a way to move between pages: the pages are the shared nav's). */
@Composable
internal fun FilterChips(options: List<Pair<String, String>>, selected: String, group: String, onPick: (String) -> Unit) {
    val p = LocalKitPalette.current
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 2.dp)) {
        options.forEach { (id, label) ->
            Text(label, color = if (id == selected) p.tileInk else p.textPrimary, fontSize = KitDensity.caption,
                modifier = Modifier.padding(end = 6.dp).background(if (id == selected) p.accent else p.surface, RoundedCornerShape(6.dp)).border(1.dp, p.hairline, RoundedCornerShape(6.dp))
                    .clickable { onPick(id) }.padding(horizontal = 10.dp, vertical = 4.dp).testTag(StoresTags.filter(group, id)))
        }
    }
}

@Composable
internal fun QueryField(value: String, hint: String, onChange: (String) -> Unit) {
    val p = LocalKitPalette.current
    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).border(1.dp, p.hairline, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 6.dp)) {
        if (value.isEmpty()) Text(hint, color = p.textSecondary, fontSize = KitDensity.caption)
        BasicTextField(value = value, onValueChange = onChange, singleLine = true, textStyle = TextStyle(color = p.textPrimary, fontSize = KitDensity.caption),
            cursorBrush = SolidColor(p.accent), modifier = Modifier.fillMaxWidth().testTag(StoresTags.QUERY))
    }
}

/** Summary line, refresh, and every real error of the page's sources beside the (last) data: a source that cannot answer says why, never a zero. */
@Composable
internal fun PageHeader(summary: String, errors: List<String>, loading: Boolean, at: Long, onRefresh: () -> Unit) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(summary + if (at > 0) "   updated ${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(at))}" else "", color = p.textSecondary,
                fontSize = KitDensity.caption, modifier = Modifier.weight(1f).testTag(StoresTags.SUMMARY))
            Text(if (loading) "Reading..." else "Refresh", color = p.accent, fontSize = KitDensity.caption,
                modifier = Modifier.clickable(enabled = !loading, onClick = onRefresh).padding(6.dp).testTag(StoresTags.REFRESH))
        }
        errors.filter { it.isNotBlank() }.forEach { Text("x $it", color = p.bad, fontSize = KitDensity.caption, modifier = Modifier.testTag(StoresTags.ERROR)) }
    }
}

private fun nowS() = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() / 1000

// ── Workflow > Commits ────────────────────────────────────────────────────

/** Workflow > Commits: the commit feed of the infra and containers repos, newest first (author, time, title); a tap opens the files and diff stats and the Ship runs that built it. */
@Composable
fun StoresCommitsScreen(
    data: StoresNet.Loaded<StoresPipeline.Commit>?, feed: ShipProgress.Feed?, loading: Boolean, details: Map<String, Pair<StoresPipeline.CommitDetail?, String>>,
    onOpen: (StoresPipeline.Commit) -> Unit, onRefresh: () -> Unit, onUrl: (String) -> Unit,
) {
    val p = LocalKitPalette.current
    var repo by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val now = nowS()
    val rows = data?.rows.orEmpty().filter { (repo == "all" || it.repo == repo) && (query.isBlank() || listOf(it.title, it.author, it.sha).any { f -> f.contains(query.trim(), ignoreCase = true) }) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp).testTag(StoresTags.COMMITS)) {
        PageHeader(if (data == null) "Commits  reading..." else "Commits  ${rows.size} of ${data.rows.size}  (${StoresPipeline.COMMIT_REPOS.joinToString(", ")})", listOfNotNull(data?.error), loading, data?.at ?: 0L, onRefresh)
        FilterChips(listOf("all" to "All repos") + StoresPipeline.COMMIT_REPOS.map { it to it.removePrefix("cloudy-") }, repo, "repo") { repo = it }
        QueryField(query, "title, author or sha") { query = it }
        rows.forEach { c ->
            val key = "${c.repo}/${c.sha}"
            val expanded = open[key] == true
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp).border(1.dp, p.hairline, RoundedCornerShape(6.dp))) {
                Column(Modifier.fillMaxWidth().clickable { open[key] = !expanded; if (!expanded) onOpen(c) }.padding(6.dp).testTag(StoresTags.commit(c.short))) {
                    Text(c.title.ifBlank { "(no title)" }, color = p.textPrimary, fontSize = KitDensity.body)
                    Text("${c.short}  ${c.repo.removePrefix("cloudy-")}  ${c.author.ifBlank { "unknown author" }}  ${StoresPipeline.ago(c.atS, now)}  ${ShipProgress.dateTime(c.atS)}", color = p.textSecondary, fontSize = KitDensity.caption)
                }
                if (expanded) Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 6.dp)) {
                    val d = details[key]
                    when {
                        d == null -> Text("reading the files...", color = p.textSecondary, fontSize = KitDensity.caption)
                        d.first == null -> Text("x files: ${d.second}", color = p.bad, fontSize = KitDensity.caption)
                        else -> {
                            val cd = d.first!!
                            Text("${cd.files.size} file(s)  +${cd.additions}  -${cd.deletions}", color = p.textSecondary, fontSize = KitDensity.caption)
                            cd.files.take(60).forEachIndexed { n, f ->
                                Text("${f.status.take(1).uppercase()} +${f.additions} -${f.deletions}  ${f.name}", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.testTag(StoresTags.commitFile(c.short, n)))
                            }
                            if (cd.files.size > 60) Text("... ${cd.files.size - 60} more file(s) on GitHub", color = p.textSecondary, fontSize = KitDensity.caption)
                        }
                    }
                    StoresPipeline.runsOf(c, feed).forEach { r ->
                        Text("built in Ship run #${r.number}  ${r.conclusion.ifBlank { r.status }}", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable(enabled = r.url.isNotBlank()) { onUrl(r.url) }.padding(vertical = 2.dp))
                    }
                    if (c.url.isNotBlank()) Text("open commit", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onUrl(c.url) }.padding(vertical = 3.dp))
                }
            }
        }
        if (data != null && rows.isEmpty()) Text(if (data.rows.isEmpty()) "no commit could be read" else "no commit matches the filters", color = p.textSecondary, fontSize = KitDensity.caption)
    }
}

// ── Workflow > Queue ──────────────────────────────────────────────────────

/** Workflow > Queue: the Ship jobs that are queued or running right now, live: position, waiting time, runner, step progress. */
@Composable
fun StoresQueueScreen(feed: ShipProgress.Feed?, error: String, loading: Boolean, at: Long, onRefresh: () -> Unit, onUrl: (String) -> Unit) {
    val p = LocalKitPalette.current
    val rows = StoresPipeline.queue(feed, nowS())
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp).testTag(StoresTags.QUEUE)) {
        PageHeader(if (feed == null) "Queue  reading..." else "Queue  ${rows.count { it.running }} running  ${rows.count { !it.running }} queued", listOf(if (error.isBlank()) "" else "/ship/progress: $error"), loading, at, onRefresh)
        rows.forEach { q ->
            val color = sColor(q.health)
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp).border(1.dp, p.hairline, RoundedCornerShape(6.dp)).clickable(enabled = q.job.url.isNotBlank()) { onUrl(q.job.url) }.padding(6.dp)
                .testTag(StoresTags.queueRow(q.run.number, q.job.id))) {
                Text("${orchGlyph(q.health)} ${StoresPipeline.queueLine(q)}", color = color, fontSize = KitDensity.caption)
                if (q.running && q.stepsTotal > 0) FractionBar(q.stepsDone.toFloat() / q.stepsTotal, color)
                Text("runner: ${q.runner}   ${q.run.title.take(70)}   ${ShipProgress.short(q.run.sha)}   ${q.run.event}", color = p.textSecondary, fontSize = KitDensity.caption)
                if (!q.running) Text("waiting for a runner since ${ShipProgress.dateTime(q.job.createdAt)}", color = p.warn, fontSize = KitDensity.caption)
            }
        }
        if (feed != null && rows.isEmpty()) Text("no Ship job is queued or running (the last ${feed.runs.size} runs are all finished)", color = p.textSecondary, fontSize = KitDensity.caption)
        if (feed == null && error.isBlank()) Text("reading...", color = p.textSecondary, fontSize = KitDensity.caption)
    }
}

// ── Workflow > Apps ───────────────────────────────────────────────────────

/** Workflow > Apps: per service (and per APK app Cloud Store reports) building / queued / last result and the last successful build date. */
@Composable
fun StoresAppsScreen(feed: ShipProgress.Feed?, phones: Map<String, PR.Report>, error: String, loading: Boolean, at: Long, onRefresh: () -> Unit) {
    val p = LocalKitPalette.current
    var filter by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }
    val all = StoresPipeline.serviceRows(feed) + StoresPipeline.apkRows(phones)
    val shown = all.filter { r ->
        (query.isBlank() || r.name.contains(query.trim(), ignoreCase = true)) && when (filter) {
            "active" -> r.state in setOf("building", "queued", "waiting for a slot", "installing", "downloading")
            "failed" -> r.health == H.BAD
            "services" -> r.kind == "service"
            "apks" -> r.kind == "apk"
            else -> true
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp).testTag(StoresTags.APPS)) {
        PageHeader("Apps  ${shown.size} of ${all.size}  (${all.count { it.kind == "service" }} services, ${all.count { it.kind == "apk" }} APKs)", listOf(if (error.isBlank()) "" else "/ship/progress: $error"), loading, at, onRefresh)
        FilterChips(listOf("all" to "All", "active" to "Active", "failed" to "Failed", "services" to "Services", "apks" to "APKs"), filter, "apps") { filter = it }
        QueryField(query, "service or app") { query = it }
        shown.forEach { r ->
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp).border(1.dp, if (r.health == H.BAD) p.bad else p.hairline, RoundedCornerShape(6.dp)).padding(6.dp).testTag(StoresTags.app(r.name))) {
                Row(Modifier.fillMaxWidth()) {
                    Text("${orchGlyph(r.health)} ${r.name}", color = sColor(r.health), fontSize = KitDensity.body, modifier = Modifier.weight(1f))
                    Text("${r.state}  ${r.kind}", color = sColor(r.health), fontSize = KitDensity.caption)
                }
                Text(r.lastResult, color = p.textSecondary, fontSize = KitDensity.caption)
                Text("last successful build: ${ShipProgress.dateTime(r.lastSuccessAt)}", color = p.textSecondary, fontSize = KitDensity.caption)
                if (r.detail.isNotBlank()) Text(r.detail, color = p.textSecondary, fontSize = KitDensity.caption)
            }
        }
        if (feed == null && error.isBlank()) Text("reading...", color = p.textSecondary, fontSize = KitDensity.caption)
    }
}

// ── Releases > Binaries ───────────────────────────────────────────────────

/** Releases > Binaries: the full list of binaries, every GHCR image and every GitHub Release asset, filterable and sortable, with the hosts that run each; an image opens all its tags with digest, size and date. */
@Composable
fun StoresBinariesScreen(
    all: List<StoresPipeline.Binary>, errors: List<String>, loading: Boolean, at: Long, tags: Map<String, StoresNet.Tags>, onOpenImage: (String) -> Unit, onRefresh: () -> Unit, onUrl: (String) -> Unit,
) {
    val p = LocalKitPalette.current
    var kind by remember { mutableStateOf("all") }
    var sort by remember { mutableStateOf("newest") }
    var query by remember { mutableStateOf("") }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val now = nowS()
    val shown = StoresPipeline.filterBinaries(all, kind, query, sort)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp).testTag(StoresTags.BINARIES)) {
        PageHeader("Binaries  ${shown.size} of ${all.size}  (${all.count { it.kind == "image" }} images, ${all.count { it.kind == "asset" }} assets)", errors, loading, at, onRefresh)
        FilterChips(StoresPipeline.BINARY_KINDS, kind, "kind") { kind = it }
        FilterChips(StoresPipeline.BINARY_SORTS, sort, "sort") { sort = it }
        QueryField(query, "name, tag, digest or source") { query = it }
        shown.forEach { b ->
            val key = "${b.kind}/${b.name}/${b.tag}"
            val expanded = open[key] == true
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp).border(1.dp, p.hairline, RoundedCornerShape(6.dp))) {
                Column(Modifier.fillMaxWidth().clickable {
                    open[key] = !expanded
                    if (!expanded && b.kind == "image") onOpenImage(b.name)
                }.padding(6.dp).testTag(StoresTags.binary(b.kind, b.name, b.tag))) {
                    Row(Modifier.fillMaxWidth()) {
                        Text("${b.name}:${b.tag}", color = p.textPrimary, fontSize = KitDensity.body, modifier = Modifier.weight(1f))
                        Text(b.kind, color = p.accent, fontSize = KitDensity.caption)
                    }
                    Text("digest ${b.digest.ifBlank { "-" }.take(26)}   size ${b.sizeBytes?.let { OrchRegistries.size(it) } ?: "-"}   ${ShipProgress.dateTime(b.atS)} (${StoresPipeline.ago(b.atS, now)})", color = p.textSecondary, fontSize = KitDensity.caption)
                    Text("build ${if (b.runNumber > 0) "run #${b.runNumber}" else "-"}   sha ${b.sha.take(7).ifBlank { "-" }}   from ${b.source}", color = p.textSecondary, fontSize = KitDensity.caption)
                    Text("runs on: ${if (b.hosts.isEmpty()) "no host reported" else b.hosts.joinToString(", ")}", color = if (b.hosts.isEmpty()) p.textSecondary else p.ok, fontSize = KitDensity.caption)
                }
                if (expanded) Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 6.dp)) {
                    if (b.url.isNotBlank()) Text("open", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onUrl(b.url) }.padding(vertical = 3.dp))
                    if (b.kind == "image") {
                        val t = tags[b.name]
                        when {
                            t == null -> Text("reading the registry...", color = p.textSecondary, fontSize = KitDensity.caption)
                            t.error.isNotBlank() -> Text("x ${t.error}", color = p.bad, fontSize = KitDensity.caption)
                            else -> {
                                Text("${t.tags.size} of ${t.total} tag(s)", color = p.textSecondary, fontSize = KitDensity.caption)
                                t.tags.forEach { x ->
                                    Text("${x.tag}  ${x.digest.ifBlank { "-" }.take(26)}  ${x.sizeBytes?.let { OrchRegistries.size(it) } ?: "-"}  ${x.created.ifBlank { "-" }}", color = p.textSecondary, fontSize = KitDensity.caption,
                                        modifier = Modifier.testTag(StoresTags.binaryTag(b.name, x.tag)))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (all.isEmpty() && errors.none { it.isNotBlank() } && !loading) Text("no binary could be listed", color = p.textSecondary, fontSize = KitDensity.caption)
    }
}

// ── Deployments > Drift ───────────────────────────────────────────────────

/** What the Drift page draws, read once: the hosts, each VM's installed answer (and its error), the phones' reports, the Ship feed, the declared containers, and each host's history. */
data class DriftData(
    val hosts: List<StoresPipeline.Host>, val decls: List<StoresPipeline.Decl>, val feed: ShipProgress.Feed?, val feedError: String,
    val installed: Map<String, StoresHostApi.Installed>, val installedError: Map<String, String>,
    val phones: Map<String, PR.Report>, val phoneError: String,
    val history: Map<String, StoresHostApi.History>, val historyError: Map<String, String>,
    val store: Map<String, Map<String, StoresHostApi.StoreItem>> = emptyMap(),
    val loading: Boolean, val at: Long,
)

/** The action the user is confirming (null = none) and the executor the fragment wires: dry run or run, through the gated paths of [StoresActions] only. */
class DriftUi {
    var action by mutableStateOf<StoresActions.Request?>(null)
    var runAction: suspend (StoresActions.Request, Boolean) -> StoresActions.Outcome = { _, _ -> StoresActions.Outcome.unavailable() }
    companion object { val shared = DriftUi() }
}

@Composable
internal fun ActionRow(itemKind: String, host: StoresPipeline.Host, item: String, pkg: String, ui: DriftUi) {
    val p = LocalKitPalette.current
    val kinds = StoresActions.available(host.kind, itemKind)
    if (kinds.isEmpty()) return
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, top = 2.dp)) {
        kinds.forEach { k ->
            Text(k.label, color = if (k.destructive) p.warn else p.accent, fontSize = KitDensity.caption,
                modifier = Modifier.clickable { ui.action = StoresActions.Request(k, host.id, host.label, item, pkg) }.padding(horizontal = 6.dp, vertical = 4.dp).testTag(StoresTags.action(item, host.id, k.id)))
        }
    }
}

/**
 * The confirmation of one action: the path it takes, what it sends and which gates apply, a Dry run (the gated path's own answer where it has one, the plan only
 * where not), and Confirm. The gate decision and the run id are shown as the answer; nothing here can skip a gate, it only calls the paths StoresActions names.
 */
@Composable
internal fun ActionDialog(req: StoresActions.Request, ui: DriftUi) {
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
            Column(Modifier.verticalScroll(rememberScrollState()).testTag(StoresTags.ACTION_DIALOG)) {
                Text("Path: ${plan.via}", fontSize = KitDensity.caption)
                Text("Sends: ${plan.sends}", fontSize = KitDensity.caption)
                Text("Gates: ${plan.gates}", fontSize = KitDensity.caption)
                if (!plan.hasDryRun) Text("This path has no dry run: Dry run shows the plan only.", color = p.warn, fontSize = KitDensity.caption)
                if (req.kind.destructive) Text("This changes a running item: confirm only if you mean it.", color = p.warn, fontSize = KitDensity.caption)
                if (busy) Text("working...", color = p.accent, fontSize = KitDensity.caption)
                result?.let { r -> Column(Modifier.padding(top = 6.dp).testTag(StoresTags.ACTION_RESULT)) { r.lines().forEach { Text(it, color = if (r.ok) p.ok else p.bad, fontSize = KitDensity.caption) } } }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = { go(false) }, modifier = Modifier.testTag(StoresTags.ACTION_CONFIRM)) { Text("Confirm: ${req.kind.label}") } },
        dismissButton = {
            Row {
                TextButton(enabled = !busy, onClick = { go(true) }, modifier = Modifier.testTag(StoresTags.ACTION_DRY)) { Text("Dry run") }
                TextButton(enabled = !busy, onClick = { ui.action = null }, modifier = Modifier.testTag(StoresTags.ACTION_CLOSE)) { Text("Close") }
            }
        },
    )
}

/**
 * Deployments > Drift: per host (every VM of the fleet topology, and the phones that report), every declared service against what is installed or running: up to date,
 * OUTDATED (by how many commits and builds), missing, extra, failed. Opening a host shows its deploy history and the gate's real refusals; the gated action buttons
 * (deploy latest, redeploy, roll back, stop, start; phones install via Cloud Store) live here and nowhere else.
 */
@Composable
fun StoresDriftScreen(d: DriftData, ui: DriftUi, onOpenHost: (String) -> Unit, onRefresh: () -> Unit, onUrl: (String) -> Unit) {
    val p = LocalKitPalette.current
    var filter by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val histOpen = remember { mutableStateMapOf<String, Boolean>() }
    val now = nowS()
    val declaredVms = remember(d.hosts) { d.hosts.filter { it.kind == StoresPipeline.HostKind.VM }.map { it.id } }
    val vmRows = remember(d.feed, declaredVms) { d.feed?.let { ShipProgress.vmRows(it, declaredVms) }.orEmpty() }
    val perHost = d.hosts.map { h ->
        val items = if (h.kind == StoresPipeline.HostKind.VM) StoresPipeline.vmDrift(h, d.installed[h.id], d.decls, d.feed, d.store[h.id].orEmpty())
        else StoresPipeline.phoneDrift(h, d.phones.entries.firstOrNull { it.key in h.ids }?.value)
        h to items
    }
    val all = perHost.flatMap { it.second }
    val c = StoresPipeline.counts(all)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp).testTag(StoresTags.DRIFT)) {
        PageHeader("Drift  ${c.line()}  (${d.hosts.size} hosts)", listOf(if (d.feedError.isBlank()) "" else "/ship/progress: ${d.feedError}", d.phoneError.let { if (it.isBlank()) "" else "/stores/phone: $it" }) + d.installedError.values.toList(),
            d.loading, d.at, onRefresh)
        FilterChips(StoresPipeline.DRIFT_FILTERS, filter, "drift") { filter = it }
        QueryField(query, "service or app") { query = it }
        perHost.forEach { (h, items) ->
            val isOpen = open[h.id] != false
            val vmRow = vmRows.firstOrNull { it.vm in h.ids }
            val phoneRep = d.phones.entries.firstOrNull { it.key in h.ids }?.value
            val read = if (h.kind == StoresPipeline.HostKind.VM) d.installed[h.id]?.read == true else phoneRep != null
            val health = StoresPipeline.hostHealth(items, read)
            val shown = StoresPipeline.filterDrift(items, filter, query)
            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).border(1.dp, if (health == H.BAD) p.bad else p.hairline, RoundedCornerShape(6.dp)).testTag(StoresTags.host(h.id))) {
                Column(Modifier.fillMaxWidth().clickable { open[h.id] = !isOpen; if (isOpen.not()) onOpenHost(h.id) }.padding(6.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text("${orchGlyph(health)} ${h.label}  ${if (h.kind == StoresPipeline.HostKind.VM) "VM" else "phone"}", color = sColor(health), fontSize = KitDensity.body, modifier = Modifier.weight(1f))
                        Text(StoresPipeline.counts(items).let { "${it.outdated} outdated  ${it.missing} missing  ${it.failed} failed" }, color = sColor(health), fontSize = KitDensity.caption)
                    }
                    if (vmRow != null) {
                        Text(ShipProgress.shaLine(vmRow), color = if ((vmRow.behindMain ?: 0L) > 0L) p.warn else p.textSecondary, fontSize = KitDensity.caption)
                        Text(ShipProgress.diskLine(vmRow), color = if (vmRow.gate?.ok == false) p.bad else p.textSecondary, fontSize = KitDensity.caption)
                    }
                    if (phoneRep != null) Text("Cloud Store reported ${phoneRep.ageS?.let { ShipProgress.duration(it) + " ago" } ?: "just now"}${if (phoneRep.stale) " (stale)" else ""}: ${phoneRep.apps.size} apps", color = if (phoneRep.stale) p.warn else p.textSecondary, fontSize = KitDensity.caption)
                    if (h.kind == StoresPipeline.HostKind.PHONE && phoneRep == null) Text(StoresNotes.PHONE_NOT_REPORTED, color = p.textSecondary, fontSize = KitDensity.caption)
                    if (h.kind == StoresPipeline.HostKind.VM && d.installed[h.id]?.read != true) Text("host not read: ${d.installed[h.id]?.error?.ifBlank { null } ?: d.installedError[h.id] ?: "waiting for GET /hosts/${h.id}/installed"}", color = p.warn, fontSize = KitDensity.caption)
                }
                // refusals: outside the clickable header so each is a node of its own
                vmRow?.refusals?.forEach { f ->
                    Text("REFUSED (${f.kind}): ${f.reason}", color = p.bad, fontSize = KitDensity.caption, modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 3.dp).testTag(StoresTags.refusal(h.id)))
                }
                if (isOpen) {
                    shown.forEach { it2 ->
                        Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp, bottom = 3.dp).testTag(StoresTags.item(h.id, it2.name))) {
                            Row(Modifier.fillMaxWidth()) {
                                Text("${orchGlyph(it2.status.health)} ${it2.name}", color = sColor(it2.status.health), fontSize = KitDensity.caption, modifier = Modifier.weight(1f))
                                Text(it2.line(), color = sColor(it2.status.health), fontSize = KitDensity.caption)
                            }
                            Text("running ${it2.running.ifBlank { "-" }}   latest ${it2.latest.ifBlank { "-" }}   ${it2.detail}", color = p.textSecondary, fontSize = KitDensity.caption)
                            ActionRow(it2.kind, h, it2.service.ifBlank { it2.name }, it2.pkg, ui)
                        }
                    }
                    if (shown.isEmpty()) Text(if (items.isEmpty()) "nothing declared or reported for this host" else "no item matches the filters", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 10.dp, bottom = 4.dp))
                    val hOpen = histOpen[h.id] == true
                    val hist = d.history[h.id]
                    Text((if (hOpen) "v " else "> ") + "History" + (hist?.let { " (${it.rows.size})" } ?: ""), color = p.accent, fontSize = KitDensity.caption,
                        modifier = Modifier.fillMaxWidth().clickable { histOpen[h.id] = !hOpen; if (!hOpen) onOpenHost(h.id) }.padding(horizontal = 10.dp, vertical = 5.dp).testTag(StoresTags.history(h.id)))
                    if (hOpen) Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 4.dp)) {
                        d.historyError[h.id]?.let { Text("x $it", color = p.bad, fontSize = KitDensity.caption) }
                        if (hist == null && d.historyError[h.id] == null) Text("reading...", color = p.textSecondary, fontSize = KitDensity.caption)
                        hist?.note?.takeIf { it.isNotBlank() }?.let { Text(it, color = p.textSecondary, fontSize = KitDensity.caption) }
                        hist?.rows?.take(25)?.forEach { r ->
                            Text("${if (r.ok == false) "x" else if (r.ok == true) "o" else "-"} ${StoresPipeline.ago(r.at, now)}  ${r.item}  ${r.what}${r.durationMs?.let { "  ${ShipProgress.duration(it / 1000)}" } ?: ""}  ${r.detail.take(90)}",
                                color = if (r.ok == false) p.bad else p.textSecondary, fontSize = KitDensity.caption)
                        }
                        vmRow?.run?.takeIf { it.url.isNotBlank() }?.let { run -> Text("open Ship run #${run.number}", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onUrl(run.url) }.padding(vertical = 3.dp)) }
                    }
                }
            }
        }
        if (d.hosts.isEmpty()) Text("no host is declared", color = p.textSecondary, fontSize = KitDensity.caption)
    }
    ui.action?.let { ActionDialog(it, ui) }
}

/** The wording the phone rows share. */
object StoresNotes {
    const val PHONE_NOT_REPORTED = "not reported: Cloud Store has not posted its install state for this phone to the c3 API (it reports over the mesh, or the public route with the fleet bearer)"
}

// ── hosts and declarations ────────────────────────────────────────────────

object StoresLive {
    fun hosts(reporting: Set<String> = emptySet()): List<StoresPipeline.Host> {
        val s = Declarations.fleet
        return StoresPipeline.hosts(
            s.vms.map { it.id to it.alias },
            s.devices.filter { it.os.orEmpty().contains("Android", ignoreCase = true) || it.kind.equals("notebook", ignoreCase = true) }
                .map { Triple(it.id, it.short?.takeIf { x -> x.isNotBlank() } ?: it.id, it.os.orEmpty().contains("Android", ignoreCase = true)) },
            reporting,
        )
    }

    fun decls(): List<StoresPipeline.Decl> = ContainersSource.current().entries.map { StoresPipeline.Decl(it.name, it.image, it.host, it.role) }
}

// ── fragments ─────────────────────────────────────────────────────────────

private fun urlOpener(f: androidx.fragment.app.Fragment): (String) -> Unit = { (f.activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(it) }

class StoresCommitsFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val net = StoresNetState.shared
        val ship = ShipLiveState.shared
        val scope = rememberCoroutineScope()
        val isVisible = visible
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { net.refreshCommits() }
                runCatching { ship.refresh(ctx) }
                delay(60_000)
            }
        }
        StoresCommitsScreen(net.commits, ship.feed, net.loading, net.details, { c -> scope.launch { runCatching { net.detail(c.repo, c.sha) } } },
            { scope.launch { runCatching { net.refreshCommits(force = true) } } }, urlOpener(this))
    }

    companion object { fun newInstance() = StoresCommitsFragment() }
}

class StoresQueueFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val ship = ShipLiveState.shared
        val scope = rememberCoroutineScope()
        val isVisible = visible
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { ship.refresh(ctx, force = true) }
                delay(if (ship.active) ShipLiveState.ACTIVE_POLL_MS else ShipLiveState.IDLE_POLL_MS)
            }
        }
        StoresQueueScreen(ship.feed, ship.error, ship.loading, ship.at, { scope.launch { runCatching { ship.refresh(ctx, force = true) } } }, urlOpener(this))
    }

    companion object { fun newInstance() = StoresQueueFragment() }
}

class StoresAppsFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val ship = ShipLiveState.shared
        val hostLive = HostLiveState.shared
        val scope = rememberCoroutineScope()
        val isVisible = visible
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { ship.refresh(ctx, force = true) }
                runCatching { hostLive.refreshPhones(ctx) }
                delay(if (ship.active) ShipLiveState.ACTIVE_POLL_MS else ShipLiveState.IDLE_POLL_MS)
            }
        }
        StoresAppsScreen(ship.feed, hostLive.phones, ship.error, ship.loading, ship.at) { scope.launch { runCatching { ship.refresh(ctx, force = true) }; runCatching { hostLive.refreshPhones(ctx) } } }
    }

    companion object { fun newInstance() = StoresAppsFragment() }
}

class StoresBinariesFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val net = StoresNetState.shared
        val ship = ShipLiveState.shared
        val hostLive = HostLiveState.shared
        val scope = rememberCoroutineScope()
        val isVisible = visible
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { net.refreshAssets() }
                runCatching { ship.refresh(ctx) }
                runCatching { hostLive.refreshPhones(ctx) }
                runCatching { hostLive.refreshInstalledAll(ctx, StoresLive.hosts(hostLive.phones.keys).filter { it.kind == StoresPipeline.HostKind.VM }.map { it.id }) }
                delay(60_000)
            }
        }
        val installed = hostLive.installed.toMap()
        val binaries = StoresPipeline.imageBinaries(StoresLive.decls(), ship.feed, installed) + StoresPipeline.assetBinaries(net.assets?.rows.orEmpty(), hostLive.phones)
        StoresBinariesScreen(binaries, listOfNotNull(net.assets?.error, ship.error.takeIf { it.isNotBlank() }?.let { "/ship/progress: $it" }) + hostLive.installedError.values.toList(),
            net.loading || ship.loading, net.assets?.at ?: 0L, net.tags.toMap(), { image -> scope.launch { runCatching { net.tagsOf(image) } } },
            { scope.launch { runCatching { net.refreshAssets(force = true) } } }, urlOpener(this))
    }

    companion object { fun newInstance() = StoresBinariesFragment() }
}

class StoresDriftFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val ship = ShipLiveState.shared
        val hostLive = HostLiveState.shared
        val client = remember(ctx) { StoresActionClient(ctx.applicationContext) }
        val scope = rememberCoroutineScope()
        val isVisible = visible
        DriftUi.shared.runAction = { r, dry -> client.run(r, dry) }
        LaunchedEffect(isVisible) {
            while (isVisible) {
                runCatching { ship.refresh(ctx, force = true) }
                runCatching { hostLive.refreshPhones(ctx) }
                runCatching { hostLive.refreshInstalledAll(ctx, StoresLive.hosts(hostLive.phones.keys).filter { it.kind == StoresPipeline.HostKind.VM }.map { it.id }) }
                delay(if (ship.active) ShipLiveState.ACTIVE_POLL_MS else ShipLiveState.IDLE_POLL_MS * 2)
            }
        }
        val data = DriftData(StoresLive.hosts(hostLive.phones.keys), StoresLive.decls(), ship.feed, ship.error, hostLive.installed.toMap(), hostLive.installedError.toMap(),
            hostLive.phones, hostLive.phoneError, hostLive.history.toMap(), hostLive.historyError.toMap(), hostLive.store.toMap(), ship.loading, ship.at)
        StoresDriftScreen(data, DriftUi.shared, { host -> scope.launch { runCatching { hostLive.refreshHistory(ctx, host) } } },
            { scope.launch { runCatching { ship.refresh(ctx, force = true) }; runCatching { hostLive.refreshPhones(ctx) } } }, urlOpener(this))
    }

    companion object { fun newInstance() = StoresDriftFragment() }
}
