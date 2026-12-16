package com.diegonmarcos.cloudc3.pages

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.GitHubFeed
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.KitStoreRow
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** Test tags of the Health report pages (#2152). */
object ReportTags {
    const val HEADER = "report_header"
    const val UPTIME = "report_uptime"
    const val PROBES = "report_probes"
    const val TESTS = "report_tests"
    fun vm(id: String) = "report_vm_$id"
    fun svc(id: String) = "report_svc_$id"
    fun test(id: String) = "report_test_$id"
}

/**
 * #2152 The Health report's model: one pure half (no Android; HealthReportTest). The report pages read the c3 API on the mesh with NO token
 * (OpsClient legs), cache the last good answer with its time, and show that stale copy WITH the real error when a read fails.
 */
object HealthReport {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private fun parse(t: String) = runCatching { json.parseToJsonElement(t) }.getOrNull()
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull.orEmpty()
    private fun JsonObject.d(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull
    private fun JsonObject.l(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull
    private fun JsonObject.o(k: String) = this[k] as? JsonObject
    private fun JsonObject.a(k: String) = (this[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    /** One read: [body] is the answer (the cached one when [error] is set), [at] when it was taken (ms), [error] the real failure, [stale] a cached body shown after a failed read. */
    data class Read(val body: String?, val at: Long, val error: String?, val stale: Boolean)

    /** "as of 14:03 (5m ago)" plus the real error when the copy is stale; "not read: <why>" when there is no copy. */
    fun asOf(r: Read?, now: Long): String = when {
        r == null -> "reading..."
        r.body == null -> "not read: ${r.error.orEmpty()}"
        r.error != null -> "stale, as of ${clock(r.at)} (${ago(now, r.at)}): ${r.error}"
        else -> "as of ${clock(r.at)} (${ago(now, r.at)})"
    }

    fun clock(ms: Long): String = if (ms <= 0) "–" else java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(ms))
    fun ago(now: Long, ms: Long): String {
        if (ms <= 0) return "never"
        val d = ((now - ms) / 1000).coerceAtLeast(0)
        return when { d < 60 -> "now"; d < 3600 -> "${d / 60}m ago"; d < 86_400 -> "${d / 3600}h ago"; else -> "${d / 86_400}d ago" }
    }

    // ── the single check model: the c3 API suites become checks of the same model as the phone's own ──────────

    /** The layer of a /tests/checks suite (the layers of [HealthModel.LAYERS]). */
    fun suiteLayer(suite: String): String = when (suite) {
        "dns", "routes", "connectivity" -> "edge"
        "tls" -> "certs"
        "containers" -> "containers"
        "wireguard" -> "mesh"
        "deploy" -> "delivery"
        else -> "control"
    }

    /** The c3 API's suite rows as checks: target, layer, host (the target's host), kind (the suite), last result, latency, since and history (facts). */
    fun suiteChecks(snap: Checks.Snapshot, hist: Map<String, String> = emptyMap(), since: Map<String, Long> = emptyMap()): List<HealthModel.Check> =
        snap.rows.map { r ->
            val host = r.target.substringAfter("://").substringBefore('/').substringBefore(':')
            val facts = buildList {
                add("host" to host)
                add("target" to r.target)
                since[r.id]?.let { add("since" to clock(it)) }
                hist[r.id]?.let { add("history" to it) }
            }
            HealthModel.Check("suite:${r.id}", suiteLayer(r.suite), r.name, if (r.passed) HealthModel.St.OK else HealthModel.St.DOWN,
                (r.error ?: r.details).orEmpty(), entity = r.target, kind = r.suite, durationMs = r.timeMs, vantage = "c3-api", facts = facts)
        }

    /** The report header: overall state, the root cause and the time of the last full run. */
    data class Header(val overall: String, val root: String, val lastRun: String, val counts: String)

    fun header(checks: List<HealthModel.Check>, analysis: HealthModel.Analysis?, lastRun: String): Header {
        val down = checks.count { it.status == HealthModel.St.DOWN }
        val warn = checks.count { it.status == HealthModel.St.WARN }
        val ok = checks.count { it.status == HealthModel.St.OK }
        val unread = checks.size - down - warn - ok
        val overall = when { checks.isEmpty() -> "NOTHING READ"; down > 0 -> "DOWN"; warn > 0 -> "DEGRADED"; ok == 0 -> "NOTHING MEASURED"; else -> "OK" }
        val roots = analysis?.roots.orEmpty().mapNotNull { id -> checks.firstOrNull { it.id == id }?.name }
        return Header(overall, if (roots.isEmpty()) "none" else roots.joinToString(", "), lastRun.ifBlank { "not run yet" }, "$ok ok · $warn degraded · $down down · $unread not read")
    }

    // ── Uptime ───────────────────────────────────────────────────────────────

    data class VmUp(val vm: String, val percent: Double, val checks: Int, val up: Int, val down: Int)
    data class SvcUp(val vm: String, val name: String, val percent: Double?, val state: String, val restarts: Int, val ooms: Int, val observedS: Long, val lastEvent: String)

    /** GET /v2/health/uptime is `{windowHours, vms:[...]}`; the older /db/uptime/report is the bare array: both read. */
    fun parseVmUptime(body: String): List<VmUp>? {
        val e = parse(body)
        val arr = when (e) { is JsonArray -> e.mapNotNull { it as? JsonObject }; is JsonObject -> e.a("vms"); else -> return null }
        return arr.map { VmUp(it.s("vm"), it.d("uptimePercent") ?: 0.0, (it.l("checks") ?: 0).toInt(), (it.l("up") ?: 0).toInt(), (it.l("down") ?: 0).toInt()) }.sortedBy { it.percent }
    }

    fun parseSvcUptime(body: String): List<SvcUp>? {
        val o = parse(body) as? JsonObject ?: return null
        return o.a("services").map { SvcUp(it.s("vm"), it.s("name"), it.d("uptime_pct"), it.s("state"), (it.l("restarts") ?: 0).toInt(), (it.l("ooms") ?: 0).toInt(), it.l("observed_s") ?: 0, it.s("last_event")) }
    }

    /** One row per DECLARED container joined to what the API observed (an unobserved one says so: never a made-up 0 or 100). Worst first. */
    fun serviceRows(declared: List<Pair<String, String>>, seen: List<SvcUp>): List<Triple<String, String, SvcUp?>> {
        val by = seen.associateBy { it.name }
        return declared.map { (name, host) -> Triple(name, host, by[name]) }
            .sortedWith(compareBy({ rank(it.third) }, { it.third?.percent ?: 101.0 }, { it.first }))
    }
    private fun rank(s: SvcUp?) = when { s == null -> 2; s.state != "running" -> 0; else -> 1 }

    // ── Probes ───────────────────────────────────────────────────────────────

    data class PollerSnap(val at: String, val vms: Int, val reachable: Int, val ageS: Long?, val reason: String)
    fun parseSnapshot(body: String): PollerSnap? {
        val o = parse(body) as? JsonObject ?: return null
        val s = o.o("snapshot") ?: return PollerSnap("", 0, 0, null, o.s("reason").ifBlank { "no snapshot yet" })
        val vms = s.a("vms")
        return PollerSnap(s.s("timestamp"), vms.size, vms.count { (it["reachable"] as? JsonPrimitive)?.contentOrNull == "true" }, o.l("age_s"), "")
    }

    data class PhoneRun(val at: Long, val covered: String, val ok: Int, val bad: Int, val ms: Long)

    // ── Tests ────────────────────────────────────────────────────────────────

    data class Test(val id: String, val name: String, val kind: String, val path: String, val covers: String, val workflows: List<String>, val registry: String)
    data class TestsDecl(val repo: String, val workflowNames: Map<String, String>, val tests: List<Test>)

    fun parseTests(o: JsonObject): TestsDecl = TestsDecl(
        o.s("repo"),
        (o["workflows"] as? JsonObject)?.entries?.associate { it.key to ((it.value as? JsonPrimitive)?.contentOrNull.orEmpty()) }.orEmpty(),
        o.a("tests").map { t ->
            Test(t.s("id"), t.s("name"), t.s("kind"), t.s("path"), t.s("covers"),
                (t["workflows"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }, t.s("registry"))
        })

    /** The workflow whose runs stand for a test's last run: the first workflow that runs it (a registered script with none is run by lint-pipeline). */
    fun runWorkflow(t: Test): String? = t.workflows.firstOrNull() ?: if (t.kind == "script" && t.registry.isNotBlank()) "lint-pipeline.yml" else null

    data class Failing(val job: String, val step: String)

    /** The first failed step of a run's jobs (GET actions/runs/<id>/jobs). */
    fun parseFailing(body: String): Failing? {
        val o = parse(body) as? JsonObject ?: return null
        for (j in o.a("jobs")) {
            if (j.s("conclusion") != "failure") continue
            val st = j.a("steps").firstOrNull { it.s("conclusion") == "failure" }
            return Failing(j.s("name"), st?.s("name").orEmpty().ifBlank { "(no step recorded)" })
        }
        return null
    }

    fun duration(r: EnginesModel.Run): String = r.seconds?.let { if (it < 120) "${it}s" else "${it / 60}m ${it % 60}s" } ?: "–"
    fun runUrl(repo: String, id: String) = "https://github.com/$repo/actions/runs/$id"
    fun glyph(r: EnginesModel.Run) = when (EnginesModel.runVerdict(r)) { "PASS" -> "✓"; "FAIL" -> "✗"; "RUNNING" -> "…"; else -> "?" }
}

/** The persistent per-source cache and per-check history: the last good answer with its time, the last 20 results of each check. */
object HealthCache {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("c3_health_report", Context.MODE_PRIVATE)

    /** Read [path] from the c3 API (mesh first, no token on the mesh, public bearer last: OpsClient). A failure returns the cached copy WITH the real error. */
    suspend fun read(ctx: Context, path: String): HealthReport.Read {
        val now = System.currentTimeMillis()
        return when (val r = ApiFleetLive(ctx.applicationContext).get(path)) {
            is FleetLive.Result.Body -> {
                if (r.text.length < 400_000) runCatching { prefs(ctx).edit().putString("b:$path", r.text).putLong("t:$path", now).apply() }
                HealthReport.Read(r.text, now, null, false)
            }
            is FleetLive.Result.Failed -> {
                val p = prefs(ctx)
                val c = p.getString("b:$path", null)
                HealthReport.Read(c, p.getLong("t:$path", 0), r.why, c != null)
            }
        }
    }

    /** Append this run's results to each check's history (once per minute at most); returns the history strings and the start of each current streak. */
    fun record(ctx: Context, results: Map<String, Boolean>, now: Long = System.currentTimeMillis()): Pair<Map<String, String>, Map<String, Long>> {
        val p = prefs(ctx)
        val ed = p.edit()
        val hist = mutableMapOf<String, String>()
        val since = mutableMapOf<String, Long>()
        for ((id, ok) in results) {
            val ent = (p.getString("h:$id", "") ?: "").split(';').filter { it.contains('|') }.map { it.substringBefore('|') to it.substringAfter('|').toLongOrNull() }.filter { it.second != null }
                .map { it.first to it.second!! }.toMutableList()
            if (ent.isEmpty() || now - ent.last().second > 60_000) ent += (if (ok) "1" else "0") to now
            val kept = ent.takeLast(20)
            ed.putString("h:$id", kept.joinToString(";") { "${it.first}|${it.second}" })
            hist[id] = kept.joinToString("") { if (it.first == "1") "✓" else "✗" }
            val cur = if (ok) "1" else "0"
            var i = kept.size - 1
            while (i > 0 && kept[i - 1].first == cur) i--
            since[id] = kept[i].second
        }
        ed.apply()
        return hist to since
    }

    /** The phone's own probe runs (Checks > Probe now), newest first. */
    fun phoneRuns(ctx: Context): List<HealthReport.PhoneRun> =
        (prefs(ctx).getString("phone_runs", "") ?: "").split('\n').filter { it.isNotBlank() }.mapNotNull { l ->
            val f = l.split('\t'); if (f.size < 5) null else HealthReport.PhoneRun(f[0].toLongOrNull() ?: 0, f[1], f[2].toIntOrNull() ?: 0, f[3].toIntOrNull() ?: 0, f[4].toLongOrNull() ?: 0)
        }

    fun recordPhoneRun(ctx: Context, run: HealthReport.PhoneRun) {
        val all = (listOf(run) + phoneRuns(ctx)).take(30)
        prefs(ctx).edit().putString("phone_runs", all.joinToString("\n") { "${it.at}\t${it.covered.replace('\t', ' ').replace('\n', ' ')}\t${it.ok}\t${it.bad}\t${it.ms}" }).apply()
    }
}

// ── small shared drawing ─────────────────────────────────────────────────

@Composable
private fun RChip(tag: String, label: String, on: Boolean, click: () -> Unit) {
    val p = LocalKitPalette.current
    val shape = RoundedCornerShape(KitStoreRow.tight)
    Text(label, color = if (on) p.tileInk else p.textPrimary, fontSize = KitStoreRow.caption,
        modifier = Modifier.padding(end = KitStoreRow.tight).background(if (on) p.accent else p.surface, shape).border(1.dp, p.hairline, shape)
            .clickable(onClick = click).padding(horizontal = KitStoreRow.gap, vertical = KitStoreRow.tight).testTag(tag))
}

@Composable
private fun RTitle(text: String) {
    Text(text, color = LocalKitPalette.current.accent, fontSize = KitStoreRow.meta,
        modifier = Modifier.padding(start = KitStoreRow.padH, top = KitStoreRow.gap, bottom = KitStoreRow.tight))
}

@Composable
private fun RLine(text: String, color: Color = LocalKitPalette.current.textSecondary, mono: Boolean = false, tag: String? = null, onTap: (() -> Unit)? = null) {
    Text(text, color = color, fontSize = KitStoreRow.caption, fontFamily = if (mono) FontFamily.Monospace else null,
        modifier = Modifier.fillMaxWidth().then(if (onTap == null) Modifier else Modifier.clickable { onTap() })
            .padding(horizontal = KitStoreRow.padH, vertical = 1.dp).then(if (tag == null) Modifier else Modifier.testTag(tag)))
}

@Composable
private fun RRow(glyph: String, ink: Color, name: String, caption: String, tag: String? = null, onTap: (() -> Unit)? = null) {
    val p = LocalKitPalette.current
    Row(Modifier.fillMaxWidth().then(if (onTap == null) Modifier else Modifier.clickable { onTap() }).then(if (tag == null) Modifier else Modifier.testTag(tag))
        .padding(horizontal = KitStoreRow.padH, vertical = 3.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(glyph, color = ink, fontSize = KitStoreRow.body, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(end = 8.dp))
        Text(name, color = p.textPrimary, fontSize = KitStoreRow.body, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(caption, color = ink, fontSize = KitStoreRow.caption, fontFamily = FontFamily.Monospace, maxLines = 1)
    }
}

/** The one header line of every report page: what it shows, when it was read, and the real error beside a stale copy. */
@Composable
private fun SourceLine(label: String, r: HealthReport.Read?, now: Long) {
    val bad = r != null && r.error != null
    RLine("$label  ${HealthReport.asOf(r, now)}", color = if (bad) KitStoreRow.UPDATE else LocalKitPalette.current.textSecondary)
}

// ── Obsv > Health > Uptime ─────────────────────────────────────────────────

/** Availability over time per VM and per service, from the API's own checks (GET /v2/health/uptime and /services/uptime): no second list of checks. */
class UptimeFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val p = LocalKitPalette.current
        var windowDays by remember { mutableIntStateOf(1) }
        var vmRead by remember { mutableStateOf<HealthReport.Read?>(null) }
        var svcRead by remember { mutableStateOf<HealthReport.Read?>(null) }
        var refresh by remember { mutableIntStateOf(0) }
        LaunchedEffect(windowDays, refresh) {
            val q = if (windowDays == 1) "?hours=24" else "?days=$windowDays"
            vmRead = HealthCache.read(ctx, "/v2/health/uptime$q")
            svcRead = HealthCache.read(ctx, "/v2/health/services/uptime$q")
        }
        val now = System.currentTimeMillis()
        val vms = vmRead?.body?.let { HealthReport.parseVmUptime(it) }
        val seen = svcRead?.body?.let { HealthReport.parseSvcUptime(it) }.orEmpty()
        val version = ContainersSource.version
        val declared = remember(version) { ContainersSource.current().entries.map { it.name to it.host } }
        val rows = remember(declared, seen) { HealthReport.serviceRows(declared, seen) }
        val up = rows.count { it.third?.state == "running" }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(ReportTags.UPTIME)) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
                listOf(1 to "24 h", 7 to "7 d", 30 to "30 d").forEach { (d, l) -> RChip("report_window_$d", l, windowDays == d) { windowDays = d } }
                RChip("report_refresh", "Refresh", true) { refresh++ }
            }
            SourceLine("VMs", vmRead, now)
            SourceLine("Services", svcRead, now)
            RTitle("VMs, availability over the window (${vms?.size ?: 0})")
            if (vms == null) RLine(if (vmRead?.body == null) "No VM uptime read." else "The VM uptime answer is not readable.", color = KitStoreRow.BAD)
            vms?.forEach { v ->
                val ink = if (v.percent >= 99.0) KitStoreRow.UP else if (v.percent > 0) KitStoreRow.UPDATE else KitStoreRow.BAD
                RRow(if (v.percent >= 99.0) "✓" else "✗", ink, v.vm, "${v.percent}%  ${v.up} up / ${v.down} down of ${v.checks} checks", tag = ReportTags.vm(v.vm))
            }
            RTitle("Services up: $up/${rows.size} declared")
            rows.forEach { (name, host, s) ->
                if (s == null) RRow("·", p.textSecondary, name, "$host  not observed in this window", tag = ReportTags.svc(name))
                else {
                    val running = s.state == "running"
                    RRow(if (running) "✓" else "✗", if (running) KitStoreRow.UP else KitStoreRow.BAD, name,
                        "$host  ${s.state}  ${s.percent?.let { "$it%" } ?: "–"}  restarts ${s.restarts}  oom ${s.ooms}", tag = ReportTags.svc(name))
                }
            }
            val extra = seen.filter { s -> declared.none { it.first == s.name } }
            if (extra.isNotEmpty()) {
                RTitle("Observed but not declared (${extra.size})")
                extra.forEach { s -> RRow(if (s.state == "running") "✓" else "✗", if (s.state == "running") KitStoreRow.UP else KitStoreRow.BAD, s.name, "${s.vm}  ${s.state}  ${s.percent?.let { "$it%" } ?: "–"}") }
            }
        }
    }

    companion object { fun newInstance() = UptimeFragment() }
}

// ── Obsv > Health > Probes ─────────────────────────────────────────────────

/** The probe RUNS: when, from which vantage (this phone, the prober VMs, CI) and what each covered. */
class ProbeRunsFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val uri = LocalUriHandler.current
        val p = LocalKitPalette.current
        var checksRead by remember { mutableStateOf<HealthReport.Read?>(null) }
        var snapRead by remember { mutableStateOf<HealthReport.Read?>(null) }
        var statusRead by remember { mutableStateOf<HealthReport.Read?>(null) }
        var runnersRead by remember { mutableStateOf<HealthReport.Read?>(null) }
        var ci by remember { mutableStateOf<Map<String, Pair<EnginesModel.Body, List<EnginesModel.Run>?>>>(emptyMap()) }
        var refresh by remember { mutableIntStateOf(0) }
        val workflows = remember { EnginesModel.ENGINES.mapNotNull { it.workflow }.distinct() }
        LaunchedEffect(refresh) {
            checksRead = HealthCache.read(ctx, Checks.path("all"))
            snapRead = HealthCache.read(ctx, "/v2/health/snapshot")
            statusRead = HealthCache.read(ctx, OpsLive.REPORTS_PATH)
            runnersRead = HealthCache.read(ctx, "/reports/runners")
            workflows.forEachIndexed { n, file ->
                kotlinx.coroutines.delay(n * GitHubFeed.STAGGER_MS)
                val f = GitHubFeed.workflowRuns(ctx.applicationContext, EnginesModel.INFRA_OWNER, EnginesModel.INFRA_NAME, file, 5)
                ci = ci + (file to (EnginesModel.classifyWorkflow(file, f.status.name, f.body) to f.body?.let { EnginesModel.parseWorkflowRuns(it) }))
            }
        }
        val now = System.currentTimeMillis()
        val phone = remember(refresh) { HealthCache.phoneRuns(ctx) }
        val snap = checksRead?.body?.let { runCatching { Checks.parse(it) }.getOrNull() }
        val poller = snapRead?.body?.let { HealthReport.parseSnapshot(it) }
        val families = statusRead?.body?.let { EnginesModel.parseStatus(it) }.orEmpty()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(ReportTags.PROBES)) {
            Row(Modifier.padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) { RChip("report_refresh", "Refresh", true) { refresh++ } }
            RTitle("Vantage: this phone (${phone.size} runs)")
            if (phone.isEmpty()) RLine("No phone run yet: Checks > Probe now probes the declared public and private URLs from this phone.")
            phone.forEach { r -> RRow(if (r.bad == 0) "✓" else "✗", if (r.bad == 0) KitStoreRow.UP else KitStoreRow.BAD, HealthReport.clock(r.at) + " (" + HealthReport.ago(now, r.at) + ")", "${r.covered}: ${r.ok} ok, ${r.bad} not ok, ${r.ms} ms") }
            RTitle("Vantage: prober VMs")
            SourceLine("c3 API checks", checksRead, now)
            if (snap != null) RRow(if (snap.failed == 0L) "✓" else "✗", if (snap.failed == 0L) KitStoreRow.UP else KitStoreRow.BAD, "c3-infra-api on oci-apps",
                "${HealthReport.clock(snap.ranAt ?: 0)}: ${snap.total} checks (${snap.suites.joinToString(", ")}), ${snap.failed} failed, ${snap.timeMs} ms")
            SourceLine("VM poller", snapRead, now)
            if (poller != null) {
                if (poller.reason.isNotBlank()) RLine(poller.reason, color = KitStoreRow.UPDATE)
                else RRow(if (poller.reachable == poller.vms) "✓" else "✗", if (poller.reachable == poller.vms) KitStoreRow.UP else KitStoreRow.BAD, "VM poller",
                    "${poller.at.take(19)}: ${poller.reachable}/${poller.vms} VMs reachable" + (poller.ageS?.let { ", ${it}s old" } ?: ""))
            }
            SourceLine("Runners", runnersRead, now)
            runnersRead?.body?.let { b -> RLine("report runners: " + (Regex("\"runners\":\\[([^\\]]*)\\]").find(b)?.groupValues?.get(1)?.replace("\"", "") ?: "unreadable"), mono = true) }
            RTitle("Vantage: CI (report workflows of cloudy-t-infra)")
            workflows.forEach { file ->
                val got = ci[file]
                val eng = EnginesModel.ENGINES.firstOrNull { it.workflow == file }
                RLine(file + (eng?.let { "  covers: ${it.blurb.take(110)}" } ?: ""), color = p.textPrimary)
                when {
                    got == null -> RLine("  reading...")
                    got.second == null -> RLine("  " + ((got.first as? EnginesModel.Body.Why)?.why ?: "not read"), color = KitStoreRow.UPDATE)
                    got.second!!.isEmpty() -> RLine("  no run listed")
                    else -> got.second!!.take(5).forEach { r ->
                        val bad = EnginesModel.runVerdict(r) == "FAIL"
                        RRow(HealthReport.glyph(r), if (bad) KitStoreRow.BAD else if (EnginesModel.runVerdict(r) == "PASS") KitStoreRow.UP else p.textSecondary,
                            r.createdAt.take(16).replace('T', ' '), "${EnginesModel.runVerdict(r)}  ${HealthReport.duration(r)}  ${r.event}", onTap = { uri.openUri(HealthReport.runUrl(EnginesModel.INFRA_REPO, r.id)) })
                    }
                }
            }
            RTitle("Published report families")
            SourceLine("GET /reports/status", statusRead, now)
            families.values.forEach { f ->
                val ok = f.ok && !f.stale
                RRow(if (ok) "✓" else "✗", if (ok) KitStoreRow.UP else KitStoreRow.BAD, f.family, f.error.ifBlank { f.ageHours?.let { "${it}h old" + if (f.stale) ", stale" else "" } ?: "never published" })
            }
            RLine("The X-ray engines (run buttons, per-VM and per-service reports) are under Tests.", color = p.textSecondary)
        }
    }

    companion object { fun newInstance() = ProbeRunsFragment() }
}

// ── Obsv > Health > Tests: the declared tests ──────────────────────────────

/** The declared-tests list: each test's coverage, script path, last run (time, result, duration, link), history and, on red, the failing step. */
@Composable
fun DeclaredTestsBody() {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val p = LocalKitPalette.current
    val scope = rememberCoroutineScope()
    val decl = remember { HealthReport.parseTests(Declarations.testsDeclared) }
    var kind by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf("") }
    var runs by remember { mutableStateOf<Map<String, Pair<EnginesModel.Body, List<EnginesModel.Run>?>>>(emptyMap()) }
    var checksRead by remember { mutableStateOf<HealthReport.Read?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    var failing by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val wfs = remember { decl.tests.mapNotNull { HealthReport.runWorkflow(it) }.distinct() }
    LaunchedEffect(Unit) {
        checksRead = HealthCache.read(ctx, Checks.path("all"))
        wfs.forEachIndexed { n, file ->
            kotlinx.coroutines.delay(n * GitHubFeed.STAGGER_MS)
            val f = GitHubFeed.workflowRuns(ctx.applicationContext, EnginesModel.INFRA_OWNER, EnginesModel.INFRA_NAME, file, 10)
            runs = runs + (file to (EnginesModel.classifyWorkflow(file, f.status.name, f.body) to f.body?.let { EnginesModel.parseWorkflowRuns(it) }))
        }
    }
    val snap = checksRead?.body?.let { runCatching { Checks.parse(it) }.getOrNull() }
    val now = System.currentTimeMillis()
    val shown = decl.tests.filter { (kind == "all" || it.kind == kind) && (query.isBlank() || it.name.contains(query, true) || it.covers.contains(query, true) || it.path.contains(query, true)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag(ReportTags.TESTS)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = KitStoreRow.padH, vertical = KitStoreRow.tight)) {
            listOf("all", "script", "workflow", "api-suite").forEach { k -> RChip("report_kind_$k", "$k ${if (k == "all") decl.tests.size else decl.tests.count { it.kind == k }}", kind == k) { kind = k } }
        }
        BasicTextField(query, { query = it }, singleLine = true, cursorBrush = SolidColor(p.accent),
            textStyle = TextStyle(color = p.textPrimary, fontSize = KitStoreRow.body, fontFamily = FontFamily.Monospace),
            modifier = Modifier.fillMaxWidth().padding(horizontal = KitStoreRow.padH).border(1.dp, p.hairline, RoundedCornerShape(KitStoreRow.tight)).padding(KitStoreRow.gap).testTag("report_tests_query"))
        SourceLine("API suites (GET /tests/checks)", checksRead, now)
        RLine("${shown.size} of ${decl.tests.size} declared tests; last runs are the GitHub Actions runs of ${decl.repo} (public, no token).")
        shown.forEach { t ->
            val wf = HealthReport.runWorkflow(t)
            val got = wf?.let { runs[it] }
            val list = got?.second.orEmpty()
            val last = list.firstOrNull()
            val suiteRows = if (t.kind == "api-suite") snap?.rows?.filter { it.suite == t.name.removePrefix("tests/") }.orEmpty() else emptyList()
            val verdict = when {
                t.kind == "api-suite" && snap != null -> if (suiteRows.isEmpty()) "NO CHECKS" else if (suiteRows.all { it.passed }) "PASS" else "FAIL"
                last != null -> EnginesModel.runVerdict(last)
                wf == null -> "NO RUN DECLARED"
                got == null -> "READING"
                else -> "NOT READ"
            }
            val ink = when (verdict) { "PASS" -> KitStoreRow.UP; "FAIL" -> KitStoreRow.BAD; else -> p.textSecondary }
            val tag = ReportTags.test(t.id)
            RRow(when (verdict) { "PASS" -> "✓"; "FAIL" -> "✗"; else -> "·" }, ink, t.name, verdict, tag = tag, onTap = {
                open = if (open == t.id) null else t.id
                if (open == t.id && last != null && verdict == "FAIL" && failing[t.id] == null) scope.launch {
                    val body = withContext(Dispatchers.IO) { runCatching { java.net.URL("https://api.github.com/repos/${decl.repo}/actions/runs/${last.id}/jobs").openConnection().let { c -> c.setRequestProperty("Accept", "application/vnd.github+json"); c.connectTimeout = 8000; c.readTimeout = 15000; c.getInputStream().bufferedReader().use { it.readText() } } } }
                    failing = failing + (t.id to (body.getOrNull()?.let { b -> HealthReport.parseFailing(b)?.let { "failing step: ${it.job} > ${it.step}" } ?: "no failed step listed" } ?: "failing step not read: ${body.exceptionOrNull()?.javaClass?.simpleName}"))
                }
            })
            RLine(t.covers.ifBlank { "(no description in the script header)" })
            RLine("${t.kind}  ${t.path}", mono = true)
            if (open == t.id) {
                RLine("runs via: " + (wf?.let { "$it (${decl.workflowNames[it].orEmpty()})" } ?: "no workflow runs it; it is an on-demand script"), mono = true)
                if (t.registry.isNotBlank()) RLine("registry: ${t.registry}", mono = true)
                if (t.kind == "api-suite") suiteRows.take(60).forEach { r -> RLine("${if (r.passed) "✓" else "✗"} ${r.name}  ${r.timeMs} ms  ${r.error ?: r.details}".take(160), color = if (r.passed) KitStoreRow.UP else KitStoreRow.BAD, mono = true) }
                if (got != null && got.second == null) RLine((got.first as? EnginesModel.Body.Why)?.why ?: "last run not read", color = KitStoreRow.UPDATE)
                if (last != null) {
                    RLine("last run: ${last.createdAt.take(19).replace('T', ' ')}  ${EnginesModel.runVerdict(last)}  ${HealthReport.duration(last)}  (tap for the CI log)", onTap = { uri.openUri(HealthReport.runUrl(decl.repo, last.id)) }, color = p.accent)
                    RLine("history: " + list.joinToString("") { HealthReport.glyph(it) }, mono = true)
                    failing[t.id]?.let { RLine(it, color = KitStoreRow.BAD) }
                }
            }
        }
    }
}

/** The Tests page body: the declared tests, then (below) nothing else: the X-ray engines live under it as the page's own tab. */
class DeclaredTestsFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    @Composable
    override fun Content() { DeclaredTestsBody() }
    companion object { fun newInstance() = DeclaredTestsFragment() }
}
