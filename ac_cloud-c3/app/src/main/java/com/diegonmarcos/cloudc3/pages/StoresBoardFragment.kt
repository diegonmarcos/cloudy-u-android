package com.diegonmarcos.cloudc3.pages

import android.content.Intent
import android.os.Bundle
import com.diegonmarcos.cloudc3.cloud.C3Doc
import com.diegonmarcos.cloudc3.cloud.C3Data
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudc3.Declarations
import com.diegonmarcos.cloudc3.cloud.C3HealthFragment
import com.diegonmarcos.superapp.ops.dagu.DaguClient
import com.diegonmarcos.superapp.ops.dagu.DaguPrefs
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitDensity
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * #2168 Stores > Workflows | Commits | Queues | Builds | Containers, Releases | Images: ONE fragment, the declared page picks which board it
 * draws ([StoresBoard]). Every page is cache first: [StoresStore.prime] paints the kept answers with "as of", [StoresStore.refresh] then asks again and a failed refresh
 * keeps the copy and prints its real error. Navigation between the pages is the shared navbar's (they are declared pages, groups in build.json).
 */
class StoresBoardFragment : KitComposeFragment() {
    private var visible by mutableStateOf(false)
    override fun palette(): KitPalette = c3KitPalette(requireContext())
    override fun onResume() { super.onResume(); visible = true }
    override fun onPause() { visible = false; super.onPause() }

    private fun openUrl(url: String) { (activity as? C3HealthFragment.UrlClickListener)?.onUrlClicked(url) }

    @Composable
    override fun Content() {
        val page = remember { arguments?.getString(ARG_PAGE).orEmpty() }
        val ctx = LocalContext.current.applicationContext
        val scope = rememberCoroutineScope()
        val isVisible = visible
        // what the page asks for on top of its fixed sources: more build history, repos loaded on demand, the sources of rows that were opened
        var limit by remember { mutableStateOf(StoresBoard.SHIP_LIMITS.first()) }
        var older by remember { mutableStateOf(false) }
        var commitPages by remember { mutableStateOf(1) }   // #2210 Commits: the pages of each repo read so far, a page more on every Load more
        val extraRepos = remember { mutableStateListOf<String>() }
        val opened = remember { mutableStateListOf<String>() }
        var note by remember { mutableStateOf("") }
        var signIn by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }
        val reads = StoresStore.reads
        val version = ContainersSource.version
        val now = remember(reads) { com.diegonmarcos.cloudc3.cloud.C3Clock.nowMs() }

        StoresBoard.apiHostId = remember { { h: String -> Declarations.fleet.vms.firstOrNull { it.alias == h || it.id == h }?.id ?: h } }
        val vmHosts = remember(version) { StoresLive.hosts(StoresBoard.parsePhones(reads[StoresBoard.PHONES]?.body).keys) }
        val vms = vmHosts.filter { it.kind == StoresPipeline.HostKind.VM }.map { it.id }
        val flow = remember { Declarations.orchFlow }
        val pipelineRepos = remember { flow.pipelines.map { it.repo }.filter { it.isNotBlank() }.distinct() }
        val daguPrefs = remember { DaguPrefs(ctx) }
        val commitRepos = remember { flow.commitRepos.ifEmpty { StoresPipeline.COMMIT_REPOS } }
        val wfIn = StoresBoard.WorkflowsIn(pipelineRepos, flow, agents(), daguPrefs.isLoggedIn(), Declarations.containerProjects.repos.count { it.role == "repo" })
        val shipLimit = when (page) { "builds" -> limit; else -> 6 }
        val shipKey = StoresBoard.ship(shipLimit)
        val loadedRepos = StoresNet.RELEASE_REPOS + extraRepos

        val keys: List<String> = when (page) {
            "workflows" -> StoresBoard.workflowSources(wfIn).map { it.second }
            "actions" -> StoresBoard.actionSources(wfIn).map { it.second } + DeployActions.sources(DeployActions.parse(C3Data.document(C3Doc.DEPLOY_ENGINES)))   // #2464 the build watcher's run lists
            "commits" -> commitRepos.flatMap { r -> (1..commitPages).map { StoresBoard.commits(r, it, flow.commitPageSize) } } + shipKey + opened
            "queues" -> listOf(shipKey, StoresBoard.CI_QUEUES)
            "builds" -> StoresBoard.workflowSources(wfIn).map { it.second } + shipKey + (if (older) listOf(StoresBoard.SHIP_RUNS) else emptyList())   // #2208 the per-repo history moved here, then the per-service builds
            "releases" -> loadedRepos.map { StoresBoard.releases(it) } + StoresBoard.PHONES
            "bin" -> loadedRepos.map { StoresBoard.releasesAll(it) }
            "images" -> listOf(shipKey) + vms.map { StoresBoard.installed(it) } + opened
            // #2219 the manifest first, the shards it names after it; #2274 the text shards while searching, then the files of the opened tickets
            "tickets_open", "tickets_all", "tickets_owner", "tickets_phone", "tickets_done" -> StoresTickets.keys(reads[StoresTickets.MANIFEST]?.body, page.removePrefix("tickets_"), query.isNotBlank()) + StoresTickets.RUN_KEYS + opened
            "agents_active", "agents_idle", "agents_history" -> listOf(StoresAgents.SOURCE)
            "memory" -> listOf(StoresMemory.SCHEMA, StoresMemory.ENTRIES)
            else -> emptyList()
        }
        val live = page in setOf("queues", "builds")
        LaunchedEffect(page, keys, isVisible) {
            StoresStore.prime(ctx, keys + StoresTickets.SWITCHED)
            if (!isVisible) return@LaunchedEffect
            if (page in setOf("images", "workflows", "actions", "builds")) runCatching { ContainersSource.refresh(ApiFleetLive(ctx)) }
            if (live) {
                if (page == "builds") StoresStore.refresh(ctx, keys, force = false)
                while (true) {
                    StoresStore.refresh(ctx, if (page == "builds") listOf(shipKey) else keys, force = true)   // the GitHub reads of Builds are not forced every poll
                    val feed = StoresStore.reads[shipKey]?.body?.let { ShipProgress.parse(it) }
                    if (feed != null) runCatching { ShipNotifier.update(ctx, feed) }
                    delay(if (feed?.runs?.any { r -> r.jobs.any { it.state == "queued" || it.state == "running" } } == true) ShipLiveState.ACTIVE_POLL_MS else ShipLiveState.IDLE_POLL_MS)
                }
            } else {
                StoresStore.refresh(ctx, keys, force = false)
                // #2435 a clone Drive is making: ask again until it is there
                while (page.startsWith("tickets_") && TicketSources.clone(StoresStore.reads[TicketSources.DRIVE_STATE]?.body)?.cloning == true) {
                    delay(CLONE_POLL_MS)
                    StoresStore.refresh(ctx, keys, force = true)
                }
            }
        }

        val feedBody = (listOf(shipKey) + StoresBoard.SHIP_LIMITS.reversed().map { StoresBoard.ship(it) }).firstNotNullOfOrNull { reads[it]?.body }
        val feed = remember(feedBody) { feedBody?.let { ShipProgress.parse(it) } }
        val phones = remember(reads[StoresBoard.PHONES]?.body) { StoresBoard.parsePhones(reads[StoresBoard.PHONES]?.body) }
        val board = remember(page, reads, version, limit, older, extraRepos.size, feed, commitPages, opened.size) {
            when (page) {
                "workflows" -> StoresBoard.workflows(wfIn, reads, now)
                "actions" -> StoresBoard.actionsBoard(wfIn, reads, now, Declarations.ciTaxonomy)
                "commits" -> StoresBoard.commitsBoard(reads, feed, now, commitRepos, commitPages, flow.commitPageSize, flow.commitPagesMax)
                "queues" -> StoresBoard.queuesBoard(feed, reads[shipKey], now, shipKey, reads[StoresBoard.CI_QUEUES])
                "builds" -> {
                    // #2208 the per-repo history that was Workflows, as it was, then the per-service Ship builds under it
                    val moved = StoresBoard.workflows(wfIn, reads, now)
                    val svc = StoresBoard.buildsBoard(feed, reads[shipKey], shipKey, reads[StoresBoard.SHIP_RUNS], now, older, limit)
                    val asWorkflowState = mapOf("building" to "running", "queued" to "queued", "failed" to "failed", "pushed" to "success")
                    moved.copy(page = "builds", headline = moved.headline + "  ·  " + svc.headline, rows = moved.rows + svc.rows.map { it.copy(group = "Service builds", state = asWorkflowState[it.state] ?: "idle") }, more = svc.more, note = svc.note)
                }
                "releases" -> StoresBoard.releasesBoard(loadedRepos, declaredRepos(), reads, phones, now)
                "bin" -> StoresBoard.binBoard(loadedRepos, reads, now)
                "images" -> {
                    val inst = vms.mapNotNull { id -> StoresHostApi.parseInstalled(reads[StoresBoard.installed(id)]?.body ?: "")?.let { id to it } }.toMap()
                    StoresBoard.imagesBoard(StoresPipeline.imageBinaries(StoresLive.decls(), feed, inst), packages(), reads, listOf("/ship/progress" to shipKey) + vms.map { "$it installed" to StoresBoard.installed(it) }, now)
                }
                "tickets_open", "tickets_all", "tickets_owner", "tickets_phone", "tickets_done" -> StoresTickets.board(page.removePrefix("tickets_"), reads, now)
                "agents_active", "agents_idle", "agents_history" -> StoresAgents.board(page.removePrefix("agents_"), reads, now)
                "memory" -> StoresMemory.board(reads, now)
                else -> StoresBoard.Board(page, "Unknown Stores page $page", emptyList(), emptyList(), StoresBoard.Stamp(0L, emptyList(), false))
            }
        }
        val ui = StoresUi(board, now, StoresStore.busy, note)
        val client = remember(ctx) { StoresActionClient(ctx) }
        DriftUi.shared.runAction = { r, dry -> client.run(r, dry) }

        fun refreshNow(extra: List<String> = emptyList(), pull: Boolean = false) { scope.launch { StoresStore.refresh(ctx, keys + extra, force = true, pull = pull) } }

        StoresBoardScreen(
            ui = ui,
            onRefresh = { refreshNow(pull = true) },
            onMore = {
                if (page == "commits") { commitPages += 1; return@StoresBoardScreen }
                val next = StoresBoard.SHIP_LIMITS.firstOrNull { it > limit }
                if (next != null) limit = next else older = true
            },
            onOpenRow = { r ->
                // a row's own source is read when it is opened (kept with its time like every other)
                val extra = when {
                    r.meta["repo"] != null && r.meta["sha"] != null -> listOf(StoresBoard.commit(r.meta["repo"]!!, r.meta["sha"]!!))
                    r.meta["image"] != null -> listOf(StoresBoard.ghcr(r.meta["image"]!!))
                    r.meta["ticket"] != null -> listOfNotNull(r.meta["file"]?.takeIf { it.isNotBlank() }?.let { StoresTickets.fileKey(it) }, StoresTickets.assetsKey(r.meta["ticket"]!!))
                    else -> r.meta["sources"].orEmpty().split('\n').filter { it.isNotBlank() }.map { StoresBoard.sidecar(it) }
                }
                if (extra.isNotEmpty()) { extra.forEach { if (it !in opened) opened.add(it) }; refreshNow(extra) }
            },
            onAction = { r -> act(r, scope, ctx, { note = it }, { signIn = true }, { refreshNow() }) },
            onLine = { act ->
                if (act == "button") { DriveClone.openSignIn(requireContext())?.let { note = it } }
                if (act.startsWith("load:")) { val repo = act.removePrefix("load:"); if (repo !in extraRepos) extraRepos.add(repo); refreshNow(listOf(StoresBoard.releases(repo))) }
            },
            onOpenUrl = { openUrl(it) },
            onQuery = { query = it },
            onChoose = { r, stage ->
                scope.launch { note = "switching #${r.meta["ticket"]} to $stage..."; note = StoresStore.switchStage(ctx, r.meta["ticket"].orEmpty(), r.meta["file"].orEmpty(), stage) }
            },
            top = { if (page == "actions") BuildWatcher(reads) { openUrl(it) } },
            extra = { r ->
                val paths = r.meta["assets"].orEmpty().split('\n').filter { StoresTickets.isImage(it) || StoresTickets.isHtml(it) }
                if (paths.isNotEmpty()) TicketThumbs(paths, reads) { keys -> keys.forEach { if (it !in opened) opened.add(it) }; refreshNow(keys) }
                if (r.extra == "flow_map") OpsMapBody("flow")
                val kind = r.meta["kind"]
                val hostId = r.meta["hostId"]
                if (kind != null && hostId != null) {
                    val hk = runCatching { StoresPipeline.HostKind.valueOf(r.meta["hostKind"].orEmpty()) }.getOrDefault(StoresPipeline.HostKind.VM)
                    ActionRow(kind, StoresPipeline.Host(hostId, r.meta["hostLabel"].orEmpty().ifBlank { hostId }, hk), r.meta["item"].orEmpty(), r.meta["pkg"].orEmpty(), DriftUi.shared)
                }
            },
        )
        DriftUi.shared.action?.let { ActionDialog(it, DriftUi.shared) }
        if (signIn) DaguSignIn(ctx, onDone = { signIn = false; refreshNow() })
    }

    // ── what the pages are built from, outside the store ─────────────────────

    private fun agents(): List<StoresBoard.Agent> = Declarations.externalApps.map { t ->
        StoresBoard.Agent(t.display, t.packageName, runCatching { requireContext().packageManager.getLaunchIntentForPackage(t.packageName) != null }.getOrDefault(false))
    }

    /** The declared containers of the VMs the fleet topology declares: what the Containers page lists. */
    private fun catalogue(): List<StoresBoard.Cat> {
        val vmNames = Declarations.fleet.vms.flatMap { listOf(it.alias, it.id) }.filter { it.isNotBlank() }.toSet()
        return ContainersSource.current().entries.filter { it.role != "repo" && it.host in vmNames }.map { StoresBoard.Cat(it.name, it.service.ifBlank { it.name }, it.host, it.image, it.role) }
    }

    private fun declaredRepos(): List<String> = Declarations.containerProjects.repos.map { it.name }.filter { it !in StoresNet.RELEASE_REPOS }.distinct()

    private fun packages(): List<OrchRegistries.Pkg> = OrchRegistries.packages(ContainersSource.current().entries.map { it.image }, Declarations.containerProjects.repos.filter { it.role == "repo" }.map { it.name })

    /** The row's one action: Run now (a Dagu DAG), Sign in to Dagu, Open (a launchable C3 sibling). Nothing else runs from here. */
    private fun act(r: StoresBoard.Row, scope: kotlinx.coroutines.CoroutineScope, ctx: android.content.Context, say: (String) -> Unit, signIn: () -> Unit, refresh: () -> Unit) {
        when {
            r.id.startsWith("dagu:") && r.meta["dagu_file"] != null -> scope.launch {
                say("asking Dagu to run ${r.title}...")
                say(withContext(Dispatchers.IO) {
                    runCatching {
                        val p = DaguPrefs(ctx)
                        val id = DaguClient(ctx, p.serverUrl, p.bearerToken).startDag(r.meta["dagu_file"].orEmpty())
                        "Dagu started ${r.title}: run $id"
                    }.getOrElse { "Dagu refused ${r.title}: ${it.message ?: it.javaClass.simpleName}" }
                })
                refresh()
            }
            r.id.startsWith("dagu:") -> signIn()
            r.id.startsWith("mem:") -> {
                val intent = Intent().setClassName(r.meta["pkg"].orEmpty(), r.meta["pkg"].orEmpty() + ".MainActivity")
                    .putExtra("shortcut_action", r.meta["target"].orEmpty()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { startActivity(intent) }.onFailure { Toast.makeText(ctx, "Cloud Me is not installed", Toast.LENGTH_SHORT).show() }
            }
            r.id.startsWith("agent:") -> {
                val intent = runCatching { ctx.packageManager.getLaunchIntentForPackage(r.meta["pkg"].orEmpty()) }.getOrNull()
                if (intent == null) Toast.makeText(ctx, "Cannot open ${r.title}", Toast.LENGTH_SHORT).show()
                else { intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); runCatching { startActivity(intent) } }
            }
        }
    }

    companion object {
        private const val ARG_PAGE = "stores_page"
        private const val CLONE_POLL_MS = 5_000L
        /** [page] is one of workflows, commits, queues, builds, containers, releases, images, tickets_open, tickets_all, tickets_owner, tickets_phone, tickets_done, agents_active, agents_idle, agents_history. */
        fun newInstance(page: String) = StoresBoardFragment().apply { arguments = Bundle().apply { putString(ARG_PAGE, page) } }
    }
}

/** The Dagu sign-in the former Dagu page held: the server URL and the Authelia bearer, kept encrypted by DaguPrefs (the one Dagu config of the device). */
@Composable
private fun DaguSignIn(ctx: android.content.Context, onDone: () -> Unit) {
    val p = LocalKitPalette.current
    val prefs = remember { DaguPrefs(ctx) }
    var server by remember { mutableStateOf(prefs.serverUrl) }
    var token by remember { mutableStateOf(prefs.bearerToken) }
    @Composable
    fun field(value: String, hint: String, secret: Boolean, onChange: (String) -> Unit) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().padding(vertical = 3.dp).border(1.dp, p.hairline, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 6.dp)) {
            if (value.isEmpty()) Text(hint, color = p.textSecondary, fontSize = KitDensity.caption)
            BasicTextField(value = value, onValueChange = onChange, singleLine = true, textStyle = TextStyle(color = p.textPrimary, fontSize = KitDensity.caption), cursorBrush = SolidColor(p.accent),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None, modifier = Modifier.fillMaxWidth().testTag("stores_dagu_$hint"))
        }
    }
    AlertDialog(
        onDismissRequest = onDone, containerColor = p.surface, titleContentColor = p.textPrimary, textContentColor = p.textSecondary,
        title = { Text("Dagu sign-in") },
        text = { Column { field(server, "server", false) { server = it }; field(token, "bearer", true) { token = it } } },
        confirmButton = { TextButton(onClick = { prefs.serverUrl = server.trim(); prefs.bearerToken = token.trim(); onDone() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

/** Stores > Releases > Topology: the release topology graph (the Graph of the former GH Releases page, nothing else on the page). */
class ReleaseTopologyFragment : KitComposeFragment() {
    override fun palette(): KitPalette = c3KitPalette(requireContext())

    @Composable
    override fun Content() {
        TopologyViewBody(TopologyModel.RELEASE, parentFragment as? PagedFragment, activity)
    }

    companion object { fun newInstance() = ReleaseTopologyFragment() }
}
