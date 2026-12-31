package com.diegonmarcos.cloudc3.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.cloudc3.cloud.C3Data
import com.diegonmarcos.cloudc3.cloud.C3Doc
import com.diegonmarcos.cloudc3.cloud.ContainerSheet
import com.diegonmarcos.cloudc3.cloud.FleetDown
import com.diegonmarcos.cloudc3.cloud.MeshDecl
import com.diegonmarcos.cloudc3.cloud.OpsKind
import com.diegonmarcos.cloudc3.cloud.OpsOutcome
import com.diegonmarcos.cloudc3.cloud.Services
import com.diegonmarcos.cloudc3.cloud.StatusLight
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.FleetRoute
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetColor
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** The APK's res/values string [name] with its %n$ places filled. */
@Composable
private fun words(name: String, vararg args: Any): String =
    args.foldIndexed(fleetString(name)) { i, s, a -> s.replace("%${i + 1}\$s", a.toString()).replace("%${i + 1}\$d", a.toString()) }

@Composable
private fun stateText(s: FleetDown.State): String = when (s) {
    is FleetDown.State.Docker -> s.word
    FleetDown.State.Missing -> words("down_state_missing")
    is FleetDown.State.Unread -> words("down_state_unread", s.why)
}

/** The declared estate, as the APK's FleetDownLoad reads it: every service entry whose vm is a node of the declared mesh. */
private fun declaredEstate(): List<FleetDown.Declared> {
    val vms = MeshDecl.mesh().nodes.map { it.name }.toSet()
    return (Services.publicServices().map { FleetDown.Declared(it.name, it.vm) } + Services.privateServices().map { FleetDown.Declared(it.name, it.vm) })
        .filter { it.vm in vms }.distinct()
}

private fun declaredLifecycle(): Map<String, FleetDown.Lifecycle> =
    FleetDown.lifecycleFrom(runCatching { Json.parseToJsonElement(C3Data.document(C3Doc.CONTAINER_PROJECTS)).jsonObject["lifecycle"].toString() }.getOrDefault(""))

private suspend fun read(platform: AppPlatform, path: String, what: String): OpsOutcome {
    val route = FleetRoute(C3Data.document(C3Doc.C3_OPS_MESH_URLS).split(','), C3Data.document(C3Doc.C3_OPS_BASE_URL))
    val why = mutableListOf<String>()
    for (base in route.legs()) {
        val r = platform.http.send(FleetRequest(base + path, accept = "application/json"))
        if (r.ok) return OpsOutcome.Ok("HTTP ${r.code} $what", r.body, "public")
        if (r.code >= 0) return OpsOutcome.Failed(if (r.code == 401) OpsKind.UNAUTHORIZED else if (r.code == 403) OpsKind.FORBIDDEN else if (r.code == 404) OpsKind.NOT_FOUND else OpsKind.SERVER, "HTTP ${r.code} for $what\n${r.body.take(200)}")
        why += base.substringAfter("://").substringBefore('/') + ": " + r.body.ifEmpty { "unreachable" }
    }
    return OpsOutcome.Failed(OpsKind.NETWORK, why.joinToString("; ").ifBlank { "No ops endpoint in this build." })
}

/**
 * [FleetDown.measure] takes blocking reads and a browser only has suspending ones: the listings are read first, then measure runs once to learn
 * which missing containers it would inspect, those are read, and it runs again over the answers.
 */
private suspend fun measure(platform: AppPlatform): FleetDown.Report = coroutineScope {
    val declared = declaredEstate()
    val lifecycle = declaredLifecycle()
    val listings = declared.map { it.vm }.distinct().map { vm -> async { vm to read(platform, "/health/deployed/$vm", "containers on $vm") } }.awaitAll().toMap()
    val wanted = mutableListOf<Pair<String, String>>()
    FleetDown.measure(declared, deployed = { listings.getValue(it) }, stateOf = { vm, name -> wanted += vm to name; FleetDown.State.Missing }, lifecycle = lifecycle)
    val states = wanted.map { (vm, name) -> async { (vm to name) to FleetDown.stateFrom(read(platform, "/vms/$vm/containers/$name/inspect", "inspect $name")) } }.awaitAll().toMap()
    FleetDown.measure(declared, deployed = { listings.getValue(it) }, stateOf = { vm, name -> states[vm to name] ?: FleetDown.State.Unread("not inspected") }, lifecycle = lifecycle)
}

/** #2250 the APK's down-containers card, measured over the browser's fetch; a row opens the shared container sheet. */
@Composable
actual fun DownContainersCard() {
    val platform = LocalAppPlatform.current
    var measureKey by remember { mutableIntStateOf(0) }
    var report by remember { mutableStateOf<FleetDown.Report?>(null) }
    var at by remember { mutableStateOf(0L) }
    var sheet by remember { mutableStateOf<ContainerSheet.Target?>(null) }
    LaunchedEffect(measureKey) {
        report = null
        val measured = measure(platform)
        at = C3Clock.nowMs()
        report = measured
    }
    DownCard(report, at, onRefresh = { measureKey++ }) { name -> sheet = ContainerSheet.Target(name, name, "") }
    sheet?.let { target -> ContainerSheet.Sheet(target, onOpenUrl = { platform.actions.openUrl(it) }, onDismiss = { sheet = null; measureKey++ }) }
}

@Composable
private fun DownCard(report: FleetDown.Report?, at: Long, onRefresh: () -> Unit, onOpen: (String) -> Unit) {
    C3Card {
        Text(words("down_title"), color = LocalKitPalette.current.accent, style = MaterialTheme.typography.titleMedium)
        if (report == null) {
            val declared = remember { declaredEstate() }
            Line(words("down_measuring", declared.size, declared.map { it.vm }.distinct().size))
            return@C3Card
        }
        when (report) {
            is FleetDown.Report.Unreachable -> Line(words("down_unreachable", report.kind.name, report.detail), StatusLight.State.UNKNOWN)
            FleetDown.Report.NothingDeclared -> Line(words("down_nothing_declared"), StatusLight.State.UNKNOWN)
            is FleetDown.Report.Measured -> {
                val downCount = report.down.values.sumOf { it.size }
                val heldCount = report.held.values.sumOf { it.size }
                if (downCount == 0 && heldCount == 0 && report.blind.isEmpty()) {
                    Line(words("down_all_up", report.declared, report.declaredPerVm.size), StatusLight.State.ON)
                } else {
                    Line(words("down_summary", downCount, heldCount, report.declared), if (downCount == 0 && report.blind.isEmpty()) StatusLight.State.ON else null)
                }
                for (vm in (report.down.keys + report.blind.keys).sorted()) {
                    report.blind[vm]?.let { Line(words("down_vm_blind", vm, report.declaredPerVm[vm] ?: 0, it), StatusLight.State.UNKNOWN) }
                    val rows = report.down[vm] ?: continue
                    Line(words("down_vm_heading", vm, rows.size))
                    for (r in rows) {
                        Line(words("down_row", StatusLight.glyph(StatusLight.State.OFF), r.name, stateText(r.state)), StatusLight.State.OFF) { onOpen(r.name) }
                    }
                }
                // #2178 declared held / on-demand / one-shot: grey, with the declaration's reason, still listed and tappable
                for (vm in report.held.keys.sorted()) {
                    val rows = report.held[vm] ?: continue
                    Line(words("down_held_heading", vm, rows.size))
                    for (r in rows) {
                        Line(words("down_held_row", StatusLight.glyph(StatusLight.State.UNKNOWN), r.name, r.lifecycle.kind, stateText(r.state), r.lifecycle.reason), StatusLight.State.UNKNOWN) { onOpen(r.name) }
                    }
                }
            }
        }
        Line(words("down_refresh", C3Clock.hm(at)), onTap = onRefresh)
    }
}

/** One line of a card; [light] colours it with the StatusLight, [onTap] makes it a button (else it is selectable). */
@Composable
private fun ColumnScope.Line(text: String, light: StatusLight.State? = null, onTap: (() -> Unit)? = null) {
    val colour = when (light) {
        null -> LocalKitPalette.current.textSecondary
        StatusLight.State.ON -> fleetColor("status_light_on")
        StatusLight.State.OFF -> fleetColor("status_light_off")
        StatusLight.State.UNKNOWN, StatusLight.State.UNVERIFIABLE -> fleetColor("status_light_unknown")
    }
    val line = Modifier.fillMaxWidth().padding(vertical = 6.dp)
    if (onTap != null) {
        Text(text, color = colour, style = MaterialTheme.typography.bodySmall, modifier = line.testTag("c3:line:$text").clickable { onTap() })
    } else {
        SelectionContainer { Text(text, color = colour, style = MaterialTheme.typography.bodySmall, modifier = line) }
    }
}
