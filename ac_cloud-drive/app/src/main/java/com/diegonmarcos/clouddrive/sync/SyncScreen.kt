package com.diegonmarcos.clouddrive.sync

import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import com.diegonmarcos.clouddrive.manage.AndroidVolumeProbe
import com.diegonmarcos.superapp.bottomnav.NavPage
import androidx.compose.material3.Text
import com.diegonmarcos.cloudlib.gitrepos.*

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.DriveActions
import com.diegonmarcos.clouddrive.DrivePrefs
import com.diegonmarcos.clouddrive.GitSyncWorker
import com.diegonmarcos.clouddrive.R
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.clouddrive.ui.DriveMetrics
import com.diegonmarcos.clouddrive.ui.DriveTags
import com.diegonmarcos.clouddrive.ui.EmptyState
import com.diegonmarcos.clouddrive.ui.IconCatalog
import com.diegonmarcos.clouddrive.ui.IslandAction
import com.diegonmarcos.clouddrive.StoreReady
import com.diegonmarcos.cloudlib.sharedstore.StoreAccess
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Terminal
import com.diegonmarcos.clouddrive.ui.Pill
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * #1149 the former Sync tab is three bottom-nav pages: Git (two sub-pages, Me and Cloud, drawn by libs:bottomnav's
 * PageTabs over ui.sections[git].pages), Fsync and Mounts (sync/FsyncPage.kt and sync/MountsPage.kt, #1173). This file routes the Git page,
 * it does not draw a card; each page keeps the island with the terminal action it always had.
 *
 * GitPageScreen's dispatch on a page id is the ONE place Kotlin names them; test-drive-shell.sh diffs it against the
 * declaration in both directions. [page] is a DECLARED page id another screen asked for (an Apps tile's route); it is
 * applied once and [onPageConsumed] clears the request.
 */
@Composable
fun GitPageScreen(
    git: GitSyncCoordinator,
    prefs: DrivePrefs,
    actions: DriveActions,
    page: String? = null,
    onPageConsumed: () -> Unit = {},
    /** #1855 P1 a repository another fleet app asked Drive to clone (libs:repo-workspace): the "me" page opens its clone dialog prefilled. */
    cloneRequest: String? = null,
    onCloneHandled: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val declared = Declarations.navPages(Declarations.SECTION_GIT)
    // #2521 row 2: the account (All accounts | each account of the phone | the declared public page | add).
    val blocks = remember { GitBlocks.parse(Declarations.sync.git.page) }
    var current by rememberSaveable { mutableStateOf(GitBlocks.ALL) }
    var accounts by remember { mutableStateOf(blocks.accounts.map { it.id to it.label }) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(page) {
        if (page != null && declared.any { it.id == page }) current = if (page == GitBlocks.PUBLIC_PAGE) page else GitBlocks.ALL
        if (page != null) onPageConsumed()
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val nextRun = rememberGitNextRun()
    fun say(msg: String) { scope.launch { snackbar.showSnackbar(msg) } }

    // #1356/#1376 ONE Git page on every storage: the selector only switches the root. Cloud-Store runs on the store's registry;
    // Emulated / External run the same page on the repositories in that root's git / GIT / Git folder (GitStorage).
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var storage by remember { mutableStateOf(gitStorageSelected(ctx)) }
    var storageRefresh by remember { mutableStateOf(0) }
    // #2521 row 1: the SOURCE, every declared storage volume (ui.manage.overview), detected by Manage's probe.
    val usbTick by com.diegonmarcos.superapp.usbdrive.StorageVolumes.tick.collectAsState()
    val volumes by androidx.compose.runtime.produceState(emptyList<GitSources.Volume>(), usbTick, storageRefresh) {
        value = withContext(Dispatchers.IO) { GitSources.volumes(Declarations.manage.local, Declarations.manage.cloud, AndroidVolumeProbe(ctx), com.diegonmarcos.clouddrive.SharedStore.root()) }
    }
    var source by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(volumes) { if (source.isEmpty() && volumes.isNotEmpty()) source = GitSources.idOf(storage, volumes) }
    val sourcePrefs = remember { ctx.getSharedPreferences(GitStorage.PREFS, android.content.Context.MODE_PRIVATE) }
    var excluded by remember { mutableStateOf(sourcePrefs.getStringSet("sources_excluded", null).orEmpty().toSet()) }
    val volume = volumes.firstOrNull { it.id == source }
    fun selectSource(id: String) {
        source = id
        val kind = volumes.firstOrNull { it.id == id }?.kind ?: GitStorage.Kind.STORE
        storage = kind; gitStorageSelect(ctx, kind)
    }
    // #1855 P1 the clone dialog lives on the Cloud-Store page (the registry's clone path): switch to it when a request arrives.
    LaunchedEffect(cloneRequest) { if (cloneRequest != null && storage != GitStorage.Kind.STORE) { storage = GitStorage.Kind.STORE; gitStorageSelect(ctx, GitStorage.Kind.STORE) } }
    val storageView = if (storage == GitStorage.Kind.STORE) null else rememberGitStorageView(storage, storageRefresh)
    // #1452 the coordinator scans, caches and counts duplicates in the selected environment only.
    LaunchedEffect(storage) { git.setEnvironment(storage) }
    // a volume git has no storage of its own for (a fleet app's home): its scanned folders stand in.
    val storageRepos = if (volume != null && volume.kind == null) GitStorage.Listing.Repos("", volume.repos).managed() else (storageView as? GitStorage.Listing.Repos)?.managed()
    val storeRepos by git.repos.collectAsState()
    // All sources: the clones of the other volumes join the store's.
    val extraRepos = remember(volumes, excluded, source, storeRepos) {
        if (volume != null) emptyList() else {
            val held = storeRepos.map { it.path }.toSet()
            GitStorage.Listing.Repos("", volumes.filter { it.kind != GitStorage.Kind.STORE && it.id !in excluded }.flatMap { it.repos }.filter { it.absolutePath !in held }).managed()
        }
    }
    val cloneTargets = remember(usbTick, storageRefresh) { gitCloneTargets(ctx) }
    val access = remember(storage, usbTick, storageRefresh) { gitStorageAccess(ctx, storage) }
    // #1356 the selector lives in the Git page's top menu (GitTopBar's storage slot); the empty states draw it above themselves.
    val storageMenu: @Composable () -> Unit = { GitStorageMenu(storage, { k -> storage = k; gitStorageSelect(ctx, k); source = GitSources.idOf(k, volumes) }) }
    val pages = listOf(NavPage(GitBlocks.ALL, blocks.allSources, "folder")) + volumes.map { NavPage(it.id, if (it.mounted) it.label else it.label + " · off", it.icon) }
    val accountPages = listOf(NavPage(GitBlocks.ALL, blocks.allAccounts, "person")) +
        accounts.map { (id, label) -> NavPage(id, label, blocks.accounts.firstOrNull { it.id == id }?.icon ?: Declarations.gitHosts.firstOrNull { it.id == id }?.icon ?: "code") } +
        declared.filter { it.id == GitBlocks.PUBLIC_PAGE } + NavPage("add", "+ " + blocks.addLabel, "person")
    Column(modifier.fillMaxSize()) {
        // #1356 no title row: the Git page opens on its sub-page strip (ui.sections[git].title_row = false);
        // the terminal shortcut it carried is the Termux tile of Home > Apps (data/drive-apps.json).
        // #868 the strip is libs:bottomnav's PageTabs over ui.sections[git].pages.
        NavBarTopSecondRow(pages = pages, selectedId = source, onSelect = { selectSource(it.id) }, modifier = Modifier.padding(horizontal = DriveMetrics.gap).testTag(DriveTags.SYNC_STRIP + "_sources"), underTopChrome = false, compact = true)
        NavBarTopSecondRow(pages = accountPages, selectedId = current, onSelect = { if (it.id == "add") adding = true else current = it.id }, modifier = Modifier.padding(horizontal = DriveMetrics.gap).testTag(DriveTags.SYNC_STRIP), underTopChrome = false, compact = true)
        Text(
            listOf(blocks.title, pages.firstOrNull { it.id == source }?.label ?: blocks.allSources, accountPages.firstOrNull { it.id == current }?.label.orEmpty()).joinToString(" / "),
            Modifier.padding(horizontal = DriveMetrics.sectionInset).testTag("git_title"), style = androidx.compose.material3.MaterialTheme.typography.titleSmall, maxLines = 1,
        )
        // #1356 a mounted volume git cannot write yet: all-files access is missing, so ask this volume's SAF grant.
        if (access == GitStorage.Access.NEEDS_GRANT) GitStorageGrantBanner(storage)
        when {
            storage != GitStorage.Kind.STORE && storageView == null -> Box(Modifier.weight(1f))
            storageView != null && storageRepos.isNullOrEmpty() -> Column(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = DriveMetrics.sectionInset), horizontalArrangement = Arrangement.End) { storageMenu() }
                GitStorageEmpty(storage, storageView, Modifier.weight(1f)) { storageRefresh++ }
            }
            else -> AnimatedContent(targetState = current, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "git_page", modifier = Modifier.weight(1f)) { selected ->
                val key = (if (storageRepos == null) "" else "/" + storage.id) + "/" + source + "/" + selected
                val id = if (selected == GitBlocks.PUBLIC_PAGE) GitBlocks.PUBLIC_PAGE else "me"
                val toggle: (String) -> Unit = { s -> excluded = if (s in excluded) excluded - s else excluded + s; sourcePrefs.edit().putStringSet("sources_excluded", excluded).apply() }
                when (id) {
                    "me" -> GitReposScreen(git, actions, nextRun, view = GitView.ME, prefs = prefs, storageRepos = storageRepos, storageKey = key,
                        storageMenu = storageMenu, cloneTargets = cloneTargets, selectedStorage = storage, onStorageChanged = { storageRefresh++ },
                        clonePrefill = cloneRequest, onClonePrefillHandled = onCloneHandled,
                        account = selected, source = source, volumes = volumes, excluded = excluded, onToggleSource = toggle, extraRepos = extraRepos, onAccounts = { accounts = it })
                    "cloud" -> GitReposScreen(git, actions, nextRun, view = GitView.CLOUD, prefs = prefs, storageRepos = storageRepos, storageKey = key,
                        storageMenu = storageMenu, cloneTargets = cloneTargets, selectedStorage = storage, onStorageChanged = { storageRefresh++ },
                        source = source, volumes = volumes, excluded = excluded, onToggleSource = toggle, extraRepos = extraRepos)
                    else -> EmptyState(IconCatalog.vectorOrDefault(Declarations.iconDefault), stringResource(R.string.chrome_unknown_tab), "")
                }
            }
        }
        if (adding) androidx.compose.material3.AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(blocks.addLabel) },
            text = {
                Column {
                    blocks.add.forEach { way ->
                        Pill(way.label, {
                            adding = false
                            // SSH keys and tokens are entered in Cloud Account (then taken on Configs ▸ Git); web sign-ins open at their provider.
                            val why = if (way.provider.isBlank()) CloudCredentials.openAccount(ctx) else AccountClient.openSignIn(ctx, way.provider)
                            why?.let { say(it) }
                        }, modifier = Modifier.testTag("git_add_" + way.id))
                    }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { adding = false }) { Text(stringResource(R.string.chrome_cancel)) } },
        )
        SnackbarHost(snackbar)
    }
}

/** WorkManager's own word on minutes until the git sync fires next; null when it will not say. Shared by the Git page and Configs ▸ Git. */
@Composable
fun rememberGitNextRun(): Long? {
    val ctx = LocalContext.current
    var nextRun by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        nextRun = withContext(Dispatchers.IO) {
            runCatching {
                val infos = WorkManager.getInstance(ctx).getWorkInfosForUniqueWorkFlow(GitSyncWorker.WORK_NAME).first()
                val next = infos.firstOrNull { it.state == WorkInfo.State.ENQUEUED }?.nextScheduleTimeMillis
                SyncSchedule.minutesUntilNext(next, System.currentTimeMillis())
            }.getOrNull()
        }
    }
    return nextRun
}

