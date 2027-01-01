@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.diegonmarcos.clouddrive.sync

import com.diegonmarcos.cloudlib.gitui.LocalGitHiddenColumns
import com.diegonmarcos.cloudlib.gitui.BulkScope
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import com.diegonmarcos.cloudlib.gitui.*

import com.diegonmarcos.cloudlib.gitrepos.*

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.diegonmarcos.superapp.uikit.KitStoreCaption
import com.diegonmarcos.superapp.uikit.KitStoreRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Commit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.diegonmarcos.clouddrive.BuildConfig
import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.DriveActions
import com.diegonmarcos.clouddrive.DrivePrefs
import com.diegonmarcos.clouddrive.EngineActivity
import com.diegonmarcos.clouddrive.R
import com.diegonmarcos.clouddrive.SharedStore
import com.diegonmarcos.clouddrive.StoreSeedWorker
import com.diegonmarcos.clouddrive.ui.CapsuleBadge
import com.diegonmarcos.clouddrive.ui.DriveCard
import com.diegonmarcos.clouddrive.ui.DriveMetrics
import com.diegonmarcos.clouddrive.ui.scrollFadeEnd
import com.diegonmarcos.clouddrive.ui.DriveTags
import com.diegonmarcos.clouddrive.ui.EmptyState
import com.diegonmarcos.clouddrive.ui.Hairline
import com.diegonmarcos.clouddrive.ui.IconCatalog
import com.diegonmarcos.clouddrive.ui.Pill
import com.diegonmarcos.clouddrive.ui.PillRow
import com.diegonmarcos.clouddrive.ui.SectionHeader
import com.diegonmarcos.clouddrive.ui.StatusDot
import com.diegonmarcos.clouddrive.ui.StatusLight
import com.diegonmarcos.clouddrive.ui.StatusLightRow
import com.diegonmarcos.cloudlib.gitsync.ManagedRepo
import java.io.File
import java.text.DateFormat
import java.util.Date
import com.diegonmarcos.clouddrive.DriveDebugLog
import com.diegonmarcos.clouddrive.configs.DriveAuthApply
import com.diegonmarcos.clouddrive.configs.DriveGitChain
import com.diegonmarcos.cloudlib.auth.AuthDeclaration
import com.diegonmarcos.superapp.fleetendpoints.SignInContract
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import com.diegonmarcos.cloudlib.auth.ConfigArtifact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * #608 SYNC ▸ GIT, redesigned whole and DECLARED whole (build.json::ui.sync.git — the
 * sections, the personal split, the login ways, the endpoint, the remote modes and the
 * fourteen per-repository operations all come from there; this file names no repository,
 * no owner, no URL and no operation label).
 *
 * DATA-DENSE: one COMPACT row per repository — the light, the name, a handful of inline
 * monospace stats, its clone state — so a long list is scannable, with every operation
 * COLLAPSED behind the row's own disclosure instead of a large box per repository. The
 * expanded row is the operations box: fetch · pull · stage & commit · push · force push ·
 * force pull · metadata · open on web · stats · commit history · remote switch (HTTPS /
 * SSH / read-only) · hooks · GitHub Actions workflows · size, every git verb reached
 * through libs:git-sync's GitEngine and never a second git.
 *
 * TWO SECTIONS (ui.sync.git.sections):
 *  · public   — the declared set of the owner's PUBLIC repositories in the cloud and
 *               front name families. No login: they clone over plain HTTPS.
 *  · personal — the credential the #566 vault config import delivers (#629), or the user's
 *               existing SSH key. The account's own listing is fetched with that credential,
 *               with no tap, and split into the declared groups, Public then Private. #641
 *               the fleet's own GitHub device grant is gone. #689 the GitHub card is gh
 *               ITSELF (libs:gh): gh's own sign-in, `gh repo list`, and a clone on the
 *               credential gh holds — no OAuth-App client of the fleet's own, anywhere.
 *
 * #1138 THE LIST IS A TABLE (RepoTable): tap a header to sort by it, tap again to flip; Name, Pvt/Pub,
 * Size main, Size total, Branches, Dirty and Ahead/Behind per row, the remote facts from the cached REST
 * answer (pull to refresh) and the local ones from the git engine's status. An expanded repository shows
 * its actions grouped one row per command type (#1289 the declared ui.sync.git.repo_menu groups).
 *
 * Every clone lands in the store's git folder (#606, SharedStore.gitRoot), the same folder
 * and the same registry the first-run seed uses.
 */
@OptIn(ExperimentalMaterial3Api::class)
/** #1149 which sub-page of Git this screen is: Me (sign-in, my repositories, parentless folders) or Cloud (the public cloud* list). */
enum class GitView { ME, CLOUD }

/** Which half of Me is drawn: TABLE is the Git page (bulk bar, summary, table, Local, History); SETUP is Configs ▸ Git (everything that used to sit above the table). */
enum class GitPart { TABLE, SETUP }

/** One row of THE table, whatever listing it came from; [onClone] clones it from the leg that listed it, [note] is its Status Message when it has no clone. */
private class TableEntry(
    val key: String, val label: String, val name: String, val owner: String, val isPrivate: Boolean?, val fork: Boolean, val source: String,
    val row: RepoTableRow, val cloned: ManagedRepo?, val onClone: () -> Unit, val note: String, val cloneUrl: String = "",
    /** #2521 the account page it belongs to (ui.sync.git.page.accounts id, or a declared git host id). */
    val account: String = "",
)

/** #1149 Cloud's live public list: loading, the filtered repositories, or why there are none (the declared set then stands in). */
private data class CloudPublic(val loading: Boolean = false, val loaded: Boolean = false, val repos: List<GitHubRepos.Repo> = emptyList(), val error: String = "")

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun GitReposScreen(coordinator: GitSyncCoordinator, actions: DriveActions, nextRunMinutes: Long?, modifier: Modifier = Modifier, view: GitView = GitView.ME, prefs: DrivePrefs? = null, part: GitPart = GitPart.TABLE,
    /** #1356/#1376 the repositories of another storage's git folder (Emulated, External): the SAME page runs on them; null = the store's registry. */
    storageRepos: List<ManagedRepo>? = null, storageKey: String = "",
    /** #1356 the storage selector drawn in the top menu, the clone target picker's choices and the selected storage. */
    storageMenu: @Composable () -> Unit = {}, cloneTargets: List<GitStorage.Target> = emptyList(), selectedStorage: GitStorage.Kind = GitStorage.Kind.STORE,
    /** #1356 the selected volume's git folder changed (created, or a clone landed): re-read it. */
    onStorageChanged: () -> Unit = {},
    /** #1855 P1 libs:repo-workspace: a repository name another fleet app asked Drive to clone; the clone dialog opens prefilled, [onClonePrefillHandled] clears the request. */
    clonePrefill: String? = null, onClonePrefillHandled: () -> Unit = {},
    /** #2521 the chosen account (GitBlocks.ALL = every account) and source (volume) of the two rows above the page. */
    account: String = GitBlocks.ALL, source: String = GitBlocks.ALL, volumes: List<GitSources.Volume> = emptyList(),
    /** #2521 the sources left out of the merged list (declared source ids and volume ids); a tap on a SOURCE row toggles one. */
    excluded: Set<String> = emptySet(), onToggleSource: (String) -> Unit = {},
    /** #2521 under All sources: the clones of the other volumes, merged with the store's. */
    extraRepos: List<ManagedRepo> = emptyList(),
    /** #2521 the accounts the phone has now (id to tab label), for the account row. */
    onAccounts: (List<Pair<String, String>>) -> Unit = {}) {
    val setup = view == GitView.ME && part == GitPart.SETUP
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val page = Declarations.sync.git
    val blocks = remember(page) { GitBlocks.parse(page.page) }
    val pageFilters = remember(page, blocks) { page.filters + listOfNotNull(GitBlocks.familyFilter(blocks.family, page.nameFamilies)) }
    // #1149 Cloud: the live PUBLIC cloud* list (no sign-in); the declared set stands in when the network refuses.
    var cloudPublic by remember { mutableStateOf(CloudPublic()) }
    // #1679 THE LIST IS CACHED: every listing is drawn back from the cache at once, with NO network on page open or tab change.
    val listingCache = remember { GitListingCache(File(ctx.applicationContext.filesDir, GitListingCache.FILE)) }
    var listingSlots by remember { mutableStateOf<Map<String, GitListingCache.Slot>>(emptyMap()) }
    LaunchedEffect(Unit) { listingSlots = withContext(Dispatchers.IO) { listingCache.load() } }
    LaunchedEffect(view, listingSlots) {
        if (view == GitView.CLOUD && !cloudPublic.loading && !cloudPublic.loaded) listingSlots[GitListingCache.SLOT_CLOUD_PUBLIC]?.let { cloudPublic = CloudPublic(loaded = true, repos = it.repos) }
    }
    /** #1679 Cloud's public list, re-read ONLY on an explicit refresh (pull-to-refresh, Refresh ▸ Refresh repo list); the cache is written on success. */
    fun refreshCloudPublic() {
        cloudPublic = cloudPublic.copy(loading = true, error = "")
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { CloudRepos.fetch(page.api.baseUrl, Declarations.cloudList).getOrThrow() } }
            cloudPublic = r.fold(
                onSuccess = { list ->
                    val slot = GitListingCache.Slot(list.repos, System.currentTimeMillis())
                    withContext(Dispatchers.IO) { listingCache.put(GitListingCache.SLOT_CLOUD_PUBLIC, slot) }
                    listingSlots = listingSlots + (GitListingCache.SLOT_CLOUD_PUBLIC to slot)
                    CloudPublic(loaded = true, repos = list.repos)
                },
                onFailure = { cloudPublic.copy(loading = false, loaded = true, error = it.message ?: it.javaClass.simpleName) },
            )
        }
    }
    // The registry (baked snapshot, replaced by the newer live copy when RepoSotLive fetched one) feeds the declared fallback, so a stale build never lists names the registry has since renamed or retired.
    val sotRev by coordinator.sotRev.collectAsState()
    val fullProgress by coordinator.fullProgress.collectAsState()
    val registryRows = remember(sotRev) {
        Declarations.repoSot.repos.filter { !it.private && !it.pending && page.inNameFamilies(it.github) }.map { Declarations.GitPublicRepoDecl(it.github, it.github) }.sortedBy { it.name }
    }
    // #1679 NO BUILT-IN DEFAULT LIST: the rows are the cached (or just refreshed) listing only; registryRows stays for the renamed / retired lookups.
    val publicRows = cloudPublic.repos.map { Declarations.GitPublicRepoDecl(it.name, it.name) }
    LaunchedEffect(listingSlots) {
        if (view == GitView.ME && !cloudPublic.loading && !cloudPublic.loaded) listingSlots[GitListingCache.SLOT_CLOUD_PUBLIC]?.let { cloudPublic = CloudPublic(loaded = true, repos = it.repos) }
    }
    // #1149 Me: the declared hosts beyond GitHub and Cloud git (token sign-in, their own listings).
    val hostsState = remember { GitHostsState(ctx.applicationContext, scope) }
    LaunchedEffect(view) { if (view == GitView.ME) hostsState.restore() }
    val registryRepos by coordinator.repos.collectAsState()
    // #1376 one page on every storage: the selected root's repositories stand in for the store's registry.
    // #1452 the store's page lists the store's repositories only: a clone registered from shared storage or a drive belongs to that environment.
    val repos = storageRepos ?: remember(registryRepos) { val roots = coordinator.environmentRoots(); registryRepos.filter { GitStorage.inEnvironment(GitStorage.Kind.STORE, it.path, roots) } }
    LaunchedEffect(storageRepos) { storageRepos?.let { coordinator.checkRepos(it, full = false) } }
    LaunchedEffect(extraRepos) { if (extraRepos.isNotEmpty()) coordinator.checkRepos(extraRepos, full = false) }
    val glances by coordinator.glances.collectAsState()
    val running by coordinator.running.collectAsState()
    val events by coordinator.events.collectAsState()
    val details by coordinator.details.collectAsState()
    val opResults by coordinator.opResults.collectAsState()
    val cloning by coordinator.cloning.collectAsState()
    // #1138 the repo table: the cached REST facts, the clone settings, the sort and the one scroll the header and rows share.
    val remoteStats by coordinator.remoteStats.collectAsState()
    val diskSizes by coordinator.diskSizes.collectAsState()
    val autoSettings = rememberAutoSettings(AutoChecks.Page.GIT, prefs)
    val refreshingRemote by coordinator.refreshingRemote.collectAsState()
    val cloneDepth by coordinator.cloneDepth.collectAsState()
    val cloneSsh by coordinator.cloneViaSsh.collectAsState()
    // #1256 the sort and the filters are the coordinator's, persisted in the page prefs: they survive page changes and minimize.
    val sortState by coordinator.sort.collectAsState()
    val sortColumn = sortState.first
    val sortAscending = sortState.second
    val filterSel by coordinator.filterSelection.collectAsState()
    // #1356 the page's state outlives the page: read back from the activity-scoped store, written on every change below.
    val memoryStore = LocalGitPageMemory.current
    val memoryKey = GitPageMemoryStore.keyOf(view, part) + storageKey
    val memory = remember(memoryKey) { memoryStore.get(memoryKey) }
    val lastCommits by coordinator.lastCommits.collectAsState()
    // #1254 the declared depth command in flight or last finished; #1255 the unlisted git folders.
    val depthRun by coordinator.depthRun.collectAsState()
    val unlistedFolders by coordinator.unlisted.collectAsState()
    // #1315 the ONE inventory (every folder classified once): the Parentless rows and the duplicate / bare / debris sections read it.
    val inventoryState by coordinator.inventory.collectAsState()
    var depthConfirm by remember { mutableStateOf<Declarations.GitDepthActionDecl?>(null) }
    var showDepthReport by remember { mutableStateOf(false) }
    // #1934 the top nav's open tab (false = the two rows only) and its sheet state; the nav replaces the old Refresh | Sync | Clone | Logs | More row
    var navOpen by remember { mutableStateOf(false) }
    val navScroll = rememberScrollState()
    // #1934 the bulk sheet's scope (All Repos | Selected Ones | Cloned Ones), the picked repositories (Selected Ones) and the run in flight (its names, notes, start)
    val bulkSheetDecl = remember { GitSheet.parse(Declarations.controlSheet, java.util.Locale.getDefault().language) }
    // #2521 "Shown" (the filtered list, what All Repos meant before) is the default; All Repos is now every repository of the page.
    var bulkScope by remember { mutableStateOf(blocks.runOn.firstOrNull()?.id ?: BulkScopes.ALL) }
    var bulkPicked by remember { mutableStateOf(setOf<String>()) }
    var bulkStartMs by remember { mutableStateOf(0L) }
    var bulkNames by remember { mutableStateOf(emptyList<String>()) }
    var bulkNotes by remember { mutableStateOf(emptyMap<String, String>()) }
    val tableScroll = rememberScrollState()
    // #1356 the repo id whose settings sheet is open ("" = none), resolved against the live list when drawn.
    var settingsFor by remember { mutableStateOf(memory.settingsFor) }
    // #1238 the row whose full-screen status window is open (TableEntry.key; "" = none).
    var statusFor by remember { mutableStateOf(memory.statusFor) }
    // #1258 Activity Logs (was History): a top button opens it as its own view.
    var showActivity by remember { mutableStateOf(memory.showActivity) }
    // #1356 which Logs tab opens: Logs in the top nav -> the first declared tab (repos); the job line -> app.
    var logsTab by remember { mutableStateOf(memory.logsTab) }
    var expanded by remember { mutableStateOf(memory.expanded) }
    // #1356 the open sheet's sub-menu, and the repo it belongs to.
    var panelRepo by remember { mutableStateOf(memory.panelRepo) }
    var panel by remember { mutableStateOf(memory.panel) }
    // A closed sheet forgets its sub-menu: the next repo opens on its actions.
    LaunchedEffect(expanded) { if (expanded.isEmpty()) { panelRepo = ""; panel = "" } }
    var login by remember { mutableStateOf(GitLogin()) }
    var listing by remember { mutableStateOf(GitListing()) }
    LaunchedEffect(listingSlots) {
        if (!listing.loaded && !listing.loading) listingSlots[GitListingCache.SLOT_OWN]?.let { listing = GitListing(loaded = true, repos = it.repos, complete = it.complete, viaGh = it.viaGh) }
    }
    // #646 what the DECLARED credential chain is about to do, and afterwards what it did.
    // The declared order is read once, off the declaration, so this page describes the
    // ranking it will actually follow rather than a ranking somebody typed here.
    var chain by remember { mutableStateOf(GitChainState(order = DriveGitChain.declaredOrder())) }
    // #684 THE SECOND LISTING. Two parallel way-cards mean two independent listings: the
    // GitHub card fills [listing] (gh repo list, or the #629 vault token), the Cloud git card
    // fills this one off the Authelia session. Neither card touches the other's.
    var cloudListing by remember { mutableStateOf(GitListing()) }
    LaunchedEffect(listingSlots) {
        if (!cloudListing.loaded && !cloudListing.loading) listingSlots[GitListingCache.SLOT_FLEET]?.let { cloudListing = GitListing(loaded = true, repos = it.repos, complete = true, rungId = it.rungId) }
    }
    /** #1934 why the last refresh could not read (shown beside "List as of"); a successful read clears it. */
    var listNote by remember { mutableStateOf("") }
    /** #1679 a listing read on an explicit refresh lands in the cache (shown at once on the next open). */
    fun cacheListing(slot: String, l: GitListing) {
        if (!l.loaded || l.error.isNotBlank()) return
        val now = System.currentTimeMillis()
        listNote = ""
        listingSlots = listingSlots + (slot to GitListingCache.Slot(l.repos, now, l.complete, l.viaGh, l.rungId))
        scope.launch(Dispatchers.IO) { ListingRefresh.record(listingCache, slot, l.repos, l.complete, l.viaGh, l.rungId, now) }
    }
    // Which way's sign-in is in flight, and the declared fallback a phone without the fleet
    // browser shows for the Cloud sign-in (it SAYS it is the fallback).
    var signingInWay by remember { mutableStateOf("") }
    // #689 THE GITHUB CARD IS gh: who gh is signed in as, and the one-time code its own
    // `auth login` is waiting on. Neither is a secret; the credential stays in gh's config.
    var ghAuth by remember { mutableStateOf(GhAuth()) }
    var ghScopes by remember { mutableStateOf("") }
    // #850 once per entry to the page: the bounded, cached status read, and the auto pull
    // when it is on and the network is unmetered. Recomposition never re-runs this.
    LaunchedEffect(Unit) { coordinator.onPageOpened() }
    // The page closed: stop the status reads still queued (a running probe finishes, bounded by its timeout).
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { coordinator.cancelStatusReads() } }
    // #1195 the periodic check, only while this page is open and only when an interval is set (off by default).
    LaunchedEffect(autoSettings.intervalMinutes) {
        while (autoSettings.intervalMinutes > 0) { delay(autoSettings.intervalMinutes * 60_000L); coordinator.onTick() }
    }
    val bulk by coordinator.bulk.collectAsState()
    val autoPull by coordinator.autoPullOnOpen.collectAsState()
    val autoPullNote by coordinator.autoPullNote.collectAsState()
    var confirmPullAll by remember { mutableStateOf(false) }

    // #1693 NO SIGN-IN STARTS IN THIS APP: Cloud Account is the one app that signs in. Every way's button is a link
    // that opens Cloud Account at that provider's page; this page reads the resulting state (gh's own status through
    // the engine, the vault credential, Cloud Account's reported state) and never holds a credential of its own.

    // #606 the store's git folder — the ONE place a clone lands, resolved from the declaration.
    val root = remember { SharedStore.gitRoot().absolutePath }
    // #683 THE FIRST-RUN SEED'S LAST VERDICT, on the page that owns the store. The tally was
    // persisted for exactly this and then read by nothing: an incomplete pass, or one blocked
    // for want of a credential, was only readable off Download/drive-debug/. What is shown is
    // the report's OWN tally line — the same words the log carries, never new prose and never
    // a credential — and a cleanly complete pass draws nothing.
    // A file read: off the main thread (#1195), blank until it lands.
    val seedTally by produceState("") { value = withContext(Dispatchers.IO) { StoreSeedWorker.lastReport(ctx).trim().lines().lastOrNull().orEmpty() } }
    // A clone folder under an OLD name (cloud-infra) is the same repository as its renamed row (cloudy-t-infra): keyed by the current name, never listed twice.
    val clonePool = remember(repos, extraRepos) { (extraRepos + repos).distinctBy { it.id } }
    val clonedByName = clonePool.associateBy { Declarations.repoSot.canonical(File(it.path).name) }
    // #1315 the declared top bar's own state: the search, the Filters sheet, the legend, a confirmation in flight, the executor's jobs.
    var query by remember { mutableStateOf(memory.query) }
    var showFilters by remember { mutableStateOf(memory.showFilters) }
    var showAdvanced by remember { mutableStateOf(memory.showAdvanced) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(memory.scrollIndex, memory.scrollOffset)
    LaunchedEffect(memoryKey) {
        androidx.compose.runtime.snapshotFlow {
            GitPageMemory(
                expanded = expanded, panelRepo = panelRepo, panel = panel, settingsFor = settingsFor, statusFor = statusFor,
                showActivity = showActivity, logsTab = logsTab, query = query, showFilters = showFilters, showAdvanced = showAdvanced,
                scrollIndex = listState.firstVisibleItemIndex, scrollOffset = listState.firstVisibleItemScrollOffset,
            )
        }.collect { memoryStore.put(memoryKey, it) }
    }
    var showLegend by remember { mutableStateOf(false) }
    // #1679 More ▸ Remove auto-cloned copies: its dialog is open.
    var autoClonedAsk by remember { mutableStateOf(false) }
    var topConfirm by remember { mutableStateOf<Declarations.GitTopItemDecl?>(null) }
    val jobsState by coordinator.jobs.jobs.collectAsState()
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    val messageWords = remember(ctx) { repoMessageWords(ctx) }

    // #1138 one table row of one repository: the cached remote facts and the local glance, no network here.
    // The Provider cell comes from the clone's own remote URL, else the listing's clone URL, through the declared host map.
    fun tableRow(name: String, owner: String, declaredPrivate: Boolean?, listedUrl: String = "", note: String = ""): RepoTableRow {
        val cloned = clonedByName[name]
        val url = cloned?.remoteUrl?.takeIf { it.isNotBlank() } ?: listedUrl
        val glance = cloned?.let { GitSyncCoordinator.glanceFor(it, glances) }
        val say = RepoMessage.of(cloned != null, glance, note, messageWords)
        return RepoTable.rowOf(name, declaredPrivate, cloned != null, cloned?.let { GitSyncCoordinator.glanceFor(it, glances) }, remoteStats[RepoRemoteStats.keyOf(owner, name)], RepoProvider.labelOf(url, Declarations.providers), cloned?.let { diskSizes[File(it.path).absolutePath]?.bytes }, Declarations.repoSot.lfsOf(name), cloned?.let { lastCommits[LastCommits.keyOf(it.path)] }).copy(message = say.text, messageProblem = say.problem)
    }
    // Pull-to-refresh re-reads the REST facts of every repository the table lists (GitHub-listed or declared; the fleet's own git is not GitHub).
    fun refreshTargets(): List<Pair<String, String>> {
        val named = publicRows.map { it.name }.toSet() + listing.repos.map { it.name }.toSet()
        return publicRows.map { page.owner to it.name } +
            listing.repos.map { it.owner.ifBlank { page.owner } to it.name } +
            repos.map { Declarations.repoSot.canonical(File(it.path).name) }.filter { it !in named }.map { page.owner to it }
    }
    // #1256 the Last commit fallback of a not-cloned row is the forge's pushed_at: fetched once when nothing cached has it.
    LaunchedEffect(Unit) { coordinator.fillRemoteStatsOnce(refreshTargets(), login.token) }

    // #642 what the last handoff to cloud-terminal-nix resolved to. Never empty after a
    // clone attempt: a handoff that reported nothing is the silent no-op this feature exists
    // to make impossible.
    var handoff by remember { mutableStateOf("") }
    // #1356 THE CLONE TARGET: Cloud-Store, Emulated or an attached drive (default: the selected storage). A volume target clones
    // into its git folder through the same engine call (cloneInto(into = ...)); no drive, a raw drive and a missing folder say so.
    var cloneTarget by remember(selectedStorage, cloneTargets) { mutableStateOf(cloneTargets.takeIf { it.isNotEmpty() }?.let { GitStorage.defaultTarget(it, selectedStorage) }) }
    var folderTick by remember { mutableStateOf(0) }
    val cloneAt: GitStorage.CloneAt? = remember(cloneTarget, folderTick) { cloneTarget?.takeIf { it.kind != GitStorage.Kind.STORE }?.let { GitStorage.cloneAt(it, "_") } }
    val cloneFolder: File? = (cloneAt as? GitStorage.CloneAt.Ready)?.dir?.parentFile
    var createFolder by remember { mutableStateOf<File?>(null) }
    var showConflicts by remember { mutableStateOf(false) }
    /** True (and says why, or offers to create the git folder) when the picked volume cannot take a clone now. */
    fun cloneBlocked(): Boolean = when (val at = cloneAt) {
        null, is GitStorage.CloneAt.Ready -> false
        GitStorage.CloneAt.NoDrive -> { handoff = ctx.getString(R.string.git_storage_no_drive); true }
        GitStorage.CloneAt.RawReadOnly -> { handoff = ctx.getString(R.string.git_storage_raw_read_only); true }
        is GitStorage.CloneAt.NeedsFolder -> { createFolder = at.proposed; true }
    }

    /**
     * #642 CLONE IS THE TERMINAL'S JOB. The argv goes to cloud-terminal-nix, which has a real
     * git and the credential for it; this app keeps none. Every outcome is turned into one
     * factual line, including where the clone will land, because the store folder it lands in
     * is the folder Files already lists — so the result is visible without a second step.
     *
     * The declaration's absence is the ONLY case that falls back to the in-process JGit path,
     * and it says so: a build with no terminal block is a misconfiguration, not a mode.
     */
    fun cloneViaTerminal(name: String, url: String): Boolean {
        val dest = SharedStore.repoDir(name)
        val outcome = TerminalGit.run(ctx, page.terminal, Declarations.GIT_OP_CLONE, url, dest, cloneDepth)
        handoff = when (outcome) {
            is TerminalGit.Outcome.Sent ->
                ctx.getString(R.string.git_terminal_sent, name, outcome.dest.absolutePath)
            is TerminalGit.Outcome.NotInstalled ->
                ctx.getString(R.string.git_terminal_absent, outcome.pkg)
            is TerminalGit.Outcome.NeedsPermission -> {
                // #1515 the grant is made in Configs > Perms (termux_run_command row), never asked from here.
                com.diegonmarcos.superapp.perms.PermsLink.open(ctx, "git", listOf("termux_run_command"))
                ctx.getString(R.string.git_terminal_asking)
            }
            is TerminalGit.Outcome.NoService ->
                ctx.getString(R.string.git_terminal_no_service, outcome.action)
            is TerminalGit.Outcome.Refused ->
                ctx.getString(R.string.git_terminal_refused_by, outcome.why)
            is TerminalGit.Outcome.NoSuchOp ->
                ctx.getString(R.string.git_terminal_no_op, outcome.op)
            TerminalGit.Outcome.NotDeclared ->
                ctx.getString(R.string.git_terminal_not_declared)
        }
        return outcome is TerminalGit.Outcome.Sent
    }

    /**
     * Clone [name] through the terminal; only an undeclared handoff falls back to JGit.
     *
     * #669 THE URL IS THE LISTING'S, NEVER RE-TEMPLATED. [listedUrl]/[listedSshUrl] are the
     * clone URLs the server that LISTED the repository declared for it (gitea's items point
     * at the fleet's own git host, GitHub's at github.com). Rebuilding the URL from the
     * page's declared owner and host — what this function used to do for every row — sent a
     * gitea-listed repository to github.com/<declared owner>/<name>: a clone from the WRONG
     * LEG that reads as the right one until the repository is not there. Blank means the row
     * is a DECLARED public repo with no listing item, for which the declared template is the
     * truth; a LISTED item with a blank URL never reaches here (the row says so instead).
     */
    fun clone(name: String, listedUrl: String = "", listedSshUrl: String = "") {
        if (cloneBlocked()) return
        if (page.terminal != null && cloneFolder == null) {
            // #1138 clone settings: the persisted SSH | Web OAuth choice picks the URL, the depth rides the argv.
            cloneViaTerminal(name, if (cloneSsh) listedSshUrl.ifBlank { page.cloneUrl(name, Declarations.REMOTE_SSH) } else listedUrl.ifBlank { page.cloneUrl(name, Declarations.REMOTE_HTTPS) })
            return
        }
        handoff = ctx.getString(R.string.git_terminal_not_declared)
        val ssh = (login.ssh || cloneSsh) && login.sshKeyPath.isNotBlank()
        val mode = if (ssh) Declarations.REMOTE_SSH else Declarations.REMOTE_HTTPS
        coordinator.cloneInto(
            name = name,
            url = (if (ssh) listedSshUrl else listedUrl).ifBlank { page.cloneUrl(name, mode) },
            authKind = when {
                ssh -> GitSyncCoordinator.AUTH_SSH
                login.token.isNotBlank() -> GitSyncCoordinator.AUTH_HTTPS
                else -> GitSyncCoordinator.AUTH_NONE
            },
            username = login.identity,
            token = if (ssh) "" else login.token,
            sshKeyPath = if (ssh) login.sshKeyPath else "",
            into = cloneFolder,
        )
    }

    /**
     * #669 A FLEET-LISTED REPOSITORY CLONES ON THE SESSION THAT LISTED IT. The
     * terminal handoff is deliberately NOT taken here: the terminal's git cannot
     * present the app's Authelia session cookie, so a fleet clone through it can
     * only ever bounce off the gate. The IN-PROCESS engine carries the session on
     * the rung's DECLARED header, against the rung's DECLARED clone URL for this
     * item's owner/name (FleetGit.cloneUrl — template and order both data, and both
     * fleet hosts, so the session can never travel to a third party). Every refusal
     * is loud and names its next step; nothing falls through to another host.
     */
    fun cloneViaFleet(rungId: String, gh: GitHubRepos.Repo) {
        if (cloneBlocked()) return
        scope.launch {
            // #1693 the session is Cloud Account's: one blocking read of its short-lived lease, off the main thread
            val have = withContext(Dispatchers.IO) { FleetSession.sync() }
            if (!have) {
                handoff = ctx.getString(R.string.git_fleet_clone_no_session)
                return@launch
            }
            val url = FleetGit.cloneUrl(rungId, gh.owner, gh.name, gh.cloneUrl)
            if (url.isBlank()) {
                handoff = ctx.getString(R.string.git_clone_url_missing, gh.name)
                return@launch
            }
            coordinator.cloneInto(
                name = gh.name,
                url = url,
                authKind = GitSyncCoordinator.AUTH_SESSION,
                username = "",
                token = "",
                into = cloneFolder,
            )
        }
    }

    /**
     * #653 THE SAME LISTING, SERVED BY THE FLEET, with no GitHub credential anywhere.
     * Only the fleet session is presented; the proxy's answer is a projection that cannot
     * carry a credential back. Every non-success is reported in words, and the three
     * states are kept APART on purpose — a redirect means the edge answered and says
     * nothing about the service, so it must never read as either working or broken.
     */
    fun fetchFleetListing(rungId: String) {
        cloudListing = cloudListing.copy(loading = true, error = "")
        scope.launch {
            // #669 the listing is fetched from the rung that ANSWERED — gitea and
            // git-proxy-api are both declared under this kind now, and asking the
            // family's first-ranked endpoint after the SECOND one answered would
            // list from a service the chain just measured as unreachable.
            val outcome = withContext(Dispatchers.IO) { FleetGit.repos(FleetSession.fresh(), rungId) }
            cloudListing = when (outcome) {
                is FleetGit.Outcome.Listed -> GitListing(loaded = true, repos = outcome.repos, complete = true, rungId = rungId)
                is FleetGit.Outcome.Refused -> cloudListing.copy(loading = false, loaded = true, error = outcome.why)
                is FleetGit.Outcome.Blocked -> cloudListing.copy(loading = false, loaded = true, error = ctx.getString(R.string.git_fleet_blocked, outcome.code))
                is FleetGit.Outcome.Unreachable -> cloudListing.copy(loading = false, loaded = true, error = outcome.why)
            }
            if (cloudListing.error.isNotBlank()) listNote = cloudListing.error
            cacheListing(GitListingCache.SLOT_FLEET, cloudListing)
        }
    }

    /** The account's own repositories, with the token the sign-in proved. */
    fun fetchListing(token: String) {
        listing = listing.copy(loading = true, error = "")
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { GitHubRepos.fetch(page.api, token) }
            listing = outcome.fold(
                onSuccess = { GitListing(loaded = true, repos = it.repos, complete = it.complete) },
                onFailure = { listing.copy(loading = false, loaded = true, error = it.message ?: it.javaClass.simpleName) },
            )
            if (listing.error.isNotBlank()) listNote = listing.error
            cacheListing(GitListingCache.SLOT_OWN, listing)
        }
    }

    /**
     * #646 WALK THE DECLARED CHAIN — fleet first, GitHub second, both from ONE ordered
     * declaration. Nothing about the ranking is decided here: [DriveGitChain] maps
     * `AuthDeclaration.gitChain` straight through, so the order this follows is the order
     * in the JSON.
     *
     * EVERY STEP IS RENDERED, including the ones that were skipped and why — "Cloud fleet
     * unreachable → GitHub signed in" is a sentence the owner can read, not a state he has
     * to infer from a credential appearing. That is the #639/#452 lesson: a chain that
     * degrades silently looks exactly like a chain that works.
     *
     * #653 NOTHING IS TYPED BY THE OWNER ON ANY RUNG. The code display, the verification
     * URI display and the phase callback that fed them are DELETED, along with the device
     * grant behind them: the fleet rung needs no GitHub credential at all, and the gh rung
     * uses one that is already on the phone. So the only things this state ever carries are
     * the declared order, the narrative and the answering provider's label — no token, and
     * now no code either, because there is no longer a code to carry.
     */
    fun startChain() {
        chain = chain.copy(running = true, narrative = "", answeredBy = "")
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                DriveGitChain.resolve(ctx.applicationContext, session = FleetSession.fresh())
            }
            chain = chain.copy(
                running = false,
                narrative = outcome.narrative(),
                answeredBy = outcome.answeredByLabel.orEmpty(),
            )
            val token = outcome.token?.takeIf { it.isNotBlank() }
            when {
                // #653 THE FLEET ANSWERED AND THERE IS NO TOKEN — the whole point. The
                // listing comes from the proxy, which holds the GitHub credential on its
                // own side, so this branch runs on a phone with ZERO GitHub credential.
                outcome.ok && token == null -> fetchFleetListing(outcome.answeredBy.orEmpty())
                token != null -> {
                    login = login.copy(identity = page.owner, token = token, fromVault = false)
                    fetchListing(token)
                }
            }
        }
    }

    // #689 THE GITHUB CARD IS gh ITSELF. #705 gh runs in the gh ENGINE (Cloud-Lib-Gh.apk, which
    // the Store installs) and the card reaches it through GhEngine; this app no longer carries the
    // binary, so a gh bump no longer republishes Cloud Drive. Where it points and how much it lists
    // are the github rung's declaration. Every failure is ONE loud line naming the next step.
    val ghEngine = remember { GhEngine(ctx.applicationContext) }
    val ghHost = remember { DriveGitChain.ghHost() }
    val ghLimit = remember { DriveGitChain.ghListLimit() }

    /** Every step of the GitHub card, to logcat AND the on-device log (Download/<debug dir>/). */
    fun ghLog(msg: String) = DriveDebugLog.i(ctx, GhEngine.TAG, msg)

    /** Why the gh leg cannot run on this phone at all, or "" when it can. #705: the engine's
     *  handshake first — missing and too old are two different next steps. */
    fun ghUnavailable(): String = when (val engine = ghEngine.check()) {
        is GhEngine.Check.NotInstalled -> ctx.getString(R.string.git_gh_missing, engine.pkg)
        is GhEngine.Check.TooOld -> ctx.getString(R.string.git_gh_engine_old, engine.pkg, engine.found, engine.needed)
        GhEngine.Check.Ready -> if (ghHost.isBlank() || ghLimit <= 0) ctx.getString(R.string.git_gh_undeclared) else ""
    }

    /** #689 `gh repo list`: the account's own repositories, split below by gh's own isPrivate. */
    fun fetchGhListing() {
        listing = listing.copy(loading = true, error = "")
        scope.launch {
            val r = withContext(Dispatchers.IO) { ghEngine.repoList(ghLimit, GitHubRepos.GH_FIELDS) }
            val repos = if (r.ok) GitHubRepos.parseGh(r.output) else null
            ghLog(if (repos != null) "gh repo list: ${repos.count { !it.private }} public, ${repos.count { it.private }} private" else "gh repo list: no listing (exit ${r.exitCode})")
            listing = when {
                !r.ok -> listing.copy(loading = false, loaded = true, error = ctx.getString(R.string.git_gh_list_failed, r.exitCode, GhEngine.why(r.output)))
                repos == null -> listing.copy(loading = false, loaded = true, error = ctx.getString(R.string.git_gh_list_unreadable))
                else -> GitListing(loaded = true, repos = repos, complete = repos.size < ghLimit, viaGh = true)
            }
            if (listing.error.isNotBlank()) listNote = listing.error
            cacheListing(GitListingCache.SLOT_OWN, listing)
        }
    }

    /** #689 who gh is signed in as, and its listing when it is; true when signed in. */
    suspend fun ghCheck(list: Boolean = true): Boolean {
        val why = ghUnavailable()
        if (why.isNotBlank()) { ghAuth = ghAuth.copy(checked = true, signedIn = false, error = why); return false }
        val r = withContext(Dispatchers.IO) { ghEngine.status(ghHost) }
        ghScopes = GitBlocks.ghScopes(r.output)
        val st = GitHubRepos.ghStatus(r.output, ghHost)
        ghAuth = when {
            st.signedIn -> ghAuth.copy(checked = true, signedIn = true, login = st.login, error = "")
            // gh holds a login GitHub did not confirm (offline, revoked): say that, not "signed out".
            st.state.isNotBlank() -> ghAuth.copy(checked = true, signedIn = false, login = "", error = ctx.getString(R.string.git_gh_unconfirmed, st.login, st.state))
            // gh could not answer at all (it would not start, or failed before any JSON): its words, not "signed out".
            !r.ok -> ghAuth.copy(checked = true, signedIn = false, login = "", error = ctx.getString(R.string.git_gh_status_failed, r.exitCode, GhEngine.why(r.output), BuildConfig.GH_ENGINE_PACKAGE))
            else -> ghAuth.copy(checked = true, signedIn = false, login = "")
        }
        ghLog(if (st.signedIn) "gh is signed in as ${st.login}" else "gh is not signed in" + ghAuth.error.let { if (it.isBlank()) "" else ": $it" })
        // #1679 the page open only learns WHO gh is (for the clone credential); the listing is re-read on an explicit refresh only.
        if (st.signedIn && list) fetchGhListing()
        return st.signedIn
    }

    /**
     * #1693 THE GITHUB SIGN-IN IS A LINK: it opens Cloud Account at GitHub's page. Cloud Account runs `gh auth login`
     * (it holds the gh engine's sign-in keeper); this card keeps the engine for READING (status, listing, the
     * credential helper) and re-reads who gh is signed in as when the page is opened again.
     */
    fun startGhLogin() {
        ghLog("sign-in: Sign in with GitHub tapped: opening Cloud Account")
        val why = AccountClient.openSignIn(ctx, SignInContract.PROVIDER_GITHUB)
        ghAuth = if (why == null) ghAuth.copy(checked = true, error = "") else ghAuth.copy(checked = true, error = why)
        if (why == null) handoff = ctx.getString(R.string.git_way_opened_account)
    }

    /**
     * #689 A ROW gh LISTED CLONES ON THE CREDENTIAL gh HOLDS, in-process, into the ONE store's git
     * folder (#676) with the listing's own https URL as origin — so the scheduler's later fetch and
     * push dial the same URL with the same credential. Not the terminal: neither terminal declares
     * a git credential or carries gh, so its git could not clone a private row. The credential goes
     * from gh's git-credential helper straight into the engine's credential store; nothing shows it.
     */
    fun cloneViaGh(repo: GitHubRepos.Repo) {
        if (cloneBlocked()) return
        if (repo.cloneUrl.isBlank()) { handoff = ctx.getString(R.string.git_clone_url_missing, repo.name); return }
        scope.launch {
            val cred = withContext(Dispatchers.IO) { if (ghHost.isBlank()) null else ghEngine.credential(ghHost) }
            if (cred == null) { handoff = ctx.getString(R.string.git_gh_clone_no_credential, repo.name); return@launch }
            ghLog("clone ${repo.name}: on gh's credential, into the shared store")
            coordinator.cloneInto(
                name = repo.name,
                url = repo.cloneUrl,
                authKind = GitSyncCoordinator.AUTH_HTTPS,
                username = cred.username,
                token = cred.secret,
                into = cloneFolder,
            )
        }
    }

    // #684 ONE WAY'S SIGN-IN BUTTON, dispatched on the rung's KIND. #1693 both are LINKS: Cloud Account is the one
    // app that signs in (the github rung at its GitHub page, the fleet rung at its Authelia page).
    fun startWay(way: Declarations.GitWayDecl) {
        when (DriveGitChain.rung(way.rung)?.kind) {
            DriveGitChain.RUNG_GITHUB -> startGhLogin()
            DriveGitChain.RUNG_FLEET -> {
                // #1693 the Cloud (Authelia) sign-in is Cloud Account's too: the same link, at its Authelia page.
                val why = AccountClient.openSignIn(ctx, SignInContract.PROVIDER_AUTHELIA)
                handoff = why ?: ctx.getString(R.string.git_way_opened_account)
            }
        }
    }

    // #629 THE VAULT IS THE ONLY ROAD (#641). The credential the #566 config import delivers already
    // has `repo` scope — it is the token that pushes all day — so the personal section authenticates
    // from it and the account's own repositories list themselves with no tap and no browser. There is
    // no browser login beside it: the device grant that used to be here ran against a GitHub App,
    // whose Device Flow the provider ships OFF, so it could never start.
    LaunchedEffect(Unit) {
        // #689 gh first: when gh itself is signed in, the GitHub card is gh's and lists through gh.
        // #1679 NO LISTING ON OPEN: the cached list is already drawn; only the credential is learned here (no network listing).
        if (ghCheck(list = false)) return@LaunchedEffect
        val vault = withContext(Dispatchers.IO) { DriveAuthApply.vaultGitToken(ctx.applicationContext) }
        if (vault.isNotBlank() && login.token.isBlank()) {
            login = login.copy(identity = page.owner, token = vault, fromVault = true)
        }
    }

    // A fleet session earned on Configs ▸ Git (FleetSession is process-wide) lists on the table too, with no second sign-in.
    // #1679 it lists on an explicit refresh only (refreshListings), never on page open: the cached fleet listing is drawn instead.

    /**
     * #1679 Refresh ▸ Refresh repo list (and pull-to-refresh): re-read the LISTINGS only (GitHub / gh, the fleet's git, Cloud's public list)
     * and the local clones (registry + unlisted scan). No git operation runs on any repository; every success is cached with its time.
     */
    fun refreshListings(registry: Boolean = true) {
        if (registry) coordinator.refresh(force = true)
        if (view == GitView.CLOUD) { refreshCloudPublic(); return }
        if (!setup && "public" !in excluded) refreshCloudPublic()
        scope.launch {
            when {
                ghAuth.signedIn -> fetchGhListing()
                login.token.isNotBlank() -> fetchListing(login.token)
                ghCheck(list = true) -> Unit
                else -> {
                    val vault = withContext(Dispatchers.IO) { DriveAuthApply.vaultGitToken(ctx.applicationContext) }
                    if (vault.isNotBlank()) { login = login.copy(identity = page.owner, token = vault, fromVault = true); fetchListing(vault) }
                    else listNote = ctx.getString(R.string.git_list_no_credential)
                }
            }
        }
        scope.launch {
            if (withContext(Dispatchers.IO) { FleetSession.sync() }) page.ways.firstOrNull { DriveGitChain.rung(it.rung)?.kind == DriveGitChain.RUNG_FLEET }?.let { fetchFleetListing(it.rung) }
        }
    }

    // #1934 a cached list older than the TTL is re-read once per page session (the cache is drawn at once; no network while it is fresh).
    var staleChecked by remember { mutableStateOf(false) }
    LaunchedEffect(view, setup) {
        if (staleChecked || setup) return@LaunchedEffect
        staleChecked = true
        val slots = withContext(Dispatchers.IO) { listingCache.load() }
        val newest = GitListingCache.newest(if (view == GitView.CLOUD) listOf(slots[GitListingCache.SLOT_CLOUD_PUBLIC]) else listOf(slots[GitListingCache.SLOT_OWN], slots[GitListingCache.SLOT_FLEET]))
        if (newest > 0 && ListingRefresh.stale(newest, System.currentTimeMillis())) refreshListings(registry = false)
    }

    /**
     * #1254 a declared bulk depth command. clone_mode (#1491, one declared clone mode): every repository of the REGISTRY list (not pending, not retired) is a
     * candidate, at its declared clone URL with the page's credential; the coordinator drops each one already cloned anywhere
     * on the device. keep_depth: every registered clone.
     */
    fun runDepthAll(a: Declarations.GitDepthActionDecl) {
        when (a.kind) {
            Declarations.DEPTH_CLONE_MODE -> coordinator.cloneMode(a, Declarations.repoSot.repos.filter { !it.pending && !it.archived }.map { r ->
                val ssh = cloneSsh && login.sshKeyPath.isNotBlank()
                GitSyncCoordinator.CloneTarget(r.github, page.cloneUrl(r.github, if (ssh) Declarations.REMOTE_SSH else Declarations.REMOTE_HTTPS),
                    if (ssh) GitSyncCoordinator.AUTH_SSH else GitSyncCoordinator.AUTH_HTTPS, login.identity, if (ssh) "" else login.token)
            })
            Declarations.DEPTH_KEEP -> coordinator.keepDepth(a)
        }
    }

    // THE ONE TABLE: every repository of every listing (GitHub, Cloud Gitea, the other hosts, the clones no listing named)
    // is one entry; public and private are not separate groups, the header sorts the lot (default: name, then visibility).
    val publicAccount = blocks.accounts.firstOrNull()?.id.orEmpty()
    val publicEntries: List<TableEntry> = publicRows.map { d ->
        TableEntry("pub-" + d.name, d.label, d.name, page.owner, false, false, "", tableRow(d.name, page.owner, false, page.cloneUrl(d.name, Declarations.REMOTE_HTTPS)), clonedByName[d.name], { clone(d.name) }, "", page.cloneUrl(d.name, Declarations.REMOTE_HTTPS), account = publicAccount)
    }
    val listedEntries: List<TableEntry> = buildList {
        if (view != GitView.CLOUD) {
            page.ways.forEach { way ->
                val wayListing = if (DriveGitChain.rung(way.rung)?.kind == DriveGitChain.RUNG_FLEET) cloudListing else listing
                if (wayListing.loaded && (wayListing.error.isBlank() || wayListing.repos.isNotEmpty())) wayListing.repos.forEach { gh ->
                    val owner = gh.owner.ifBlank { page.owner }
                    val cloned = clonedByName[gh.name]
                    val note = if (gh.private && cloned == null && gh.cloneUrl.isBlank() && wayListing.rungId.isBlank()) ctx.getString(R.string.git_way_private_needs_credential, gh.name) else ""
                    add(TableEntry(
                        "own-" + way.id + "-" + gh.owner + "/" + gh.name, gh.name, gh.name, owner, gh.private, gh.fork, way.label, tableRow(gh.name, owner, gh.private, gh.cloneUrl, note), cloned,
                        {
                            // #684 the row clones from the LEG THAT LISTED IT (#669's rule, per way).
                            if (wayListing.rungId.isNotBlank()) cloneViaFleet(wayListing.rungId, gh)
                            else if (wayListing.viaGh) cloneViaGh(gh)
                            else if (gh.cloneUrl.isBlank()) handoff = ctx.getString(R.string.git_clone_url_missing, gh.name)
                            else clone(gh.name, gh.cloneUrl, gh.sshUrl)
                        },
                        note,
                        gh.cloneUrl,
                        account = blocks.accounts.firstOrNull { it.way == way.id }?.id ?: way.id,
                    ))
                }
            }
            Declarations.gitHosts.forEach { host ->
                val hs = hostsState.hosts[host.id] ?: GitHostsState.Host()
                if (hs.signedIn && hs.loaded && hs.error.isBlank()) hs.repos.forEach { hr ->
                    val owner = hr.owner.ifBlank { page.owner }
                    add(TableEntry(
                        "host-" + host.id + "-" + hr.owner + "/" + hr.name, hr.name, hr.name, owner, hr.private, hr.fork, host.label, tableRow(hr.name, hr.owner, hr.private, hr.cloneUrl), clonedByName[hr.name],
                        {
                            scope.launch {
                                val token = withContext(Dispatchers.IO) { hostsState.tokenOf(host.id) }
                                if (hr.cloneUrl.isBlank()) handoff = ctx.getString(R.string.git_clone_url_missing, hr.name)
                                else if (token.isBlank()) handoff = ctx.getString(R.string.git_host_no_token, host.label)
                                else if (!cloneBlocked()) coordinator.cloneInto(name = hr.name, url = hr.cloneUrl, authKind = GitSyncCoordinator.AUTH_HTTPS, username = GitHosts.cloneUser(host, hs.user), token = token, into = cloneFolder)
                            }
                        },
                        "",
                        hr.cloneUrl,
                        account = host.id,
                    ))
                }
            }
        }
    }
    val accountIds = blocks.accounts.map { it.id } + Declarations.gitHosts.map { it.id }
    val accountListed = if ("account" in excluded) emptyList() else listedEntries
    // Any clone the store holds that no listing named: shown, never hidden (the scheduler still syncs it).
    val named = accountListed.map { it.name }.toSet()
    // The store can hold the same clone twice (one id, two records): one row each, or LazyColumn throws on the repeated key.
    val diskEntries: List<TableEntry> = if (view == GitView.CLOUD || "inventory" in excluded) emptyList() else clonePool.filter { Declarations.repoSot.canonical(File(it.path).name) !in named }.distinctBy { it.id }.map { r ->
        TableEntry("other-" + r.id, r.name, r.name, page.owner, null, false, "", tableRow(Declarations.repoSot.canonical(File(r.path).name), page.owner, null), r, {}, "", account = GitBlocks.accountOfUrl(r.remoteUrl.orEmpty(), Declarations.providers.hosts, accountIds))
    }
    val sourceClones = volumes.firstOrNull { it.id == source }
    // #2521 the sources merged, then "everything below reads only that account", then only what lives on the chosen volume.
    val allEntries: List<TableEntry> = GitBlocks.ofAccount(
        GitBlocks.merge(accountListed, if (view == GitView.CLOUD || "public" !in excluded) publicEntries else emptyList(), diskEntries) { Declarations.repoSot.canonical(it.name) },
        if (view == GitView.CLOUD) GitBlocks.ALL else account,
    ) { it.account }.filter { sourceClones == null || it.cloned != null
    }.distinctBy { it.key } // a LazyColumn key must be unique: a repo listed twice keeps its first row
    // #1315 the DECLARED filters (predicates as data) and the search leave the rows; archived rows are a filter whose default hides them.
    val factsOf: (TableEntry) -> RepoFilters.Facts = { e ->
        RepoFilters.Facts(e.cloned != null, e.row.status, e.row.lfs, e.row.isPrivate, Declarations.repoSot.hubOf(e.name),
            archived = Declarations.repoSot.isArchived(e.name), level = e.cloned?.let { GitSyncCoordinator.glanceFor(it, glances)?.level }.orEmpty(), name = e.name)
    }
    val entries = RepoFilters.apply(allEntries, pageFilters, filterSel, query, factsOf)
    fun countsOf(f: Declarations.GitFilterDecl): Map<String, Int> = RepoFilters.counts(allEntries, pageFilters, filterSel, query, f, factsOf)
    // #2521 VIEW MODE: how the list is laid out (kept per app), never which rows.
    val viewPrefs = remember { ctx.getSharedPreferences(GitStorage.PREFS, Context.MODE_PRIVATE) }
    var groupBy by remember { mutableStateOf(viewPrefs.getString("view_group_by", null) ?: GitBlocks.NONE) }
    var density by remember { mutableStateOf(viewPrefs.getString("view_density", null) ?: blocks.densities.firstOrNull()?.id.orEmpty()) }
    var hiddenColumns by remember { mutableStateOf(viewPrefs.getStringSet("view_hidden", null).orEmpty().mapNotNull { n -> RepoColumn.entries.firstOrNull { it.name == n } }.toSet()) }
    var collapsed by remember(groupBy) { mutableStateOf(emptySet<String>()) }
    fun groupOf(e: TableEntry): String = GitBlocks.group(groupBy, factsOf(e), e.owner, page.nameFamilies, blocks.family?.other.orEmpty())
    val sortedEntries = RepoTable.sort(entries, sortColumn, sortAscending) { it.row }.sortedBy { groupOf(it) }
    val groupCounts = sortedEntries.groupingBy { groupOf(it) }.eachCount()
    val groupFirst = sortedEntries.distinctBy { groupOf(it) }.map { it.key }.toSet()
    val summary = RepoTable.summarize(entries.map { (it.cloned != null) to it.row })

    // #1315 THE TOP BAR's dispatch: every declared item on its `kind` alone (test-drive-git-top-bar.sh diffs the kinds both ways);
    // a scoped verb works on the clones the filters and the search leave; confirm / danger ask first with that count.
    // #2521 Run on: Shown = the filtered list; All Repos | Selected Ones | Cloned Ones pick from every repository of the page.
    val runBase = if (blocks.runOn.any { it.id == bulkScope }) sortedEntries else RepoTable.sort(allEntries, sortColumn, sortAscending) { it.row }
    val bulkEntries = runBase.map { BulkScopes.Entry(it.name, it.cloned != null) }
    val bulkScoped = BulkScopes.targets(bulkScope, bulkEntries, bulkPicked)
    val bulkScopedNames = bulkScoped.map { it.name }.toSet()
    // #1934 while the bulk sheet is open every bulk command runs over ITS scope; the top-nav items keep the filtered list
    val scopeTargets: List<ManagedRepo> = runBase.filter { it.name in bulkScopedNames }.mapNotNull { it.cloned }
    coordinator.bulkWorkers = bulkSheetDecl.concurrency
    val bState = rememberGitSheetState(bulkSheetDecl, "bulk")
    val writingJob: String? = jobsState.firstOrNull { !it.finished && it.kind !in CHECK_KINDS }?.label
    val jobLine: com.diegonmarcos.clouddrive.sync.jobs.GitJobs.State? = jobsState.firstOrNull { !it.finished } ?: jobsState.lastOrNull()
    val checkProgress = RepoStatus.progress(repos.map { GitSyncCoordinator.statusKey(it) }.distinct(), glances)
    val summaryLine = GitTopBarState.summary(
        page.topBar.counters, entries.size, entries.count { it.cloned != null }, entries.count { it.row.status?.light == StatusLight.State.OFF },
        entries.count { (it.row.ahead ?: 0) > 0 }, entries.count { (it.row.behind ?: 0) > 0 },
        if (checkProgress.lastCheckMs > 0) RepoStatus.ageWord(System.currentTimeMillis() - checkProgress.lastCheckMs) + " (${checkProgress.done}/${checkProgress.total})" else "", page.topBar::label,
    )
    // #1934 a control of the bulk sheet that is not a top-bar item: its declared runner (ui.git_control_sheet.bulk.actions) over the scoped set.
    fun beginBulk(needsClone: Boolean, withRows: Boolean = true) {
        // the run's per-repository rows are drawn under Workflow: the nav opens there
        bState.tab = "workflow"; navOpen = true
        val why = bulkSheetDecl.reasons["skipped_not_cloned"].orEmpty().ifBlank { "needs a local clone" }
        bulkStartMs = System.currentTimeMillis()
        bulkNames = if (withRows) bulkScoped.map { it.name } else emptyList()
        bulkNotes = if (needsClone) bulkScoped.filter { !it.cloned }.associate { it.name to why } else emptyMap()
    }
    fun runBulk(c: SheetControl) {
        val sheet = bulkSheetDecl
        val runner = sheet.bulkActions[c.action] ?: ("top:" + c.action)
        val conc = sheet.concurrency
        val kind = runner.substringBefore(':'); val arg = runner.substringAfter(':', "")
        when (kind) {
            "compound" -> { beginBulk(true); coordinator.runCompoundAll(arg, if (arg == RepoActions.AUTO_COMMIT) AutoCommit.targets(scopeTargets) { r ->
                GitSyncCoordinator.glanceFor(r, glances)?.takeIf { it.read && it.level == "full" && !it.large }?.let { it.changed + it.conflicts }
            } else scopeTargets, conc) }
            "plan" -> { beginBulk(true); coordinator.runPlanAll(arg, listOf(com.diegonmarcos.cloudlib.gitcore.GitStep(listOf("git", "fetch", "--dry-run"))), scopeTargets, conc) }
            "depth" -> page.depthAction(arg.substringBefore(':'))?.let { a -> beginBulk(true); coordinator.keepDepth(a.copy(depth = arg.substringAfter(':').toIntOrNull() ?: a.depth, workers = conc.coerceAtMost(4)), scopeTargets) }
            "remote_mode" -> page.remoteMode(c.action.removePrefix("remote_mode:"))?.let { m -> scopeTargets.forEach { coordinator.setRemote(it, m, page.owner, it.name) } }
            "hosting" -> { beginBulk(false); coordinator.hostingCallAll(arg, runBase.filter { it.name in bulkScopedNames }.map { Triple(it.cloned, it.owner, it.name) }, conc) }
            "global" -> coordinator.setCloneViaSsh(arg == "clone_ssh")
            "top" -> when (arg) {
                "fetch_status" -> { beginBulk(true); coordinator.fetchStatusAll(scopeTargets) }
                "check_light" -> coordinator.checkRepos(scopeTargets, false)
                "check_full" -> coordinator.checkRepos(scopeTargets, true)
                "check_remote" -> coordinator.refreshRemoteStats(refreshTargets(), login.token)
                "check_sizes" -> coordinator.refreshSizes(force = true)
                "open_conflicts" -> showConflicts = true
                "open_logs" -> { logsTab = page.topBar.logs.tabs.firstOrNull()?.first.orEmpty(); showActivity = true }
                "open_report" -> showDepthReport = true
            }
        }
    }
    fun runTopItem(item: Declarations.GitTopItemDecl) {
        expanded = ""
        when (item.kind) {
            // #1679 Refresh ▸ Refresh repo list: the listings and the local clones only, no git on any repository.
            "refresh_list" -> { refreshListings(); coordinator.scanUnlisted() }
            // #1679 Refresh ▸ Fetch status: read-only fetch --dry-run + remote show origin on every shown clone (progress on the job line).
            "fetch_status" -> coordinator.fetchStatusAll(scopeTargets)
            // #1679 More ▸ Remove auto-cloned copies: the folders the old first-run seed cloned, each read for dirty / unpushed first.
            "remove_auto_cloned" -> autoClonedAsk = true
            "check_light" -> if (storageRepos != null) coordinator.checkRepos(storageRepos, full = false) else coordinator.lightCheckAll()
            "check_full" -> if (storageRepos != null) coordinator.checkRepos(storageRepos, full = true) else coordinator.fullCheckAll()
            "check_remote" -> coordinator.refreshRemoteStats(refreshTargets(), login.token)
            "check_sizes" -> coordinator.refreshSizes(force = true)
            "scan_inventory" -> coordinator.scanUnlisted()
            "cancel_checks" -> coordinator.cancelStatusReads()
            "op" -> if (item.op == GitSyncCoordinator.OP_FETCH) coordinator.fetchAll(scopeTargets)
            // #1419 Auto Commit All: only the dirty clones (a clone the full check read as clean is left out).
            "compound" -> coordinator.runCompoundAll(item.op, if (item.op == RepoActions.AUTO_COMMIT) AutoCommit.targets(scopeTargets) { r ->
                GitSyncCoordinator.glanceFor(r, glances)?.takeIf { it.read && it.level == "full" && !it.large }?.let { it.changed + it.conflicts }
            } else scopeTargets)
            "pull" -> coordinator.pullAll(force = item.force, only = scopeTargets.map { it.id }.toSet())
            "depth" -> page.depthAction(item.action)?.let { a -> if (a.confirm) depthConfirm = a else runDepthAll(a) }
            "open_logs" -> { logsTab = page.topBar.logs.tabs.firstOrNull()?.first.orEmpty(); showActivity = true }
            "open_report" -> showDepthReport = true
            // #1934 More ▸ All repos sheet: the five-tab control sheet applied to the repositories the filters leave.
            "open_control_sheet" -> { navOpen = true; bState.tab = "overview" }
            "toggle_filter" -> page.filters.firstOrNull { it.id == item.filter }?.let { f -> coordinator.setFilter(f.id, RepoFilters.toggle(f, filterSel, item.option)) }
            "legend" -> showLegend = true
            // #1356 More > Advanced: the parentless and unlisted folder panels, out of the default view.
            "open_advanced" -> scope.launch { listState.layoutInfo.totalItemsCount.let { n -> if (n > 0) listState.animateScrollToItem((n - 3).coerceAtLeast(0)) } }
            // #1356 Sync ▸ Manual Sync ▸ Conflicts All: the solver over every repository with conflicts.
            "open_conflicts" -> showConflicts = true
        }
    }
    // #1356 No Winner (and Pull (Rebase), Stash Pop) STOP at conflicts: when such a job ends with any, the solver opens.
    var solverSeen by remember { mutableStateOf(jobsState.filter { it.finished }.map { it.id }.toSet()) }
    LaunchedEffect(jobsState) {
        val ended = jobsState.filter { it.finished && it.id !in solverSeen }
        if (ended.isEmpty()) return@LaunchedEffect
        solverSeen = solverSeen + ended.map { it.id }
        if (ended.any { j -> SyncAll.opensSolver(j.kind, j.failed.values.map { it to "" }) }) showConflicts = true
        // a clone onto a volume landed in its git folder: the page re-reads that folder
        if (cloneFolder != null && ended.any { it.kind == Declarations.GIT_OP_CLONE }) onStorageChanged()
    }
    fun onTopItem(item: Declarations.GitTopItemDecl) { if ((item.confirm || item.danger) && item.kind != "depth") topConfirm = item else runTopItem(item) }

    // #1934 THE TOP NAV's content: the bulk control sheet (scopes, tabs, controls, progress) drawn from the per-repo declaration, in the page itself.
    val bulkNav: @Composable (GitSheetPart) -> Unit = { part ->
        val bulkJob = jobsState.lastOrNull { bulkStartMs > 0 && it.startedMs >= bulkStartMs }
        val runningNames = entries.filter { e -> (e.cloned?.let { running.containsKey(it.id) } == true) || e.name in cloning }.map { it.name }.toSet()
        val bulkRows = BulkProgress.rows(bulkNames, runningNames, bulkJob?.ok.orEmpty(), bulkJob?.failed.orEmpty(), bulkJob?.skipped.orEmpty(), bulkNotes,
            ended = bulkJob?.finished == true || (bulkJob == null && bulkNotes.size == bulkNames.size), cancelled = bulkJob?.cancelled == true)
        BulkControlSheet(
            page = page, entries = bulkEntries, picked = bulkPicked, scope = bulkScope,
            counts = mapOf(
                "total" to entries.size, "cloned" to entries.count { it.cloned != null }, "not_cloned" to entries.count { it.cloned == null },
                "needs_you" to entries.count { it.row.status?.light == StatusLight.State.OFF }, "ahead" to entries.count { (it.row.ahead ?: 0) > 0 },
                "behind" to entries.count { (it.row.behind ?: 0) > 0 }, "dirty" to entries.count { (it.row.dirtyFiles ?: 0) > 0 },
                "conflicts" to scopeTargets.count { (GitSyncCoordinator.glanceFor(it, glances)?.conflicts ?: 0) > 0 }, "checked" to checkProgress.done,
            ),
            progress = bulkRows, runActive = bulkJob?.finished == false, autoSyncOn = scopeTargets.isNotEmpty() && scopeTargets.all { it.autoSync },
            output = jobLine?.let { it.label + ": " + it.done + "/" + it.total },
            onScope = { bulkScope = it }, onPick = { n -> bulkPicked = if (n in bulkPicked) bulkPicked - n else bulkPicked + n },
            onCancel = { jobsState.filter { !it.finished }.forEach { coordinator.jobs.cancel(it.id) } },
            // #1934 a control that is a top-bar item and runs a job over the scope (Fetch status, Fetch, the Sync All / Manual Sync compounds, Pull) draws its per-repository rows and summary too
            onTop = { item -> if (item.kind in setOf("fetch_status", "op", "compound", "pull")) beginBulk(true); runTopItem(item) }, onRun = { runBulk(it) },
            onAutoSync = { on, m -> scopeTargets.forEach { coordinator.setAutoSync(it, on, m.toLong()) } },
            onSync = { o -> beginBulk(true); coordinator.runPlanAll("sync", o.steps(), scopeTargets, bulkSheetDecl.concurrency) },
            onClone = { o ->
                beginBulk(false)
                val into = when (o.dest) { "workspace" -> File(SharedStore.root(), "workspace"); "mirror" -> File(SharedStore.gitRoot(), page.bareRoot); else -> null }
                coordinator.cloneAll(runBase.filter { it.name in bulkScopedNames && it.cloned == null }.map { e -> GitSyncCoordinator.CloneTarget(e.name, e.cloneUrl.ifBlank { page.cloneUrl(e.name, Declarations.REMOTE_HTTPS) }, GitSyncCoordinator.AUTH_HTTPS, "", "") }, o, into, bulkSheetDecl.concurrency)
            },
            extraScopes = blocks.runOn.map { BulkScope(it.id, it.label) },
            part = part, sheetState = bState, onTabSelected = { navOpen = true; scope.launch { navScroll.scrollTo(0) } },
            scopeTrailing = { GitNavUtility(page.topBar, prefs, storageMenu) },
        )
    }
    // #2521 THE LOGIN STATUS of each account of the phone, and its actions.
    var fleetPresent by remember { mutableStateOf(false) }
    var checkedAt by remember { mutableStateOf(emptyMap<String, Long>()) }
    LaunchedEffect(Unit) { fleetPresent = withContext(Dispatchers.IO) { FleetSession.sync() } }
    fun checkedWord(id: String) = checkedAt[id]?.let { fmt.format(Date(it)) }.orEmpty()
    val signedHosts = Declarations.gitHosts.filter { hostsState.hosts[it.id]?.signedIn == true }
    val logins: List<GitBlocks.Login> = if (view == GitView.CLOUD) listOf(GitBlocks.Login(GitBlocks.PUBLIC_PAGE, Declarations.navPages(Declarations.SECTION_GIT).firstOrNull { it.id == GitBlocks.PUBLIC_PAGE }?.label.orEmpty(), "", true, "", needsLogin = false)) else blocks.accounts.map { a ->
        if (DriveGitChain.rung(page.ways.firstOrNull { it.id == a.way }?.rung.orEmpty())?.kind == DriveGitChain.RUNG_FLEET)
            GitBlocks.Login(a.id, a.label, "", fleetPresent, "Cloud Account session", checked = checkedWord(a.id), error = cloudListing.error)
        else GitBlocks.Login(a.id, a.label, ghAuth.login.ifBlank { if (login.token.isNotBlank()) login.identity else "" }, ghAuth.signedIn || login.token.isNotBlank(),
            if (ghAuth.signedIn) "gh sign-in" else if (login.fromVault) "vault token" else "token", ghScopes, checkedWord(a.id), ghAuth.error)
    } + signedHosts.map { h -> GitBlocks.Login(h.id, h.label, hostsState.hosts[h.id]?.user.orEmpty(), true, "access token", checked = checkedWord(h.id), error = hostsState.hosts[h.id]?.error.orEmpty()) }
    val accountTabs = logins.filter { it.needsLogin }.map { it.account to (it.label + if (it.user.isBlank()) "" else " @" + it.user) }
    LaunchedEffect(accountTabs) { if (view == GitView.ME && !setup) onAccounts(accountTabs) }
    fun hostOfAccount(id: String) = Declarations.gitHosts.firstOrNull { it.id == id }
    fun wayOfAccount(id: String) = blocks.accounts.firstOrNull { it.id == id }?.let { a -> page.ways.firstOrNull { it.id == a.way } }
    fun signIn(id: String) { if (hostOfAccount(id) != null) hostsState.openCloudAccount() else wayOfAccount(id)?.let { startWay(it) } }
    fun signOut(id: String) {
        val h = hostOfAccount(id)
        // gh's and the fleet's sessions are Cloud Account's: signing out happens there.
        if (h != null) hostsState.signOut(h) else signIn(id)
    }
    fun testAccount(id: String) {
        val h = hostOfAccount(id)
        scope.launch {
            if (h != null) hostsState.refresh(h)
            else if (DriveGitChain.rung(wayOfAccount(id)?.rung.orEmpty())?.kind == DriveGitChain.RUNG_FLEET) fleetPresent = withContext(Dispatchers.IO) { FleetSession.sync() }
            else ghCheck(list = false)
            checkedAt = checkedAt + (id to System.currentTimeMillis())
        }
    }
    var boxOpen by remember { mutableStateOf(blocks.boxes.associate { it.id to it.open }) }
    LaunchedEffect(bulkStartMs) { if (bulkStartMs > 0) boxOpen = boxOpen + ("commands" to true) }
    fun saveView(change: android.content.SharedPreferences.Editor.() -> Unit) = viewPrefs.edit().apply(change).apply()
    fun pick(filter: String, option: String) { pageFilters.firstOrNull { it.id == filter }?.let { f -> coordinator.setFilter(f.id, RepoFilters.toggle(f, filterSel, option)) } }
    val boxHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.55f).dp

    // The table block: the ONE sticky block (toolbar, job line, search, rail, summary, column header), then the rows.
    fun LazyListScope.tableBlock() {
        // #1195 ORDER: the actions bar (bulk buttons + Settings gear), the summary and the legend come FIRST; the sortable column header
        // is the sticky item right below them and stays pinned while the rows scroll.
        // #1315 ONE STICKY BLOCK: the declared toolbar, the job line, the search + Filters, the quick-filter rail, the summary and the column header.
        if (!setup) item(key = "git_login") {
            GitLoginBar(logins.filter { view == GitView.CLOUD || account == GitBlocks.ALL || it.account == account }, ::signIn, ::testAccount, ::signIn, ::signOut)
        }
        stickyHeader(key = "table-top") {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                // #2521 the four-plus-one boxes, in the DECLARED order (ui.sync.git.page.boxes); what each draws is here.
                val slots = LinkedHashMap<String, @Composable () -> Unit>()
                slots["commands"] = { GitTopNav(navOpen, onCollapse = { navOpen = false }, collapseLabel = stringResource(R.string.git_nav_collapse), bodyScroll = navScroll, bulk = bulkNav) }
                slots["source"] = {
                    Column {
                        blocks.sources.forEach { src ->
                            val n = when (src.id) { "public" -> publicRows.size; "account" -> GitBlocks.ofAccount(listedEntries, account) { it.account }.size; "inventory" -> clonePool.size; else -> unlistedFolders.size }
                            GitBoxRow("git_source_" + src.id, src.label, src.what, n.toString(), on = src.id !in excluded, dim = src.id in excluded, onClick = { onToggleSource(src.id) })
                        }
                        volumes.forEach { v ->
                            val here = source == GitBlocks.ALL || source == v.id
                            GitBoxRow("git_source_" + v.id, v.label, v.state, if (v.mounted) v.repos.size.toString() else "—", on = here && v.mounted && v.id !in excluded, dim = !v.mounted || v.id in excluded, onClick = { onToggleSource(v.id) })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.padding(horizontal = DriveMetrics.pad)) { storageMenu() }
                            Text(blocks.label("clone_into"), style = MaterialTheme.typography.labelMedium)
                            GitPick("git_source_clone_into", cloneTarget?.label.orEmpty(), cloneTargets.mapIndexed { i, t -> i.toString() to t.label }) { cloneTarget = cloneTargets.getOrNull(it.toInt()) }
                            Text(blocks.label("clone_dest"), Modifier.weight(1f).clickable { bState.tab = "clone"; navOpen = true; boxOpen = boxOpen + ("commands" to true) }.testTag("git_source_clone_dest"), style = MaterialTheme.typography.labelSmall, maxLines = 2)
                            Text(RepoTable.size(allEntries.sumOf { it.row.sizeDiskBytes ?: 0L }), Modifier.padding(end = DriveMetrics.pad), style = MaterialTheme.typography.labelMedium)
                        }
                        GitBoxRow("git_source_merged", blocks.label("merged"), blocks.label("merged_what"), allEntries.size.toString())
                    }
                }
                slots["status"] = {
                    val facts = allEntries.map(factsOf)
                    Row {
                        @Composable
                        fun line(st: GitBlocks.Status) {
                            val n = GitBlocks.count(st, pageFilters, facts)
                            val f = pageFilters.firstOrNull { it.id == st.filter }
                            GitBoxRow("git_status_" + st.id, st.label, count = n.toString(), on = f != null && RepoFilters.selected(f, filterSel) == st.option, dim = n == 0, dot = st.color, onClick = { pick(st.filter, st.option) })
                        }
                        Column(Modifier.weight(1f)) { blocks.status.forEach { line(it) } }
                        Column(Modifier.weight(1f)) { blocks.needsYou?.let { line(it) }; blocks.reasons.forEach { line(it) } }
                    }
                }
                slots["filters"] = {
                    Column {
                        GitSearchField(query, { query = it }, page.topBar.searchPlaceholder, Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.pad, vertical = DriveMetrics.gap))
                        // #1452 two rows only: the actions, then the filters (the Filters button leads the quick-filter chips).
                        QuickFilterRail(pageFilters, filterSel, ::countsOf, lead = { GitSearchRow(page.topBar, query, { query = it }, RepoFilters.active(pageFilters, filterSel), onFilters = { showFilters = true }, onClear = { coordinator.clearFilters(); query = "" }) }) { f, o -> coordinator.setFilter(f.id, RepoFilters.toggle(f, filterSel, o)) }
                        pageFilters.forEach { f ->
                            val counts = countsOf(f)
                            val sel = RepoFilters.selected(f, filterSel)
                            Row(Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.pad), verticalAlignment = Alignment.CenterVertically) {
                                Text(f.label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                                GitPick("git_filter_" + f.id, f.option(sel)?.label.orEmpty(), f.options.map { it.id to "${it.label} (${counts[it.id] ?: 0})" }) { coordinator.setFilter(f.id, it) }
                                Text((counts[sel] ?: 0).toString(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(blocks.label("shown").replaceFirst("%s", entries.size.toString()).replaceFirst("%s", allEntries.size.toString()), Modifier.padding(horizontal = DriveMetrics.pad).testTag("git_shown_count"), style = MaterialTheme.typography.labelSmall)
                    }
                }
                slots["view"] = {
                    GitViewBox(
                        blocks, groupBy, { groupBy = it; saveView { putString("view_group_by", it) } }, sortColumn, sortAscending, { c, up -> coordinator.setSort(c, up) },
                        density, { density = it; saveView { putString("view_density", it) } },
                        hiddenColumns, { c -> hiddenColumns = if (c in hiddenColumns) hiddenColumns - c else hiddenColumns + c; saveView { putStringSet("view_hidden", hiddenColumns.map { it.name }.toSet()) } },
                        onExpandAll = { collapsed = emptySet() }, onCollapseAll = { collapsed = groupCounts.keys },
                    )
                }
                Column(Modifier.heightIn(max = boxHeight).verticalScroll(rememberScrollState()).testTag("git_boxes")) {
                    blocks.boxes.forEach { box ->
                        val note = when (box.id) {
                            "source" -> blocks.label("source_note")
                            "status" -> if (checkProgress.lastCheckMs > 0) blocks.label("checked") + " " + RepoStatus.ageWord(System.currentTimeMillis() - checkProgress.lastCheckMs) + " ⟳" else "⟳"
                            "filters" -> "${RepoFilters.active(pageFilters, filterSel)} on · ${page.topBar.label("clear_all")}"
                            "commands" -> blocks.label("run_on") + ": " + (blocks.runOn.firstOrNull { it.id == bulkScope }?.label ?: bulkSheetDecl.scopes.firstOrNull { it.id == bulkScope }?.label.orEmpty()) + " ${bulkScoped.size}"
                            else -> blocks.label("view_note")
                        }
                        val onNote: (() -> Unit)? = when (box.id) {
                            "status" -> ({ refreshListings() })
                            "filters" -> ({ coordinator.clearFilters(); query = "" })
                            else -> null
                        }
                        GitBox(box, boxOpen[box.id] == true, note, { boxOpen = boxOpen + (box.id to (boxOpen[box.id] != true)) }, onNote) { slots[box.id]?.invoke() }
                    }
                }
                GitJobLine(jobLine, page.topBar::label, onCancel = { jobLine?.let { coordinator.jobs.cancel(it.id) } }, onDismiss = { jobLine?.let { coordinator.jobs.dismiss(it.id) } },
                    onOpen = { if (depthRun != null) showDepthReport = true else { logsTab = "app"; showActivity = true } })
                fullProgress?.let { p -> Text(stringResource(R.string.repo_full_progress, p.done, p.total), Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.sectionInset).testTag(DriveTags.SYNC_GIT_FULL_PROGRESS), style = MaterialTheme.typography.labelSmall) }
                // #642 what the last clone handoff did, right under the bar that can trigger it: no press of Clone is silent.
                if (handoff.isNotBlank()) Text(
                    handoff,
                    Modifier.fillMaxWidth().testTag(DriveTags.SYNC_GIT_HANDOFF).padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.gap),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // #1679 the cache's age is visible: "List as of <time>" (or never read yet); a refresh in flight says so.
                val listAt = GitListingCache.newest(if (view == GitView.CLOUD) listOf(listingSlots[GitListingCache.SLOT_CLOUD_PUBLIC]) else listOf(listingSlots[GitListingCache.SLOT_OWN], listingSlots[GitListingCache.SLOT_FLEET]))
                val listLoading = if (view == GitView.CLOUD) cloudPublic.loading else listing.loading || cloudListing.loading
                Text(
                    (if (listAt > 0) stringResource(R.string.git_list_as_of, fmt.format(Date(listAt))) else stringResource(R.string.git_list_never)) + (if (listLoading) " · " + stringResource(R.string.git_list_refreshing) else "") + (if (listNote.isNotBlank() && !listLoading) " · " + stringResource(R.string.git_list_failed, listNote) else ""),
                    Modifier.fillMaxWidth().testTag(DriveTags.SYNC_GIT_LIST_AS_OF).padding(horizontal = DriveMetrics.sectionInset),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // #2521 the header box picks every shown row (Selected Ones).
                    val shown = sortedEntries.map { it.name }.toSet()
                    androidx.compose.material3.Checkbox(shown.isNotEmpty() && bulkPicked.containsAll(shown), { bulkPicked = if (it) bulkPicked + shown else bulkPicked - shown }, Modifier.size(DriveMetrics.tap).testTag("git_pick_all"))
                    CompositionLocalProvider(LocalGitHiddenColumns provides hiddenColumns) {
                        RepoTableHeader(sortColumn, sortAscending, tableScroll) { c ->
                            val next = RepoTable.tap(c, sortColumn, sortAscending)
                            coordinator.setSort(next.first, next.second)
                            expanded = ""
                        }
                    }
                }
            }
        }
        items(sortedEntries, key = { it.key }) { e ->
            val cloned = e.cloned
            val group = groupOf(e)
            if (group.isNotEmpty() && e.key in groupFirst) Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).clickable { collapsed = if (group in collapsed) collapsed - group else collapsed + group }.padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.gap).testTag("git_group_header_$group"),
            ) {
                Text(group, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text("${groupCounts[group]} " + if (group in collapsed) "▸" else "▾", style = MaterialTheme.typography.labelMedium)
            }
            if (group in collapsed) return@items
            CompositionLocalProvider(LocalGitHiddenColumns provides hiddenColumns) {
            if (density != blocks.densities.firstOrNull()?.id) Spacer(Modifier.height(DriveMetrics.pad))
            GitRepoRow(
                name = e.label, repoName = e.name, cells = e.row, scroll = tableScroll, fork = e.fork, copies = inventoryState?.cloneOf(e.name)?.copies ?: 1, copiesLabel = page.inventory.label("copies_badge"),
                repo = cloned, glance = cloned?.let { GitSyncCoordinator.glanceFor(it, glances) }, running = cloned?.let { running[it.id] },
                icons = RepoStatus.icons(cloned != null, cloned?.let { GitSyncCoordinator.glanceFor(it, glances) }, cloned?.let { running.containsKey(it.id) } == true, events, cloned?.id.orEmpty()),
                cloning = e.name in cloning, expanded = expanded == e.key,
                // A second tap on the same repo closes its menu; a tap on another repo moves it.
                onToggle = { expanded = RepoTable.toggle(expanded, e.key) },
                onOpenStatus = { statusFor = e.key },
                // #1934 multi-select for the bulk sheet's Selected Ones: a long press picks / unpicks the row
                picked = e.name in bulkPicked, onPick = { bulkPicked = if (e.name in bulkPicked) bulkPicked - e.name else bulkPicked + e.name },
            )
            }
            Hairline()
        }
    }

    GitPageFrame(
        state = listState,
        refreshing = refreshingRemote,
        onRefresh = { coordinator.refresh(force = true); refreshListings(registry = false); coordinator.refreshRemoteStats(refreshTargets(), login.token); coordinator.scanUnlisted(); coordinator.refreshLastCommits() },
        modifier = modifier,
    ) {
        // #642 WHAT THE HANDOFF DID, at the top of the page, above every row that could have
        // triggered it. Shown for every outcome including success (which names the folder the
        // clone lands in, the one Files already lists) so no press of Clone is ever silent.
        if (setup && handoff.isNotBlank()) item {
            Text(
                handoff,
                Modifier.fillMaxWidth()
                    .testTag(DriveTags.SYNC_GIT_HANDOFF)
                    .padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.gap),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (setup && seedTally.isNotBlank() && !seedTally.endsWith("complete")) item {
            Text(
                seedTally,
                Modifier.fillMaxWidth()
                    .testTag(DriveTags.SYNC_GIT_SEED)
                    .padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.gap),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (seedTally.contains("STOPPED") || seedTally.contains("not cloned")) TextButton(onClick = { StoreSeedWorker.cloneMissing(ctx.applicationContext) }, modifier = Modifier.padding(horizontal = DriveMetrics.sectionInset)) {
                Text(stringResource(R.string.git_seed_retry))
            }
        }
        if (setup) item {
            Row(Modifier.fillMaxWidth().testTag(DriveTags.SYNC_HERO).padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.pad), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Commit, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(DriveMetrics.pad))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sync_store) + " · " + root, style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(R.string.sync_repos_count, repos.size) + " · " +
                            stringResource(R.string.sync_schedule, BuildConfig.GIT_SYNC_INTERVAL_MINUTES, stringResource(if (BuildConfig.GIT_SYNC_REQUIRE_UNMETERED) R.string.sync_network_unmetered else R.string.sync_network_any)) + " · " +
                            (nextRunMinutes?.let { stringResource(R.string.sync_next_run, it) } ?: stringResource(R.string.sync_next_run_unknown)),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                    )
                }
                Pill(stringResource(R.string.sync_add_repo), { actions.openEngine(EngineActivity.ENGINE_GIT, root) }, filled = true)
            }
        }
        // #1419 Configs ▸ Git ▸ Auto Commit: the rule, a sample, the message writer.
        if (setup) item(key = "auto_commit") { AutoCommitSection() }
        // #850 THE PAGE'S PULL ACTIONS: force pull every clone (asks first — it is the
        // declared destructive verb), and the persisted Auto pull on open (Wi-Fi only).
        if (setup) item {
            Column(Modifier.fillMaxWidth().testTag(DriveTags.SYNC_GIT_PULL_ALL).padding(horizontal = DriveMetrics.sectionInset)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill(stringResource(R.string.git_force_pull_all), { confirmPullAll = true }, icon = Icons.Filled.Sync, enabled = bulk?.finished != false && repos.isNotEmpty())
                    Spacer(Modifier.width(DriveMetrics.pad))
                    Pill(stringResource(R.string.git_pull_all), { coordinator.pullAll(force = false) }, enabled = bulk?.finished != false && repos.isNotEmpty())
                    Spacer(Modifier.weight(1f))
                    Text(stringResource(R.string.git_auto_pull_on_open), style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.width(DriveMetrics.gap))
                    Switch(checked = autoPull, onCheckedChange = { coordinator.setAutoPullOnOpen(it) }, modifier = Modifier.testTag(DriveTags.SYNC_GIT_AUTO_PULL))
                }
                if (page.autoPull.requireUnmetered) Text(stringResource(R.string.git_auto_pull_wifi_only), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (autoPullNote) {
                    GitSyncCoordinator.AUTO_PULL_METERED -> Text(stringResource(R.string.git_auto_pull_skipped_metered), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    GitSyncCoordinator.AUTO_PULL_BUSY -> Text(stringResource(R.string.git_auto_pull_skipped_busy), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                bulk?.let { b ->
                    if (!b.finished) {
                        val total = if (b.total == Int.MAX_VALUE) 0 else b.total
                        Text(stringResource(R.string.git_pull_all_progress, b.done, total), style = MaterialTheme.typography.labelSmall)
                        LinearProgressIndicator(progress = { if (total == 0) 0f else b.done.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                    } else {
                        Text(stringResource(R.string.git_pull_all_done, b.total - b.failed, b.failed), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    }
                    b.results.toSortedMap().forEach { (name, r) ->
                        Text(
                            "$name: " + r.summary,
                            style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (r.ok) MaterialTheme.colorScheme.onSurfaceVariant else colorResource(R.color.status_light_off),
                        )
                    }
                }
            }
        }

        // #1149 Cloud's one-line state: the live list's count, or why the declared set stands in.
        if (view == GitView.CLOUD) item {
            Text(
                when {
                    cloudPublic.loading || !cloudPublic.loaded -> stringResource(R.string.git_cloud_loading)
                    cloudPublic.error.isNotBlank() -> stringResource(R.string.git_cloud_failed, cloudPublic.error)
                    else -> stringResource(R.string.git_cloud_count, Declarations.cloudList.owner, Declarations.cloudList.namePrefix, cloudPublic.repos.size)
                },
                Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.sectionInset, vertical = DriveMetrics.gap),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // THE TWO DECLARED SECTIONS, in declared order. The dispatch on a section id is the
        // ONE place Kotlin names them; test-drive-git-page.sh diffs it both ways.
        // #1149 Me draws the personal section, Cloud the public one.
        page.sections.filter { (it.id == Declarations.GIT_SECTION_PUBLIC) == (view == GitView.CLOUD) }.forEach { section ->
            when (section.id) {
                "public" -> {
                    item {
                        SectionHeader(section.label, count = publicRows.size)
                    }
                    tableBlock()
                }
                "personal" -> {
                    // #684 TWO PARALLEL, ALWAYS-VISIBLE WAY-CARDS — GitHub and Cloud git — in
                    // declared order (ui.sync.git.ways). Each states its OWN status, hosts its OWN
                    // sign-in and lists its OWN repositories below it; neither gates or hides the
                    // other, and both can be signed in and listing at once. A way whose declared
                    // rung is missing renders one line saying so, never a placeholder card (#648).
                    if (setup) item { SectionHeader(section.label) }
                    if (setup) page.ways.forEach { way ->
                        val rungKind = DriveGitChain.rung(way.rung)?.kind
                        val isCloud = rungKind == DriveGitChain.RUNG_FLEET
                        val wayListing = if (isCloud) cloudListing else listing
                        item {
                            GitWayCard(
                                way = way, isCloud = isCloud, page = page,
                                login = login, listing = wayListing, chain = chain,
                                ghAuth = ghAuth,
                                signingIn = if (isCloud) signingInWay == way.id else ghAuth.running,
                                rungDeclared = rungKind != null,
                                onSignIn = { startWay(way) },
                                onRetry = {
                                    if (isCloud) { if (FleetSession.present) fetchFleetListing(way.rung) }
                                    else if (ghAuth.signedIn) fetchGhListing()
                                    else if (login.token.isNotBlank()) fetchListing(login.token)
                                },
                                onStartChain = { startChain() },
                                onSshKeyPath = { login = login.copy(sshKeyPath = it) },
                                onUseSsh = { login = login.copy(ssh = it) },
                            )
                        }
                    }
                    // #1149 THE OTHER HOSTS (GitLab, Bitbucket, Codeberg/Gitea, Azure DevOps): a token card each, and once
                    // signed in the account's repositories in the same sortable table, Clone when no local folder matches.
                    if (setup) Declarations.gitHosts.forEach { host ->
                        val hs = hostsState.hosts[host.id] ?: GitHostsState.Host()
                        item(key = "host-card-" + host.id) {
                            GitHostCard(
                                decl = host, state = hs,
                                onTakeToken = { u -> hostsState.takeFromCloudAccount(host, u) },
                                onOpenCredentials = { hostsState.openCloudAccount() },
                                said = hostsState.said,
                                onSignOut = { hostsState.signOut(host) },
                                onRefresh = { hostsState.refresh(host) },
                                onOpenTokenPage = { actions.openUrl(host.tokenUrl) },
                            )
                        }
                    }
                    // #1149 ONE TABLE for every listing above: the sticky header, the bulk bar, the rows.
                    if (!setup) tableBlock()
                    // #1392 the parentless and unlisted folder panels are back in the main view, below the table (More > Advanced only scrolls here).
                    if (!setup && prefs != null && "inventory" !in excluded) item(key = "parentless") { ParentlessPanel(prefs, coordinator, glances, lastCommits, depthRun, onOpenReport = { showDepthReport = true }) { coordinator.refresh(force = true) } }
                    if (!setup && "unlisted" !in excluded) item(key = "unlisted") { UnlistedPanel(page.unlisted.label, unlistedFolders, glances, lastCommits, depthRun, coordinator, onOpenReport = { showDepthReport = true }) }
                    // #1315 THE ONE INVENTORY's other sections: duplicate clones, bare mirrors, leftover folders (drawn only when they have rows).
                    if (!setup && "inventory" !in excluded) item(key = "inventory") { InventorySections(inventoryState, page.inventory, glances, lastCommits, depthRun, coordinator, onOpenReport = { showDepthReport = true }) }
                }
                else -> item { EmptyState(IconCatalog.vectorOrDefault(Declarations.iconDefault), stringResource(R.string.chrome_unknown_tab), "") }
            }
        }

        if (view == GitView.ME && !setup && repos.isEmpty()) item { EmptyState(Icons.Filled.Commit, stringResource(R.string.sync_empty_title), stringResource(R.string.sync_empty_hint)) }
        // #1679 no built-in default list: an empty cache is an empty table with ONE Refresh button (the listing re-read, no git).
        if (!setup && allEntries.isEmpty()) item(key = "empty-refresh") {
            TextButton(onClick = { refreshListings() }, modifier = Modifier.padding(horizontal = DriveMetrics.sectionInset).testTag(DriveTags.SYNC_GIT_EMPTY_REFRESH)) {
                Text(stringResource(R.string.git_list_refresh))
            }
        }

    }

    // #1238 the full-screen status window of the tapped row: what the app already knows, no mock data; Clone repo is its last section.
    // #1679 ONE ROW, ONE SHEET in every state: a listing that arrives (or is refreshed) re-keys a clone's row ("other-<id>" →
    // the listing's key); the open sheet / status window follows the SAME clone instead of closing or switching to another layout.
    val rowKeys = allEntries.map { it.key to it.cloned?.id }
    var rowKeysBefore by remember { mutableStateOf(rowKeys) }
    LaunchedEffect(rowKeys) {
        GitSheetKeys.follow(expanded, rowKeysBefore, rowKeys)?.let { expanded = it }
        GitSheetKeys.follow(statusFor, rowKeysBefore, rowKeys)?.let { statusFor = it }
        rowKeysBefore = rowKeys
    }
    entries.firstOrNull { it.key == statusFor }?.let { e ->
        RepoStatusWindow(
            name = e.name, owner = e.owner, row = e.row, repo = e.cloned, glance = e.cloned?.let { GitSyncCoordinator.glanceFor(it, glances) },
            icons = RepoStatus.icons(e.cloned != null, e.cloned?.let { GitSyncCoordinator.glanceFor(it, glances) }, e.cloned?.let { running.containsKey(it.id) } == true, events, e.cloned?.id.orEmpty()),
            cloneUrl = e.cloneUrl.ifBlank { page.cloneUrl(e.name, Declarations.REMOTE_HTTPS) }, remote = remoteStats[RepoRemoteStats.keyOf(e.owner, e.name)],
            cloning = e.name in cloning, fmt = fmt, onClone = e.onClone, depthOutcome = depthRun?.outcomeOf(e.name), onCheckWorktree = { e.cloned?.let { coordinator.checkWorktree(it) } }, onClose = { statusFor = "" },
        )
    }
    // #1315 THE DETAIL IS A SHEET: a tap on a row opens its actions over the table (the list never changes height); a second tap or a swipe closes it.
    sortedEntries.firstOrNull { it.key == expanded }?.let { e ->
        ModalBottomSheet(onDismissRequest = { expanded = "" }, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), modifier = Modifier.testTag(DriveTags.SYNC_GIT_DETAIL_SHEET)) {
            val sheetScroll = rememberScrollState()
            val sheetScope = rememberCoroutineScope()
            val toTop: () -> Unit = { sheetScope.launch { sheetScroll.animateScrollTo(0) } }
            val gLang = java.util.Locale.getDefault().language
            val gSheet = remember(gLang) { GitSheet.parse(Declarations.controlSheet, gLang) }
            val sheetState = rememberGitSheetState(gSheet, e.key)
            val eGlance = e.cloned?.let { GitSyncCoordinator.glanceFor(it, glances) }
            // #1934 STICKY TABS: the header and the tab row are pinned above the scrolling body (the open tab's groups and the panels).
            Column(Modifier.fillMaxWidth().semantics { testTagsAsResourceId = true }.padding(bottom = DriveMetrics.padWide)) {
            ControlSheetBody(
                page = page, repo = e.cloned, name = e.name, owner = e.owner, row = e.row, isPrivate = e.isPrivate, glance = eGlance,
                icons = RepoStatus.icons(e.cloned != null, eGlance, e.cloned?.let { running.containsKey(it.id) } == true, events, e.cloned?.id.orEmpty()),
                remote = remoteStats[RepoRemoteStats.keyOf(e.owner, e.name)], fmt = fmt, cloneUrl = e.cloneUrl.ifBlank { page.cloneUrl(e.name, Declarations.REMOTE_HTTPS) },
                cloning = e.name in cloning, coordinator = coordinator, busy = e.cloned?.let { running[it.id] } != null, output = null, active = emptySet(), readOnly = false,
                legacy = {}, onClone = e.onClone, onClose = { expanded = "" }, onTabSelected = toTop, part = GitSheetPart.TOP, sheetState = sheetState,
            )
            Column(Modifier.weight(1f, fill = false).verticalScroll(sheetScroll).testTag("git_sheet_scroll")) {
            // #1679 the sheet's Refresh row: the toolbar's Refresh items (Fetch status, Fetch, Check full) on THIS repository, in every state.
            // #1934 the sheet's header carries Refresh, Fetch status, Check lite and Check full (GitSheetRefreshRow is superseded by the control sheet).
            if (e.cloned == null) {
                GitRepoNotClonedBox(
                    page = page, repoName = e.name, owner = e.owner, row = e.row, isPrivate = e.isPrivate,
                    remote = remoteStats[RepoRemoteStats.keyOf(e.owner, e.name)], cloneUrl = e.cloneUrl,
                    cloning = e.name in cloning, coordinator = coordinator, actions = actions,
                    onClone = e.onClone, onClose = { expanded = "" },
                    icons = RepoStatus.icons(false, null, false, events, ""), glance = null, fmt = fmt, onTabSelected = toTop, sheetState = sheetState,
                )
            }
            if (e.cloned != null) {
                GitRepoOpsBox(
                    repo = e.cloned, page = page, details = details[e.cloned.id], result = opResults[e.cloned.id],
                    running = running[e.cloned.id], glance = GitSyncCoordinator.glanceFor(e.cloned, glances), fmt = fmt,
                    coordinator = coordinator, actions = actions,
                    repoName = e.name, owner = e.owner, remote = remoteStats[RepoRemoteStats.keyOf(e.owner, e.name)],
                    initialPanel = if (panelRepo == e.cloned.id) panel else "", onPanel = { id -> panelRepo = e.cloned.id; panel = id },
                    cloneSsh = cloneSsh, onSettings = { settingsFor = e.cloned.id }, onClose = { expanded = "" },
                    row = e.row, isPrivate = e.isPrivate, nextRunMinutes = nextRunMinutes,
                    icons = RepoStatus.icons(true, GitSyncCoordinator.glanceFor(e.cloned, glances), running.containsKey(e.cloned.id), events, e.cloned.id), onTabSelected = toTop, sheetState = sheetState,
                    repoint = { from, to -> prefs?.let { p -> LocalRepoRefs.repoint(ctx.applicationContext, p, from, to).let { r -> ctx.getString(R.string.parentless_refs, r.repos, r.jobs, r.bookmarks) } }.orEmpty() },
                )
            }
            }
            }
        }
    }
    repos.firstOrNull { settingsFor.isNotEmpty() && it.id == settingsFor }?.let { repo -> RepoSettingsSheet(repo, coordinator, onDismiss = { settingsFor = "" }) }
    if (autoClonedAsk) AutoClonedCleanupDialog(repos, coordinator, onDone = { autoClonedAsk = false })
    // #1258 ACTIVITY LOGS: the one sync / operation history, opened from the top button, full screen.
    // #1356 LOGS (Repos | App): App is the Activity Logs view that used to open from More.
    if (showActivity) GitLogsWindow(page.topBar.logs, logsTab, coordinator, events, fmt, onClose = { showActivity = false })
    if (showDepthReport) depthRun?.let { r -> DepthReportWindow(r, onCancel = { coordinator.cancelDepthRun() }, onClose = { showDepthReport = false }) }
    topConfirm?.let { item -> GitTopConfirm(item, page.topBar, scopeTargets.size, onConfirm = { runTopItem(item); topConfirm = null }, onDismiss = { topConfirm = null }, cancelLabel = stringResource(R.string.chrome_cancel)) }
    if (showFilters) GitFilterSheet(page.topBar, pageFilters, filterSel, ::countsOf, onPick = { f, o -> coordinator.setFilter(f.id, RepoFilters.toggle(f, filterSel, o)) }, onClear = { coordinator.clearFilters(); query = "" }, onDismiss = { showFilters = false })
    if (view == GitView.ME && !setup) clonePrefill?.let { n ->
        AlertDialog(
            onDismissRequest = onClonePrefillHandled,
            title = { Text(stringResource(R.string.git_clone_request_title, n)) },
            text = { Text(stringResource(R.string.git_clone_request_body, n, cloneTarget?.label.orEmpty())) },
            confirmButton = { TextButton(onClick = { clone(n); onClonePrefillHandled() }, modifier = Modifier.testTag(DriveTags.SYNC_GIT_STORAGE + "_clone_request")) { Text(stringResource(R.string.git_clone_request_confirm)) } },
            dismissButton = { TextButton(onClick = onClonePrefillHandled) { Text(stringResource(R.string.chrome_cancel)) } },
        )
    }
    createFolder?.let { f ->
        AlertDialog(
            onDismissRequest = { createFolder = null },
            title = { Text(stringResource(R.string.git_storage_create_title)) },
            text = { Text(stringResource(R.string.git_storage_create_body, f.absolutePath)) },
            confirmButton = { TextButton(onClick = {
                val made = runCatching { f.mkdirs() || f.isDirectory }.getOrDefault(false)
                handoff = if (made) ctx.getString(R.string.git_storage_created, f.absolutePath) else ctx.getString(R.string.git_storage_create_failed, f.absolutePath)
                createFolder = null; folderTick++; onStorageChanged()
            }, modifier = Modifier.testTag(DriveTags.SYNC_GIT_STORAGE + "_create")) { Text(stringResource(R.string.git_storage_create)) } },
            dismissButton = { TextButton(onClick = { createFolder = null }) { Text(stringResource(R.string.repo_status_window_close)) } },
        )
    }
    if (showConflicts) GitConflictsDialog(
        repos.mapNotNull { r -> GitSyncCoordinator.glanceFor(r, glances)?.conflicts?.takeIf { it > 0 }?.let { r to it } },
        onOpen = { r -> showConflicts = false; actions.openEngine(EngineActivity.ENGINE_GIT, r.path) },
        onDismiss = { showConflicts = false },
    )
    if (showLegend) GitLegendDialog(page.topBar, page.status.icons, { showLegend = false }, stringResource(R.string.repo_status_window_close))
    depthConfirm?.let { a ->
        AlertDialog(
            onDismissRequest = { depthConfirm = null },
            title = { Text(a.label) },
            text = { Text(Declarations.sync.git.cloneMode(a.mode)?.let { m -> stringResource(R.string.repo_clone_mode_confirm, m.label, "git " + m.args("<url>", "<dest>", "<default>".takeIf { m.singleBranch })) } ?: stringResource(R.string.repo_depth_confirm_keep, a.depth)) },
            confirmButton = { TextButton(onClick = { runDepthAll(a); depthConfirm = null }) { Text(a.label) } },
            dismissButton = { TextButton(onClick = { depthConfirm = null }) { Text(stringResource(R.string.chrome_cancel)) } },
        )
    }
    if (confirmPullAll) {
        AlertDialog(
            onDismissRequest = { confirmPullAll = false },
            title = { Text(stringResource(R.string.git_force_pull_all)) },
            text = { Text(stringResource(R.string.git_confirm_force_pull_all, repos.size)) },
            confirmButton = { TextButton(onClick = { coordinator.pullAll(force = true); confirmPullAll = false }) { Text(stringResource(R.string.git_force_pull_all)) } },
            dismissButton = { TextButton(onClick = { confirmPullAll = false }) { Text(stringResource(R.string.chrome_cancel)) } },
        )
    }
}

/**
 * #689 what gh ITSELF says about this phone: whether it has been asked yet, who it is signed in
 * as, the one-time code its own `auth login` waits on (and the page to enter it at), and the ONE
 * loud line when the gh leg failed. No credential lives here — gh keeps its own.
 */
private data class GhAuth(
    val checked: Boolean = false,
    val signedIn: Boolean = false,
    val login: String = "",
    val running: Boolean = false,
    val code: String = "",
    val url: String = "",
    val error: String = "",
)

/**
 * What the personal section is authenticated as, for the process only: never stored here, never
 * logged. #629 [fromVault] says the token came from the VAULT-DELIVERED config import (through
 * [DriveAuthApply.vaultGitToken], out of libs:git-sync's own keystore store) rather than from a
 * browser device grant — which is the difference between the supported path and the fallback.
 */
private data class GitLogin(
    val identity: String = "",
    val token: String = "",
    val ssh: Boolean = false,
    val sshKeyPath: String = "",
    val fromVault: Boolean = false,
) {
    val signedIn: Boolean get() = token.isNotBlank() || (ssh && sshKeyPath.isNotBlank())
}

/**
 * #646 THE DECLARED CREDENTIAL CHAIN, as the page sees it. [order] is built from the
 * declaration so the page states the ranking it will actually follow; [narrative] is the
 * chain's account of what happened, every skipped rung included.
 *
 * NO TOKEN LIVES HERE, AND #653 NO CODE EITHER. This state used to carry a `code` and a
 * `prompt` — the device grant's short user code and the URL to type it at. Both fields are
 * deleted with the flow that filled them: there is nothing for the owner to read off this
 * screen and retype anywhere. What is left describes the chain, never a secret.
 */
private data class GitChainState(
    val running: Boolean = false,
    val order: String = "",
    val narrative: String = "",
    val answeredBy: String = "",
    /** #653 a fleet browser login has landed in THIS process (memory only, never stored). */
    val signedIn: Boolean = false,
)

/**
 * The authenticated listing, or why there is none. #669 [rungId] is the declared id of
 * the FLEET rung that served it — blank when the listing came from GitHub with the vault
 * token. It is what routes a row's clone back to the leg that listed it: a fleet-listed
 * repository clones in-process with the fleet session on the rung's declared clone URL,
 * because the terminal's git cannot present an Authelia session cookie.
 */
private data class GitListing(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val repos: List<GitHubRepos.Repo> = emptyList(),
    val complete: Boolean = true,
    val error: String = "",
    val rungId: String = "",
    /** #689 gh listed it, so a row clones on the credential gh holds (cloneViaGh). */
    val viaGh: Boolean = false,
)

/**
 * #684 ONE OF THE TWO PARALLEL WAY-CARDS. GitHub and Cloud git each render this: a prominent
 * DriveCard with a big "Sign in with <way>" button, a status light and a one-line state, its own
 * repository listing state below, and the chain narrative moved BEHIND a details disclosure. The
 * card dispatches on [isCloud] (the way's rung kind), never on a name typed here.
 *
 * #1693 NO SIGN-IN STARTS HERE: the big "Sign in with <way>" button is a LINK that opens Cloud Account at that
 * provider's page (the only app that signs in); the card shows the state this app can read (gh's own status
 * through the engine, the vault credential). No libs:auth sign-in surface, device grant or browser mission lives on this page.
 */
@Composable
private fun GitWayCard(
    way: Declarations.GitWayDecl,
    isCloud: Boolean,
    page: Declarations.GitPageDecl,
    login: GitLogin,
    listing: GitListing,
    chain: GitChainState,
    ghAuth: GhAuth,
    signingIn: Boolean,
    rungDeclared: Boolean,
    onSignIn: () -> Unit,
    onRetry: () -> Unit,
    onStartChain: () -> Unit,
    onSshKeyPath: (String) -> Unit,
    onUseSsh: (Boolean) -> Unit,
) {
    var detailsOpen by remember { mutableStateOf(false) }
    // #689 the GitHub card is signed in when gh itself is, or when the #629 vault credential is here.
    val signedIn = if (isCloud) chain.signedIn else ghAuth.signedIn || login.token.isNotBlank()
    val identity = if (isCloud) stringResource(R.string.git_way_cloud_identity) else ghAuth.login.ifBlank { login.identity.ifBlank { page.owner } }
    // Only an undeclared rung disables the button: the GitHub way has no client of its own to lack.
    val disabled = !rungDeclared
    DriveCard(
        way.label,
        light = if (signedIn) StatusLight.State.ON else StatusLight.State.UNKNOWN,
        summary = when {
            signingIn -> stringResource(if (isCloud) R.string.git_way_signing_in else R.string.git_gh_waiting)
            // #689 gh's own sign-in speaks first on the GitHub card: it IS the GitHub leg.
            !isCloud && ghAuth.signedIn && listing.loaded -> stringResource(R.string.git_way_repos, identity, listing.repos.size)
            !isCloud && ghAuth.signedIn -> stringResource(R.string.git_way_signed_in, identity)
            // #629 the vault-delivered credential state, read at a glance (kept on the GitHub card).
            !isCloud && login.fromVault -> stringResource(R.string.git_login_from_vault, login.identity)
            signedIn && listing.loaded -> stringResource(R.string.git_way_repos, identity, listing.repos.size)
            signedIn -> stringResource(R.string.git_way_signed_in, identity)
            !isCloud && ghAuth.checked -> stringResource(R.string.git_gh_not_signed_in)
            else -> stringResource(R.string.git_way_signed_out)
        },
        tag = DriveTags.SYNC_GIT_WAY,
    ) {
        PillRow {
            Pill(
                stringResource(R.string.git_way_signin, way.label),
                onSignIn,
                filled = true,
                enabled = !signingIn && !disabled,
                modifier = Modifier.testTag(DriveTags.SYNC_GIT_WAY_SIGNIN),
            )
            Pill(stringResource(if (detailsOpen) R.string.git_way_details_hide else R.string.git_way_details), { detailsOpen = !detailsOpen })
        }
        // The ONE bold line that names the next step when the way cannot start.
        if (!rungDeclared) Text(
            stringResource(R.string.git_way_rung_undeclared, way.rung),
            Modifier.padding(top = DriveMetrics.gap).testTag(DriveTags.SYNC_GIT_WAY_STATE),
            style = MaterialTheme.typography.bodySmall, color = colorResource(R.color.status_light_off), fontWeight = FontWeight.SemiBold,
        )
        // #689 a failed gh leg says so, in gh's own words where it has them, with the next step.
        else if (!isCloud && ghAuth.error.isNotBlank()) Text(
            ghAuth.error,
            Modifier.padding(top = DriveMetrics.gap).testTag(DriveTags.SYNC_GIT_WAY_STATE),
            style = MaterialTheme.typography.bodySmall, color = colorResource(R.color.status_light_off), fontWeight = FontWeight.SemiBold,
        )

        if (detailsOpen) Column(Modifier.padding(top = DriveMetrics.gap).testTag(DriveTags.SYNC_GIT_WAY_DETAILS)) {
            if (isCloud) {
                // The declared credential chain, described BEHIND the disclosure (#684): the order,
                // the automatic "Get a credential" walk, and — when the browser is absent — the
                // declared in-app fallback sign-in, scoped to the fleet rung's session_provider.
                Text(stringResource(R.string.git_chain_order, chain.order), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PillRow {
                    Pill(stringResource(if (chain.running) R.string.git_chain_running else R.string.git_chain_start), onStartChain, filled = !chain.running)
                }
                if (chain.narrative.isNotBlank()) Text(
                    chain.narrative, Modifier.padding(top = DriveMetrics.gap), style = MaterialTheme.typography.bodySmall,
                    color = if (chain.answeredBy.isNotBlank()) MaterialTheme.colorScheme.onSurfaceVariant else colorResource(R.color.status_light_off),
                )
                if (chain.answeredBy.isNotBlank()) Text(
                    stringResource(R.string.git_chain_answered, chain.answeredBy),
                    Modifier.padding(top = DriveMetrics.gap), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                )
            } else {
                // #629 the GitHub card states which of its two credential states it is in.
                // gh signed in IS a git credential on this phone (the clone asks gh for it), so the
                // card never says "no credential" beside a signed-in gh.
                Text(
                    if (ghAuth.signedIn) stringResource(R.string.git_gh_credential_note, ghAuth.login)
                    else stringResource(if (login.fromVault) R.string.git_login_vault_note else R.string.git_login_vault_absent),
                    Modifier.testTag(DriveTags.SYNC_GIT_VAULT_NOTE),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val ssh = page.sshWay
                if (ssh != null) {
                    PillRow { Pill(ssh.label, { onUseSsh(!login.ssh) }, icon = IconCatalog.vectorOrDefault(ssh.icon), filled = login.ssh) }
                    if (login.ssh) {
                        OutlinedTextField(
                            login.sshKeyPath, onSshKeyPath,
                            label = { Text(stringResource(R.string.sync_auth_key_path)) },
                            singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = DriveMetrics.gapWide),
                        )
                        Text(stringResource(R.string.git_login_ssh_cannot_list), Modifier.padding(top = DriveMetrics.gap), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        when {
            listing.loading -> Text(stringResource(R.string.git_listing_loading), Modifier.padding(top = DriveMetrics.gapWide), style = MaterialTheme.typography.bodySmall)
            listing.error.isNotBlank() -> {
                Text(stringResource(R.string.git_listing_failed, AuthDeclaration.explain(listing.error)), Modifier.padding(top = DriveMetrics.gapWide), style = MaterialTheme.typography.bodySmall, color = colorResource(R.color.status_light_off))
                PillRow { Pill(stringResource(R.string.chrome_retry), onRetry) }
            }
            listing.loaded && !listing.complete && listing.viaGh -> Text(stringResource(R.string.git_gh_list_truncated, listing.repos.size), Modifier.padding(top = DriveMetrics.gapWide), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            listing.loaded && !listing.complete -> Text(stringResource(R.string.git_listing_truncated, page.api.maxPages), Modifier.padding(top = DriveMetrics.gapWide), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            listing.loaded && listing.repos.isEmpty() -> Text(stringResource(R.string.git_listing_empty), Modifier.padding(top = DriveMetrics.gapWide), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * ONE dense row, ONE line (#1452): the status lights, the name with its badges, the Status Message, then one cell per column and the
 * disclosure, all in [RepoTableLine] (the Cloud Store Apps list's row: nothing pinned, the whole line scrolls on the ONE scroll state the
 * header shares). What used to wrap under the name or sit under the lights is the Status Message cell ([RepoMessage]).
 */
@Composable
private fun GitRepoRow(
    name: String,
    repoName: String,
    cells: RepoTableRow,
    scroll: ScrollState,
    fork: Boolean,
    copies: Int = 1,
    copiesLabel: String = "",
    repo: ManagedRepo?,
    glance: GitSyncCoordinator.Glance?,
    running: GitSyncCoordinator.Running?,
    icons: RepoStatus.Icons,
    cloning: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenStatus: () -> Unit,
    picked: Boolean = false,
    onPick: (() -> Unit)? = null,
) {
    RepoTableLine(scroll, Modifier.testTag(DriveTags.SYNC_GIT_ROW).let { if (picked) it.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)) else it }, onClick = onToggle, onLongClick = onPick) {
        // #1238 the leftmost column is the status icon on its own: a tap opens the full-screen status window.
        // #1670 the FIVE lights (Cloned, Divergence, Dirty/Stashed, Detached HEAD, Unpushed) from the SAME row model the stat columns
        // print, before / during / after any sync: only the values change. The old LOCAL | SERVER | SYNC words ([icons]) are fields of
        // the status window's one metadata group now.
        if (onPick != null) androidx.compose.material3.Checkbox(picked, { onPick() }, Modifier.size(DriveMetrics.tap).testTag("git_pick_$repoName"))
        RepoLightsCell(cells, name, onOpenStatus, lightTag = DriveTags.STATUS_LIGHT)
        RepoNameCell(name) {
            if (fork) CapsuleBadge(stringResource(R.string.git_fork))
            // #1315 ONE CLONE PER REPOSITORY: a second folder holding it is a DUPLICATE (the Duplicate clones section offers Archive / Delete on the extra copies only).
            if (copies > 1) CapsuleBadge("$copies$copiesLabel")
        }
        RepoCells(cells)
        // The Store row's chevron (› / ⌄); #1238 the Clone repo button left the row: it is the last section of the status window.
        Box(Modifier.widthIn(min = DriveMetrics.tap), contentAlignment = Alignment.CenterEnd) {
            val chevron = stringResource(if (expanded) R.string.git_collapse else R.string.git_expand)
            if (cloning) KitStoreCaption(stringResource(R.string.git_cloning), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Text(if (expanded) "\u2304" else "\u203A", Modifier.semantics { contentDescription = chevron }, fontSize = KitStoreRow.title, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (running != null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.sectionInset))
}

/** The light of one row: the REAL status (RepoStatus.light), "?" only when nothing can be said, and then the row says why. */
private fun lightOf(repo: ManagedRepo?, glance: GitSyncCoordinator.Glance?): StatusLight.State = RepoStatus.light(RepoStatus.kindOf(repo != null, glance))

/** One human sentence for a probe failure (RepoStatus.errorKind picks the sentence, the raw reason rides along as detail). */
internal fun statusErrorString(ctx: Context, kind: RepoStatus.ErrorKind?, detail: String?): String {
    val d = detail.orEmpty()
    return when (kind) {
        RepoStatus.ErrorKind.TIMEOUT -> ctx.getString(R.string.repo_err_timeout, d)
        RepoStatus.ErrorKind.NOT_A_REPOSITORY -> ctx.getString(R.string.repo_err_not_repo, d)
        RepoStatus.ErrorKind.FILES_ACCESS -> ctx.getString(R.string.repo_err_files_access, EngineGrant.label(ctx), d)
        RepoStatus.ErrorKind.PERMISSION -> ctx.getString(R.string.repo_err_permission, d)
        RepoStatus.ErrorKind.AUTH -> ctx.getString(R.string.repo_err_auth, d)
        RepoStatus.ErrorKind.ENGINE -> ctx.getString(R.string.repo_err_engine, d)
        RepoStatus.ErrorKind.OTHER -> ctx.getString(R.string.repo_err_other, d)
        null -> ctx.getString(R.string.repo_status_none)
    }
}

@Composable
internal fun statusErrorText(kind: RepoStatus.ErrorKind?, detail: String?): String = statusErrorString(androidx.compose.ui.platform.LocalContext.current, kind, detail)

/** #1452 the Status Message words in the device language (the pure rules are [RepoMessage]). */
internal fun repoMessageWords(ctx: Context) = RepoMessage.Words(
    gone = ctx.getString(R.string.sync_glance_gone), unchecked = ctx.getString(R.string.sync_glance_unchecked),
    conflicts = { n -> ctx.getString(R.string.sync_conflicts, n) }, error = { e -> statusErrorString(ctx, RepoStatus.errorKind(e), e) },
)

/** #1408 the STATUS block's facts: Drive's status model (RepoStatus.Block, the error sentence, the age word) resolved for libs:git-ui's view. */
@Composable
internal fun statusFacts(b: RepoStatus.Block): GitStatusFacts = GitStatusFacts(
    b.cloned, b.branch, b.upstream, b.dirty, b.modified, b.untracked, b.conflicts,
    b.level, if (b.level != null && b.readAtMs != null) RepoStatus.ageWord(System.currentTimeMillis() - b.readAtMs) else null,
    b.ahead, b.behind, b.unpushed, b.lastFetchMs, if (b.error == null) null else statusErrorText(b.error, b.errorDetail),
    b.stashed, b.detached,
)

/** The STATUS block at the top of the open repository panel: the view is libs:git-ui's; Drive resolves its status model into the facts. */
@Composable
internal fun RepoStatusBlock(b: RepoStatus.Block, fmt: DateFormat) = GitStatusBlockView(statusFacts(b), fmt)

/**
 * THE per-repository operations box, the row's disclosure. Every DECLARED operation is a
 * pill in declared order; the dispatch on an operation id is the ONE place Kotlin names
 * them and test-drive-git-page.sh diffs it against ui.sync.git.ops in both directions.
 * The six transport/commit verbs go to the coordinator (GitEngine); the eight reads open a
 * panel below. A destructive operation opens a confirmation first, never runs on the tap.
 */
@Composable
private fun GitRepoOpsBox(
    repo: ManagedRepo,
    page: Declarations.GitPageDecl,
    details: GitSyncCoordinator.Details?,
    result: com.diegonmarcos.cloudlib.gitsync.GitOpResult?,
    running: GitSyncCoordinator.Running?,
    glance: GitSyncCoordinator.Glance?,
    fmt: DateFormat,
    coordinator: GitSyncCoordinator,
    actions: DriveActions,
    repoName: String,
    owner: String,
    remote: RepoRemoteStats.Stats?,
    cloneSsh: Boolean,
    onSettings: () -> Unit,
    onClose: () -> Unit,
    row: RepoTableRow,
    /** #1356 the sub-menu this sheet reopens on, and where a change of sub-menu is reported (the page keeps it across navigation). */
    initialPanel: String = "",
    onPanel: (String) -> Unit = {},
    isPrivate: Boolean?,
    /** #1289 minutes until the periodic worker next ticks (null = not known); Configs-AutoSync's next-run line. */
    nextRunMinutes: Long? = null,
    /** #1288/#1289 Others > Rename re-points the registry, jobs and bookmarks at the moved folder. */
    repoint: (File, File) -> String = { _, _ -> "" },
    /** #1934 the three status lights' kinds, for the control sheet's Overview. */
    icons: RepoStatus.Icons,
    onTabSelected: () -> Unit = {},
    sheetState: GitSheetState? = null,
) {
    val ctx = LocalContext.current
    // #1395 Open repo on web: the embedded browser (CloudWeb BROWSER), not an external app
    var webUrl by remember { mutableStateOf<String?>(null) }
    fun openWeb(u: String) { webUrl = u }
    webUrl?.let { u -> RepoWebViewer(u) { webUrl = null } }
    val off = colorResource(R.color.status_light_off)
    var panel by remember(repo.id) { mutableStateOf(initialPanel) }
    LaunchedEffect(repo.id, panel) { onPanel(panel) }
    // #1289 Workflow: the working tree read when a Workflow panel opens, the per-file choices, the confirms.
    var tree by remember(repo.id) { mutableStateOf<Result<com.diegonmarcos.cloudlib.gitsync.GitStatusSnapshot>?>(null) }
    var choices by remember(repo.id) { mutableStateOf<Map<String, RepoWorkflow.Choice>>(emptyMap()) }
    var solveAsk by remember(repo.id) { mutableStateOf<RepoWorkflow.Plan?>(null) }
    var folderAsk by remember(repo.id) { mutableStateOf<FolderConfirm?>(null) }
    var confirm by remember(repo.id) { mutableStateOf<String?>(null) }
    var runs by remember(repo.id) { mutableStateOf<List<String>?>(null) }
    var prs by remember(repo.id) { mutableStateOf<List<String>?>(null) }
    var unpushed by remember(repo.id) { mutableStateOf<Result<List<com.diegonmarcos.cloudlib.gitsync.GitCommitInfo>>?>(null) }
    var message by remember(repo.id) { mutableStateOf("") }
    var depthAsk by remember(repo.id) { mutableStateOf<Declarations.GitDepthActionDecl?>(null) }
    val readOnly = page.remoteMode(Declarations.REMOTE_READONLY)?.urlFor(page.owner, repoName) == repo.remoteUrl &&
        repo.authKind == GitSyncCoordinator.AUTH_NONE
    LaunchedEffect(repo.id) { coordinator.loadDetails(repo, page.historyMax) }
    // #1138 the CI/CD run feed is read when its panel opens (a network read the owner asked for), never on render.
    LaunchedEffect(repo.id, panel) {
        if (panel == RepoActions.RUNS && runs == null) runs = coordinator.runFeed(owner, repoName).getOrElse { listOf(ctx.getString(R.string.repo_runs_failed, it.message.orEmpty())) }
    }

    // The unpushed commits are read when their panel opens (and again when the ahead count moves), never on render.
    val aheadNow = glance?.takeIf { it.read && it.upstream != null }?.ahead
    LaunchedEffect(repo.id, panel, aheadNow) {
        if (panel == RepoActions.UNPUSHED) unpushed = if (aheadNow == null) Result.success(emptyList()) else coordinator.unpushedCommits(repo, aheadNow)
    }

    LaunchedEffect(repo.id, panel, running == null) {
        if (panel in WORKFLOW_PANELS && running == null) tree = coordinator.workTree(repo)
    }

    LaunchedEffect(repo.id, panel) {
        if (panel == RepoActions.PRS && prs == null) prs = coordinator.prFeed(owner, repoName).getOrElse { listOf(ctx.getString(R.string.repo_prs_failed, it.message.orEmpty())) }
    }

    // The DECLARED operations' dispatch: the ONE place Kotlin names them, diffed against ui.sync.git.ops by test-drive-git-page.sh.
    fun declared(op: Declarations.GitOpDecl) {
        when (op.id) {
            "fetch" -> coordinator.runOp(repo, op.id)
            "pull" -> coordinator.runOp(repo, op.id)
            "commit" -> panel = if (panel == op.id) "" else op.id
            "push" -> coordinator.runOp(repo, op.id)
            "force_push" -> confirm = op.id
            "force_pull" -> confirm = op.id
            "metadata" -> panel = if (panel == op.id) "" else op.id
            "web" -> openWeb(page.webUrl(repoName))
            "stats" -> panel = if (panel == op.id) "" else op.id
            "history" -> panel = if (panel == op.id) "" else op.id
            "remote" -> panel = if (panel == op.id) "" else op.id
            "hooks" -> panel = if (panel == op.id) "" else op.id
            "actions" -> panel = if (panel == op.id) "" else op.id
            "size" -> panel = if (panel == op.id) "" else op.id
            else -> panel = ""
        }
    }
    // Every chip of the grouped detail: Dangerous and Repo clean ask first (RepoActions.route), the rest run.
    fun act(id: String) {
        if (RepoActions.route(id) == RepoActions.Route.CONFIRM) { confirm = id; return }
        when (id) {
            RepoActions.SYNC_NO_WINNER, RepoActions.SYNC_REMOTE_WINS, RepoActions.SYNC_LOCAL_WINS,
            RepoActions.STASH, RepoActions.PULL_REBASE, RepoActions.STASH_POP, RepoActions.AUTO_COMMIT -> coordinator.runCompound(repo, id)
            // #1289 Goto > Folder: the clone's folder in Drive Files (Explorer ▸ Local).
            RepoActions.OPEN_FOLDER -> SheetEffects.openFolder(actions, repo.path)
            RepoActions.CHECKOUT_MAIN -> coordinator.checkoutMain(repo)
            RepoActions.BRANCHES, RepoActions.PRS, RepoActions.UNPUSHED -> panel = if (panel == id) "" else id
            RepoActions.SYNC_NOW -> coordinator.syncNow(repo)
            RepoActions.SETTINGS -> onSettings()
            RepoActions.META_BRANCH, RepoActions.META_SYNC, RepoActions.RUNS -> panel = if (panel == id) "" else id
            RepoActions.CLONE_OAUTH -> coordinator.setCloneViaSsh(false)
            RepoActions.CLONE_SSH -> coordinator.setCloneViaSsh(true)
            RepoActions.LIST_DIRTY, RepoActions.LIST_CONFLICTS, RepoActions.SOLVE_CONFLICTS -> { panel = if (panel == id) "" else id; choices = emptyMap() }
            else -> {
                // #1289 Clone: a declared scope-repo depth command, dispatched on its kind (the id stays in build.json).
                page.depthActions(Declarations.DEPTH_SCOPE_REPO).firstOrNull { it.id == id }?.let {
                    val target = GitSyncCoordinator.CloneTarget(repo.name, repo.remoteUrl, GitSyncCoordinator.AUTH_HTTPS, "", "")
                    when {
                        it.kind == Declarations.DEPTH_KEEP -> if (it.confirm) depthAsk = it else coordinator.keepDepth(it, repo)
                        it.kind == Declarations.DEPTH_CLONE_MODE -> coordinator.cloneMode(it, listOf(target))
                    }
                    return
                }
                // #1289 Others: the declared folder commands on this clone's folder (each asks first, Delete strictly when dirty).
                page.folderActions.firstOrNull { it.id == id }?.let { folderAsk = FolderConfirm(it, listOf(FolderActions.Target(repo.path, repo.remoteUrl, RegistryNames.live().currentName(repoName)))); return }
                page.op(id)?.let { declared(it) }
            }
        }
    }

    DriveCard(repo.name, light = lightOf(repo, glance), tag = DriveTags.SYNC_REPO_CARD) {
        val statusBlock = RepoStatus.block(true, glance)
        Text(
            if (repo.lastSyncEpochSeconds > 0) stringResource(R.string.sync_last, fmt.format(Date(repo.lastSyncEpochSeconds * 1000)), repo.lastSyncSummary) else stringResource(R.string.sync_never),
            Modifier.padding(top = DriveMetrics.tight), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        // #1408 the solver is offered as soon as a sync leaves conflicts, before a full status read counts them.
        val conflictCount = maxOf(glance?.conflicts ?: 0, SyncNoWinner.leftConflicts(repo.lastSyncSummary))
        if (conflictCount > 0) {
            Row(Modifier.padding(top = DriveMetrics.gap), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = off, modifier = Modifier.padding(horizontal = DriveMetrics.gap))
                Text(stringResource(R.string.sync_conflicts, conflictCount), color = off, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            PillRow { Pill(stringResource(R.string.sync_resolve_conflicts, conflictCount), { actions.openEngine(EngineActivity.ENGINE_GIT, repo.path) }, filled = true) }
        }
        if (running != null) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = DriveMetrics.gapWide))
            Row(horizontalArrangement = Arrangement.spacedBy(DriveMetrics.pad)) {
                GitSyncCoordinator.Step.values().forEach { step ->
                    val active = step == running.step
                    Text(stepLabel(step), style = MaterialTheme.typography.labelSmall, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (running.step == GitSyncCoordinator.Step.PUSHING) Text(stringResource(R.string.sync_step_uninterruptible), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // #1934 THE UNIFIED REPO CONTROL SHEET (Overview | Sync | Clone | Workflow | Manage), drawn from ui.git_control_sheet; every control of the
        // earlier grouped menu, status block and metadata tail lives in it (test-drive-git-control-sheet.sh P1). A tap goes to the page's own `act`.
        Box(Modifier.testTag(DriveTags.SYNC_GIT_OPS)) {
            ControlSheetBody(
                page = page, repo = repo, name = repoName, owner = owner, row = row, isPrivate = isPrivate, glance = glance, icons = icons, remote = remote, fmt = fmt,
                cloneUrl = repo.remoteUrl, cloning = false, coordinator = coordinator, busy = running != null, output = result?.summary, readOnly = readOnly,
                blocked = { op ->
                    val blocked = readOnly && (op.id == GitSyncCoordinator.OP_PUSH || op.id == GitSyncCoordinator.OP_FORCE_PUSH)
                    blocked
                },
                active = setOf(panel, if (cloneSsh) RepoActions.CLONE_SSH else RepoActions.CLONE_OAUTH), legacy = { act(it) }, onClone = {}, onClose = onClose, onTabSelected = onTabSelected, part = GitSheetPart.BODY, sheetState = sheetState,
            )
        }
        // #1282 the "bare present" line under the menu: a mirror under the declared bare root already holds this repository.
        if (readOnly) Text(stringResource(R.string.git_readonly_blocked), Modifier.padding(top = DriveMetrics.gap), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        result?.let { r ->
            Text(
                r.summary, Modifier.padding(top = DriveMetrics.gapWide), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                color = if (r.ok) MaterialTheme.colorScheme.onSurfaceVariant else off, maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
        }

        // THE PANELS — one open at a time, each a read the declaration named.
        val d = details
        when (panel) {
            "commit" -> {
                OutlinedTextField(message, { message = it }, label = { Text(stringResource(R.string.git_commit_message)) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = DriveMetrics.gapWide))
                PillRow { Pill(page.op("commit")?.label.orEmpty(), { coordinator.runOp(repo, "commit", message); panel = "" }, filled = true, enabled = running == null) }
            }
            "metadata" -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                MetaLine(stringResource(R.string.git_meta_path, repo.path))
                MetaLine(stringResource(R.string.git_meta_branch, glance?.branch ?: stringResource(R.string.sync_no_branch), glance?.upstream ?: stringResource(R.string.git_meta_no_upstream)))
                MetaLine(stringResource(R.string.git_meta_auth, repo.authKind, repo.remoteUrl.ifBlank { stringResource(R.string.git_meta_no_remote) }))
                MetaLine(stringResource(R.string.git_meta_author, repo.authorName.ifBlank { GitSyncCoordinator.DEFAULT_AUTHOR }, repo.authorEmail.ifBlank { GitSyncCoordinator.DEFAULT_EMAIL }))
                if (d != null && !d.loading) {
                    d.remotes.forEach { r -> MetaLine(stringResource(R.string.git_meta_remote, r.name, r.fetchUrl, r.pushUrl)) }
                    MetaLine(stringResource(R.string.git_meta_branches, d.branches.count { !it.isRemote }, d.branches.count { it.isRemote }))
                }
                d?.error?.let { why -> MetaLine(stringResource(R.string.sync_glance_unreadable, why)) }
            }
            "stats" -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                MetaLine(stringResource(R.string.git_stats_state, if (glance?.changed == 0) stringResource(R.string.sync_clean) else stringResource(R.string.sync_changed, glance?.changed ?: 0), glance?.ahead ?: 0, glance?.behind ?: 0, glance?.conflicts ?: 0))
                if (d != null && !d.loading) MetaLine(stringResource(R.string.git_stats_commits, d.commits.size, d.hooks.size, d.workflows.size))
            }
            "history" -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                if (d == null || d.loading) Text(stringResource(R.string.sync_glance_reading), style = MaterialTheme.typography.bodySmall)
                else if (d.commits.isEmpty()) Text(stringResource(R.string.git_history_empty), style = MaterialTheme.typography.bodySmall)
                else d.commits.forEach { c ->
                    MetaLine(stringResource(R.string.git_commit_line, c.shortSha, fmt.format(Date(c.time * 1000)), c.author, c.summary))
                }
            }
            "remote" -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                Text(stringResource(R.string.git_remote_switch), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.padding(top = DriveMetrics.gapWide).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(DriveMetrics.gapWide)) {
                    page.remoteModes.forEach { mode ->
                        val url = mode.urlFor(page.owner, repoName)
                        Pill(mode.label, { coordinator.setRemote(repo, mode, page.owner, repoName) }, icon = IconCatalog.vectorOrDefault(mode.icon), filled = repo.remoteUrl == url)
                    }
                }
                page.remoteModes.forEach { mode -> MetaLine(stringResource(R.string.git_remote_mode_line, mode.label, mode.urlFor(page.owner, repoName))) }
            }
            "hooks" -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                if (d == null || d.loading) Text(stringResource(R.string.sync_glance_reading), style = MaterialTheme.typography.bodySmall)
                else if (d.hooks.isEmpty()) Text(stringResource(R.string.git_hooks_none), style = MaterialTheme.typography.bodySmall)
                else d.hooks.forEach { h -> MetaLine(h) }
            }
            "actions" -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                if (d == null || d.loading) Text(stringResource(R.string.sync_glance_reading), style = MaterialTheme.typography.bodySmall)
                else if (d.workflows.isEmpty()) Text(stringResource(R.string.git_actions_none), style = MaterialTheme.typography.bodySmall)
                else d.workflows.forEach { w -> MetaLine(w) }
            }
            RepoActions.META_BRANCH -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                MetaLine(stringResource(R.string.repo_meta_default_branch, remote?.defaultBranch ?: stringResource(R.string.repo_unknown)))
                MetaLine(stringResource(R.string.git_meta_branch, glance?.branch ?: stringResource(R.string.sync_no_branch), glance?.upstream ?: stringResource(R.string.git_meta_no_upstream)))
            }
            RepoActions.META_SYNC -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                MetaLine(stringResource(R.string.repo_meta_last_sync, if (repo.lastSyncEpochSeconds > 0) fmt.format(Date(repo.lastSyncEpochSeconds * 1000)) + " " + repo.lastSyncSummary else stringResource(R.string.sync_never)))
            }
            RepoActions.RUNS -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                val feed = runs
                if (feed == null) Text(stringResource(R.string.sync_glance_reading), style = MaterialTheme.typography.bodySmall)
                else if (feed.isEmpty()) Text(stringResource(R.string.repo_runs_none), style = MaterialTheme.typography.bodySmall)
                else feed.forEach { MetaLine(it) }
            }
            RepoActions.BRANCHES -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                if (d == null || d.loading) Text(stringResource(R.string.sync_glance_reading), style = MaterialTheme.typography.bodySmall)
                else d.branches.forEach { b -> MetaLine((if (b.isCurrent) "* " else "  ") + b.name + " · " + b.sha.take(7)) }
            }
            RepoActions.UNPUSHED -> Column(Modifier.padding(top = DriveMetrics.gapWide).testTag(DriveTags.SYNC_GIT_UNPUSHED)) {
                val u = unpushed
                if (statusBlock.unpushed == null) Text(stringResource(R.string.repo_unpushed_no_upstream), style = MaterialTheme.typography.bodySmall)
                else if (u == null) Text(stringResource(R.string.sync_glance_reading), style = MaterialTheme.typography.bodySmall)
                else u.fold(
                    onSuccess = { list ->
                        if (list.isEmpty()) Text(stringResource(R.string.repo_unpushed_none), style = MaterialTheme.typography.bodySmall)
                        else list.forEach { c -> MetaLine(stringResource(R.string.repo_unpushed_line, c.shortSha, c.summary, fmt.format(Date(c.time * 1000)))) }
                    },
                    onFailure = { MetaLine(stringResource(R.string.repo_unpushed_failed, it.message ?: it.javaClass.simpleName)) },
                )
            }
            RepoActions.PRS -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                val feed = prs
                if (feed == null) Text(stringResource(R.string.sync_glance_reading), style = MaterialTheme.typography.bodySmall)
                else if (feed.isEmpty()) Text(stringResource(R.string.repo_prs_none), style = MaterialTheme.typography.bodySmall)
                else feed.forEach { MetaLine(it) }
                PillRow { Pill(stringResource(R.string.repo_prs_open_web), { openWeb(page.webUrl(repoName) + "/pulls") }) }
            }
            "size" -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                if (d == null || d.loading) Text(stringResource(R.string.sync_glance_reading), style = MaterialTheme.typography.bodySmall)
                else MetaLine(stringResource(R.string.git_size_line, GitRepoScan.humanBytes(d.size.bytes), d.size.files, d.size.folders, GitRepoScan.humanBytes(d.size.gitBytes)))
            }
            // #1289 Workflow: List Dirty / List Conflicts / Solve Conflicts, from the one status read.
            in WORKFLOW_PANELS -> GitWorkflowPanel(
                tree, when (panel) { RepoActions.LIST_DIRTY -> GitWorkflowMode.DIRTY; RepoActions.LIST_CONFLICTS -> GitWorkflowMode.CONFLICTS; else -> GitWorkflowMode.SOLVE },
                choices, { path, c -> choices = choices + (path to c) },
                onEdit = { path -> actions.openEngine(EngineActivity.ENGINE_EDITOR, File(repo.path, path).absolutePath) },
                canSolve = running == null, onSolve = { solveAsk = it },
            )
        }
        if (repo.autoSync) Text(stringResource(R.string.sync_auto, if (repo.syncIntervalMinutes > 0) repo.syncIntervalMinutes else BuildConfig.GIT_SYNC_INTERVAL_MINUTES, stringResource(if (repo.syncRequireUnmetered) R.string.sync_network_unmetered else R.string.sync_network_any)), Modifier.padding(top = DriveMetrics.gap), style = MaterialTheme.typography.labelSmall)
        else Text(stringResource(R.string.sync_manual), Modifier.padding(top = DriveMetrics.gap), style = MaterialTheme.typography.labelSmall)
    }

    confirm?.let { id ->
        val label = actionLabel(id, page.op(id))
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(label) },
            text = {
                Text(
                    when {
                        RepoActions.cleanDepth(id) > 0 -> stringResource(R.string.repo_confirm_clean, repo.name, RepoActions.cleanDepth(id))
                        id == GitSyncCoordinator.OP_FORCE_PUSH -> stringResource(R.string.git_confirm_force_push, repo.name)
                        else -> stringResource(R.string.git_confirm_force_pull, repo.name)
                    },
                    color = off,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { if (RepoActions.isCompound(id)) coordinator.runCompound(repo, id) else coordinator.runOp(repo, id); confirm = null },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(label) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.chrome_cancel)) } },
        )
    }
    solveAsk?.let { plan -> GitSolveConfirm(plan, onConfirm = { coordinator.solveConflicts(repo, plan); solveAsk = null; choices = emptyMap() }, onDismiss = { solveAsk = null }) }
    folderAsk?.let { c -> FolderConfirmDialog(c, coordinator, repoint, onDone = { folderAsk = null }) }
    depthAsk?.let { a ->
        AlertDialog(
            onDismissRequest = { depthAsk = null },
            title = { Text(a.label) },
            text = { Text(stringResource(R.string.repo_depth_confirm_keep_one, repo.name, a.depth)) },
            confirmButton = { TextButton(onClick = { coordinator.keepDepth(a, repo); depthAsk = null }) { Text(a.label) } },
            dismissButton = { TextButton(onClick = { depthAsk = null }) { Text(stringResource(R.string.chrome_cancel)) } },
        )
    }
}

/**
 * #1195 THE PANEL OF A REPOSITORY THAT IS NOT CLONED: it opens on the same tap as a cloned one. What needs no clone works
 * (Open on web, Clone, Copy URL, View PRs, CI runs, the metadata the forge's cached answer holds); every action that needs
 * the local clone is drawn disabled and the line under the chips says why ([RepoActions.needsClone]).
 */
@Composable
private fun GitRepoNotClonedBox(
    page: Declarations.GitPageDecl,
    repoName: String,
    owner: String,
    row: RepoTableRow,
    isPrivate: Boolean?,
    remote: RepoRemoteStats.Stats?,
    cloneUrl: String,
    cloning: Boolean,
    coordinator: GitSyncCoordinator,
    actions: DriveActions,
    onClone: () -> Unit,
    onClose: () -> Unit,
    icons: RepoStatus.Icons,
    glance: GitSyncCoordinator.Glance?,
    fmt: DateFormat,
    onTabSelected: () -> Unit = {},
    sheetState: GitSheetState? = null,
) {
    val ctx = LocalContext.current
    // #1395 Open repo on web: the embedded browser (CloudWeb BROWSER), not an external app
    var webUrl by remember { mutableStateOf<String?>(null) }
    fun openWeb(u: String) { webUrl = u }
    webUrl?.let { u -> RepoWebViewer(u) { webUrl = null } }
    var prs by remember(repoName) { mutableStateOf<List<String>?>(null) }
    var runs by remember(repoName) { mutableStateOf<List<String>?>(null) }
    var panel by remember(repoName) { mutableStateOf("") }
    val url = cloneUrl.ifBlank { page.cloneUrl(repoName, Declarations.REMOTE_HTTPS) }
    // The two feeds are network reads the owner asked for by opening their panel; never on render.
    LaunchedEffect(repoName, panel) {
        if (panel == RepoActions.PRS && prs == null) prs = coordinator.prFeed(owner, repoName).getOrElse { listOf(ctx.getString(R.string.repo_prs_failed, it.message.orEmpty())) }
        if (panel == RepoActions.RUNS && runs == null) runs = coordinator.runFeed(owner, repoName).getOrElse { listOf(ctx.getString(R.string.repo_runs_failed, it.message.orEmpty())) }
    }
    DriveCard(repoName, light = StatusLight.State.UNKNOWN, tag = DriveTags.SYNC_GIT_NOT_CLONED_PANEL) {
        // #1934 the unified control sheet in the not-cloned state: the banner offers Clone Now, every control that needs a clone is greyed with its reason.
        ControlSheetBody(
            page = page, repo = null, name = repoName, owner = owner, row = row, isPrivate = isPrivate, glance = glance, icons = icons, remote = remote, fmt = fmt,
            cloneUrl = url, cloning = cloning, coordinator = coordinator, busy = false, output = null, active = setOf(panel), readOnly = false,
            legacy = { id ->
                when (id) {
                    "web" -> openWeb(page.webUrl(repoName))
                    RepoActions.PRS, RepoActions.RUNS -> panel = if (panel == id) "" else id
                    RepoActions.CLONE_OAUTH -> coordinator.setCloneViaSsh(false)
                    RepoActions.CLONE_SSH -> coordinator.setCloneViaSsh(true)
                    else -> page.depthActions(Declarations.DEPTH_SCOPE_REPO).firstOrNull { it.id == id }?.let {
                        val target = GitSyncCoordinator.CloneTarget(repoName, url, GitSyncCoordinator.AUTH_HTTPS, "", "")
                        if (it.kind == Declarations.DEPTH_CLONE_MODE) coordinator.cloneMode(it, listOf(target))
                    }
                }
            },
            onClone = onClone, onClose = onClose, onTabSelected = onTabSelected, part = GitSheetPart.BODY, sheetState = sheetState,
        )
        Text(stringResource(R.string.repo_not_cloned_why), Modifier.padding(top = DriveMetrics.gap), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (panel) {
            RepoActions.PRS -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                val feed = prs
                if (feed == null) Text(stringResource(R.string.sync_glance_reading), style = MaterialTheme.typography.bodySmall)
                else if (feed.isEmpty()) Text(stringResource(R.string.repo_prs_none), style = MaterialTheme.typography.bodySmall)
                else feed.forEach { MetaLine(it) }
            }
            RepoActions.RUNS -> Column(Modifier.padding(top = DriveMetrics.gapWide)) {
                val feed = runs
                if (feed == null) Text(stringResource(R.string.sync_glance_reading), style = MaterialTheme.typography.bodySmall)
                else if (feed.isEmpty()) Text(stringResource(R.string.repo_runs_none), style = MaterialTheme.typography.bodySmall)
                else feed.forEach { MetaLine(it) }
            }
        }
    }
}

/** One monospace fact line of a panel. */
@Composable
private fun MetaLine(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun stepLabel(step: GitSyncCoordinator.Step): String = when (step) {
    GitSyncCoordinator.Step.STAGING -> stringResource(R.string.sync_step_staging)
    GitSyncCoordinator.Step.COMMITTING -> stringResource(R.string.sync_step_committing)
    GitSyncCoordinator.Step.PULLING -> stringResource(R.string.sync_step_pulling)
    GitSyncCoordinator.Step.PUSHING -> stringResource(R.string.sync_step_pushing)
}

@Composable
private fun HistoryRow(e: SyncEvent, fmt: DateFormat, compact: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val state = if (e.ok) StatusLight.State.ON else StatusLight.State.OFF
    Column(Modifier.fillMaxWidth().testTag(DriveTags.SYNC_HISTORY).clickable { open = !open }.padding(horizontal = if (compact) DriveMetrics.none else DriveMetrics.sectionInset, vertical = DriveMetrics.gap)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusLightRow(state, e.repoName)
            Spacer(Modifier.width(DriveMetrics.pad))
            Text(fmt.format(Date(e.epochSeconds * 1000)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(DriveMetrics.pad))
            if (!compact) Text(e.repoName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            CapsuleBadge(stringResource(if (e.trigger == SyncHistory.TRIGGER_SCHEDULED) R.string.sync_trigger_scheduled else R.string.sync_trigger_manual))
        }
        Text(e.summary, style = MaterialTheme.typography.bodySmall, maxLines = if (open) 6 else 1, overflow = TextOverflow.Ellipsis)
        if (open && e.details.isNotBlank()) Text(e.details, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 12)
    }
}

/** Per-repository settings: schedule (on/off, period, network), auth, author, rebase, message, remove. Writes the ManagedRepo the engine reads. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RepoSettingsSheet(repo: ManagedRepo, coordinator: GitSyncCoordinator, onDismiss: () -> Unit) {
    var autoSync by remember { mutableStateOf(repo.autoSync) }
    var interval by remember { mutableStateOf(repo.syncIntervalMinutes) }
    var unmetered by remember { mutableStateOf(repo.syncRequireUnmetered) }
    var authKind by remember { mutableStateOf(repo.authKind) }
    var username by remember { mutableStateOf(repo.authUsername) }
    var secret by remember { mutableStateOf("") }
    var keyPath by remember { mutableStateOf(repo.sshKeyPath) }
    var authorName by remember { mutableStateOf(repo.authorName) }
    var authorEmail by remember { mutableStateOf(repo.authorEmail) }
    var rebase by remember { mutableStateOf(repo.pullRebase) }
    var message by remember { mutableStateOf(repo.syncMessage) }
    var confirmRemove by remember { mutableStateOf(false) }
    val hasSecret = remember(repo.id) { coordinator.hasSecret(repo) }
    val periods = Declarations.sync.gitPeriodsMinutes

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = DriveMetrics.padWide).padding(bottom = DriveMetrics.padWide)) {
            Text(repo.name, style = MaterialTheme.typography.titleLarge)
            Text(repo.path, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.padding(DriveMetrics.gapWide))
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(checked = autoSync, onCheckedChange = { autoSync = it }); Spacer(Modifier.width(DriveMetrics.pad)); Text(stringResource(R.string.sync_settings_auto)) }
            Text(stringResource(R.string.sync_settings_period), Modifier.padding(top = DriveMetrics.pad), style = MaterialTheme.typography.labelLarge)
            Row(Modifier.padding(top = DriveMetrics.gapWide), horizontalArrangement = Arrangement.spacedBy(DriveMetrics.gapWide)) {
                (listOf(0L) + periods.map { it.toLong() }).forEach { p ->
                    Pill(if (p == 0L) stringResource(R.string.sync_settings_minutes, BuildConfig.GIT_SYNC_INTERVAL_MINUTES) else stringResource(R.string.sync_settings_minutes, p), { interval = p }, filled = interval == p)
                }
            }
            Text(stringResource(R.string.sync_settings_network), Modifier.padding(top = DriveMetrics.pad), style = MaterialTheme.typography.labelLarge)
            Row(Modifier.padding(top = DriveMetrics.gapWide), horizontalArrangement = Arrangement.spacedBy(DriveMetrics.gapWide)) {
                Pill(stringResource(R.string.sync_network_unmetered), { unmetered = true }, filled = unmetered)
                Pill(stringResource(R.string.sync_network_any), { unmetered = false }, filled = !unmetered)
            }
            Text(stringResource(R.string.sync_settings_auth), Modifier.padding(top = DriveMetrics.padWide), style = MaterialTheme.typography.labelLarge)
            Row {
                listOf("none" to R.string.sync_auth_none, "https" to R.string.sync_auth_https, "ssh" to R.string.sync_auth_ssh).forEach { (k, label) ->
                    Row(Modifier.clickable { authKind = k }, verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = authKind == k, onClick = { authKind = k }); Text(stringResource(label), style = MaterialTheme.typography.bodySmall) }
                }
            }
            if (authKind == "https") {
                OutlinedTextField(username, { username = it }, label = { Text(stringResource(R.string.sync_auth_username)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            if (authKind == "ssh") {
                OutlinedTextField(keyPath, { keyPath = it }, label = { Text(stringResource(R.string.sync_auth_key_path)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            // #1693 the token / passphrase is typed in Cloud Account (App credentials); here it is only taken from there.
            if (authKind == "https" || authKind == "ssh") {
                val ctx = LocalContext.current
                val scope = rememberCoroutineScope()
                var credLine by remember { mutableStateOf("") }
                Text(stringResource(if (hasSecret) R.string.sync_auth_token_stored else R.string.sync_auth_from_account), Modifier.padding(top = DriveMetrics.pad),
                    style = MaterialTheme.typography.bodySmall)
                if (credLine.isNotBlank()) Text(credLine, style = MaterialTheme.typography.bodySmall)
                Row(Modifier.padding(top = DriveMetrics.gapWide), horizontalArrangement = Arrangement.spacedBy(DriveMetrics.gapWide)) {
                    Pill(stringResource(R.string.sync_auth_take), {
                        val id = if (authKind == "ssh") CloudCredentials.sshPassphraseId(repo.id) else CloudCredentials.repoTokenId(repo.id)
                        scope.launch {
                            val c = withContext(Dispatchers.IO) { CloudCredentials.read(ctx, id) }
                            if (c.present) { secret = c.value; credLine = ctx.getString(R.string.sync_auth_taken) } else credLine = c.line
                        }
                    })
                    Pill(stringResource(R.string.sync_auth_set), { credLine = CloudCredentials.openAccount(ctx).orEmpty() })
                }
            }
            Text(stringResource(R.string.sync_settings_author), Modifier.padding(top = DriveMetrics.padWide), style = MaterialTheme.typography.labelLarge)
            OutlinedTextField(authorName, { authorName = it }, label = { Text(stringResource(R.string.sync_settings_author_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(authorEmail, { authorEmail = it }, label = { Text(stringResource(R.string.sync_settings_author_email)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(Modifier.padding(top = DriveMetrics.pad), verticalAlignment = Alignment.CenterVertically) { Switch(checked = rebase, onCheckedChange = { rebase = it }); Spacer(Modifier.width(DriveMetrics.pad)); Text(stringResource(R.string.sync_settings_rebase)) }
            OutlinedTextField(message, { message = it }, label = { Text(stringResource(R.string.sync_settings_message)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(top = DriveMetrics.padWide), horizontalArrangement = Arrangement.SpaceBetween) {
                Pill(stringResource(R.string.sync_settings_remove), { confirmRemove = true })
                Pill(stringResource(R.string.chrome_save), {
                    if (secret.isNotBlank()) coordinator.setSecret(repo, secret)
                    coordinator.save(repo.copy(
                        autoSync = autoSync, syncIntervalMinutes = interval, syncRequireUnmetered = unmetered,
                        authKind = authKind, authUsername = username.trim(), sshKeyPath = keyPath.trim(),
                        authorName = authorName.trim(), authorEmail = authorEmail.trim(), pullRebase = rebase,
                        syncMessage = message.trim().ifBlank { repo.syncMessage },
                    ))
                    onDismiss()
                }, filled = true)
            }
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(stringResource(R.string.sync_settings_remove)) },
            text = { Text(stringResource(R.string.sync_settings_remove_body)) },
            confirmButton = { TextButton(onClick = { confirmRemove = false; coordinator.remove(repo); onDismiss() }) { Text(stringResource(R.string.sync_settings_remove)) } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.chrome_keep)) } },
        )
    }
}

/**
 * #1289 CONFIGS-AUTOSYNC of one repository: the On/Off switch and "Every X mins" (declared options, default 15, floor 15),
 * stored on the repository and served by the ONE periodic GitSyncWorker (re-applied on save); the line under says when it next runs.
 */
@Composable
private fun AutoSyncControls(repo: ManagedRepo, decl: Declarations.GitAutoSyncDecl, g: Declarations.GitMenuGroupDecl, tickInMinutes: Long?, coordinator: GitSyncCoordinator) {
    val lang = java.util.Locale.getDefault().language
    val period = AutoSyncPlan.minutes(repo.syncIntervalMinutes, decl.defaultMinutes)
    Column(Modifier.testTag(DriveTags.SYNC_GIT_AUTOSYNC), verticalArrangement = Arrangement.spacedBy(DriveMetrics.gap)) {
        g.items.firstOrNull { it.id == RepoActions.AUTOSYNC_TOGGLE }?.let { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = repo.autoSync, onCheckedChange = { coordinator.setAutoSync(repo, it, repo.syncIntervalMinutes) }, modifier = Modifier.testTag(DriveTags.SYNC_GIT_MENU_ITEM + "_" + item.id))
                Spacer(Modifier.width(DriveMetrics.pad))
                Text(item.labelFor(lang) + ": " + stringResource(if (repo.autoSync) R.string.repo_autosync_on else R.string.repo_autosync_off), style = MaterialTheme.typography.bodySmall)
            }
        }
        g.items.firstOrNull { it.id == RepoActions.AUTOSYNC_EVERY }?.let { item ->
            FlowPills(decl.optionsMinutes.map { m -> m to runCatching { item.labelFor(lang).format(m) }.getOrDefault("$m") }, period) { m -> coordinator.setAutoSync(repo, repo.autoSync, m) }
        }
        val next = AutoSyncPlan.nextRunMinutes(repo.autoSync, period, repo.lastSyncEpochSeconds, System.currentTimeMillis() / 1000, tickInMinutes)
        Text(
            if (next == null) stringResource(R.string.repo_autosync_next_off) else stringResource(R.string.repo_autosync_next, next),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FlowPills(options: List<Pair<Long, String>>, selected: Long, onPick: (Long) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(DriveMetrics.gapWide)) {
        options.forEach { (m, label) -> Pill(label, { onPick(m) }, filled = m == selected) }
    }
}

/** #1289 the Workflow panels that read the working tree. */
private val WORKFLOW_PANELS = setOf(RepoActions.LIST_DIRTY, RepoActions.LIST_CONFLICTS, RepoActions.SOLVE_CONFLICTS)

/** #1315 the job kinds that read only (a check never counts as "a command is running" for the menus). */
private val CHECK_KINDS = setOf("check_light", "check_full", "check_remote", "check_sizes", "scan_inventory", GitSyncCoordinator.CLEANUP_DEBRIS, GitSyncCoordinator.OP_FETCH_STATUS)

/** #1679 the sheet / status window follows a clone across a listing change: the key it was opened on is re-pointed at the row that now holds the same clone. Pure. */
internal object GitSheetKeys {
    /**
     * The new key for [open] after the rows changed from [before] to [after] (key to clone id), or null when [open] is still there,
     * nothing is open, or the row was not a clone (a not-cloned listing row has no identity beyond its key).
     */
    fun follow(open: String, before: List<Pair<String, String?>>, after: List<Pair<String, String?>>): String? {
        if (open.isEmpty() || after.any { it.first == open }) return null
        val clone = before.firstOrNull { it.first == open }?.second ?: open.removePrefix(OTHER).takeIf { open.startsWith(OTHER) } ?: return null
        return after.firstOrNull { it.second == clone }?.first
    }
    const val OTHER = "other-"
}

/** #1679 the toolbar's Refresh items run on ONE repository from its sheet (rule 16 parity: the same declared items, the same labels). */
@Composable
private fun GitSheetRefreshRow(page: Declarations.GitPageDecl, repo: ManagedRepo?, running: Boolean, result: com.diegonmarcos.cloudlib.gitsync.GitOpResult?, coordinator: GitSyncCoordinator) {
    val items = page.topBar.groups.firstOrNull { it.id == "check" }?.items.orEmpty().filter { it.kind in GitSheetRefresh.KINDS || (it.kind == "op" && it.op == GitSyncCoordinator.OP_FETCH) }
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.sectionInset).testTag(DriveTags.SYNC_GIT_SHEET_REFRESH)) {
        Text(stringResource(R.string.git_sheet_refresh_title), style = MaterialTheme.typography.labelMedium)
        PillRow {
            items.forEach { item ->
                Pill(item.label, {
                    when (GitSheetRefresh.route(item.kind, item.op)) {
                        GitSheetRefresh.Route.FETCH_STATUS -> repo?.let { coordinator.fetchStatus(it) }
                        GitSheetRefresh.Route.FETCH -> repo?.let { coordinator.runOp(it, GitSyncCoordinator.OP_FETCH) }
                        GitSheetRefresh.Route.CHECK_FULL -> repo?.let { coordinator.checkRepos(listOf(it), full = true) }
                        GitSheetRefresh.Route.CHECK_LIGHT -> repo?.let { coordinator.checkRepos(listOf(it), full = false) }
                        GitSheetRefresh.Route.REFRESH_LIST, null -> coordinator.refresh(force = true)
                    }
                }, enabled = !running && (repo != null || GitSheetRefresh.route(item.kind, item.op) == GitSheetRefresh.Route.REFRESH_LIST))
            }
        }
        result?.takeIf { it.summary.isNotBlank() }?.let { r -> Text(r.summary, style = MaterialTheme.typography.labelSmall, color = if (r.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error, maxLines = 3, overflow = TextOverflow.Ellipsis) }
    }
}

/** #1679 the Refresh menu's routing, one place for the toolbar and the sheet (pure, unit-tested). */
internal object GitSheetRefresh {
    enum class Route { REFRESH_LIST, FETCH_STATUS, FETCH, CHECK_LIGHT, CHECK_FULL }
    val KINDS = setOf("refresh_list", "fetch_status", "check_light", "check_full")
    fun route(kind: String, op: String = ""): Route? = when (kind) {
        "refresh_list" -> Route.REFRESH_LIST
        "fetch_status" -> Route.FETCH_STATUS
        "op" -> if (op == GitSyncCoordinator.OP_FETCH) Route.FETCH else null
        "check_light" -> Route.CHECK_LIGHT
        "check_full" -> Route.CHECK_FULL
        else -> null
    }
}
