package com.diegonmarcos.cloudme

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.fleetconfigs.ConfigsCard
import com.diegonmarcos.superapp.fleetconfigs.ConfigsRow
import com.diegonmarcos.superapp.fleetconfigs.ConfigsSubheading
import com.diegonmarcos.superapp.fleetconfigs.ConfigsTable
import com.diegonmarcos.superapp.profile.AccountModel
import com.diegonmarcos.superapp.profile.FleetSetupTab
import com.diegonmarcos.superapp.profile.ProfilesDevicesPage
import com.diegonmarcos.superapp.profile.ProfilesDiffPage
import com.diegonmarcos.superapp.profile.ProfilesWorkingPage
import com.diegonmarcos.superapp.profile.SyncEngine
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspaceClient
import com.diegonmarcos.superapp.themebg.ThemeBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The lane markers a Sync page declares (`secret_markers`): data, never a name in Kotlin. */
internal fun syncMarkers(decl: JSONObject): List<String> = decl.optJSONArray("secret_markers")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()

/** Profile > Sync > Drift (a detail view of the Sync tab, #2153): per app and lane (the engine). Its Files, Working and Diff are views of their own (AccountPages.kt). */
@Composable
internal fun SyncDriftEngine(decl: JSONObject) {
    val ctx = LocalContext.current
    val c = ThemeBackground.colors(true)
    val scope = rememberCoroutineScope()
    val client = remember { RepoWorkspaceClient(ctx) }
    val markers = remember(decl) { syncMarkers(decl) }
    var snap by remember { mutableStateOf<SyncRun.Snapshot?>(null) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    // what is held already (no fetch): the drift of the last read
    LaunchedEffect(Unit) { snap = withContext(Dispatchers.IO) { runCatching { SyncRun.snapshot(ctx, markers) }.getOrNull() } }
    fun refresh() = scope.launch {
        busy = true
        val (line, s) = withContext(Dispatchers.IO) { SyncRun.refresh(ctx, client, markers) }
        note = line; snap = s; busy = false
    }
    val (repo, file) = remember { SyncRun.source() }
    Column(Modifier.fillMaxSize().testTag("me:sync-drift").verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ConfigsCard("Drift per app", c) {
            ConfigsSubheading(decl.optString("body"), c)
            ConfigsRow("Repo file", "$repo / $file, read through Cloud Drive", c)
            if (note.isNotEmpty()) ConfigsSubheading(note, c)
            val s = snap
            if (s == null) ConfigsRow("State", "nothing read yet", c)
            else {
                ConfigsRow("Plan", s.line, c)
                ConfigsTable(
                    listOf("App", "Secrets lane", "Configs lane"),
                    SyncEngine.perApp(s.rows, s.apps).map { listOf(it.label, it.secrets.toString(), it.configs.toString()) }, c,
                )
            }
            ConfigsRow("Read the repo file and every app", if (busy) "working" else "tap", c, Modifier.testTag("me:sync-drift:refresh"), onClick = { if (!busy) refresh() })
        }
        snap?.let { s ->
            val off = s.rows.filter { it.state != SyncEngine.State.IN_SYNC }
            ConfigsCard("Fields that are not in sync", c) {
                if (off.isEmpty()) ConfigsRow("Result", "every observed field is in sync", c)
                else ConfigsTable(listOf("Field", "Lane", "State"), off.map { listOf(it.path, it.lane.name.lowercase(), it.state.name.lowercase().replace('_', ' ')) }, c)
            }
        }
    }
}

/** #2153 Profile > Sync > App diff: one app's two lanes, field by field (path and state, never a value), with its own Sync and Dry run per lane. The app is the detail argument. */
@Composable
fun SyncAppScreen(decl: JSONObject, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val c = ThemeBackground.colors(true)
    val scope = rememberCoroutineScope()
    val app = LocalProfileDetailArg.current
    val client = remember { RepoWorkspaceClient(ctx) }
    val markers = remember(decl) { syncMarkers(decl) }
    var snap by remember { mutableStateOf<SyncRun.Snapshot?>(null) }
    var said by remember { mutableStateOf("") }
    var tick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(tick) { snap = withContext(Dispatchers.IO) { runCatching { SyncRun.snapshot(ctx, markers) }.getOrNull() } }
    fun go(label: String, call: () -> String) { scope.launch { said = "$label: working"; said = "$label: " + withContext(Dispatchers.IO) { runCatching(call).getOrElse { "✗ " + it.javaClass.simpleName } }; tick++ } }
    Column(modifier.fillMaxSize().testTag("me:sync-app:$app").verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val s = snap
        val label = s?.apps?.firstOrNull { it.id == app }?.label ?: app.ifBlank { "no app" }
        for (lane in SyncEngine.Lane.values()) {
            val rows = s?.rows?.filter { it.app == app && it.lane == lane }.orEmpty()
            val one = SyncRun.Scope(lanes = setOf(lane), app = app)
            ConfigsCard("$label · ${lane.name.lowercase()}", c) {
                ConfigsRow("State", if (s == null) "nothing read yet" else SyncReports.stateOf(SyncEngine.Cell(rows.count { it.state == SyncEngine.State.IN_SYNC }, rows.count { it.state == SyncEngine.State.DRIFTED }, rows.count { it.state == SyncEngine.State.MISSING }, rows.count { it.state == SyncEngine.State.NEWER_ON_DEVICE })).replace('_', ' ') + " · ${rows.size} fields · last sync " + SyncLast.get(ctx, app, lane).ifBlank { "never" }, c)
                if (rows.isNotEmpty()) ConfigsTable(listOf("Field", "State"), rows.map { listOf(it.path, it.state.name.lowercase().replace('_', ' ')) }, c)
                ConfigsRow("Dry run", "what would change, nothing written", c, Modifier.testTag("me:sync-app:dry:${lane.name.lowercase()}"), onClick = {
                    go("Dry run") { SyncRun.dryRun(ctx, client, markers, one).let { r -> SyncReports.appLines(r).ifEmpty { listOf("nothing to move") }.joinToString("; ") } }
                })
                ConfigsRow("Sync", "move this lane for $label", c, Modifier.testTag("me:sync-app:sync:${lane.name.lowercase()}"), onClick = {
                    go("Sync") { SyncRun.runWithReport(ctx, client, markers, one, "sync").lines.lastOrNull().orEmpty() }
                })
            }
        }
        if (said.isNotBlank()) ConfigsSubheading(said, c)
    }
}

/** #2153 Profile > Sync > Report: the dry runs and real runs of this phone, newest first: the lines each printed and, per app and lane, the fields it moved or would move. */
@Composable
fun SyncReportScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val c = ThemeBackground.colors(true)
    val reports = remember { SyncReports.all(ctx) }
    Column(modifier.fillMaxSize().testTag("me:sync-report").verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (reports.isEmpty()) ConfigsCard("Reports", c) { ConfigsRow("Nothing yet", "run Dry run or Sync all on the Sync tab", c) }
        reports.forEach { r ->
            ConfigsCard((if (r.mode == "dryRun") "Dry run" else "Sync · ${r.mode}") + " · " + r.at.take(19).replace('T', ' ') + (if (r.ok) "" else " · failed"), c) {
                ConfigsRow("Scope", r.scope, c)
                r.lines.forEach { ConfigsRow("", it, c) }
                val per = SyncReports.appLines(r)
                if (per.isEmpty()) ConfigsRow("Per app", "nothing to move", c) else per.forEach { ConfigsRow("", it, c) }
            }
        }
    }
}

/** #2153 Profile > Connect > Provider: one provider's status with its real reason, its IDs and the repos it found (from the last scan). The provider is the detail argument. */
@Composable
fun ProviderDetailScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val c = ThemeBackground.colors(true)
    val id = LocalProfileDetailArg.current
    var res by remember { mutableStateOf(ProfileScan.lastResult()) }
    LaunchedEffect(Unit) { if (res == null) res = withContext(Dispatchers.IO) { runCatching { ProfileScan.refresh(ctx) }.getOrNull() } }
    val p = res?.providers?.firstOrNull { it.id == id }
    Column(modifier.fillMaxSize().testTag("me:connect-provider:$id").verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ConfigsCard(p?.label ?: id, c) {
            if (p == null) ConfigsRow("State", "not scanned yet", c)
            else {
                ConfigsRow("Status", p.status.wire.replace('_', ' ') + " · " + p.reason, c)
                ConfigsRow("IDs", p.ids.joinToString(", ").ifBlank { "none" }, c)
                ConfigsRow("Actions", p.actions.joinToString(" · "), c)
            }
        }
        val found = res?.repos?.filter { r -> r.sources.any { it.providerId == id } }.orEmpty()
        ConfigsCard("Repos it found · ${found.size}", c) {
            found.take(80).forEach { r -> ConfigsRow(r.name, r.sources.filter { it.providerId == id }.joinToString(", ") { it.accountId } + " · " + r.visibility.label.lowercase(), c) }
            if (found.isEmpty()) ConfigsRow("None", "no repo came from this provider", c)
        }
    }
}
