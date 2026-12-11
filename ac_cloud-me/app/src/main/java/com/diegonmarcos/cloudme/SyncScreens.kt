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

/** Profile > Sync > Drift: per app and lane (the engine), then the three files of Cloud Account's Drift as sub-pages (Files, Working, Diff). */
@Composable
fun SyncDriftScreen(decl: JSONObject) {
    Tabbed(listOf(
        AccountTab("engine", "Per app") { SyncDriftEngine(decl) },
        AccountTab("files", "Files") { ProfilesDevicesPage() },
        AccountTab("working", "Working") { ProfilesWorkingPage() },
        AccountTab("diff", "Diff") { ProfilesDiffPage(AccountModel.get(LocalContext.current)) },
    ))
}

@Composable
private fun SyncDriftEngine(decl: JSONObject) {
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

/** Profile > Sync > Sync now: the run (secrets, configs, the fleet token), then Cloud Account's Push and Import configs as sub-pages. */
@Composable
fun SyncNowScreen(decl: JSONObject, pickText: ((String) -> Unit) -> Unit) {
    Tabbed(listOf(
        AccountTab("now", "Sync now") { SyncNowRun(decl) },
        AccountTab("push", "Push") { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) { FleetSetupTab(AccountModel.get(LocalContext.current)) } },
        AccountTab("import-configs", "Import configs") { HostedFragment("me:sync:import-configs", Modifier.fillMaxSize()) { com.diegonmarcos.superapp.settings.ImportConfigsFragment() } },
    ))
}

@Composable
private fun SyncNowRun(decl: JSONObject) {
    val ctx = LocalContext.current
    val c = ThemeBackground.colors(true)
    val scope = rememberCoroutineScope()
    val target = LocalMeTarget.current
    val client = remember { RepoWorkspaceClient(ctx) }
    val markers = remember(decl) { syncMarkers(decl) }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().testTag("me:sync-now").verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ConfigsCard("Sync now", c) {
            ConfigsSubheading(decl.optString("body"), c)
            ConfigsRow("Secrets lane", "repo to the apps only; a secret newer on the device is held back, never pulled", c)
            ConfigsRow("Configs lane", "both ways: repo to the apps, and a newer device value is committed back through Cloud Drive", c)
            ConfigsRow("Sync now", if (busy) "working" else "tap", c, Modifier.testTag("me:sync-now:run"), onClick = {
                if (!busy) scope.launch { busy = true; lines = withContext(Dispatchers.IO) { runCatching { SyncRun.run(ctx, client, markers) }.getOrElse { listOf("✗ " + it.javaClass.simpleName) } }; busy = false }
            })
            lines.forEach { ConfigsRow("", it, c) }
        }
        ConfigsCard("Fleet token to Cloud C3 Webserver", c) {
            ConfigsRow("Path", "repo file, then Cloud Me's credential store (fleet.mesh_token); Cloud C3 Webserver, which owns the token, takes it from the store when it is in front", c)
            ConfigsRow("Open Cloud C3 Webserver", "tap", c, Modifier.testTag("me:sync-now:deliver"), onClick = { target("extapp:cloud-c3-webserver") })
        }
    }
}
