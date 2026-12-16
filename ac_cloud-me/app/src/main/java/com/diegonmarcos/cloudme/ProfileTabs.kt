package com.diegonmarcos.cloudme

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.diegonmarcos.superapp.fleetconfigs.ConfigsRow
import com.diegonmarcos.superapp.profile.AppCredentialsStore
import com.diegonmarcos.superapp.profile.DeviceVault
import com.diegonmarcos.superapp.profile.FleetTokenImport
import com.diegonmarcos.superapp.profile.ForgeClient
import com.diegonmarcos.superapp.profile.IdentityCard
import com.diegonmarcos.superapp.profile.ProfileGroup
import com.diegonmarcos.superapp.profile.ProfileRow
import com.diegonmarcos.superapp.profile.ProviderEntry
import com.diegonmarcos.superapp.profile.ProviderListRows
import com.diegonmarcos.superapp.profile.SyncEngine
import com.diegonmarcos.superapp.profile.VaultSource
import com.diegonmarcos.superapp.profile.YouLine
import com.diegonmarcos.superapp.profile.rememberDriveScan
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspaceClient
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.uikit.KitAction
import com.diegonmarcos.superapp.uikit.KitActionBar
import com.diegonmarcos.superapp.uikit.KitState
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * #2153 Cloud Me > Profile is exactly three top tabs in the shared navbar strip, each feeding the next: Connect (who you are, then one list of providers,
 * the two drives among them), Repos (the repos the credentials reach), Sync (what can be synced to this phone). A tab is ONE list of rows, each with a
 * status dot, a live line, one action and a chevron; everything the earlier Profile pages held is a DETAIL VIEW opened from a row
 * (ui.sections[me-profile].details, each with its page file), with a Back row: no strip, chip row or tab row sits inside a page.
 * A deep link to a detail id (page:me-profile/<detail>) lands here through [LocalProfileDetailRequest]; a row may open a detail with an argument
 * (`connect-signin-provider:google`), read through [LocalProfileDetailArg].
 */
val LocalProfileDetailRequest = staticCompositionLocalOf<String?> { null }
val LocalProfileDetailArg = staticCompositionLocalOf { "" }

private const val SECTION = "me-profile"

@Composable
fun ProfileTabScreen(decl: JSONObject, modifier: Modifier = Modifier) {
    val tab = decl.optString("tab")
    val req = LocalProfileDetailRequest.current
    val ctx = LocalContext.current
    val details = remember { Sections.details(ctx, SECTION) }
    var open by rememberSaveable(tab, req) { mutableStateOf(req?.takeIf { id -> details.any { it.id == id && it.tab == tab } }) }
    val d = open?.let { o -> details.firstOrNull { it.id == o.substringBefore(':') } }
    if (d != null) {
        CompositionLocalProvider(LocalProfileDetailArg provides open.orEmpty().substringAfter(':', "")) {
            ProfileDetailView(d, Sections.byId(SECTION)?.page(tab)?.label.orEmpty(), { open = null }, modifier)
        }
        return
    }
    val mine = details.filter { it.tab == tab }
    Column(modifier.fillMaxSize()) {
        FlowHint(tab)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                "connect" -> ConnectTab(decl, mine, { open = it }, Modifier.fillMaxSize())
                "profile-repos" -> ReposTab(decl, mine, { open = it }, Modifier.fillMaxSize())
                "sync" -> SyncTab(decl, mine, { open = it }, Modifier.fillMaxSize())
                else -> Column(Modifier.padding(16.dp)) { Text("Unknown Profile tab: $tab") }
            }
        }
    }
}

/** The one-line flow under the tab strip: the three tabs are three steps, the one on screen is named in front. */
@Composable
private fun FlowHint(tab: String) {
    val p = LocalKitPalette.current
    val step = when (tab) { "connect" -> "1 Connect"; "profile-repos" -> "2 Repos"; else -> "3 Sync" }
    Text("$step · Connect proves who you are → Repos lists your repos → Sync puts them on this phone", color = p.textSecondary, fontSize = 12.sp,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("me:profile:flow"))
}

/** One detail view: a Back row, then the page the detail's file declares. */
@Composable
private fun ProfileDetailView(d: Sections.Detail, tabLabel: String, onBack: () -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    val c = ThemeBackground.colors(true)
    BackHandler(enabled = true) { onBack() }
    val stack = remember(d.id) { Sections.detailStack(ctx, SECTION, d) }
    Column(modifier.fillMaxSize().testTag("me:profile-detail:" + d.id)) {
        ConfigsRow("Back to $tabLabel", d.label, c, Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag("me:profile-detail:back"), onClick = onBack)
        Box(Modifier.weight(1f).fillMaxWidth()) { StackBody(stack, "$SECTION/${d.id}", Page(d.id, d.label, d.icon), Modifier.fillMaxSize()) }
    }
}

/**
 * The "Details" card of a tab: one row per declared `group`; a group of one opens its view, a group of several unfolds into one row per view (each opens
 * its own detail). [lines] gives a group a live line (Drift: what differs), else the caption of its first view.
 */
@Composable
private fun DetailGroups(details: List<Sections.Detail>, tab: String, lines: Map<String, String> = emptyMap(), open: (String) -> Unit) {
    var unfolded by rememberSaveable(tab) { mutableStateOf("") }
    val groups = details.groupBy { it.group.ifBlank { "More" } }
    if (groups.isEmpty()) return
    ProfileGroup("Details", "me:$tab:details") {
        groups.forEach { (group, rows) ->
            val line = lines[group] ?: if (rows.size == 1) rows[0].caption else rows.joinToString(" · ") { it.label }
            if (rows.size == 1) ProfileRow(group, line, KitState.IDLE, "me:$tab:detail:" + rows[0].id, onOpen = { open(rows[0].id) })
            else {
                ProfileRow(group, line, KitState.IDLE, "me:$tab:group:" + group, onOpen = { unfolded = if (unfolded == group) "" else group })
                if (unfolded == group) rows.forEach { d -> ProfileRow(d.label, d.caption, KitState.IDLE, "me:$tab:detail:" + d.id, Modifier.padding(start = 20.dp), onOpen = { open(d.id) }) }
            }
        }
    }
}

// ── 1 Connect ─────────────────────────────────────────────────────────────────

/**
 * Connect: the identity card on top (who am I: the primary identity, which source proved it and when, the evidence, the other identities proved on this phone),
 * then ONE list of providers (the old Providers and Sign-in providers merged; Cloud Drive and the External drive first), then the details (Sign in ways, Settings, Vault source).
 */
@Composable
private fun ConnectTab(decl: JSONObject, details: List<Sections.Detail>, open: (String) -> Unit, modifier: Modifier) {
    var tick by remember { mutableIntStateOf(0) }
    val entries = remember(decl) {
        decl.optJSONArray("providers")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty().map {
            ProviderEntry(it.optString("id"), it.optString("name").ifBlank { it.optString("label") }, it.optString("tag"), it.optBoolean("live", false), it.optString("caption"), it.optString("detail"))
        }
    }
    Column(modifier.testTag("me:connect").verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
        IdentityCard(tick = tick, onChanged = { tick++ })
        ProfileGroup("Providers · pick one to identify you", "me:connect:providers") {
            ProviderListRows(entries, onOpen = open, onChanged = { tick++ }, tick = tick)
        }
        DetailGroups(details, "connect", open = open)
    }
}

// ── 2 Repos ───────────────────────────────────────────────────────────────────

/** One row of the Repos list: the repo by name, where it was seen, and what is known of it. */
internal data class ProfileRepoRow(
    val name: String, val sources: List<String>, val branch: String, val commit: String, val state: String,
    val onPhone: Boolean, val inDoor: Boolean, val keysHeld: Boolean,
)

/** The filters of the Repos list, cycled by one button (a filter, not a navigation): everything, what is on this phone, then each source. */
internal val REPO_FILTERS = listOf("All", "On this phone", "Cloud Drive", "External drive", "GitHub", "Gitea")

internal fun repoMatches(r: ProfileRepoRow, filter: String): Boolean = when (filter) {
    "All" -> true
    "On this phone" -> r.onPhone
    else -> filter in r.sources
}

/** The label of a forge id in the Repos list and its filter. */
internal fun forgeLabel(id: String): String = when (id) { "github" -> "GitHub"; "gitea" -> "Gitea"; else -> id.replaceFirstChar { it.uppercase() } }

/**
 * Pure: the repos the credentials reach, merged by name. [door] is what Cloud Drive (the app) holds on this phone, [held] its keyed clones, [scans] the
 * repos found in a picked folder per source label ("Cloud Drive", "External drive"), [forges] the owner's repos per forge label ("GitHub", "Gitea").
 * Repos on this phone come first, then the rest, each group by name.
 */
internal fun mergeRepos(
    door: List<RepoWorkspace.RepoInfo>, held: List<RepoWorkspace.HeldRepo>,
    scans: Map<String, List<VaultSource.RepoFound>>, forges: Map<String, List<ForgeClient.OwnRepo>>,
): List<ProfileRepoRow> {
    val names = LinkedHashSet<String>()
    door.forEach { names += it.name }; held.forEach { names += it.name }
    scans.values.forEach { l -> l.forEach { names += it.name } }; forges.values.forEach { l -> l.forEach { names += it.name } }
    return names.map { n ->
        val d = door.firstOrNull { it.name == n }
        val h = held.firstOrNull { it.name == n }
        val sources = ArrayList<String>()
        scans.forEach { (label, l) -> if (l.any { it.name == n }) sources += label }
        if (d != null && "Cloud Drive" !in sources) sources += "Cloud Drive"
        forges.forEach { (label, l) -> if (l.any { it.name == n }) sources += label }
        val scanned = scans.values.firstNotNullOfOrNull { l -> l.firstOrNull { it.name == n } }
        val own = forges.values.firstNotNullOfOrNull { l -> l.firstOrNull { it.name == n } }
        ProfileRepoRow(n, sources, d?.branch.orEmpty().ifBlank { own?.branch.orEmpty() }, scanned?.commit.orEmpty(), d?.state.orEmpty(),
            onPhone = d != null || scanned != null || (h?.cloned == true), inDoor = d != null, keysHeld = h?.keys == true)
    }.sortedWith(compareBy({ !it.onPhone }, { it.name }))
}

internal fun repoDot(r: ProfileRepoRow): KitState = when {
    !r.onPhone -> KitState.IDLE
    r.state.isBlank() || r.state.lowercase().let { "clean" in it || "up to date" in it || it == "ok" } -> KitState.OK
    else -> KitState.WARN
}

internal fun repoLine(r: ProfileRepoRow): String =
    (r.sources.joinToString(" + ").ifBlank { "Cloud Drive" }) + " · " + r.branch.ifBlank { "-" } + (if (r.commit.isBlank()) "" else " @ " + r.commit.take(7)) + " · " +
        (if (r.onPhone) r.state.ifBlank { "on this phone" } else if (r.keysHeld) "not on this phone · keys held" else "not on this phone")

/**
 * Repos: the "You" line, then the owner's repos: from the Cloud Drive and External drive scans, from what Cloud Drive holds and from the forges the stored
 * credentials reach, each with its source, branch, commit, state and Pull / Clone; Repo keys, the repo state (commit, push) and Drive connections are detail rows.
 */
@Composable
private fun ReposTab(decl: JSONObject, details: List<Sections.Detail>, open: (String) -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember { RepoWorkspaceClient(ctx) }
    val p = LocalKitPalette.current
    val prefix = decl.optString("repo_prefix")
    val skip = decl.optString("skip_prefix")
    val limit = decl.optInt("limit", 60)
    var tick by remember { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf(REPO_FILTERS[0]) }
    var note by remember { mutableStateOf("") }
    var door by remember { mutableStateOf<List<RepoWorkspace.RepoInfo>>(emptyList()) }
    var held by remember { mutableStateOf<List<RepoWorkspace.HeldRepo>>(emptyList()) }
    var forges by remember { mutableStateOf<Map<String, List<ForgeClient.OwnRepo>>>(emptyMap()) }
    var forgeNotes by remember { mutableStateOf<List<String>>(emptyList()) }
    val drive = rememberDriveScan(tick, VaultSource.DRIVE_MOUNT)
    val ext = rememberDriveScan(tick, VaultSource.EXTERNAL_DRIVE)
    LaunchedEffect(tick) {
        withContext(Dispatchers.IO) {
            door = runCatching { client.listRepos().filter { it.name.startsWith(prefix) && (skip.isEmpty() || !it.name.startsWith(skip)) } }.getOrDefault(emptyList())
            held = runCatching { client.heldRepos() }.getOrDefault(emptyList())
            val got = LinkedHashMap<String, List<ForgeClient.OwnRepo>>()
            val notes = ArrayList<String>()
            val vault = DeviceVault(ctx)
            for (f in vault.decl.forges) {
                val label = forgeLabel(f.id)
                when (val r = vault.client(f.id)?.ownRepos()) {
                    is ForgeClient.Result.Ok -> got[label] = r.value
                    is ForgeClient.Result.Failed -> notes += "$label: ${r.reason}"
                    null -> notes += "$label: no client"
                }
            }
            forges = got; forgeNotes = notes
        }
    }
    val rows = remember(door, held, drive, ext, forges) {
        val scans = LinkedHashMap<String, List<VaultSource.RepoFound>>()
        drive?.let { scans["Cloud Drive"] = it }
        ext?.let { scans["External drive"] = it }
        mergeRepos(door, held, scans, forges)
    }
    val shown = rows.filter { repoMatches(it, filter) }
    Column(modifier.testTag("me:repos").verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
        YouLine(tick = tick)
        KitActionBar(listOf(
            KitAction("Refresh repos", "me:repos:refresh") { tick++ },
            KitAction("Source: $filter", "me:repos:filter") { filter = REPO_FILTERS[(REPO_FILTERS.indexOf(filter) + 1) % REPO_FILTERS.size] },
        ), Modifier.padding(vertical = 8.dp))
        if (note.isNotBlank()) Text(note, color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("me:repos:note"))
        ProfileGroup("Your repos · ${shown.size} of ${rows.size} · ${rows.count { it.onPhone }} on this phone", "me:repos:list") {
            if (shown.isEmpty()) Text(
                if (rows.isEmpty()) "no repo found yet: scan Cloud Drive or the External drive in Connect, or sign in to a forge" else "no repo matches the source filter",
                color = p.textSecondary, fontSize = 13.sp, modifier = Modifier.testTag("me:repos:empty"))
            shown.take(limit).forEach { r ->
                val action = if (r.inDoor) "Pull" else if (!r.onPhone) "Clone" else null
                ProfileRow(r.name, repoLine(r), repoDot(r), "me:repos:row:" + r.name, action = action, onAction = {
                    scope.launch {
                        // Clone with keys held = Cloud Drive's own clone job; Pull, and a Clone without keys, open Cloud Drive's Git flow (Sync > Git) prefilled with the name
                        val reply = withContext(Dispatchers.IO) {
                            if (!r.inDoor && r.keysHeld) client.cloneRepo(r.name).let { if (it.ok) "" else it.text } else client.requestClone(ctx, r.name)
                        }
                        note = (if (r.inDoor) "Pull ${r.name}" else "Clone ${r.name}") + ": " + (if (reply.isBlank()) "handed to Cloud Drive" else reply)
                        tick++
                    }
                }, onOpen = { open("connect-repos") })
            }
            if (shown.size > limit) Text("and ${shown.size - limit} more: use the source filter", color = p.textSecondary, fontSize = 12.sp)
            forgeNotes.forEach { Text(it, color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("me:repos:forge-note")) }
        }
        DetailGroups(details, "repos", open = open)
    }
}

// ── 3 Sync ────────────────────────────────────────────────────────────────────

private fun laneCell(rows: List<SyncEngine.Row>, lane: SyncEngine.Lane): SyncEngine.Cell? {
    val r = rows.filter { it.lane == lane }
    if (r.isEmpty()) return null
    return SyncEngine.Cell(r.count { it.state == SyncEngine.State.IN_SYNC }, r.count { it.state == SyncEngine.State.DRIFTED },
        r.count { it.state == SyncEngine.State.MISSING }, r.count { it.state == SyncEngine.State.NEWER_ON_DEVICE })
}

internal fun cellDot(c: SyncEngine.Cell?): KitState = when {
    c == null -> KitState.IDLE
    c.drifted + c.missing + c.newer > 0 -> KitState.WARN
    else -> KitState.OK
}

/**
 * Sync: the "You" line, "Sync all" and "Push changes back", then what can be synced to this phone (the fleet token to Cloud C3 Webserver, the secrets lane, the
 * configs lane, each app's target), each with its state and a Sync button. The run is [SyncRun.run] (unchanged), narrowed by [SyncRun.Scope] per row; Drift,
 * Health, Activity, Push and Import configs are detail rows.
 */
@Composable
private fun SyncTab(decl: JSONObject, details: List<Sections.Detail>, open: (String) -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val target = LocalMeTarget.current
    val client = remember { RepoWorkspaceClient(ctx) }
    val markers = remember(decl) { syncMarkers(decl) }
    val p = LocalKitPalette.current
    var snap by remember { mutableStateOf<SyncRun.Snapshot?>(null) }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    // what is held already (no fetch): the state of the last read
    LaunchedEffect(tick) { snap = withContext(Dispatchers.IO) { runCatching { SyncRun.snapshot(ctx, markers) }.getOrNull() } }
    val token = remember(tick) { runCatching { AppCredentialsStore.get(AccountVault(ctx), FleetTokenImport.CREDENTIAL).isNotBlank() }.getOrDefault(false) }
    fun go(label: String, call: () -> List<String>) {
        if (busy.isNotEmpty()) return
        scope.launch { busy = label; lines = withContext(Dispatchers.IO) { runCatching(call).getOrElse { listOf("✗ " + it.javaClass.simpleName) } }; busy = ""; tick++ }
    }
    val s = snap
    val sec = s?.let { laneCell(it.rows, SyncEngine.Lane.SECRETS) }
    val cfg = s?.let { laneCell(it.rows, SyncEngine.Lane.CONFIGS) }
    Column(modifier.testTag("me:sync").verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
        YouLine(tick = tick)
        KitActionBar(listOf(
            KitAction(if (busy == "all") "Syncing" else "Sync all", "me:sync-now:run", busy.isEmpty()) { go("all") { SyncRun.run(ctx, client, markers) } },
            KitAction(if (busy == "back") "Pushing" else "Push changes back", "me:sync:push-back", busy.isEmpty()) { go("back") { SyncRun.run(ctx, client, markers, SyncRun.Scope(push = false)) } },
        ), Modifier.padding(vertical = 8.dp))
        if (s != null) Text("Plan: " + s.line, color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("me:sync:plan"))
        lines.forEach { Text(it, color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("me:sync:line")) }
        ProfileGroup("Can be synced to this phone", "me:sync:targets") {
            ProfileRow("Fleet token → Cloud C3 Webserver",
                if (token) "filed in Cloud Me's credential store (fleet.mesh_token); Cloud C3 Webserver takes it from the store" else "not filed yet: Sync reads it from the repo file and files it",
                if (token) KitState.OK else KitState.WARN, "me:sync:token", action = "Sync", actionEnabled = busy.isEmpty(),
                onAction = { go("token") { listOf(SyncRun.fetchServer(ctx, client)) } }, onOpen = { target("extapp:cloud-c3-webserver") })
            ProfileRow("Secrets → apps", (sec?.toString() ?: "nothing read yet") + " · repo to the apps only; a newer device secret is held back", cellDot(sec), "me:sync:lane:secrets",
                action = "Sync", actionEnabled = busy.isEmpty(),
                onAction = { go("secrets") { SyncRun.run(ctx, client, markers, SyncRun.Scope(lanes = setOf(SyncEngine.Lane.SECRETS), pull = false)) } }, onOpen = { open("sync-drift") })
            ProfileRow("Configs ⇄ apps", (cfg?.toString() ?: "nothing read yet") + " · both ways; a newer device value goes back through Cloud Drive", cellDot(cfg), "me:sync:lane:configs",
                action = "Sync", actionEnabled = busy.isEmpty(),
                onAction = { go("configs") { SyncRun.run(ctx, client, markers, SyncRun.Scope(lanes = setOf(SyncEngine.Lane.CONFIGS))) } }, onOpen = { open("sync-drift") })
            if (s != null) SyncEngine.perApp(s.rows, s.apps).forEach { a ->
                ProfileRow(a.label, "secrets: ${a.secrets} · configs: ${a.configs}", if (cellDot(a.secrets) == KitState.WARN || cellDot(a.configs) == KitState.WARN) KitState.WARN else KitState.OK,
                    "me:sync:app:" + a.app, action = "Sync", actionEnabled = busy.isEmpty(),
                    onAction = { go(a.app) { SyncRun.run(ctx, client, markers, SyncRun.Scope(app = a.app)) } }, onOpen = { open("sync-drift") })
            }
        }
        val differ = s?.rows?.count { it.state != SyncEngine.State.IN_SYNC } ?: 0
        DetailGroups(details, "sync", mapOf("Drift" to (if (s == null) "where each field stands per app and lane" else "$differ of ${s.rows.size} values differ from the repo")), open)
    }
}
