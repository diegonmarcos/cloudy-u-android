package com.diegonmarcos.cloudme

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import com.diegonmarcos.superapp.profile.FleetTokenImport
import com.diegonmarcos.superapp.profile.IdentityCard
import com.diegonmarcos.superapp.profile.ProfileIdentity
import com.diegonmarcos.superapp.profile.rememberLiveProviders
import com.diegonmarcos.superapp.profile.SyncEngine
import com.diegonmarcos.superapp.profile.YouLine
import com.diegonmarcos.cloudaccount.hub.Providers
import com.diegonmarcos.superapp.bottomnav.DataSourcesSection
import com.diegonmarcos.superapp.profile.AccountDrift
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspaceClient
import com.diegonmarcos.superapp.settings.AccountVault
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.uikit.KitAction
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
    Text("$step · Connect proves who you are → Repos lists your repos → Sync puts them on this phone", color = p.textSecondary, fontSize = 10.5.sp, maxLines = 1,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp).testTag("me:profile:flow"))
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

// ── 1 Connect ─────────────────────────────────────────────────────────────────

/** The last scan of this process, then a fresh one whenever [tick] changes (Cloud Drive over IPC, the forges, the sign-in probes): null until the first answer. */
@Composable
private fun rememberScan(tick: Int): ProfileScan.Result? {
    val ctx = LocalContext.current
    var r by remember { mutableStateOf(ProfileScan.lastResult()) }
    LaunchedEffect(tick) { r = withContext(Dispatchers.IO) { runCatching { ProfileScan.refresh(ctx) }.getOrNull() } ?: r }
    return r
}

internal fun statusDot(s: ProfileScan.Status): KitState = when (s) { ProfileScan.Status.CONNECTED -> KitState.OK; ProfileScan.Status.NOT_CONNECTED -> KitState.IDLE; ProfileScan.Status.ERROR -> KitState.BAD }

/** One line per provider with its IDs: "GitHub · me" (the summary at the top of Connect). */
internal fun idsSummary(providers: List<ProfileScan.Provider>): List<Pair<String, String>> =
    providers.map { it.label to it.ids.joinToString(", ").ifBlank { "no ID" } }

/**
 * Connect: the identity card on top (who this phone is, derived from whatever produced the repos or a sign-in; nothing is picked), the IDs grouped by provider, then ONE list of
 * real identity providers: status (connected, not connected, or the real error), its IDs, the action that performs the connect, and a chevron to its detail.
 */
@Composable
private fun ConnectTab(decl: JSONObject, details: List<Sections.Detail>, open: (String) -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val scan = rememberScan(tick)
    var card by remember { mutableStateOf<ProfileIdentity.Card?>(null) }
    LaunchedEffect(scan) { card = withContext(Dispatchers.IO) { runCatching { ProfileIdentity.load(ctx) }.getOrNull() } }
    val p = LocalKitPalette.current
    Column(modifier.testTag("me:connect").verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp)) {
        IdentityCard(card, onFix = { tick++ }, fixLabel = "Scan")
        // #2172 the Sign-in views (Provider sign-in, Sign in ways, Settings, Provider) that the "Details" card held: toolbar buttons, one menu for the group of several
        DenseActions(listOf(KitAction("Scan", "me:connect:scan") { tick++ }), extra = { DetailMenus(details, "connect", open) })
        DenseGroup("IDs by provider", "me:connect:ids") {
            if (scan == null) Text("scanning", color = p.textSecondary, fontSize = 11.sp)
            else idsSummary(scan.providers).forEach { (name, ids) ->
                Text("$name · $ids", color = if (ids == "no ID") p.textSecondary else p.textPrimary, fontSize = 11.sp, modifier = Modifier.testTag("me:connect:ids:$name"))
            }
        }
        DenseGroup("Providers · connect one or more", "me:connect:providers") {
            if (scan == null) Text("scanning Cloud Drive over IPC and asking each provider", color = p.textSecondary, fontSize = 11.sp)
            scan?.providers?.forEach { pr ->
                val line = pr.reason + (if (pr.ids.isEmpty()) "" else " · IDs: " + pr.ids.joinToString(", "))
                val action = pr.actions.firstOrNull()
                DenseRow(pr.label, line, statusDot(pr.status), "me:connect:provider:" + pr.id, label = pr.tag, action = action, onAction = {
                    when (action) {
                        "Sign in", "Add account" -> open(pr.detail + if (pr.kind == "identity") ":" + pr.family else "")
                        else -> tick++
                    }
                }, onOpen = { open(if (pr.kind == "repo") "connect-provider:" + pr.id else pr.detail + if (pr.kind == "identity") ":" + pr.family else "") })
            }
            MatrixRow()
        }
        // #2174 the Web Services table, directly after Providers: every browser and web sign-in on the phone, active and expired
        WebServicesTable(tick)
    }
}

// ── 2 Repos ───────────────────────────────────────────────────────────────────

/** The filters of the Repos list, cycled by one button (a filter, not a navigation): everything, what is on this phone, then each provider that found repos. */
internal val REPO_FILTERS = listOf("All", "On this phone", "Cloud Drive", "External drive", "GitHub", "Gitea")

internal fun repoMatches(r: ProfileScan.RepoEntry, filter: String): Boolean = when (filter) {
    "All" -> true
    "On this phone" -> r.onPhone
    else -> r.sources.any { it.providerLabel == filter }
}

internal fun repoDot(r: ProfileScan.RepoEntry): KitState = when {
    !r.onPhone -> KitState.IDLE
    r.state.isBlank() || r.state.lowercase().let { "clean" in it || "up to date" in it || it == "ok" } -> KitState.OK
    else -> KitState.WARN
}

/** "GitHub · me + Cloud Drive · me@github.com · main · clean": which provider found it, the ID in it, then branch and state. */
internal fun repoLine(r: ProfileScan.RepoEntry): String =
    r.sources.joinToString(" + ") { it.providerLabel + " · " + it.accountId }.ifBlank { "Cloud Drive" } + " · " + r.branch.ifBlank { "-" } + " · " +
        (if (r.onPhone) r.state.ifBlank { "on this phone" } else if (r.keysHeld) "not on this phone · keys held" else "not on this phone")

/**
 * Repos (#2172 dense): the "You" line and one toolbar line (Refresh repos, Source filter, then the views the old "Details" card held: Drive connections, Repo state / commit / push, Keys),
 * then the groups Private (open), Public (folded), Local only (open), each a one-line header with its count over one-line rows. EVERY row of a group is a row of a lazy list (nothing is cut,
 * "and N more" is gone); the three groups share no budget, so Private is never starved by Public. [decl] `filter` is the sub-page: `all`, or `cloudme` (only the Cloud Me repos, with one
 * line per declared role). A row names the provider that found it and the ID in it, with Pull / Clone; its chevron opens Repo state, commit and push.
 */
@Composable
private fun ReposTab(decl: JSONObject, details: List<Sections.Detail>, open: (String) -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember { RepoWorkspaceClient(ctx) }
    val p = LocalKitPalette.current
    val page = decl.optString("filter", "all")
    val cloud = remember { CloudMeRepos.load(ctx) }
    var tick by remember { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf(REPO_FILTERS[0]) }
    var note by remember { mutableStateOf("") }
    val folded = remember { mutableStateMapOf<String, Boolean>() }
    val scan = rememberScan(tick)
    val rows = ReposView.subpage(scan?.repos.orEmpty(), page, cloud)
    val shown = rows.filter { repoMatches(it, filter) }
    val groups = ReposView.groups(shown)
    Column(modifier.testTag("me:repos").padding(horizontal = 8.dp, vertical = 2.dp)) {
        YouLine(tick = tick + (if (scan == null) 0 else 1))
        DenseActions(listOf(
            KitAction("Refresh repos", "me:repos:refresh") { tick++ },
            KitAction("Source: $filter", "me:repos:filter") { filter = REPO_FILTERS[(REPO_FILTERS.indexOf(filter) + 1) % REPO_FILTERS.size] },
        ), extra = { DetailMenus(details, "repos", open) })
        if (note.isNotBlank()) Text(note, color = p.textSecondary, fontSize = 11.sp, modifier = Modifier.testTag("me:repos:note"))
        Text(if (scan == null) "scanning" else "${shown.size} of ${rows.size} repos · ${rows.count { it.onPhone }} on this phone · found by " +
            scan.providers.filter { it.status == ProfileScan.Status.CONNECTED && it.kind != "identity" }.joinToString(", ") { it.label + " (" + it.ids.joinToString(", ") + ")" }.ifBlank { "no provider yet" },
            color = p.textSecondary, fontSize = 10.5.sp, maxLines = 2, modifier = Modifier.padding(horizontal = 2.dp).testTag("me:repos:summary"))
        if (scan != null && rows.isEmpty()) Text(if (page == "cloudme") "none of the Cloud Me repos is on a connected provider yet (see Connect)" else "no repo found yet: Cloud Drive found none on its store, removable drives or shared storage, and no forge is connected (see Connect)",
            color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(4.dp).testTag("me:repos:empty"))
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("me:repos:list")) {
            if (page == "cloudme") item(key = "roles") {
                DenseGroup("Cloud Me repos · one per section", "me:repos:roles") {
                    ReposView.roleLines(scan?.repos.orEmpty(), cloud).forEach { rl ->
                        val r = rl.role; val e = rl.entry
                        DenseRow(r.label + " · " + r.repo, (if (r.isPrivate) "private" else "public") + (if (r.online) " · fetched online" else " · read from the phone") + " · will be " + r.target + " · " +
                            (if (e == null) "not found by a provider" else if (e.onPhone) "on this phone" else "not on this phone"),
                            if (e == null) KitState.IDLE else if (e.onPhone) KitState.OK else KitState.WARN, "me:repos:role:" + r.role)
                    }
                }
            }
            groups.forEach { g ->
                val v = g.visibility
                val isOpen = folded[v.wire]?.not() ?: g.open
                item(key = "h:" + v.wire) { DenseHeader(v.label + " · " + g.rows.size, g.rows.size, "me:repos:" + v.wire, open = isOpen, onToggle = { folded[v.wire] = isOpen }, modifier = Modifier.padding(top = 4.dp)) }
                if (isOpen) items(g.rows, key = { v.wire + ":" + it.name }) { r ->
                    val action = if (r.inDoor) "Pull" else if (!r.onPhone) "Clone" else null
                    DenseRow(r.name, repoLine(r), repoDot(r), "me:repos:row:" + r.name, action = action, onAction = {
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
            }
            scan?.forgeNotes?.forEach { n -> item { Text(n, color = p.textSecondary, fontSize = 11.sp, modifier = Modifier.testTag("me:repos:forge-note")) } }
            // #2264 the repositories that are Cloud Me's database: the same section every app's Profile sheet shows
            item(key = "data-sources") { DataSourcesSection(Modifier.padding(top = 8.dp)) }
        }
    }
}

// ── 3 Sync ────────────────────────────────────────────────────────────────────

internal fun cellDot(c: SyncEngine.Cell?): KitState = when {
    c == null || c.total == 0 -> KitState.IDLE
    c.drifted + c.missing + c.newer > 0 -> KitState.WARN
    else -> KitState.OK
}

internal fun laneLineText(l: SyncReports.LaneLine): String =
    if (l.count == 0) "nothing observed yet" else "${l.count} fields · ${l.cell.inSync} in sync, ${l.cell.drifted} drift, ${l.cell.missing} missing, ${l.cell.newer} newer on device" +
        " · last sync " + (if (l.lastSync.isBlank()) "never" else l.lastSync.take(16).replace('T', ' '))

/**
 * Sync: the "You" line, then Sync all, Dry run, Push changes back (a newer device value to the repo) and Pull only (the repo to the apps, nothing written to the repo); the
 * credentials to sync (the fleet token to Cloud C3 Webserver, Mail, OpenRouter, Other); and EVERY app with its Secrets line and its Configs line (count, state, last sync), each with
 * its own Sync, and a chevron to the app's diff. Dry run and real runs leave a report (a detail row); Drift, Health, Activity, Push and Import configs are detail rows too.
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
    var report by remember { mutableStateOf(SyncReports.last(ctx)) }
    var busy by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    // what is held already (no fetch): the state of the last read
    LaunchedEffect(tick) { snap = withContext(Dispatchers.IO) { runCatching { SyncRun.snapshot(ctx, markers) }.getOrNull() }; report = SyncReports.last(ctx) }
    val token = remember(tick) { runCatching { AppCredentialsStore.get(AccountVault(ctx), FleetTokenImport.CREDENTIAL).isNotBlank() }.getOrDefault(false) }
    val stored = remember(tick) { runCatching { Providers.secrets(AccountVault(ctx).connections()) }.getOrDefault(emptyMap()).entries.associate { it.key.id to it.value.size } }
    fun go(label: String, call: () -> Unit) {
        if (busy.isNotEmpty()) return
        scope.launch { busy = label; withContext(Dispatchers.IO) { runCatching(call) }; busy = ""; tick++ }
    }
    fun scoped(label: String, mode: String, sc: SyncRun.Scope) = go(label) {
        if (mode == "dryRun") SyncRun.dryRun(ctx, client, markers, sc) else SyncRun.runWithReport(ctx, client, markers, sc, mode)
    }
    val s = snap
    val lines = remember(s, tick) { s?.let { SyncReports.overview(it.rows, it.apps) { app, lane -> SyncLast.get(ctx, app, lane) } }.orEmpty() }
    val idle = busy.isEmpty()
    Column(modifier.testTag("me:sync").verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 2.dp)) {
        YouLine(tick = tick)
        DenseActions(listOf(
            KitAction(if (busy == "all") "Syncing" else "Sync all", "me:sync-now:run", idle) { scoped("all", "sync", SyncRun.Scope()) },
            KitAction(if (busy == "dry") "Reading" else "Dry run", "me:sync:dry-run", idle) { scoped("dry", "dryRun", SyncRun.Scope()) },
            KitAction(if (busy == "back") "Pushing" else "Push changes back", "me:sync:push-back", idle) { scoped("back", "push", SyncRun.Scope(push = false)) },
            KitAction(if (busy == "pull") "Pulling" else "Pull only", "me:sync:pull-only", idle) { scoped("pull", "pull", SyncRun.Scope(pull = false)) },
        ), extra = { DetailMenus(details, "sync", open) })
        if (s != null) Text("Plan: " + s.line, color = p.textSecondary, fontSize = 12.sp, modifier = Modifier.testTag("me:sync:plan"))
        report?.let { r ->
            DenseGroup("Report", "me:sync:report") {
                DenseRow((if (r.mode == "dryRun") "Dry run" else "Sync · " + r.mode) + " · " + r.at.take(16).replace('T', ' '),
                    SyncReports.appLines(r).take(3).joinToString("; ").ifBlank { r.lines.lastOrNull().orEmpty() }, if (r.ok) KitState.OK else KitState.BAD, "me:sync:report-row", onOpen = { open("sync-report") })
            }
        }
        DenseGroup("Credentials to sync", "me:sync:credentials") {
            DenseRow("Fleet token → Cloud C3 Webserver",
                if (token) "filed in Cloud Me's credential store (fleet.mesh_token); Cloud C3 Webserver takes it from the store" else "not filed yet: Sync reads it from the repo file and files it",
                if (token) KitState.OK else KitState.WARN, "me:sync:token", action = "Sync", actionEnabled = idle,
                onAction = { go("token") { SyncRun.fetchServer(ctx, client) } }, onOpen = { target("extapp:cloud-c3-webserver") })
            // Mail, OpenRouter and Other are credentials, not identity providers: they travel to the apps through the Secrets lane
            for ((id, name, caption) in listOf(Triple("mail", "Mail", "mail account credentials"), Triple("openrouter", "OpenRouter", "API key"), Triple("other", "Other", "offline file · app credentials"))) {
                val n = stored[id] ?: 0
                val owner = s?.apps?.let { AccountDrift.ownerOf(id, it) }.orEmpty()
                DenseRow(name, (if (n > 0) "$n credential" + (if (n == 1) "" else "s") + " in the vault" else "nothing stored yet") + " · $caption" + (if (owner.isNotBlank()) " · reaches $owner through the Secrets lane" else ""),
                    if (n > 0) KitState.OK else KitState.IDLE, "me:sync:credential:$id",
                    action = if (owner.isNotBlank() && n > 0) "Sync" else "Open", actionEnabled = idle,
                    onAction = { if (owner.isNotBlank() && n > 0) scoped(id, "sync", SyncRun.Scope(lanes = setOf(SyncEngine.Lane.SECRETS), app = owner, pull = false)) else open("connect-signin-way") },
                    onOpen = { open("connect-signin-way") })
            }
        }
        DenseGroup("Apps · secrets and configs · ${lines.size}", "me:sync:apps") {
            if (s == null) Text("nothing read yet", color = p.textSecondary, fontSize = 13.sp)
            lines.forEach { a ->
                val worst = if (cellDot(a.secrets.cell) == KitState.WARN || cellDot(a.configs.cell) == KitState.WARN) KitState.WARN else if (a.secrets.count + a.configs.count == 0) KitState.IDLE else KitState.OK
                DenseRow(a.label, "secrets ${a.secrets.state.replace('_', ' ')} · configs ${a.configs.state.replace('_', ' ')}", worst, "me:sync:app:" + a.app, onOpen = { open("sync-app:" + a.app) })
                DenseRow("Secrets", laneLineText(a.secrets), cellDot(a.secrets.cell), "me:sync:app:${a.app}:secrets", Modifier.padding(start = 14.dp), action = "Sync", actionEnabled = idle,
                    onAction = { scoped(a.app, "sync", SyncRun.Scope(lanes = setOf(SyncEngine.Lane.SECRETS), app = a.app, pull = false)) }, onOpen = { open("sync-app:" + a.app) })
                DenseRow("Configs", laneLineText(a.configs), cellDot(a.configs.cell), "me:sync:app:${a.app}:configs", Modifier.padding(start = 14.dp), action = "Sync", actionEnabled = idle,
                    onAction = { scoped(a.app, "sync", SyncRun.Scope(lanes = setOf(SyncEngine.Lane.CONFIGS), app = a.app)) }, onOpen = { open("sync-app:" + a.app) })
            }
        }
        val differ = s?.rows?.count { it.state != SyncEngine.State.IN_SYNC } ?: 0
        Text("Drift: " + (if (s == null) "where each field stands per app and lane" else "$differ of ${s.rows.size} values differ from the repo"), color = p.textSecondary, fontSize = 10.5.sp,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp).testTag("me:sync:drift-line"))
    }
}
