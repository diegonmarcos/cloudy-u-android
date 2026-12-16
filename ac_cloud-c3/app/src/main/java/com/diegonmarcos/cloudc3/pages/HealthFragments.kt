package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.os.Bundle
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.cloudc3.cloud.GitHubFeed
import com.diegonmarcos.cloudc3.cloud.OpsClient
import com.diegonmarcos.cloudc3.cloud.Services
import com.diegonmarcos.cloudlib.healthcore.HealthCore
import com.diegonmarcos.superapp.ops.dagu.DaguPrefs
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The device-side facts the page needs, read once per refresh: the token, the VPN network. Never a probe of the fleet. */
internal fun deviceVantage(ctx: Context): Pair<Boolean, Boolean?> {
    val token = runCatching { DaguPrefs(ctx).bearerToken.isNotBlank() }.getOrDefault(false)
    val vpn = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }.getOrNull()
    return token to vpn
}

/** Ops > Health > Health (#1955 C): the Health debugger. The old public and private tables are its Lights, every field kept. */
@Composable
fun HealthDebugBody(view: String = "summary", onView: (String) -> Unit = {}, onOpenUrl: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val slice = remember { Declarations.fleet }
    val topo = TopologyLiveState.shared
    val net = NetLiveState.shared
    val version = ContainersSource.version
    var probes by remember { mutableStateOf<Map<String, HealthModel.ProbeOut>>(emptyMap()) }
    var ran by remember { mutableStateOf(false) }
    var internet by remember { mutableStateOf<HealthModel.ProbeOut?>(null) }
    var internetRan by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var probedAt by remember { mutableStateOf("") }
    var device by remember { mutableStateOf(deviceVantage(ctx)) }
    var apiOk by remember { mutableStateOf<Boolean?>(null) }
    var apiWhy by remember { mutableStateOf("") }
    var reports by remember { mutableStateOf<List<OpsLive.Report>?>(null) }
    var reportsWhy by remember { mutableStateOf("") }
    var fleet by remember { mutableStateOf<Map<String, XrayModel.State>>(emptyMap()) }
    // #2152 the c3 API suites (GET /tests/checks) are checks of the SAME model: read on the mesh with no token, cached with their time
    var suiteRead by remember { mutableStateOf<HealthReport.Read?>(null) }

    suspend fun readLive() {
        val src = ApiFleetLive(ctx.applicationContext)
        suiteRead = HealthCache.read(ctx.applicationContext, Checks.path("all"))
        device = deviceVantage(ctx)
        runCatching { ContainersSource.refresh(src) }
        runCatching { topo.refresh(slice, src, { releaseRuns(ctx.applicationContext, Declarations.topology.release) }, true) }
        runCatching { net.refresh(src, 60, true) }
        when (val r = src.get(OpsLive.REPORTS_PATH)) {
            is FleetLive.Result.Body -> { apiOk = true; apiWhy = ""; reports = OpsLive.parseReports(r.text); reportsWhy = if (reports == null) "the answer is not a report list" else "" }
            is FleetLive.Result.Failed -> { apiOk = false; apiWhy = r.why; reports = null; reportsWhy = r.why }
        }
        // the fleet engines' layer report (#1977): read when served, the explicit not-served state otherwise
        fleet = listOf("cloud_health_layers").associateWith { XrayModel.classify(src.get(XrayModel.dataPath(it))) }
    }
    LaunchedEffect(Unit) { readLive() }

    val pub = remember { Services.publicServices() }
    val priv = remember { Services.privateServices() }
    val engineReason = HealthCore.unavailable()

    fun probeAll() {
        if (busy) return
        scope.launch {
            busy = true
            val t0 = System.currentTimeMillis()
            readLive()
            val reason = HealthCore.unavailable()
            if (reason == null) {
                val net1 = HealthCore.probe(HealthModel.INTERNET_TARGET, 3000)
                internet = net1.okJson?.let { HealthModel.parseProbe(it) }
                internetRan = true
                val out = mutableMapOf<String, HealthModel.ProbeOut>()
                val vpn = device.second
                val targets = (if (internet?.status == HealthModel.St.OK) pub.map { "lights.public:${it.name}" to HealthModel.publicUrl(it) } else emptyList()) +
                    (if (vpn != false) priv.mapNotNull { s -> HealthModel.privateTarget(s)?.let { "lights.private:${s.name}" to it } } else emptyList())
                targets.chunked(8).forEach { chunk ->
                    chunk.map { (id, url) -> async(Dispatchers.IO) { id to HealthCore.probe(url, 4000).okJson?.let { HealthModel.parseProbe(it) } } }.awaitAll()
                        .forEach { (id, p) -> if (p != null) out[id] = p }
                }
                probes = out
                val okN = out.values.count { it.status == HealthModel.St.OK }
                HealthCache.recordPhoneRun(ctx, HealthReport.PhoneRun(System.currentTimeMillis(), "${targets.size} declared public and private URLs", okN, targets.size - okN, System.currentTimeMillis() - t0))
            } else { internetRan = true; internet = null; probes = emptyMap() }
            ran = true
            probedAt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            busy = false
        }
    }

    val entries = remember(version) { ContainersSource.current().entries }
    val inputs = remember(version, topo.live) { TopologyModel.Inputs(ContainersSource.current(), slice, TopologyModel.parseInfra(Declarations.infraSlice), topo.live, Declarations.topology) }
    val suiteSnap = remember(suiteRead) { suiteRead?.body?.let { runCatching { Checks.parse(it) }.getOrNull() } }
    val suiteHist = remember(suiteSnap) { suiteSnap?.let { sn -> HealthCache.record(ctx.applicationContext, sn.rows.associate { it.id to it.passed }) } }
    val checks = remember(probes, ran, internet, internetRan, device, apiOk, apiWhy, reports, reportsWhy, fleet, topo.live, net.tunnels, net.tunnelsWhy, version, engineReason, suiteSnap, suiteRead) {
        val v = HealthModel.Vantage(device.first, device.second, internet, internetRan)
        val base = HealthModel.vantageChecks(v) +
            HealthModel.lightsChecks(pub, priv, probes, v, engineReason, ran) +
            HealthPhone.containerChecks(entries) { TopologyModel.containerState(inputs, it) } +
            HealthPhone.vmChecks(slice.vms, topo.live.deployed) +
            HealthPhone.meshChecks(net.tunnels, net.tunnelsWhy, 180, 600) +
            HealthPhone.controlChecks(apiOk, apiWhy) +
            HealthPhone.deliveryChecks(reports, reportsWhy) +
            (suiteSnap?.let { HealthReport.suiteChecks(it, suiteHist?.first.orEmpty(), suiteHist?.second.orEmpty()) }
                ?: listOf(HealthModel.Check("control.suite_read", "control", "c3 API checks (GET /tests/checks)", HealthModel.St.BLIND, "not read: ${suiteRead?.error ?: "reading..."}", kind = "api")))
        val have = base.map { it.layer }.toSet()
        // every other layer reads the fleet engine report: the explicit state of that read, never a made-up reading
        val st = fleet["cloud_health_layers"]
        val fleetChecks = (st as? XrayModel.State.Got)?.report?.checks.orEmpty()
        val why = if (st == null) "route not served yet (#1977): not asked yet" else XrayModel.say(st)
        val notServed = HealthModel.LAYERS.map { it.id }.filter { it !in HealthModel.PHONE_LAYERS && fleetChecks.none { c -> c.layer == it } }.map { HealthModel.fleetNotServed(it, why) }
        base + fleetChecks + notServed
    }
    val analysis = remember(checks) {
        HealthCore.analyze(HealthModel.reportJson(checks), HealthModel.layersJson()).okJson?.let { HealthModel.parseAnalysis(it) }
    }
    val shown = remember(checks, analysis) { if (analysis == null) checks else HealthModel.applied(checks, analysis) }
    val notes = remember(engineReason, analysis, fleet, suiteRead) {
        buildList {
            add("c3 API checks: ${HealthReport.asOf(suiteRead, System.currentTimeMillis())}; the mesh needs no token")
            engineReason?.let { add("$it: phone probes are not run and say so; nothing is guessed.") }
            if (engineReason == null && analysis == null) add("the engine could not attribute the checks: no root cause is shown.")
            add("https targets: the engine probes dns and tcp; tls and http phases are not served yet (health-core is std only, no TLS engine), so a public URL reads degraded with that reason, never up.")
            fleet.forEach { (f, s) -> add("fleet report $f: ${XrayModel.say(s)}") }
        }
    }
    val lastRun = remember(probedAt, suiteSnap) { listOfNotNull(suiteSnap?.ranAt?.let { "c3 API ${HealthReport.clock(it)}" }, probedAt.takeIf { it.isNotBlank() }?.let { "phone $it" }).joinToString(", ") }
    HealthScreen(HealthUi(shown, analysis, notes, busy, probedAt, lastRun), onProbe = { probeAll() }, onOpenUrl = onOpenUrl, view = view, onView = onView)
}

class HealthDebugFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val view = arguments?.getString(ARG_VIEW) ?: "summary"
        HealthDebugBody(view, onView = { v -> (parentFragment?.parentFragment as? PagedFragment ?: parentFragment as? PagedFragment)?.openPage("ops_health_checks_${if (v == "overview") "summary" else v}") }) { url -> (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(url) }
    }

    companion object {
        private const val ARG_VIEW = "view"
        /** [view] is one of [HEALTH_VIEWS]: the declared page ops_health_checks_<view>. */
        fun newInstance(view: String = "summary") = HealthDebugFragment().apply { arguments = Bundle().apply { putString(ARG_VIEW, view) } }
    }
}

/** Ops > Health > Tests (#1955 C, #2152): the DECLARED tests first, then X-ray C3 (engines, per VM, per service, full) with the old Tests suites kept under Suites. */
class XrayFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val slice = remember { Declarations.fleet }
        val vmIds = remember { slice.vms.filter { it.wgIp != null }.map { it.alias } }
        val version = ContainersSource.version
        val svcNames = remember(version) { ContainersSource.current().entries.map { it.name } }
        var states by remember { mutableStateOf<Map<String, XrayModel.State>>(emptyMap()) }
        var runNote by remember { mutableStateOf("") }
        var fresh by remember { mutableStateOf<Map<String, EnginesModel.Fresh>>(emptyMap()) }
        var bodies by remember { mutableStateOf<Map<String, EnginesModel.Body>>(emptyMap()) }
        var runs by remember { mutableStateOf<List<EnginesModel.Run>?>(null) }
        // #1983 the workflow cards: each workflow's own runs, read without a token (cloudy-t-infra is public; the app's GHA card reads GitHub the same way)
        var wfRuns by remember { mutableStateOf<Map<String, Pair<EnginesModel.Body, List<EnginesModel.Run>?>>>(emptyMap()) }
        val deviceIds = remember { XrayModel.deviceIds(slice.devices) }
        var runsWhy by remember { mutableStateOf("not read yet") }
        LaunchedEffect(Unit) {
            val src = ApiFleetLive(ctx.applicationContext)
            // #1983 the engines: freshness, history, and each engine's body (the body route is not served yet, #1977: the card then says why).
            (src.get(OpsLive.REPORTS_PATH) as? FleetLive.Result.Body)?.let { b -> EnginesModel.parseStatus(b.text)?.let { fresh = it } }
            when (val r = src.get("/reports/runs")) {
                is FleetLive.Result.Body -> { runs = EnginesModel.parseRuns(r.text); if (runs == null) runsWhy = "the answer is not a runs list" }
                is FleetLive.Result.Failed -> runsWhy = r.why
            }
            bodies = EnginesModel.ENGINES.filter { it.family != null }.associate { it.id to EnginesModel.classify(it, src.get(XrayModel.dataPath(it.family!!))) }
            val ids = listOf(XrayModel.FULL_FAMILY) + vmIds.map { XrayModel.vmFamily(it) }
            states = ids.associateWith { XrayModel.classify(src.get(XrayModel.dataPath(it))) } +
                deviceIds.map { XrayModel.deviceFamily(it) }.associateWith { XrayModel.classifyDevice(src.get(XrayModel.dataPath(it))) }
            EnginesModel.ENGINES.mapNotNull { it.workflow }.distinct().forEachIndexed { n, file ->
                kotlinx.coroutines.delay(n * GitHubFeed.STAGGER_MS)
                val f = GitHubFeed.workflowRuns(ctx.applicationContext, EnginesModel.INFRA_OWNER, EnginesModel.INFRA_NAME, file, 10)
                wfRuns = wfRuns + (file to (EnginesModel.classifyWorkflow(file, f.status.name, f.body) to f.body?.let { EnginesModel.parseWorkflowRuns(it) }))
            }
        }
        val full = XrayItem("full", "X-ray C3 full", "every VM (hub last), every service, the layer report, the diff", states[XrayModel.FULL_FAMILY] ?: XrayModel.State.Idle)
        val vms = vmIds.map { XrayItem(it, it, "per-VM X-ray", states[XrayModel.vmFamily(it)] ?: XrayModel.State.Idle) }
        val devices = deviceIds.map { XrayItem(it, it, "[app] X-Ray Device: built by the SuperApp's X-Ray (Kotlin, not Rust: the Rust rewrite belongs to #1978)", states[XrayModel.deviceFamily(it)] ?: XrayModel.State.Idle, runnable = false) }
        val services = svcNames.map { XrayItem(it, it, "per-service X-ray: ${XrayModel.dataPath(XrayModel.serviceFamily(it))}", states[XrayModel.serviceFamily(it)] ?: XrayModel.State.NotServed(HealthModel.NOT_SERVED_ROUTE)) }
        val engineItems = EnginesModel.ENGINES.map { e ->
            val wf = e.workflow?.let { wfRuns[it] }
            EngineItem(e, e.family?.let { fresh[it] }, wf?.first ?: bodies[e.id] ?: if (e.family == null && e.workflow == null) EnginesModel.Body.Why(e.note.ifBlank { "no report" }) else EnginesModel.Body.Idle, wf?.second)
        }
        val verdicts = engineItems.associate { it.engine.id to "${it.engine.title} ${EnginesModel.verdictText(it.body)}" }
        // one X-ray run through POST /reports/run (the X-ray tabs, the cloud-xray Engines card and its per-subject chips, #1978): validated here first
        val runXray: (String, String) -> Unit = { kind, subject ->
            val req = XrayModel.runRequest(kind, subject, if (kind == "xray-vm") vmIds else svcNames)
            if (req == null) runNote = "refused here: $kind of '$subject' is not a declared subject"
            else scope.launch {
                val bearer = runCatching { DaguPrefs(ctx).bearerToken }.getOrDefault("")
                runNote = "asking the API to run ${req.first} (${req.second})..."
                val r = withContext(Dispatchers.IO) { OpsClient.runReport(req.first, req.second, bearer) }
                runNote = when (r) {
                    is OpsClient.Outcome.Ok -> "the API accepted ${req.first} (${req.second}): ${r.body.take(160)}"
                    is OpsClient.Outcome.Failed -> "the API did not run ${req.first}: ${r.kind}: ${r.message.lineSequence().first().take(160)} (the X-ray engines are #1978, the routes #1977)"
                }
            }
        }
        XrayScreen(full, vms, services, runNote, view = arguments?.getString("view") ?: "declared", declared = { DeclaredTestsBody() },
            engines = {
                EnginesBody(engineItems, runs, runsWhy, subjects = mapOf("xray-vm" to vmIds, "xray-service" to svcNames), onRunSubject = runXray) { e ->
                    val body = EnginesModel.runBody(e.kind)
                    val wf = EnginesModel.dispatchArgs(e.dispatch)
                    val xray = EnginesModel.xrayRun(e.kind, EnginesModel.XRAY_FULL_SUBJECT, emptyList())
                    if (xray != null) runXray(xray.first, xray.second)
                    else if (body == null && wf != null) scope.launch {
                        val bearer = runCatching { DaguPrefs(ctx).bearerToken }.getOrDefault("")
                        runNote = "asking the API to dispatch ${wf.second}..."
                        val r = withContext(Dispatchers.IO) { OpsClient.dispatchCard(wf.second, bearer) }
                        runNote = when (r) {
                            is OpsClient.Outcome.Ok -> "the API dispatched ${wf.second}: ${r.message.take(160)}"
                            is OpsClient.Outcome.Failed -> "the API did not dispatch ${wf.second}: ${r.kind}: ${r.message.lineSequence().first().take(160)}"
                        }
                    }
                    else if (body == null) runNote = "refused here: ${e.id} has no allow-listed trigger"
                    else scope.launch {
                        val bearer = runCatching { DaguPrefs(ctx).bearerToken }.getOrDefault("")
                        runNote = "asking the API to run ${e.dir}..."
                        val r = withContext(Dispatchers.IO) { OpsClient.runEngine(e.kind!!, bearer) }
                        runNote = when (r) {
                            is OpsClient.Outcome.Ok -> "the API accepted ${e.dir} (${e.kind}): ${r.body.take(160)}"
                            is OpsClient.Outcome.Failed -> "the API did not run ${e.dir}: ${r.kind}: ${r.message.lineSequence().first().take(160)}"
                        }
                    }
                }
            },
            fedBy = { tab -> (EnginesModel.FEEDS[tab] ?: emptyList()).mapNotNull { verdicts[it] } },
            devices = devices,
            onRun = runXray, suites = { OpsMapBody(XrayModel.SUITES_MAP) })
    }

    companion object { fun newInstance(view: String = "declared") = XrayFragment().apply { arguments = Bundle().apply { putString("view", view) } } }
}
