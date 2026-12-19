package com.diegonmarcos.cloudc3.pages

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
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
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.R
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.cloudc3.pages.TopologyModel.Health as H
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** #2137 test tags of Stores > Builds and Installs. */
object ShipTags {
    const val BUILDS = "stores_builds"
    const val INSTALLS = "stores_installs"
    const val SUMMARY = "stores_ship_summary"
    const val REFRESH = "stores_ship_refresh"
    const val ERROR = "stores_ship_error"
    const val JOBS = "stores_ship_jobs"
    fun filter(id: String) = "stores_builds_filter_$id"
    fun build(service: String) = "stores_build_$service"
    fun buildDetail(service: String) = "stores_build_detail_$service"
    fun vm(vm: String) = "stores_install_vm_$vm"
    fun vmService(vm: String, svc: String) = "stores_install_svc_${vm}_$svc"
    fun refusal(vm: String) = "stores_install_refusal_$vm"
    fun disk(vm: String) = "stores_install_disk_$vm"
    fun sha(vm: String) = "stores_install_sha_$vm"
}

/** The one read of GET /ship/progress, shared by Builds, Installs and the notification; every failure keeps the last answer and names its reason. */
class ShipLiveState {
    var feed by mutableStateOf<ShipProgress.Feed?>(null)
    var error by mutableStateOf("")
    var loading by mutableStateOf(false)
    var at by mutableStateOf(0L)

    /** True while a Ship job is queued or running: the pages poll faster. */
    val active: Boolean get() = feed?.runs?.any { r -> r.jobs.any { it.state == "queued" || it.state == "running" } } == true

    suspend fun refresh(ctx: Context, force: Boolean = false) {
        if (loading || (!force && at > 0 && com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() - at < MIN_GAP_MS)) return
        loading = true
        try {
            when (val r = ApiFleetLive(ctx.applicationContext).get("/ship/progress?limit=$LIMIT")) {
                is FleetLive.Result.Body -> ShipProgress.parse(r.text)?.let {
                    feed = it; error = ""; at = com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs()
                    ShipNotifier.update(ctx.applicationContext, it)
                } ?: run { error = "unreadable answer from /ship/progress" }
                is FleetLive.Result.Failed -> error = r.why
            }
        } finally { loading = false }
    }

    companion object {
        const val LIMIT = 6
        const val MIN_GAP_MS = 4_000L
        const val ACTIVE_POLL_MS = 5_000L
        const val IDLE_POLL_MS = 15_000L
        val shared = ShipLiveState()
    }
}

/** #2137 the progress notification, Cloud Store parity where it makes sense: one determinate notification while a Ship run is active (services done of total), a final one when it ends. Posted only while a Stores progress page is visible; nothing polls in the background. */
object ShipNotifier {
    const val CHANNEL = "stores_ship_progress"
    const val ID = 2137
    private var lastActive = false
    private var lastRun = 0L

    @SuppressLint("MissingPermission")
    fun update(ctx: Context, feed: ShipProgress.Feed) {
        val card = ShipProgress.card(feed) ?: return
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        if (!card.ongoing && !(lastActive && card.runNumber == lastRun)) { lastActive = false; return }   // idle: nothing to show, nothing was shown
        if (Build.VERSION.SDK_INT >= 26) {
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(NotificationChannel(CHANNEL, "Stores: Ship progress", NotificationManager.IMPORTANCE_LOW))
        }
        val b = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_code).setContentTitle(card.title).setContentText(card.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(card.text)).setOnlyAlertOnce(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS).setPriority(NotificationCompat.PRIORITY_LOW)
        if (card.ongoing) b.setOngoing(true).setProgress(card.max, card.progress.coerceAtMost(card.max), card.progress == 0 && card.max <= 1)
        else b.setOngoing(false).setAutoCancel(true).setProgress(0, 0, false)
        runCatching { nm.notify(ID, b.build()) }
        lastActive = card.ongoing; lastRun = card.runNumber
    }
}

@Composable
private fun shipColor(h: H): Color {
    val p = LocalKitPalette.current
    return when (h) { H.OK -> p.ok; H.WARN -> p.warn; H.BAD -> p.bad; else -> p.textSecondary }
}

/** A thin determinate bar: [fraction] of the width filled. */
@Composable
private fun Bar(fraction: Float, color: Color) {
    val p = LocalKitPalette.current
    Box(Modifier.fillMaxWidth().height(4.dp).background(p.hairline, RoundedCornerShape(2.dp))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(4.dp).background(color, RoundedCornerShape(2.dp)))
    }
}

@Composable
private fun Header(summary: String, error: String, loading: Boolean, at: Long, onRefresh: () -> Unit) {
    val p = LocalKitPalette.current
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(summary + if (at > 0) "   updated ${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(at))}" else "", color = p.textSecondary,
                fontSize = KitDensity.caption, modifier = Modifier.weight(1f).testTag(ShipTags.SUMMARY))
            Text(if (loading) "Reading..." else "Refresh", color = p.accent, fontSize = KitDensity.caption,
                modifier = Modifier.clickable(enabled = !loading, onClick = onRefresh).padding(6.dp).testTag(ShipTags.REFRESH))
        }
        if (error.isNotBlank()) Text("x /ship/progress: $error", color = p.bad, fontSize = KitDensity.caption, modifier = Modifier.testTag(ShipTags.ERROR))
    }
}

private fun jobLine(r: ShipProgress.Run, j: ShipProgress.Job): String =
    "${orchGlyph(jobHealth(j))} Run #${r.number}  ${j.name}  ${j.state}  queued ${ShipProgress.duration(j.queuedS)}  ran ${ShipProgress.duration(j.runS)}" + if (j.stepNow.isNotBlank()) "  ${j.stepNow}" else ""

private fun jobHealth(j: ShipProgress.Job): H = when (j.state) { "success" -> H.OK; "failure" -> H.BAD; "queued", "running", "cancelled" -> H.WARN; else -> H.NONE }

/**
 * Stores > Builds: the Ship build jobs (the job rows with their step progress and queued-vs-run time), then one row per service: queued, waiting for a slot,
 * building, pushed, failed, skipped, with queued time and build time apart, the last successful build date, and on red the failing step and the error lines.
 */
@Composable
fun ShipBuildsScreen(feed: ShipProgress.Feed?, error: String, loading: Boolean, at: Long, onRefresh: () -> Unit, onUrl: (String) -> Unit) {
    val p = LocalKitPalette.current
    var filter by remember { mutableStateOf("all") }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val rows = feed?.let { ShipProgress.buildRows(it) }.orEmpty()
    val sum = feed?.let { ShipProgress.buildSummary(it) }
    val filters = listOf("all" to "All", "active" to "Active", "failed" to "Failed", "pushed" to "Pushed", "skipped" to "Skipped", "older" to "Older")
    // #2151 builds by time with filters: status (the chips below), service text, workflow (the run's event) and date window; the "N more service(s)" slot-wait rows stay
    var query by remember { mutableStateOf("") }
    var workflow by remember { mutableStateOf("all") }
    var window by remember { mutableStateOf("all") }
    val entries = feed?.let { StoresPipeline.buildEntries(it) }.orEmpty()
    val timed = StoresPipeline.filterBuilds(entries, "all", query, workflow, window, com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() / 1000).map { it.row }
    val slotWait = if (query.isBlank() && workflow == "all" && window == "all") rows.filter { Regex("^\\d+ more").containsMatchIn(it.service) } else emptyList()
    val shown = (slotWait + timed).filter {
        when (filter) {
            "active" -> it.state in setOf(ShipProgress.BuildState.BUILDING, ShipProgress.BuildState.WAITING, ShipProgress.BuildState.QUEUED)
            "failed" -> it.state == ShipProgress.BuildState.FAILED
            "pushed" -> it.state == ShipProgress.BuildState.PUSHED
            "skipped" -> it.state == ShipProgress.BuildState.SKIPPED
            "older" -> it.state == ShipProgress.BuildState.NOT_SEEN
            else -> true
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp).testTag(ShipTags.BUILDS)) {
        Header(if (sum == null) "Builds  reading..." else "Builds  ${sum.building} building  ${sum.waiting} waiting  ${sum.queuedJobs} job(s) queued  ${sum.pushed} pushed  ${sum.failed} failed  ${sum.skipped} skipped",
            error, loading, at, onRefresh)
        if (feed != null) {
            val jobs = feed.runs.flatMap { r -> r.jobs.filter { it.kind == "build" }.map { r to it } }.take(12)
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp).testTag(ShipTags.JOBS)) {
                Text("Build jobs (runner queue and run time, per VM)", color = p.accent, fontSize = KitDensity.body)
                jobs.forEach { (r, j) ->
                    val h = jobHealth(j)
                    val steps = j.steps.size
                    val doneSteps = j.steps.count { it.state != "running" && it.state != "queued" }
                    Column(Modifier.fillMaxWidth().clickable(enabled = j.url.isNotBlank()) { onUrl(j.url) }.padding(vertical = 2.dp)) {
                        Text(jobLine(r, j), color = shipColor(h), fontSize = KitDensity.caption)
                        if (j.state == "running" && steps > 0) Bar(doneSteps.toFloat() / steps, shipColor(h))
                        if (j.state == "queued") Text("waiting for a runner since ${ShipProgress.dateTime(j.createdAt)}", color = p.warn, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 14.dp))
                    }
                }
                if (jobs.isEmpty()) Text("no Ship build job in the last ${ShipLiveState.LIMIT} runs", color = p.textSecondary, fontSize = KitDensity.caption)
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                filters.forEach { (id, label) ->
                    Text(label, color = if (id == filter) p.tileInk else p.textPrimary, fontSize = KitDensity.caption,
                        modifier = Modifier.padding(end = 6.dp).background(if (id == filter) p.accent else p.surface, RoundedCornerShape(6.dp)).border(1.dp, p.hairline, RoundedCornerShape(6.dp))
                            .clickable { filter = id }.padding(horizontal = 10.dp, vertical = 4.dp).testTag(ShipTags.filter(id)))
                }
            }
            FilterChips(StoresPipeline.BUILD_WINDOW, window, "builds_window") { window = it }
            FilterChips(listOf("all" to "Any workflow") + StoresPipeline.workflows(entries).map { it to it }, workflow, "builds_workflow") { workflow = it }
            QueryField(query, "service") { query = it }
            Text("${shown.size} of ${rows.size} services (seen in the last ${feed.runs.size} Ship runs), newest first", color = p.textSecondary, fontSize = KitDensity.caption)
        } else if (error.isBlank()) Text("reading...", color = p.textSecondary, fontSize = KitDensity.caption)
        shown.forEach { r ->
            val color = shipColor(r.health)
            val key = "${r.service}/${r.vm}"
            val expanded = open[key] == true || r.state == ShipProgress.BuildState.FAILED
            Column(Modifier.fillMaxWidth().padding(vertical = 2.dp).border(1.dp, if (r.health == H.BAD) p.bad else p.hairline, RoundedCornerShape(6.dp)).testTag(ShipTags.build(r.service))) {
                Column(Modifier.fillMaxWidth().clickable { open[key] = open[key] != true }.padding(6.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text("${orchGlyph(r.health)} ${r.service}", color = color, fontSize = KitDensity.body, modifier = Modifier.weight(1f))
                        Text("${r.state.label}  ${r.vm}  #${r.runNumber}", color = color, fontSize = KitDensity.caption)
                    }
                    Text(ShipProgress.timesLine(r), color = p.textSecondary, fontSize = KitDensity.caption)
                    Text(ShipProgress.lastSuccessLine(r.lastSuccess), color = p.textSecondary, fontSize = KitDensity.caption)
                }
                if (expanded) Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 6.dp).testTag(ShipTags.buildDetail(r.service))) {
                    if (r.failedStep.isNotBlank()) Text("failed in ${r.failedStep}${if (r.reason.isNotBlank()) "  (${r.reason})" else ""}", color = p.bad, fontSize = KitDensity.caption)
                    r.errorLines.forEach { Text(it, color = p.bad, fontSize = KitDensity.caption) }
                    if (r.state == ShipProgress.BuildState.FAILED && r.errorLines.isEmpty()) Text("no error line in the service log", color = p.textSecondary, fontSize = KitDensity.caption)
                    if (r.reason.isNotBlank() && r.state != ShipProgress.BuildState.FAILED) Text(r.reason, color = p.textSecondary, fontSize = KitDensity.caption)
                    if (r.sha.isNotBlank()) Text("commit ${ShipProgress.short(r.sha)}  started ${ShipProgress.dateTime(r.startedAt)}", color = p.textSecondary, fontSize = KitDensity.caption)
                    if (r.runUrl.isNotBlank()) Text("open run #${r.runNumber}", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onUrl(r.runUrl) }.padding(vertical = 3.dp))
                }
            }
        }
    }
}

/**
 * Stores > Installs: per VM, the Ship deploy run targeting it. Headline state (queued, building, deploying, deployed, failed, REFUSED), the deploy job's
 * step progress, per service pull > recreate > healthy, the deployed sha against main, the refusals with the gate's own reason, and the disk free that gates deploys.
 */
@Composable
fun ShipInstallsScreen(feed: ShipProgress.Feed?, declaredVms: List<String>, error: String, loading: Boolean, at: Long, onRefresh: () -> Unit, onUrl: (String) -> Unit) {
    val p = LocalKitPalette.current
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val rows = feed?.let { ShipProgress.vmRows(it, declaredVms) }.orEmpty()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp).testTag(ShipTags.INSTALLS)) {
        Header(if (feed == null) "Installs  reading..." else "Installs  ${rows.count { it.state == ShipProgress.VmState.DEPLOYING }} deploying  ${rows.count { it.state == ShipProgress.VmState.DEPLOYED }} deployed  " +
            "${rows.count { it.state == ShipProgress.VmState.REFUSED }} refused  ${rows.count { it.state == ShipProgress.VmState.FAILED }} failed  ${rows.size} VMs", error, loading, at, onRefresh)
        if (feed == null && error.isBlank()) Text("reading...", color = p.textSecondary, fontSize = KitDensity.caption)
        rows.forEach { r ->
            val color = shipColor(r.health)
            val showSvc = open[r.vm] != false
            Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).border(1.dp, if (r.health == H.BAD) p.bad else p.hairline, RoundedCornerShape(6.dp)).testTag(ShipTags.vm(r.vm))) {
                Column(Modifier.fillMaxWidth().clickable { open[r.vm] = !showSvc }.padding(6.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text("${orchGlyph(r.health)} ${r.vm}${if (r.declared) "" else "  (not declared)"}", color = color, fontSize = KitDensity.body, modifier = Modifier.weight(1f))
                        Text(r.state.label + (r.run?.let { "  #${it.number}" } ?: ""), color = color, fontSize = KitDensity.caption)
                    }
                    val job = r.deployJob ?: r.buildJob
                    if (job != null) {
                        val steps = job.steps.size
                        if (job.state == "running" && steps > 0) Bar(job.steps.count { it.state != "running" && it.state != "queued" }.toFloat() / steps, color)
                        Text("queued ${ShipProgress.duration(r.queuedS)}  ran ${ShipProgress.duration(r.runS)}  ${job.name}${if (r.stepNow.isNotBlank()) "  ${r.stepNow}" else ""}", color = p.textSecondary, fontSize = KitDensity.caption)
                    }
                }
                // outside the clickable header: a tag inside a merged (clickable) node is not a node of its own
                Text(ShipProgress.shaLine(r), color = if ((r.behindMain ?: 0L) > 0L) p.warn else p.textSecondary, fontSize = KitDensity.caption,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp).testTag(ShipTags.sha(r.vm)))
                Text(ShipProgress.diskLine(r), color = if (r.gate?.ok == false) p.bad else p.textSecondary, fontSize = KitDensity.caption,
                    modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 4.dp).testTag(ShipTags.disk(r.vm)))
                r.refusals.forEach { f ->
                    Text("REFUSED (${f.kind}): ${f.reason}", color = p.bad, fontSize = KitDensity.caption, modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 3.dp).testTag(ShipTags.refusal(r.vm)))
                }
                if (showSvc) {
                    val svcs = r.services
                    if (svcs.isNotEmpty()) {
                        val done = svcs.count { it.phase == "healthy" || it.phase == "failed" || it.phase == "skipped" || it.phase == "refused" }
                        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, bottom = 4.dp)) {
                            Text("$done/${maxOf(svcs.size, r.deployJob?.log?.total ?: 0)} services", color = p.textSecondary, fontSize = KitDensity.caption)
                            svcs.sortedBy { rankSvc(it) }.forEach { s ->
                                val h = ShipProgress.svcHealth(s)
                                Text("${orchGlyph(h)} ${s.name}  ${s.phase}  ${ShipProgress.deployTrail(s)}  ${ShipProgress.duration(s.runS)}${if (s.reason.isNotBlank() && s.reason != "ok") "  ${s.reason}" else ""}",
                                    color = shipColor(h), fontSize = KitDensity.caption, modifier = Modifier.fillMaxWidth().testTag(ShipTags.vmService(r.vm, s.name)))
                                if (s.phase == "failed") s.errorLines.forEach { Text(it, color = p.bad, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 14.dp)) }
                            }
                        }
                    } else if (r.state == ShipProgress.VmState.DEPLOYING || r.state == ShipProgress.VmState.QUEUED) {
                        Text("waiting for the first service line", color = p.textSecondary, fontSize = KitDensity.caption, modifier = Modifier.padding(start = 14.dp, bottom = 4.dp))
                    }
                    r.history.take(5).forEach { (run, st) ->
                        Text("${orchGlyph(ShipProgress.vmHealth(st))} run #${run.number}  ${st.label}  ${run.event}  ${ShipProgress.short(run.sha)}  ${run.title.take(60)}", color = shipColor(ShipProgress.vmHealth(st)), fontSize = KitDensity.caption,
                            modifier = Modifier.fillMaxWidth().clickable(enabled = run.url.isNotBlank()) { onUrl(run.url) }.padding(start = 14.dp, end = 6.dp, bottom = 2.dp))
                    }
                    val headRun = r.run
                    if (headRun != null && headRun.url.isNotBlank()) Text("open run #${headRun.number}", color = p.accent, fontSize = KitDensity.caption, modifier = Modifier.clickable { onUrl(headRun.url) }.padding(start = 14.dp, bottom = 4.dp, top = 2.dp))
                }
            }
        }
    }
}

private fun rankSvc(s: ShipProgress.Svc) = when (s.phase) { "failed", "refused" -> 0; "recreating", "pulling", "building" -> 1; "healthy", "pushed" -> 3; else -> 2 }

/** Re-reads while the page is visible: every 5 s while a Ship job is active, else every 15 s; stops when the page leaves the screen. */
@Composable
private fun rememberShipLive(visible: Boolean): Pair<ShipLiveState, () -> Unit> {
    val ctx = LocalContext.current
    val state = ShipLiveState.shared
    val scope = rememberCoroutineScope()
    LaunchedEffect(visible) {
        while (visible) {
            runCatching { state.refresh(ctx, force = true) }
            delay(if (state.active) ShipLiveState.ACTIVE_POLL_MS else ShipLiveState.IDLE_POLL_MS)
        }
    }
    return state to { scope.launch { runCatching { state.refresh(ctx, force = true) } }; Unit }
}

/** The VMs the fleet declares (the names a Ship job uses): the alias, else the id. */
fun shipDeclaredVms(): List<String> = Declarations.fleet.vms.map { it.alias.ifBlank { it.id } }.filter { it.isNotBlank() }.distinct()

class StoresBuildsFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val (state, reread) = rememberShipLive(visible)
        ShipBuildsScreen(state.feed, state.error, state.loading, state.at, reread) { (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(it) }
    }

    companion object { fun newInstance() = StoresBuildsFragment() }
}

class StoresInstallsFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    @Composable
    override fun Content() {
        val (state, reread) = rememberShipLive(visible)
        val vms = remember { shipDeclaredVms() }
        ShipInstallsScreen(state.feed, vms, state.error, state.loading, state.at, reread) { (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(it) }
    }

    companion object { fun newInstance() = StoresInstallsFragment() }
}
