package com.diegonmarcos.cloudme

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.commit
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import com.diegonmarcos.superapp.bottomnav.LocalNavModeStore
import com.diegonmarcos.superapp.bottomnav.effective
import com.diegonmarcos.superapp.bottomnav.rememberNavModePrefs
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRow
import com.diegonmarcos.superapp.navbartop2.NavSectionLayout
import com.diegonmarcos.superapp.navbartop2.NavBarTopSecondRows
import com.diegonmarcos.superapp.health.HealthFragment
import com.diegonmarcos.superapp.uikit.KitFragmentHost
import org.json.JSONObject

/**
 * One section: its tab strip and whichever page is showing.
 *
 * A tab that declares `pages` of its own is a container — it draws another,
 * quieter strip underneath and shows one of its children, and a child may be
 * a container in turn. Buro > Fin was the first: Acct, Budget and Portfolio
 * are three views of one question, and three top-level tabs would have said
 * they were three questions. Projects > Health > Workout > Gym is the deepest,
 * at three strips. The strips are built from the page chain rather than from
 * two named fields, so the depth build.json may declare is not capped here.
 *
 * A page's content is decided by its `stack_<id>` list. When that list is a
 * single `fragment` block the library surface is hosted directly — Health,
 * Accounting, Agenda and the Wallet file browser are whole surfaces owned by
 * their modules, and wrapping them in a renderer would only add a scroll
 * container inside a scroll container. Everything else goes to [StackScreen].
 *
 * 2026-10-16 owner decision: all apps must be Compose. The strips are libs:bottomnav's PageTabs
 * composables; Agenda, Files and Web are composables of this app; only Health and Fin, which
 * are Fragments of their own libraries, are hosted through KitFragmentHost.
 * #2403 Trackers > Health and Money are each one page whose former subpages are the tab's details: sections of one page, or (#2409 Money) the words of its hero switch.
 */
@Composable
fun SectionScreen(sectionId: String, requestedPage: String?, modifier: Modifier = Modifier) {
    val section = Sections.byId(sectionId) ?: return
    /** The LEAF page on screen — a sub-page id when the tab is a container. */
    // #2153 a Profile detail view id (a deep link) opens under the tab that declares it
    val detailRequest = Sections.detail(LocalContext.current, sectionId, requestedPage)
    var pageId by rememberSaveable(sectionId, requestedPage) {
        mutableStateOf(detailRequest?.let { section.page(it.tab)?.leaf()?.id } ?: section.page(requestedPage)?.leaf()?.id)
    }
    val page = section.page(pageId)?.leaf() ?: return
    // #1980 which page the section shows for the page it was asked to open (a strip pick changes it later; this logs each change)
    androidx.compose.runtime.LaunchedEffect(sectionId, requestedPage, page.id) {
        android.util.Log.i("CloudMeWeb", "SECTION_PAGE section=$sectionId requested=${requestedPage.orEmpty()} shown=${page.id}")
    }
    // #1630 Configs ends with the fleet-default tail: {own tabs} | Agents, Perms, Logcat, X-Ray App, About. Agents / Logcat / X-Ray App are the
    // opt-in libs' tabs (libs:fleetconfigs-*), not declared pages: they are kept by id and drawn by FleetConfigsPageBody.
    val isConfigs = sectionId == "configs"
    val tailTab = isConfigs && com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.isOptInTail(pageId)
    val chain = section.path(page.id)
    val ctx = LocalContext.current
    val onTarget = LocalMeTarget.current
    // #1938 ONE pager for every section: the strips below are drawn at once from the declaration; the pages of the section are fetched afterwards, one at a time, in the background
    // (the page on screen first, then nav order; ui.lnktree_cache.queue declares the retained-page bound). Nothing below waits on it.
    val qcfg = LnktreeCacheConfig.baked
    var queueVersion by remember(section.id) { mutableStateOf(0) }
    val fetchSeam = LocalPageFetch.current
    val prefetcher = if (qcfg.queueEnabled) remember(section.id, fetchSeam) {
        PagePrefetcher(
            PageFetchQueue(section.nav.allPages().filter { it.pages.isEmpty() && it.action.isBlank() }.map { it.id }, qcfg.queueMaxRetained, lazy = { LoadPolicy.current(ctx).lazy(it) }),   // #2038 3a
            fetchSeam ?: PageFetch.default(ctx, section.id),
            onRelease = { android.util.Log.i("CloudMeWeb", "PAGE_RELEASED page=$it dropsCache=${qcfg.releaseDropsCache}"); if (qcfg.releaseDropsCache) LnktreeCache.store(ctx).clearPage(it) },
            onChange = { queueVersion++ },
        )
    } else null
    // #2048 the page on screen is shown to the queue BEFORE it starts: run() first took the first page of the strip, so a section opened on
    // another page (Lnktree > Projects > Home, a deep link) fetched the strip's first page first (PagePager1938Test)
    androidx.compose.runtime.LaunchedEffect(prefetcher) { prefetcher?.show(page.id); prefetcher?.run() }
    androidx.compose.runtime.LaunchedEffect(prefetcher, page.id) { prefetcher?.show(page.id) }

    val store = LocalNavModeStore.current ?: rememberNavModePrefs()
    // The section's declared nav_mode, unless the user chose another for it in Configs (persisted, in the backup).
    val nav = section.nav.effective(store)
    val onSelect: (Page) -> Unit = { tab ->
        // A launch tab (Buro > Account) leaves for its action and the strip keeps
        // pointing at the page the user comes back to.
        if (tab.action.isNotBlank()) onTarget(tab.action)
        else {
            // A container tab has no content of its own; tapping one opens the child
            // you were last on — which is what staying on the chain means — or its
            // first child. Tapping a leaf opens the leaf.
            val stillBelow = section.path(pageId).any { it.id == tab.id }
            pageId = if (isConfigs && com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.isOptInTail(tab.id)) tab.id
            else if (stillBelow) pageId else section.page(tab.id)?.leaf()?.id
        }
    }
    // The Samsung Health strip (#1144): icon-only pills, the selected one also shows its name.
    val icon: @Composable (Page) -> androidx.compose.ui.graphics.painter.Painter? = { p -> pageIcon(ctx, p.icon)?.let { painterResource(it) } }
    // Draws the strips [chain] implies: level 0 offers the section's own
    // tabs, level n the children of the tab chosen at level n-1, and the
    // chain says which tab is selected at each. Strips past the chain are
    // dropped, so stepping out of a container takes its strip with it.
    val levels = listOf(if (isConfigs) com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions.withTail(section.pages) else section.pages) + chain.dropLast(1).map { it.pages }
    val sideMenu = nav.rows == SecondRowMode.SideMenu && section.pages.size > 1
    // #1298 the group build.json::ui.repo_tree.group names (Lnktree's Proj): its label opens the WHOLE repo outline.
    var fullTree by rememberSaveable(sectionId) { mutableStateOf(false) }
    val repoGroup = RepoTreeConfig.baked.group
    if (fullTree) RepoTreeFullDialog(onDismiss = { fullTree = false })
    val body: @Composable (Int) -> Unit = { from ->
        Column(Modifier.fillMaxSize()) {
            levels.forEachIndexed { level, siblings ->
                // One tab is not a choice — a single-tab strip reads as a broken
                // control rather than as a navigation aid. Configs is shaped that
                // way on purpose: a settings screen is a list you scroll.
                if (level >= from && siblings.size > 1 && !section.hosted) {
                    if (level == 0 && nav.rows == SecondRowMode.ManyRows) {
                        // ui.sections[].nav_mode = horizontal_two_rows: one row per page group (label dropdown | icon chips).
                        NavBarTopSecondRows(
                            section = nav, selectedId = chain.getOrNull(0)?.id, onSelect = onSelect,
                            dark = true, underTopChrome = false, iconFor = icon,
                            onGroupIndex = { g -> (repoGroup.isNotBlank() && g.id == repoGroup).also { if (it) fullTree = true } },
                        )
                    } else {
                        NavBarTopSecondRow(
                            pages = siblings,
                            selectedId = if (tailTab && level == 0) pageId else chain.getOrNull(level)?.id,
                            onSelect = onSelect,
                            dark = true,
                            underTopChrome = false,
                            iconFor = icon,
                        )
                    }
                }
            }
            if (tailTab) com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody(pageId.orEmpty(), modifier = Modifier.weight(1f).fillMaxWidth())
            else Box(Modifier.weight(1f).fillMaxWidth()) {
                PageContent(section, page, Modifier.fillMaxSize(), detailRequest?.id)
                // #1938 a page whose background fetch failed shows its error with Retry; the other pages keep loading
                val q = prefetcher?.queue
                if (q != null && queueVersion >= 0 && q.stateOf(page.id) == PageFetchQueue.State.FAILED) PageFetchErrorStrip(q.errorOf(page.id).orEmpty(), { prefetcher.retry(page.id) }, Modifier.align(androidx.compose.ui.Alignment.TopCenter))
            }
        }
    }
    if (sideMenu) {
        // vertical_side_menu: level 0 is the menu docked at the left; the deeper strips stay above the page.
        Box(modifier.fillMaxSize()) {
            NavSectionLayout(nav, chain.getOrNull(0)?.id, onSelect, dark = true, iconFor = icon, store = store) { body(1) }
        }
    } else Box(modifier.fillMaxSize()) { body(0) }
}

@Composable
private fun PageContent(section: Section, page: Page, modifier: Modifier, detailRequest: String? = null) {
    val ctx = LocalContext.current
    val stack = remember(section.id, page.id) { Sections.stack(ctx, section.id, page.id) }
    // #2153 Profile: a deep link to a detail view (page:me-profile/<detail id>) opens that detail under its tab
    androidx.compose.runtime.CompositionLocalProvider(LocalProfileDetailRequest provides detailRequest) {
        StackBody(stack, "${section.id}/${page.id}", page, modifier)
    }
}

/** A page's stack drawn: a single `fragment` block goes to the module that owns it, anything else to [StackScreen]. Shared by a tab page and a Profile detail view (#2153). */
@Composable
internal fun StackBody(stack: org.json.JSONArray, key: String, page: Page, modifier: Modifier) {
    // A page with notes above its one fragment: StackScreen has no container for a fragment, so the notes are drawn here and the fragment takes the rest
    val blocks = (0 until stack.length()).mapNotNull { stack.optJSONObject(it) }
    val (fragments, others) = blocks.partition { it.optString("kind") == "fragment" }
    if (fragments.size == 1 && others.isNotEmpty()) {
        Column(modifier) {
            StackHead(others)
            StackBody(org.json.JSONArray().put(fragments[0]), key, page, Modifier.weight(1f).fillMaxWidth())
        }
        return
    }
    val single = if (stack.length() == 1) stack.optJSONObject(0) else null
    if (single != null && single.optString("kind") == "fragment") {
        // `{"kind":"fragment","id":"…"}` → the module that owns that surface.
        // An unknown id falls through to the stack renderer, which shows the
        // block's title rather than a blank screen, so a typo in JSON is
        // visible on the phone instead of silent.
        when (single.optString("id")) {
            // `metric` and `records` are only read by the metric page, which is
            // one metric of the taxonomy on a page of its own — Workout > Steps
            // is the Activity metric narrowed to steps, distance and calories.
            // Both are declared here rather than in Kotlin so that narrowing a
            // page, or adding another one, stays a JSON edit.
            "health" -> HostedFragment(key, modifier) { healthFragment(single) }
            // #2467 Pers > Profiles > Heritage: the family tree (commonMain HeritageScreen), values read from the public file the block declares
            "heritage" -> HeritagePage(single.optString("url"), modifier)
            // #2538 Pers > Profiles: the category hub and the A4 track record
            "pers_hub" -> PersHubScreen(single, page.id, modifier)
            "pers_cards" -> PersCardsScreen(single, modifier)
            "healthpage" -> com.diegonmarcos.cloudme.health.HealthPage(single.optString("page"), modifier)
            // #2403 Trackers > Health: every former subpage as a section of one page. #2409 Trackers > Money: its details are the three words of the page's hero
            "health_full" -> com.diegonmarcos.cloudme.health.HealthFullPage(page.id, modifier)
            "money" -> com.diegonmarcos.cloudme.money.MoneyPage(key.substringBefore('/'), page.id, modifier)
            "agenda" -> AgendaScreen(AgendaMode.EVENTS, modifier)
            // #1557 Buro > Secrets: the Vaultwarden export (me-secrets pack) as authenticator-first tables.
            "secrets" -> SecretsScreen(single.optString("secret_type"), modifier)
            // #1557 Buro > ID & DD > Pay Cards / Autocomplete: the me-iddd pack.
            "iddd" -> IdddScreen(single.optString("view"), modifier)
            // #2529 Vault: the Wallet's cards in one scroll, the secrets in one scroll, and one vault folder's page
            "wallet_scroll" -> WalletScrollScreen(single.optString("page"), modifier, single.optString("title"))
            "secrets_scroll" -> SecretsScrollScreen(modifier)
            "vault_page" -> VaultPageScreen(single, modifier)
            // #1557 Buro > Configs > Import / Export: the USB-C backup surface (SAF).
            "backup" -> BackupScreen(modifier)
            // #2098 Configs > Memory: the Agents Memory audit page over am-api, read-only on the phone (MemoryScreen.kt).
            "memory" -> MemoryScreen(modifier)
            "todo" -> AgendaScreen(AgendaMode.TODOS, modifier)
            "tasks" -> TasksScreen(modifier, single.optString("subject"), single.optString("open"))
            "files" -> FilesScreen(single, modifier)
            "proj_home" -> ProjHomeScreen(modifier)
            // #2028 Configs > Cache & Data: the page cache manager (declared sizes, on-device sizes, ledger, actions).
            "cache_manager" -> CacheManagerScreen(modifier)
            // #2058 Data > Text | Media | Bin: one source app's records read through its own route (DataPage.kt).
            DataDecl.FRAGMENT -> DataPageScreen(single, modifier)
            "web" -> {
                // #1932 a repo entry of Proj declares `views` (#1961 order: README.html | GH Repo Page | README.canvas | README.md [| Site]); GH Repo Page is the entry's own WebPage, unchanged
                val repo = RepoViewerDecl.of(single)
                if (repo != null) RepoViewerScreen(single, repo.first, repo.second, modifier, pageId = page.id) else WebPage(single, modifier, pageId = page.id)
            }
            // #1298 Lnktree > Proj > <area>: that registry area's tree (repos.outline.json, libs:repos).
            "repo_tree" -> RepoTreeScreen(single.optString("area"), modifier)
            // #1350 RoadMap > Folders: the notes vault's folder tree (data/repos/roadmap-tree.json).
            "folder_tree" -> FolderTreeScreen(assetText(single.optString("asset")), modifier, missing = { VaultMissing(it) })
            // #2475 a row with no vault folders to draw: loading, empty or unreachable, with a retry.
            "vault_state" -> VaultMissing(modifier)
            // #1398 Tasks > Inboxes | Backlogs | RoadMaps | Library > <chip>: one vault folder's notes (data/repos/vault-rows.json).
            "vault_folder" -> assetText(single.optString("asset")).let { if (it.isBlank()) VaultMissing(modifier) else VaultFolderScreen(it, single.optString("path"), modifier) }
            // #1439 Configs > General | About: the shared Configs v2 pages of libs:ui-nav-bars, from build.json::configs_pages.
            "fleet_general" -> Box(modifier) {
                val target = LocalMeTarget.current
                com.diegonmarcos.superapp.fleetconfigs.FleetGeneralPage(
                    com.diegonmarcos.superapp.fleetconfigs.FleetConfigs.current, dark = true,
                    c = com.diegonmarcos.superapp.themebg.ThemeBackground.colors(true),
                    onAppConfigs = { target("page:configs/nav") },
                )
            }
            // #2264 Profile (the top-right avatar): the default shared Profile every app shows (libs:bottomnav). What this page held before (Personal Info, Configs)
            // is in ID, Secrets and Configs (test/test-profile-moved-2264.sh).
            "app_profile" -> com.diegonmarcos.superapp.bottomnav.AppProfileView(onClose = {}, onOpenAccount = {}, embedded = true)
            // #2091 layout v5.1: Cloud Account's pages hosted from libs:account-ui (IDs, PayCards, Entries, Autocomplete, the Config pages), and Connect > Repos over Cloud Drive's IPC door.
            "account_ui" -> Box(modifier.fillMaxSize()) { com.diegonmarcos.superapp.accountui.AccountUiPage(single.optString("section"), single.optString("page")) { _, _ -> } }
            "connect_repos" -> ConnectReposScreen(single, modifier)
            "connect_keys" -> ConnectKeysScreen(single, modifier)
            // #2153 Profile: its three top tabs (Connect, Repos, Sync), each a list whose rows open the detail views the section declares (ProfileTabs.kt)
            "profile_tab" -> ProfileTabScreen(single, modifier)
            // #2172 a bar page that shows a page of a hosting section (Configs > Android | Desktop | Infra show pages of `declarative`): the host's own page file, drawn here
            "hosted_page" -> StackBody(Sections.stack(androidx.compose.ui.platform.LocalContext.current, single.optString("section"), single.optString("page")), single.optString("section") + "/" + single.optString("page"), page, modifier)
            // #2172 a repo viewer: the sub-pages are the top-level folders of the fetched repo (RepoFoldersScreen.kt)
            "repo_folders" -> RepoFoldersScreen(single, modifier)
            // #2153 round 2: a Profile detail per app (diff), the sync reports and one provider's detail
            "sync_app" -> SyncAppScreen(single, modifier)
            "sync_report" -> SyncReportScreen(modifier)
            "provider_detail" -> ProviderDetailScreen(modifier)
            // #2091 P4 P5 P6 Cloud Account's Secrets, Devices and Sync pages, drawn natively over libs:account (AccountPages.kt)
            "account_page" -> AccountPageScreen(single, modifier)
            "fleet_about" -> Box(modifier) {
                com.diegonmarcos.superapp.fleetconfigs.FleetAboutPage(
                    com.diegonmarcos.superapp.fleetconfigs.FleetConfigs.current,
                    com.diegonmarcos.superapp.themebg.ThemeBackground.colors(true),
                )
            }
            else -> StackScreen(stack, modifier)
        }
    } else {
        StackScreen(stack, modifier)
    }
}

/** A bundled or API document as text, "" when it cannot be read; what the commonMain screens take. */
@Composable
private fun assetText(asset: String): String {
    val ctx = LocalContext.current
    return remember(asset, CloudMeApiData.version) { runCatching { CloudMeApiData.text(ctx, asset) }.getOrDefault("") }
}

@Composable
private fun VaultMissing(modifier: Modifier) {
    val ctx = LocalContext.current.applicationContext
    VaultStateScreen(CloudMeApiData.vaultState, { CloudMeApiData.sync(ctx, force = true, done = { Sections.reload(ctx) }) }, modifier)
}

@Suppress("DiscouragedApi")
private fun pageIcon(ctx: Context, name: String): Int? =
    if (name.isBlank()) null else ctx.resources.getIdentifier(name, "drawable", ctx.packageName).takeIf { it != 0 }

private fun healthFragment(o: JSONObject): Fragment = HealthFragment.newInstance(
    o.optString("page", HealthFragment.PAGE_SUMMARY),
    o.optString("metric"),
    (o.optJSONArray("records") ?: org.json.JSONArray()).let { arr ->
        (0 until arr.length()).map { arr.optString(it) }
    },
)

/**
 * A library Fragment as a page: one container per shown page, the fragment added into it by
 * KitFragmentHost and removed again when the page leaves the screen (a Fragment left behind
 * would keep running with no view to draw on).
 */
@Composable
internal fun HostedFragment(key: String, modifier: Modifier, create: () -> Fragment) {
    val activity = LocalContext.current.findFragmentActivity()
    val containerId = remember(key) { View.generateViewId() }
    DisposableEffect(containerId) {
        onDispose {
            val fm = activity.supportFragmentManager
            if (!fm.isDestroyed) {
                fm.findFragmentById(containerId)?.let { fm.commit(allowStateLoss = true) { remove(it) } }
            }
        }
    }
    KitFragmentHost(containerId, modifier, tag = key, create = create)
}

private fun Context.findFragmentActivity(): FragmentActivity {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is FragmentActivity) return c
        c = c.baseContext
    }
    error("a hosted Fragment needs a FragmentActivity")
}

/** #1938 the error of a page whose background fetch failed, on that page, with Retry. */
@Composable
internal fun PageFetchErrorStrip(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color(0xFF3B1020)).padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("me:page:fetch-error"),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Text("Could not load this page: $message", color = androidx.compose.ui.graphics.Color.White, modifier = Modifier.weight(1f))
        androidx.compose.material3.TextButton(onClick = onRetry, modifier = Modifier.testTag("me:page:fetch-retry")) { androidx.compose.material3.Text("Retry") }
    }
}
