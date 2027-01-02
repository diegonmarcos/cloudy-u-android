package com.diegonmarcos.superapp.appstore

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.withContext
import com.diegonmarcos.superapp.uikit.KitComposeFragment
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.updater.BootstrapInstall
import com.diegonmarcos.superapp.updater.Fleet
import com.diegonmarcos.superapp.updater.FleetIdentity
import com.diegonmarcos.superapp.updater.Updater
import com.diegonmarcos.superapp.updater.install.SilentReadiness
import java.io.File
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/**
 * Store ▸ Cloud Constellation (#563) — the page that used to BE the store
 * ("Constellation AppStore"), now the first of Store's two subpages. superapp
 * is the fleet manager: install / update / uninstall / open every
 * constellation APK. Its sibling [StorePhoneFragment] covers every APK that is
 * NOT in the fleet.
 *
 * IDENTITY vs TITLE. "Constellation" survives here as a display word only —
 * the subpage's label, which build.json declares beside its id. Nothing that
 * ROUTES to this page (class, page id, target) says constellation; the
 * fleet's own names (constellation-fleet.json, CONSTELLATION_DATA,
 * [ConstellationWorker]) are the fleet's identity, not the store's, and
 * stay. test-store-identity.sh holds that line.
 *
 * Each app's status is fetched on its OWN thread (concurrently), so one slow or
 * unreachable image never blocks the others — the previous single-thread loop
 * was why Dialer showed no status and unpublished Chat looked "stuck". Fleet
 * list is data-driven from BuildConfig.CONSTELLATION_FLEET_B64.
 *
 * Compose: every row is a function of three maps this page holds — the network [states], the cache
 * [stages] and the [checking] marks — so a check thread landing only writes its answer and the row
 * redraws itself; nothing here reaches into a row.
 */
class StoreCloudFragment : KitComposeFragment() {

    /** The feed page open over the Cloud page ("commits" / "cicd"), or null for the fleet list. */
    private var feedOpen by mutableStateOf<String?>(null)
    /** #2131 the second row's open view ("repos" / "commits" / "actions"), or null for the group's list. */
    private var subOpen by mutableStateOf<String?>(null)
    private val subApps by lazy { StoreSubRow.appRefs(fleet) }
    /** #2141 the open sub-page of the Cloud section, one of the ids declared in build.json (releases, repos, commits, actions, overview, processes); the host's shared top navigation picks it through [StorePages]. */
    private var cloudPage by mutableStateOf(StoreCloudNav.resolve(StorePages.page(StoreCloudNav.SECTION, StoreCloudNav.RELEASES)))
    private val drive = DriveState()
    /** #1744 bumped whenever an adopt attempt ends, so rows and detail views re-read the installer. */
    private var adoptTick by mutableIntStateOf(0)

    private val fleet by lazy { Fleet.parseStore(BuildConfig.CONSTELLATION_FLEET_B64) }

    /** One tab: a group the fleet data declares, and every row drawn in it. */
    // buildTimeLibs: the build-time lib table this tab draws, "shared" or "ml" (#1441), declared
    // beside the group in build.json::constellation.groups; "" draws none.
    private class Tab(val id: String, val label: String, val blurb: String, val rows: List<Fleet.App>,
                      val buildTimeLibs: String = "")

    // The same baked JSON Fleet.parse reads, for the three things that are this
    // page's business and not the updater's: the declared groups, the members
    // of each, and the reference catalogue. Read here rather than added to
    // Fleet.App, so no updater, worker or grant path ever sees a reference row.
    private val fleetJson by lazy {
        runCatching { JSONObject(String(Base64.decode(BuildConfig.CONSTELLATION_FLEET_B64, Base64.DEFAULT))) }
            .getOrElse { JSONObject() }
    }
    private fun fleetObjects(key: String): List<JSONObject> =
        fleetJson.optJSONArray(key)?.let { array -> (0 until array.length()).map { array.getJSONObject(it) } }.orEmpty()

    private val catalogue by lazy { fleetObjects("catalogue").associateBy { it.getString("id") } }
    // Third-party reference rows: no APK, package or asset. Built BLOCKED unless
    // the data says installable, so every row, chip and batch path treats them the
    // way it already treats an unpublished app - and Fleet.installAllLocked drops
    // a blocked entry before it checks status, so no batch ever fetches one.
    private val references by lazy {
        catalogue.values.map { entry ->
            Fleet.App(id = entry.getString("id"), label = entry.optString("label", entry.getString("id")),
                pkg = "", altId = null, registry = "", namespace = "", image = "", tag = "",
                asset = "", assets = emptyMap(), releaseUrl = "", repoUrl = "", ghcrPage = "",
                blocked = !entry.optBoolean("installable", false), kind = "",
                // A catalogue row's `version` IS our version of it: the content
                // address regen.sh computed from the tree (#618/#624). Carried
                // so the one identity pattern has a real version to print here
                // too, instead of the marker for a row that does declare one.
                declaredVersionName = entry.optString("version").takeIf { it.isNotEmpty() })
        }
    }
    // #405: an ML lib states its application in its own id -
    // lib-ml-{t|l}-{domain}-{name}, where domain is voice, text, image, sensor
    // or tabular. The ML tabs group by that, so the heading a row is drawn under
    // is READ OFF THE ROW and there is no second list of applications to keep in
    // step with the names. A row that is not an ML lib has no application; every
    // such row sits in one unnamed run, which is every tab but the two ML ones.
    private val mlApplication = Regex("^lib-ml-[tl]-([a-z0-9]+)-")
    private fun applicationOf(id: String): String? =
        mlApplication.find(id)?.groupValues?.get(1)

    // #642: THE LIBS TAB'S TABLES, and not a second grouping mechanism.
    //
    // An APP is filed by `app_categories` (below), derived from the SuperApp's Cloud > Apps tile
    // groups. A LIB has no tile there, and the launcher classifier (the old
    // app grouping) returned nothing for every one of them, so all 46 rows fell
    // into ONE unnamed run: the flat list. So the fleet data declares each lib's category as the SAME
    // (heading, order) pair, and [shelfOf] hands it to the code that already
    // draws the Apps tables. Nothing below this line knows a lib from an app.
    //
    // DATA, both directions: the categories, their order and their membership
    // are `lib_apks.categories` in ab_cloud-libs-shared/lib-apks/build.json,
    // carried here by regen.sh in the same {id,label,members} shape as the
    // groups. Adding a lib or a whole category is that edit and nothing else —
    // no label, id or count is written here. A lib no category lists has no
    // shelf and heads "Other", exactly like an app the launcher does not file.
    private val libShelves: Map<String, AppStoreHost.Shelf> by lazy {
        val filed = HashMap<String, AppStoreHost.Shelf>()
        fleetObjects("lib_categories").forEachIndexed { index, category ->
            // The ORDER key is the declaration's own index, zero-padded so it
            // still sorts as a string beside the host's folder orders.
            val shelf = AppStoreHost.Shelf(
                category.optString("label", category.getString("id")), "%03d".format(index))
            val members = category.optJSONArray("members")
            for (i in 0 until (members?.length() ?: 0))
                members?.optString(i)?.takeIf { it.isNotEmpty() }?.let { filed[it] = shelf }
        }
        filed
    }

    /** The shelf a row is filed on: its declared lib category, else its declared app
     *  category (`app_categories`, DERIVED by regen.sh from the SuperApp's Cloud > Apps
     *  tile groups: same titles, same order, each app in the group that opens it, the rest
     *  in a declared "Other"). ONE lookup, so the heading drawn over a run and the key that
     *  orders it cannot read different answers. The launcher's classification is NOT
     *  consulted: that was a second category assignment, and it filed apps elsewhere. */
    private fun shelfOf(app: Fleet.App): AppStoreHost.Shelf? = libShelves[app.id] ?: appShelves[app.id]

    /** #2359 a web app's category: the shelf of the fleet row whose label is its slug, the same one the Apps list files it on. */
    private fun webAppShelf(slug: String): Pair<String, String>? = fleet.firstOrNull { it.label == slug }
        ?.let { appShelves[it.id] }?.let { it.order to it.heading }

    /** Position of an app inside its category = its tile's position on the SuperApp page. */
    private val appRank: Map<String, Int> by lazy {
        val rank = HashMap<String, Int>()
        fleetObjects("app_categories").forEach { category ->
            val members = category.optJSONArray("members")
            for (i in 0 until (members?.length() ?: 0)) members?.optString(i)?.takeIf { it.isNotEmpty() }?.let { rank[it] = i }
        }
        rank
    }

    private val appShelves: Map<String, AppStoreHost.Shelf> by lazy {
        val filed = HashMap<String, AppStoreHost.Shelf>()
        fleetObjects("app_categories").forEachIndexed { index, category ->
            val shelf = AppStoreHost.Shelf(
                category.optString("label", category.getString("id")), "%03d".format(index))
            val members = category.optJSONArray("members")
            for (i in 0 until (members?.length() ?: 0))
                members?.optString(i)?.takeIf { it.isNotEmpty() }?.let { filed[it] = shelf }
        }
        filed
    }

    /** The heading a row is drawn under: its ML application (#405) when its
     *  name declares one, else its shelf, else none. */
    private fun headingOf(app: Fleet.App): String? =
        applicationOf(app.id)?.replaceFirstChar { it.uppercase() } ?: shelfOf(app)?.heading

    // Tabs are a VIEW over the fleet: one per group data/regen.sh declares, in
    // its declared order, holding the members it lists and skipping a group with
    // no rows - never a hardcoded list here. Sorted at this single point rather
    // than at each call site: the rows, the detail pane and the copy dump all
    // read these lists, so ordering here orders the whole page. Heading first
    // (ML application, else the shelf's declared order; unshelved rows last),
    // then display name (#334), so each heading is one contiguous run and
    // the list can head it with a single pass and no regrouping.
    private val tabs by lazy {
        // #1681 the ONE classifier both tabs ask (StoreMembership): Cloud holds exactly what it files on Cloud.
        val everyRow = StoreMembership.cloudRows(fleet + references, StoreMembership.fleetPackages(fleet)).associateBy { it.id }
        // #2336 a group that declares `moved_to` is not a Store tab: its libs belong to that app now.
        fleetObjects("groups").filter { it.optString("moved_to").isEmpty() }.map { group ->
            val members = group.optJSONArray("members")
            val rows = (0 until (members?.length() ?: 0))
                .mapNotNull { index -> members?.optString(index)?.let(everyRow::get) }
            Tab(group.getString("id"), group.optString("label", group.getString("id")), group.optString("blurb"),
                rows.sortedWith(compareBy(
                    { applicationOf(it.id) ?: shelfOf(it)?.order ?: UNSHELVED },
                    { appRank[it.id] ?: 0 },
                    { it.label.lowercase() })),
                group.optString("build_time_libs"))
        }.filter { it.rows.isNotEmpty() }
    }

    private val main = Handler(Looper.getMainLooper())

    // ── the page's state ──────────────────────────────────────────────────────
    // Last known state per app, kept so the filter chips can re-slice the list
    // WITHOUT re-hitting the network - re-checking 24 libs to hide 21 of them
    // would make filtering slower than scrolling.
    private val states = mutableStateMapOf<String, Fleet.State>()
    /** #2049 a missing app's published asset Last-Modified (epoch ms), probed with its check: the row's date when not installed. */
    private val publishedAt = mutableStateMapOf<String, Long>()
    /** #774 the cache stage per app: StoreStages owns the logic; this only draws. */
    private val stages = mutableStateMapOf<String, StoreStages.Stage>()
    /** Apps whose network check is in flight (their meta line says "checking…"). */
    private val checking = mutableStateMapOf<String, Boolean>()
    /** #2141 when each app's status was last confirmed (epoch s): restored from [ReleasesCache] at open, then moved by every successful check. */
    private val stateAt = mutableStateMapOf<String, Long>()
    /** #2141 an app whose last re-check failed: its error (its previous status stays on screen); cleared by its next good check. */
    private val recheckErrors = mutableStateMapOf<String, String>()
    private val expanded = mutableStateMapOf<String, Boolean>()
    private var tab by mutableIntStateOf(0)
    /** #1405 the Ventoy tab is open (it is drawn by [ventoy], not a group's rows). */
    private var ventoyOpen by mutableStateOf(false)
    private val ventoy = com.diegonmarcos.superapp.appstore.ventoy.VentoyPage(this)
    /** #1547 the Fleet Data tab is open (drawn in place by the host's [fleetDataPane], like Ventoy: same scaffold, same insets). */
    private var fleetOpen by mutableStateOf(false)
    /** #2359 the WebApps tab is open (drawn by [StoreWebAppsPage], not a group's rows). */
    private var webAppsOpen by mutableStateOf(false)
    /** The Ventoy tab's place on the strip: right after the declared group, or -1 when this host declares none. */
    private val ventoyBar: Int get() = BuildConfig.VENTOY_AFTER_GROUP.takeIf { it.isNotEmpty() }
        ?.let { g -> tabs.indexOfFirst { it.id == g }.let { if (it < 0) -1 else it + 1 } } ?: -1
    private var filter by mutableIntStateOf(0)
    /** Bumped when the page comes back to the front: the bar re-reads the device. */
    private var resume by mutableIntStateOf(0)
    /** The About/Details sheets, newest on top (a lib's own About opens over its app's). */
    private val details = mutableStateListOf<Pair<Fleet.App, Fleet.State?>>()
    /** #redesign the Perms/Routes/Libs inspect sheets open over the page, newest on top. */
    private val inspect = mutableStateListOf<Inspect>()

    /** Which per-app inspect sheet is open (About is the existing [details] stack, [ApkDetailSheet]). */
    private sealed class Inspect(val app: Fleet.App) {
        class Perms(app: Fleet.App) : Inspect(app)
        class Routes(app: Fleet.App) : Inspect(app)
        class Libs(app: Fleet.App) : Inspect(app)
        class Access(app: Fleet.App) : Inspect(app)
    }
    /** A row to scroll to (opened from the progress line). */
    private var scrollTarget by mutableStateOf<String?>(null)
    private var downgrade by mutableStateOf<Downgrade?>(null)
    private var stopNoChannel by mutableStateOf<Fleet.App?>(null)
    @Volatile private var composed = false
    private val rowTops = HashMap<String, Float>()
    private var columnTop = 0f

    /** The progress watch (#1524: it only ticks the status area; the Activity panel draws every job). */
    private val progress by lazy { StoreProgressPanel() }

    // amber, green, grey, red, orange, blue
    private val cUp = 0xFF48BB78.toInt(); private val cUpd = 0xFFED8936.toInt()
    private val cMiss = 0xFF63B3ED.toInt(); private val cBlk = 0xFFF56565.toInt()
    private val cErr = 0xFFECC94B.toInt(); private val cDim = Ink.DIM

    override fun palette(): KitPalette = StoreSearchPage.palette(requireContext())

    // #878 who uses which lib: data/lib-consumers.json (its `group` names the tab that carries the
    // two sections), generated by data/regen.sh from every app's build.json and manifests
    // (cloud-android-lib-consumers.py). Nothing here knows a lib or an app by name.
    private val libConsumers by lazy {
        runCatching { JSONObject(String(Base64.decode(BuildConfig.LIB_CONSUMERS_B64, Base64.DEFAULT))) }
            .getOrElse { JSONObject() }
    }

    /** The question the downgrade gate asks the person, and the way to answer it. */
    private class Downgrade(val app: Fleet.App, val candidate: Long, val installed: Long, val answer: (Boolean) -> Unit)

    /** #812 Opening the Store is reading the badge: it clears. A later chain
     *  that still finds updates pending posts it again. */
    override fun onResume() {
        super.onResume()
        resume++
        context?.let { c -> runCatching { StoreAuto.onPending(c.applicationContext, 0) } }
        // #1736 another fleet app asked for this app's About sheet (StoreAbout): open it over the page.
        StoreAbout.appFor(fleet, StoreAbout.take())?.let { app -> details.add(app to states[app.id]) }
        // #858 back in front: resolve handed-over installs and show a prompt
        // that is still pending again, then repaint the rows.
        context?.applicationContext?.let { c ->
            thread(name = "store-install-watch") {
                // #1735 our stale installer sessions are reclaimed as the Store comes up, and harder when the budget is spent,
                // so "Install all" never starts against a cap the last run filled.
                runCatching {
                    com.diegonmarcos.superapp.updater.install.InstallSessions.reapOwn(c,
                        aggressive = com.diegonmarcos.superapp.updater.install.InstallSessions.openCount(c) >=
                            com.diegonmarcos.superapp.updater.install.InstallSessions.BUDGET_CAP)
                }
                // Repaint only when a handover was resolved: the first resume
                // must not jump ahead of #857's updates-first refresh.
                if (runCatching { StoreInstallWatch.onForeground(c, fleet) }.getOrDefault(false))
                    main.post { if (isAdded && composed) checkAll(c, current(), force = true) }
            }
        }
    }

    /**
     * THE DOWNGRADE GATE'S UI, and the only place that shows one.
     *
     * Called on [Fleet.commit]'s caller thread — always a background
     * `fleet-install-*`/`fleet-update-all` thread here, never main. Posts the
     * confirmation to the main thread and BLOCKS this one on a latch until
     * the human answers, because [Fleet.DowngradePolicy.allowDowngrade] is a
     * synchronous question: [Fleet.commit] cannot proceed past it either way
     * without an answer.
     *
     * FAIL CLOSED. If the page is gone (the app was backgrounded or
     * killed mid-install) there is nothing to show and nobody to ask, so this
     * refuses rather than guessing — the same "no answer means no" the
     * unconditional default already enforces for every other caller.
     */
    private fun confirmDowngrade(app: Fleet.App, candidateCode: Long, installedCode: Long): Boolean {
        if (!isAdded) return false
        val latch = java.util.concurrent.CountDownLatch(1)
        // No @Volatile needed: CountDownLatch's await()/countDown() pair
        // already establishes happens-before, same as any other latch-guarded
        // handoff between threads.
        var proceed = false
        main.post {
            if (!isAdded || !composed) { latch.countDown(); return@post }
            downgrade = Downgrade(app, candidateCode, installedCode) { yes ->
                proceed = yes; downgrade = null; latch.countDown()
            }
        }
        latch.await()
        return proceed
    }

    // ── the page ──────────────────────────────────────────────────────────────

    @Composable
    override fun Content() {
        val ctx = LocalContext.current
        val scroll = rememberScrollState()
        remember(ctx) { RemoteCache.ensure(ctx) }   // #2141 the persistent cache of every remote view
        DisposableEffect(Unit) {
            composed = true
            progress.attach()
            cloudPage = StoreCloudNav.resolve(StorePages.page(StoreCloudNav.SECTION, StoreCloudNav.RELEASES))
            val stopPages = StorePages.observe(StoreCloudNav.SECTION) { p -> main.post { cloudPage = StoreCloudNav.resolve(p) } }
            // THE ONLY PLACE Fleet.downgradePolicy IS EVER ASSIGNED.
            //
            // #496: Fleet.commit refuses a downgrade unconditionally by default —
            // every caller that never touches this var keeps that exact
            // behaviour (background workers, other constellation-hosting apps
            // that never open this page). Assigning it here, scoped to exactly
            // while this page is visible, is deliberate: a policy that shows a
            // dialog needs a live screen to show it on, and one that outlived
            // this page would fire from a LATER background pass with no
            // screen to draw on — see confirmDowngrade's own fail-closed note.
            Fleet.downgradePolicy = Fleet.DowngradePolicy { app, candidateCode, installedCode ->
                confirmDowngrade(app, candidateCode, installedCode)
            }
            onDispose {
                stopPages()
                composed = false
                progress.detach()
                // Restore the unconditional-refuse default the moment this page is
                // no longer visible. Any downgrade a background pass hits after this
                // must be refused, not asked — there is nothing left to ask it on.
                Fleet.downgradePolicy = Fleet.DowngradePolicy { _, _, _ -> false }
                downgrade?.answer?.invoke(false)
            }
        }
        val shown = tabs.getOrNull(tab)
        // #857/#861 Wi-Fi + Auto-update: pending updates download on their own
        // max-priority queue (appstore-priority.json), fully async. The check
        // never waits on it: it runs now, always, and always settles.
        LaunchedEffect(tab) {
            shown?.rows?.takeIf { it.isNotEmpty() }?.let { rows ->
                // #1517 A tab switch ASKS: the updates-first chain starts at most once per TTL, and the check is answered from the
                // TTL cache. Neither touches a running download (the engine owns it).
                StorePriority.startUpdatesAsync(ctx, fleet)
                checkAll(ctx, rows, force = false)
            }
        }
        LaunchedEffect(scrollTarget) {
            val id = scrollTarget ?: return@LaunchedEffect
            withFrameNanos { }   // the opened row has been laid out
            rowTops[id]?.let { scroll.animateScrollTo((it - columnTop).toInt().coerceAtLeast(0)) }
            scrollTarget = null
        }

        // #2141 the last known statuses are drawn at once from disk, with their time; the live pass below replaces them as it answers.
        LaunchedEffect(Unit) {
            val r = withContext(kotlinx.coroutines.Dispatchers.IO) { ReleasesCache.restore() } ?: return@LaunchedEffect
            for ((id, st) in r.states) if (states[id] == null) { states[id] = st; stateAt[id] = r.at }
        }
        val pane = StorePages.fleetDataPane
        if (cloudPage == StoreCloudNav.RELEASES && fleetOpen && pane != null) {
            // The Fleet Data pane scrolls itself (tabs + lazy grid), so it takes the rest of the page after the caption and strip
            // instead of sitting inside the page scroll (a lazy list cannot measure in unbounded height). Same padding as the other tabs.
            Column(Modifier.fillMaxSize().padding(sdp(StoreDensity.S12))) {
                if (!StorePages.hostDrawsStrip) StoreCloudNav.Fallback(cloudPage) { StorePages.select(StoreCloudNav.SECTION, it) }
                StoreCaption((tabs.map { "${it.rows.size} ${it.label}" } + "superapp is the fleet manager").joinToString(" · "))
                TabBar()
                pane(STORE_AUTHORITY, Modifier.weight(1f).fillMaxWidth())
            }
        } else if (cloudPage == StoreCloudNav.QUEUE) {
            // #2337 the two queues scroll their own list under a fixed summary, tabs and controls
            Column(Modifier.fillMaxSize().padding(sdp(StoreDensity.S12))) {
                if (!StorePages.hostDrawsStrip) StoreCloudNav.Fallback(cloudPage) { StorePages.select(StoreCloudNav.SECTION, it) }
                StoreQueuePage(onDetails = { pkg ->
                    fleet.firstOrNull { it.pkg == pkg }?.let { app ->
                        StorePages.select(StoreCloudNav.SECTION, StoreCloudNav.RELEASES); cloudPage = StoreCloudNav.RELEASES; openDetail(app)
                    } ?: openApp(ctx, pkg)
                }, modifier = Modifier.weight(1f))
            }
        } else
        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(sdp(StoreDensity.S12))
            .onGloballyPositioned { columnTop = it.positionInRoot().y }) {
            // No title line: the host's toolbar names the page ("Store") and its
            // tab strip names this subpage, both from their one declaration in
            // build.json. A third copy here is how the old "Constellation
            // AppStore" heading outlived the rename it described.
            // #2141 the top sub-pages. Releases is this page as it always was; Workflow is the #2131 second row; Drive is new.
            if (!StorePages.hostDrawsStrip) StoreCloudNav.Fallback(cloudPage) { StorePages.select(StoreCloudNav.SECTION, it) }
            val openFeed = feedOpen
            if (StoreCloudNav.isWorkflow(cloudPage)) StoreSubRow.Page(cloudPage, subApps)
            else if (StoreCloudNav.isDrive(cloudPage)) { drive.tab = if (cloudPage == StoreCloudNav.PROCESSES) DriveState.PROCESSES else DriveState.OVERVIEW; DrivePage.Content(drive, fleet.map { it.pkg }.toSet()) }
            else if (openFeed != null) StoreFeedPanels.Page(openFeed, onBack = { feedOpen = null }) else {
            // #2454 the WebApps tab states when ITS figures were measured; the fleet's "as of" is another read
            if (!webAppsOpen) ReleasesStale()
            StoreCaption((tabs.map { "${it.rows.size} ${it.label}" } + "superapp is the fleet manager").joinToString(" · "))
            TabBar()
            // Each blurb is data beside its group, so the caption naming the out-of-process engines moves
            // with the engines. (#896.3: Apps Mesh left this page for Access, so every tab is a group.)
            if (webAppsOpen) StoreWebAppsPage.Content(ctx, ::webAppShelf) { key, title, count, content -> GroupHeader(key, title, count, content) }
            else if (ventoyOpen && ventoyBar >= 0) ventoy.Content(ctx)
            else if (shown != null) FleetPage(ctx, shown.rows, shown.blurb, shown.id == libConsumers.optString("group"), shown.buildTimeLibs)
            }
        }

        details.lastOrNull()?.let { (app, state) ->
            ApkDetailSheet.Sheet(app, state, { details.removeAt(details.lastIndex) }, { details.add(it to null) })
        }
        // #redesign the inspect sheets (Perms/Routes/Libs), newest on top, each over the page.
        inspect.lastOrNull()?.let { top ->
            val close = { inspect.removeAt(inspect.lastIndex); Unit }
            when (top) {
                is Inspect.Perms -> StoreInspect.Perms(top.app, close)
                is Inspect.Routes -> StoreInspect.Routes(top.app, close)
                is Inspect.Libs -> StoreInspect.Libs(top.app, close)
                is Inspect.Access -> StoreInspect.Access(top.app, close)
            }
        }
        downgrade?.let { d ->
            AlertDialog(
                onDismissRequest = {},
                properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
                modifier = Modifier.testTag("store-downgrade"),
                title = { Text("Downgrade — ${d.app.label}") },
                text = {
                    Text("This moves the device BACKWARDS:\n\n" +
                        "  installed   versionCode ${d.installed}\n" +
                        "  available   versionCode ${d.candidate}\n\n" +
                        "The available build is OLDER than what is on this device. Proceeding " +
                        "installs it anyway. Refusing is the safe choice and is what happens by " +
                        "default — only continue if you mean to roll back.")
                },
                dismissButton = { com.diegonmarcos.superapp.uikit.KitTextButton(onClick = { d.answer(false) }) { Text("Cancel (recommended)") } },
                confirmButton = { com.diegonmarcos.superapp.uikit.KitTextButton(onClick = { d.answer(true) }) { Text("Install anyway") } },
            )
        }
        stopNoChannel?.let { app ->
            AlertDialog(
                onDismissRequest = { stopNoChannel = null },
                title = { Text(FleetActions.label(ctx, "stop") + " — " + app.label) },
                text = { Text(ctx.getString(R.string.store_fleet_stop_no_channel)) },
                confirmButton = {
                    com.diegonmarcos.superapp.uikit.KitTextButton(onClick = {
                        stopNoChannel = null
                        Fleet.installedId(ctx, app)?.let { pkg ->
                            runCatching { startActivity(PhoneAppActions.appInfo(pkg)) }
                                .onFailure { Toast.makeText(ctx, "${app.label}: ${it.message}", Toast.LENGTH_LONG).show() }
                        }
                    }) { Text(FleetActions.label(ctx, "app_settings")) }
                },
            )
        }
    }

    // ── tabs: one per declared group ──────────────────────────────────────────
    /**
     * A declared group is a TYPE OF APK: Apps, Libs, Lite-ML, Tiny-ML partition the fleet, and
     * picking one narrows what the page is showing you, so they are the segmented `tab` style (#671/#732).
     * Perms and Apps Mesh used to be a second line of page chips; they are a bottom-nav page now (#896.3
     * Access), so this page is one line. The Commits and CI-CD feeds are panels under the action buttons
     * ([StoreFeedPanels]; the Feed destination moved into this page).
     *
     * The strip itself is [StoreTabs.Bar], the same builder Phone draws with. WHICH TABS EXIST is
     * not written here: it is the declared groups.
     */
    @Composable
    private fun TabBar() {
        val groupTab = rememberStoreControls().groupTab
        // The strip is the declared groups, plus the non-group tabs injected right after Libs: Ventoy (#1405, the store's
        // build.json `ventoy.after_group`; a host that declares none — SuperApp's embedded Store — has no such tab) and, on the
        // provider-hosting Store only, Fleet Data (#1547, the dataset browser). Each strip slot carries its kind (a group index,
        // or KIND_VENTOY / KIND_FLEETDATA), so no index arithmetic decides what a tap means.
        val vb = ventoyBar
        val slots = StoreStrip.slots(tabs.map { it.label }, vb, BuildConfig.VENTOY_LABEL, tabs.indexOfFirst { it.id == ANCHOR_GROUP },
            hostsStoreProvider(), FLEET_DATA_LABEL,
            BuildConfig.WEBAPPS_AFTER_GROUP.takeIf { it.isNotEmpty() }?.let { g -> tabs.indexOfFirst { it.id == g } } ?: -1, BuildConfig.WEBAPPS_LABEL)
        val labelList = slots.map { it.label }
        val kinds = slots.map { it.kind }
        val controls = labelList.map { StoreControls.Control(it, "", groupTab) }
        val selectedBar = if (webAppsOpen) kinds.indexOf(StoreStrip.KIND_WEBAPPS) else if (fleetOpen) kinds.indexOf(KIND_FLEETDATA) else if (ventoyOpen && vb >= 0) kinds.indexOf(KIND_VENTOY) else kinds.indexOf(tab)
        StoreTabs.Bar(listOf(controls), selectedBar) { index ->
            if (kinds[index] != KIND_SEPARATOR) webAppsOpen = kinds[index] == StoreStrip.KIND_WEBAPPS
            when (val k = kinds[index]) {
                StoreStrip.KIND_WEBAPPS -> { fleetOpen = false; ventoyOpen = false }
                KIND_VENTOY -> { fleetOpen = false; ventoyOpen = true }
                KIND_FLEETDATA -> { ventoyOpen = false; fleetOpen = true }
                KIND_SEPARATOR -> Unit
                else -> { ventoyOpen = false; fleetOpen = false; if (tab != k) { tab = k; filter = 0 } }
            }
        }
    }

    /** #2141 Releases' as-of line and the non-blocking banner of the apps whose re-check failed (their last known status stays in their rows). */
    @Composable
    private fun ReleasesStale() {
        var now by remember { mutableStateOf(System.currentTimeMillis() / 1000) }
        LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(15_000); now = System.currentTimeMillis() / 1000 } }
        val oldest = stateAt.values.minOrNull()
        val busy = checking.isNotEmpty()
        if (oldest != null || busy) Text(StoreStale.asOf(now, oldest) + if (busy) " · refreshing…" else if (recheckErrors.isNotEmpty()) " · refresh failed" else "",
            color = Ink.DIM.ink(), fontSize = StoreDensity.T_CAPTION.sp, modifier = Modifier.testTag("store-releases:asof"))
        if (recheckErrors.isNotEmpty()) {
            val first = recheckErrors.entries.first()
            Text("${recheckErrors.size} app(s) could not be re-checked, so their last known status is shown (${first.key}: ${first.value}).",
                color = 0xFFED8936.toInt().ink(), fontSize = StoreDensity.T_CAPTION.sp, modifier = Modifier.testTag("store-releases:banner"))
        }
    }

    /** True on the app that actually hosts the Cloud Store data provider (so SuperApp's embedded Store shows no Fleet Data tab). */
    private fun hostsStoreProvider(): Boolean = StorePages.fleetDataPane != null && runCatching {
        requireContext().packageManager.resolveContentProvider(STORE_AUTHORITY, 0)?.packageName == requireContext().packageName
    }.getOrDefault(false)

    /** #2336 the owner of the moved groups, opened with its OPEN action and the group's declared `moved_extras` (which page). */
    private fun openMlModels(ctx: Context) {
        val group = fleetObjects("groups").firstOrNull { it.optString("moved_to").isNotEmpty() } ?: return
        val to = group.optString("moved_to")
        val open = android.content.Intent("$to.OPEN").setPackage(to).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        group.optJSONObject("moved_extras")?.let { e -> e.keys().forEach { open.putExtra(it, e.optString(it)) } }
        runCatching { ctx.startActivity(open) }.onFailure { Toast.makeText(ctx, "Cloud SuperIntel is not installed", Toast.LENGTH_SHORT).show() }
    }

    /** A fleet app's detail (from the progress row): its group's tab, the row expanded and
     *  scrolled into view. An app no tab holds has no row to open. */
    private fun openDetail(app: Fleet.App) {
        val target = tabs.indexOfFirst { t -> t.rows.any { it.id == app.id } }
        if (target < 0) return
        ventoyOpen = false; fleetOpen = false; webAppsOpen = false
        tab = target; filter = 0; expanded[app.id] = true
        scrollTarget = app.id
    }

    @Composable
    private fun FleetPage(ctx: Context, list: List<Fleet.App>, blurb: String, hasLibSections: Boolean, buildTimeLibs: String) {
        StoreCaption(blurb)
        // The Store's one top bar (#565), shared with Phone Apps through [StoreBar]; only the three batch
        // verbs are this page's. Update all is `fleet`, which Fleet.parse built from `apps` alone:
        // reference rows are not in it, so the pass cannot fetch or fail on one.
        StoreBar.Bar(StoreBar.Verbs(
            checkAll = { checkAll(ctx) },
            installAll = { installMissing(ctx) },
            updateAll = { updateAll(ctx, "the whole fleet", fleet) },
            downloadAll = { downloadAll(ctx, fleet) },
            adoptAll = { adoptAll(ctx) },
        ), resume = resume)
        // #1744 Adopt all: make Cloud Store the installer of record of every fleet package installed elsewhere (pm set-installer
        // through the ADB owner), so they stop prompting. Never crashes with ADB down: the reason lands in each detail view.
        // (the button itself is on the Play Protect row of the bar above.) The last run's per-package refusals, never truncated:
        val adoptReport = remember(adoptTick) { StoreAdopt.lastReport }
        adoptReport.forEach { StoreCaption("Adopt refused - $it", tag = "store-adopt-failure") }
        // #2073 the refusal list is dismissable: Clear empties the last run's report (each package's detail line is untouched).
        if (adoptReport.isNotEmpty()) StoreBar.Button(ctx.getString(R.string.store_adopt_clear), Ink.GREY_FILL, { StoreAdopt.lastReport = emptyList(); adoptTick++ },
            tag = "store-adopt-clear", description = "Clear the Adopt all refusal list")
        // Feed moved into Cloud: Commits and CI-CD are two buttons with the action buttons, above the status row; each opens its own
        // page (StoreFeedPanels.Page, the Store's declared feeds). The Feed bottom-nav destination is gone.
        StoreFeedPanels.Buttons { feedOpen = it }
        // #1524 THE one Activity panel: every download and install, collapsed to one Overall line (Update all when idle).
        val toQueuePage = { StorePages.select(StoreCloudNav.SECTION, StoreCloudNav.QUEUE); cloudPage = StoreCloudNav.QUEUE }
        StoreActivityPanel(updates = states.values.count { it is Fleet.State.UpdateAvailable }, onUpdateAll = { updateAll(ctx, "the whole fleet", fleet) },
            onOpenQueue = { failed -> StoreQueueNav.openFailed = failed; toQueuePage() },
            onOpenHistory = { StoreQueueNav.openHistory = true; toQueuePage() })
        // The status area: declared vs installed and the updates' cached / to-download split, for the
        // whole fleet registry, from the checks already made. Re-read on every progress event.
        val snap = states.toMap()
        StoreTally.Area(listOf(progress.tick, snap, resume), { c -> tallyItems(c, snap) })
        // #2336 the Libs tab says where the ML libs went, with the way there.
        if (hasLibSections && fleetObjects("groups").any { it.optString("moved_to").isNotEmpty() })
            StoreBar.Button(ctx.getString(R.string.store_ml_moved), Ink.GREY_FILL, { openMlModels(ctx) }, tag = "store-ml-moved",
                description = "Open Cloud SuperIntel on Models, Specialists")
        if (list.isEmpty()) { StoreCaption("Nothing here yet."); return }
        // The Libs tab has two sections: the installable engines (this list, with
        // who binds each) and, below it, the libs that only compile in (info rows).
        if (hasLibSections) SectionHeading("Runtime engines — installable APKs")
        StoreRow.Summary(summaryOf(list))
        // Filter chips. With two dozen libs the answer to "too much scrolling" is
        // to stop scrolling: pick the slice you came for. Counts come from the
        // cached [states], so a chip is instant and never re-checks.
        // #793 the shared chip (StoreBar.Chip), the same one Apps Mesh filters with; the line is
        // StoreRow.Filters, the one the Phone page draws its state chips with.
        StoreRow.Filters(listOf("All", "⬆ Updates", "◯ Missing", "✓ Installed"), filter, { i -> if (filter != i) filter = i },
            tags = FILTER_TAGS)
        FleetList(ctx, list, hasLibSections)
        if (buildTimeLibs.isNotEmpty()) BuildTimeLibs(buildTimeLibs == "ml")
        if (tab == 0) RetiredSection(ctx)  // the first declared group (Apps) carries the retired apps; no group id is written here
    }

    /**
     * #1707 RETIRED: an app that left the fleet (appstore-retired-apps.json) and is still installed here stays on the page, marked
     * retired, with where its function lives now and an Uninstall; it is not offered for update and is gone from the page once removed.
     */
    @Composable
    private fun RetiredSection(ctx: Context) {
        var open by remember { mutableStateOf<String?>(null) }
        // re-read when the page resumes (progress.tick moves on every install/uninstall event)
        val gone = remember(progress.tick, resume) { runCatching { RetiredApps.installed(ctx) }.getOrDefault(emptyList()) }
        if (gone.isEmpty()) return
        SectionHeading("Retired")
        for (e in gone) {
            val isOpen = open == e.pkg
            StoreRow.Item(e.label, isOpen, { open = if (isOpen) null else e.pkg }, tag = "store-retired:${e.pkg}",
                dot = "✕", dotColor = cErr, meta = RetiredApps.meta(e), metaColor = cErr,
                quick = StoreQuick(ctx.getString(R.string.store_retired_uninstall), cBlk) { runCatching { Fleet.uninstall(ctx, e.pkg) } },
                headTag = "store-retired-head:${e.pkg}", metaTag = "store-retired-meta:${e.pkg}") {
                StoreCaption(RetiredApps.explain(e))
                Text(e.pkg, color = cDim.ink(), fontSize = StoreDensity.T_CAPTION.sp, fontFamily = FontFamily.Monospace)
                StoreRow.Actions(listOfNotNull(
                    StoreVerb(ctx.getString(R.string.store_retired_uninstall), cBlk, { runCatching { Fleet.uninstall(ctx, e.pkg) } }, "store-retired-uninstall:${e.pkg}"),
                    StoreVerb("Open ${e.replacementLabel.ifBlank { "replacement" }}", cMiss, { openReplacement(ctx, e.replacementPackage) },
                        "store-retired-open:${e.pkg}").takeIf { e.replacementPackage.isNotBlank() },
                ))
            }
        }
    }

    /** True when [app] belongs in the current filter. An app whose state has not
     *  landed yet only shows under "All" - guessing would flicker it in and out. */
    private fun inFilter(app: Fleet.App): Boolean = when (filter) {
        1 -> states[app.id] is Fleet.State.UpdateAvailable
        2 -> states[app.id] is Fleet.State.Missing
        3 -> states[app.id] is Fleet.State.Installed
        else -> true
    }

    @Composable
    private fun FleetList(ctx: Context, list: List<Fleet.App>, libSplit: Boolean) {
        val shown = list.filter { inFilter(it) }
        if (shown.isEmpty()) { StoreCaption("Nothing in this filter."); return }
        // One heading per run of rows sharing a heading. The list is already
        // sorted by heading, so a change of heading is the only place one can
        // belong. Unshelved rows sort last; once a list has had headings they
        // get their own "Other" so they do not read as part of the run above.
        var heading: String? = null
        // Don't mix ML libs with the others: on the Libs page the ML engines (the ml- rule
        // applicationOf already reads off the id) form their own run under their own header.
        val (ml, plain) = if (libSplit) shown.partition { applicationOf(it.id) != null } else emptyList<Fleet.App>() to shown
        for (app in plain + ml) {
            if (ml.isNotEmpty() && app === ml.first()) {
                SectionHeading("Machine-learning engines")
                heading = null
            }
            val here = headingOf(app) ?: if (heading != null) OTHER else null
            if (here != null && here != heading) StoreHeading(here, cUpd)
            heading = here
            FleetRow(ctx, app)
        }
    }

    /** The fleet registry as [StoreTally] items: PackageManager for installed, the checks' release sizes,
     *  the APK cache for what is already downloaded. Local reads only; called off the main thread. */
    private fun tallyItems(c: Context, snap: Map<String, Fleet.State>): List<StoreTally.Item> {
        val cache = StoreTally.cache(c)
        return fleet.map { app ->
            val id = Fleet.installedId(c, app)
            val pkg = id ?: app.pkg
            val s = snap[app.id]
            val release = when (s) {
                is Fleet.State.UpdateAvailable, is Fleet.State.Missing -> s.bytes.takeIf { it > 0 } ?: -1L
                else -> -1L
            }
            val update = s is Fleet.State.UpdateAvailable
            StoreTally.Item(
                installed = id != null,
                installedBytes = if (id != null) StoreTally.apkBytes(c, id) else -1L,
                releaseBytes = release,
                update = update,
                cachedBytes = if (update) StoreTally.cachedUpdate(cache, pkg, id?.let { StoreTally.installedCode(c, it) }) else -1L,
            )
        }
    }

    private fun summaryOf(list: List<Fleet.App>): String {
        val known = list.mapNotNull { states[it.id] }
        val upd = known.count { it is Fleet.State.UpdateAvailable }
        val miss = known.count { it is Fleet.State.Missing }
        val bytes = known.sumOf { it.bytes }
        return buildString {
            append("${list.size} total")
            if (known.size < list.size) append("  ·  ${list.size - known.size} checking")
            if (upd > 0) append("  ·  $upd update${if (upd == 1) "" else "s"}")
            if (miss > 0) append("  ·  $miss missing")
            if (bytes > 0) append("  ·  ${human(bytes)}")
        }
    }

    // ── one COLLAPSED row per app; the full card is one tap away ─────────────
    // Seven lines per entry x 24 libs was twelve screens of scrolling. The row
    // keeps what you scan by (state, name, version, size) and defers what you
    // only ever inspect (package, image, sha, links, permissions) into a detail
    // pane. Nothing is dropped - it moves behind the chevron.

    /** What one row draws, decided in one pure place from its state, its stage and whether a check is out. */
    private data class RowUi(
        val dot: String, val dotColor: Int, val meta: String, val metaColor: Int, val full: String, val fullColor: Int,
        val quick: Pair<String, Int>?, val error: StoreRowError.Look?,
        /** #2049 the previous row line (state · identity · stage), kept for the detail view and the parity check. */
        val oldMeta: String = meta,
        /** [meta] without the row's job, for when the job is drawn as [progress] on its own line. */
        val idleMeta: String = meta,
        val progress: StoreActivity.Item? = null,
    )

    /**
     * One state -> dot, collapsed meta line, quick button, full status line, error area; then the
     * #774 cache stages over it: a row with an APK in the cache, a verb running, or a stage that stopped
     * says THAT — "cached (ready to install)", "install did not finish: cancelled" (a running verb is a glyph only, #1524) —
     * and only the verbs [StoreStages.Stage.actions] allows are live. The quick button is always the
     * NEXT stage, so one tap takes over from exactly where a stage (or the auto chain) stopped.
     */
    private fun rowUi(ctx: Context, app: Fleet.App, s: Fleet.State?, stg: StoreStages.Stage?, isChecking: Boolean,
                      build: StoreRowLine.Build? = null): RowUi {
        var dot = "·"; var dotColor = cDim
        var meta = "checking…"; var metaColor = cDim
        var full = "checking…"; var fullColor = cDim
        var quick: Pair<String, Int>? = null
        var error: StoreRowError.Look? = null
        if (s != null) {
            val (glyph, color) = when (s) {
                is Fleet.State.Installed       -> "✓" to cUp
                is Fleet.State.UpdateAvailable -> "⬆" to cUpd
                is Fleet.State.Missing         -> "◯" to cMiss
                is Fleet.State.Blocked         -> "⛔" to cBlk
                is Fleet.State.Error           -> "⚠" to cErr
            }
            dot = glyph; dotColor = color

            // #631: ONE identity pattern, and neither line here composes it. Both
            // ask [FleetIdentity] — the collapsed row for the fields you scan by,
            // the expanded row for all three — so the version, the sha and the size
            // cannot come out in two shapes, and neither line can invent a field
            // this device could not source.
            fun identity(fields: Set<FleetIdentity.Field>) = FleetIdentity.of(app, s, fields)
            metaColor = color
            meta = listOf(when (s) {
                is Fleet.State.Installed       -> "installed"
                is Fleet.State.UpdateAvailable -> "update"
                is Fleet.State.Missing         -> "not installed"
                is Fleet.State.Blocked         -> if (app.id in catalogue) "reference · not installable" else "not published"
                is Fleet.State.Error           -> s.message
            }, if (s is Fleet.State.Blocked || s is Fleet.State.Error) "" else identity(FleetIdentity.SCAN))
                .filter { it.isNotEmpty() }.joinToString(FleetIdentity.SEP)

            fullColor = color
            val id = identity(FleetIdentity.FULL)
            val head = when (s) {
                is Fleet.State.Installed       -> "✓ up to date"
                is Fleet.State.UpdateAvailable -> "⬆ update available"
                is Fleet.State.Missing         -> "◯ not installed  ·  tap Install"
                is Fleet.State.Blocked         -> if (app.id in catalogue) "⛔ reference row — a third-party library with nothing to install" else "⛔ not published yet"
                is Fleet.State.Error           -> "⚠ ${s.message}"
            }
            full = if (s is Fleet.State.Blocked || s is Fleet.State.Error || id.isEmpty()) head
                   else head + FleetIdentity.SEP + id

            quick = when (s) {
                is Fleet.State.UpdateAvailable -> "⬆" to cUpd
                is Fleet.State.Missing         -> "⬇" to 0xFF2B6CB0.toInt()
                else                           -> null
            }
            error = StoreRowError.of(null, (s as? Fleet.State.Error)?.message)
        }
        if (stg != null) {
            val busy = stg.id == "downloading" || stg.id == "installing"
            // #1524 a running row shows at most a small status glyph; its progress is the Activity panel's alone.
            if (busy) { dot = if (stg.id == "downloading") "⬇" else "⚙"; dotColor = cUpd }
            if (!busy && (stg.cached != null || stg.failedAt != null)) {
                val color = if (stg.failedAt != null) cErr else cUpd
                meta = stg.text; metaColor = color
                full = stg.text; fullColor = color
            }
            // #831 a stopped stage: ⚠ mark, short meta, the whole reason in the row's error area.
            if (stg.failedAt != null) error = StoreRowError.of(stg.text, null)
            val verb = stg.actions.firstOrNull()
            when {
                verb == null -> quick = null
                // Install from a cached APK, or Clear: say which. Install with
                // nothing cached is the whole chain (#784) — the state already
                // drew ⬆ / ⬇ for it, and the tap runs the chain.
                stg.cached != null || verb == StoreStages.CLEAR -> quick =
                    (if (verb == StoreStages.INSTALL && stg.failedAt == StoreStages.INSTALL)
                        StoreInstallWatch.load(ctx).retryLabel else FleetActions.label(ctx, verb)) to
                    (if (verb == StoreStages.INSTALL) 0xFF7C3AED.toInt() else 0xFF4A4A55.toInt())
            }
        }
        if (error != null) {
            dot = error.glyph; dotColor = cErr
            meta = error.meta; metaColor = cErr
        }
        val oldMeta = meta
        var idleMeta = meta
        // #2049 the row line: {queue status} {Installed / Not installed / Update available} {HH:mm dd-MM-yy} {version} {size}.
        // The fields it no longer carries (declared code, apk build, sha, silent) are the detail view's StoreRowLine.moved line.
        val word = when (s) {
            is Fleet.State.Installed       -> ctx.getString(R.string.store_row_installed)
            is Fleet.State.UpdateAvailable -> ctx.getString(R.string.store_row_update_available)
            is Fleet.State.Missing         -> ctx.getString(R.string.store_row_not_installed)
            else                           -> null
        }
        if (s != null && word != null) {
            val b = build ?: StoreRowLine.Build()
            val q = if (error != null) StoreRowError.META
                    else StoreRowLine.queue(stg?.id, stg?.text, stg?.failedAt, stg?.cached != null, StoreJobs.board.row(app.pkg))
            val name = when (s) {
                is Fleet.State.Installed       -> s.versionName
                is Fleet.State.UpdateAvailable -> s.versionName ?: b.installedName
                else                           -> null
            }
            meta = StoreRowLine.row(q, word, StoreRowLine.builtAtMs(b), StoreRowLine.version(name, app.declaredVersionName), s.bytes)
            idleMeta = StoreRowLine.row(null, word, StoreRowLine.builtAtMs(b), StoreRowLine.version(name, app.declaredVersionName), s.bytes)
        }
        if (isChecking) { meta = "checking…"; metaColor = cDim; idleMeta = meta }
        return RowUi(dot, dotColor, meta, metaColor, full, fullColor, quick, error, oldMeta, idleMeta)
    }

    @Composable
    private fun FleetRow(ctx: Context, app: Fleet.App) {
        // THE Store row (StoreRow), the same card and head the Phone page draws.
        val s = states[app.id]
        val stg = stages[app.id]
        val build = remember(s, stg) { buildOf(ctx, app, s) }
        val ui = queued(rowUi(ctx, app, s, stg, checking[app.id] == true, build), queueOffer(app.pkg), stg)
        val open = expanded[app.id] == true
        // #1744 the row is ONE line in every tab. #2049 the next-update marker ("silent" / "prompts") moved off the row into the
        // detail view's moved-fields line (store-detail-moved), next to the full "Next update: ..." text and why.
        val marker = remember(stg, adoptTick) { StoreAdopt.marker(nextUpdateLine(ctx, app)) }
        StoreRow.Item(app.label, open, { expanded[app.id] = !open },
            Modifier.onGloballyPositioned { rowTops[app.id] = it.positionInRoot().y }, tag = "store-row:${app.id}",
            dot = ui.dot, dotColor = ui.dotColor, meta = ui.meta, metaColor = ui.metaColor,
            // The per-app action, on the collapsed row on purpose: updating ONE app is the common case, and
            // making it expand-then-tap would cost two taps for the thing people do most.
            quick = ui.quick?.let { (label, fill) -> StoreQuick(label, fill) { next(ctx, app) } },
            headTag = "store-head:${app.id}", metaTag = "store-meta:${app.id}", dotTag = "store-dot:${app.id}",
            progress = ui.progress?.let {
                StoreProgress(it.percent, StoreRowLine.progress(it.percent, it.bytes, it.total, it.bytesPerSec, it.etaSec), cUpd, "store-progress:${app.id}")
            },
            below = {
                ui.error?.let { ErrorArea(ctx, app, it) }
                MigrationArea(ctx, app, stg)
            }) { FleetDetail(ctx, app, ui, stg, build, marker) }
    }

    /** #2432 The row's Install button is the queue entry's: its state and verb when the app is in a queue, Get when nothing is downloaded. */
    private fun queued(ui: RowUi, offer: StoreQueue.Offer, stg: StoreStages.Stage?): RowUi = when (offer.act) {
        StoreQueue.Act.GET -> if (stg?.cached != null && stg.actions.firstOrNull() == StoreStages.INSTALL) ui.copy(quick = StoreQueue.GET to 0xFF2B6CB0.toInt()) else ui
        StoreQueue.Act.NONE ->
            if (offer.progress != null && ui.error == null) ui.copy(quick = null, meta = ui.idleMeta, progress = offer.progress)
            else ui.copy(quick = null, meta = listOf(offer.state, ui.meta).joinToString(FleetIdentity.SEP))
        else -> ui.copy(quick = offer.button to 0xFF7C3AED.toInt(), meta = listOf(offer.state, ui.meta).joinToString(FleetIdentity.SEP))
    }

    /** #2049 what the device knows about the row's build: the installed package's name, code and update time; for a
     *  missing app the published asset's Last-Modified (probed once per state, off the main thread by the caller's check). */
    private fun buildOf(ctx: Context, app: Fleet.App, s: Fleet.State?): StoreRowLine.Build {
        val pkg = runCatching { Fleet.installedId(ctx, app) }.getOrNull()
        if (pkg != null) return runCatching {
            @Suppress("DEPRECATION") val pi = ctx.packageManager.getPackageInfo(pkg, 0)
            StoreRowLine.Build(pi.versionName, androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pi), pi.lastUpdateTime)
        }.getOrDefault(StoreRowLine.Build())
        return StoreRowLine.Build(publishedAtMs = if (s is Fleet.State.Missing) publishedAt[app.id] ?: 0L else 0L)
    }

    /** The assessed next-update line of an installed app (null when not installed or unreadable). */
    private fun nextUpdateLine(ctx: Context, app: Fleet.App): String? = runCatching {
        if (StoreStages.installedKey(ctx, app).isEmpty()) null
        else SilentReadiness.assess(ctx, app.pkg, null).line
    }.getOrNull()

    /**
     * SharedUidMigration: the one-time card for an app whose update changes its Linux uid.
     * Read again whenever the row's stage is (every check / verb repaints it), so each
     * step lights up as the device moves: backup on disk, old build gone, new one in.
     */
    @Composable
    private fun MigrationArea(ctx: Context, app: Fleet.App, stg: StoreStages.Stage?) {
        val rec = remember(stg) { SharedUidMigration.record(ctx, app.pkg)?.takeIf { !it.done } } ?: return
        val plan = SharedUidMigration.plan(app.pkg) ?: return
        val path = plan.backupPath(app.pkg)
        val installed = remember(stg) { StoreStages.installedKey(ctx, app) }
        val backup = remember(stg) { SharedUidMigration.backupOf(path, rec.backupStartedAt) }
        val waits = remember(stg) {
            SharedUidMigration.waitsFor(plan.order, app.pkg) { p -> SharedUidMigration.stillOld(ctx, p) }
        }
        fun repaint() { val s2 = StoreStages.stage(ctx, app, states[app.id]); main.post { stages[app.id] = s2 } }
        androidx.compose.foundation.layout.Box(Modifier.padding(start = sdp(StoreDensity.S12), end = sdp(StoreDensity.S12), bottom = sdp(StoreDensity.S8))) {
            SharedUidMigrationCard(app.pkg, app.label, rec, path, installed, backup, waits,
                onBackup = { thread(name = "migrate-backup-${app.id}") {
                    SharedUidMigration.backupStarted(ctx, app.pkg)
                    val m = SharedUidMigration.startBackup(ctx, app.pkg, path)
                    main.post { Toast.makeText(ctx, "${app.label}: $m", Toast.LENGTH_LONG).show() }
                    Thread.sleep(3_000); repaint()
                } },
                onUninstall = { runCatching { startActivity(SharedUidMigration.uninstallIntent(app.pkg)) } },
                onInstall = { runStage(ctx, app, StoreStages.INSTALL) },
                onOpen = { openApp(ctx, app.pkg) },
                onDone = { SharedUidMigration.dismiss(ctx, app.pkg); thread { repaint() } },
                onMigrate = { thread(name = "migrate-auto-${app.id}") {
                    val owner = plan.order.firstOrNull() ?: app.pkg
                    val h = SharedUidMigration.Hooks(
                        installedNow = { StoreStages.installedKey(ctx, app) },
                        archiveOk = { SharedUidMigration.archiveExists(ctx, owner, path) },
                        waitsFor = { SharedUidMigration.waitsFor(plan.order, app.pkg) { p -> SharedUidMigration.stillOld(ctx, p) } },
                        startBackup = {
                            SharedUidMigration.backupStarted(ctx, app.pkg)
                            val m = SharedUidMigration.startBackup(ctx, app.pkg, path)
                            main.post { Toast.makeText(ctx, "${app.label}: $m", Toast.LENGTH_LONG).show() }
                        },
                        uninstall = { runCatching { startActivity(SharedUidMigration.uninstallIntent(app.pkg)) } },
                        install = { runStage(ctx, app, StoreStages.INSTALL) },
                        open = { openApp(ctx, app.pkg) },
                        sleep = { Thread.sleep(it) },
                        progress = { repaint() },
                    )
                    val out = SharedUidMigration.runAuto(rec, h)
                    main.post { Toast.makeText(ctx, if (out == SharedUidMigration.Outcome.DONE) "${app.label}: migrated, restore in the app" else "${app.label}: migration timed out, use the steps", Toast.LENGTH_LONG).show() }
                } })
        }
    }

    /** #831 The row's error area: the WHOLE reason (folded when long, tap to
     *  expand) and the ways out — Retry (the quick button's own next stage, which
     *  the row hides on a failed one), APK↗ (the direct download in the browser,
     *  otherwise only behind the chevron) and, for a DNS failure, the DNS page. */
    @Composable
    private fun ErrorArea(ctx: Context, app: Fleet.App, look: StoreRowError.Look) {
        var folded by remember(app.id, look.error) { mutableStateOf(true) }
        Column(Modifier.padding(start = sdp(StoreDensity.S12), end = sdp(StoreDensity.S12), bottom = sdp(StoreDensity.S8))
            .testTag("store-error:${app.id}")) {
            Text(look.error + if (StoreRowError.foldable(look.error)) "  (tap to expand)" else "",
                color = cErr.ink(), fontSize = StoreDensity.T_META.sp,
                maxLines = if (folded) StoreRowError.FOLDED_LINES else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.tap { folded = !folded })
            androidx.compose.foundation.layout.Row(Modifier.padding(top = sdp(StoreDensity.S4))) {
                StoreBar.Button(StoreRowError.RETRY_BUTTON, cUpd, { next(ctx, app) }, tag = "store-error:retry:${app.id}")
                if (app.releaseUrl.isNotEmpty()) StoreBar.Button(StoreRowError.APK_BUTTON, Ink.GREY_FILL, {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(app.abiReleaseUrl.ifEmpty { app.releaseUrl }))) }
                }, tag = "store-error:apk:${app.id}")
                // DNS only for a DNS failure with a page to open.
                if (look.dnsButton && dnsPageIntent(ctx) != null)
                    StoreBar.Button(StoreRowError.DNS_BUTTON, Ink.GREY_FILL, { openDnsPage(ctx) }, tag = "store-error:dns:${app.id}")
            }
        }
    }

    /** The Intent that opens the host's DNS page, or null when there is none to
     *  open: [AppStoreHost.dnsPagePackage]'s launcher when the host names one
     *  (Cloud Store → SuperApp) and it is installed, else [AppStoreHost.launchActivity]. */
    private fun dnsPageIntent(ctx: Context): Intent? {
        if (AppStoreHost.dnsPageExtras.isEmpty()) return null
        val pkg = AppStoreHost.dnsPagePackage
        val base = if (pkg != null) ctx.packageManager.getLaunchIntentForPackage(pkg)
                   else AppStoreHost.launchActivity?.let { Intent(ctx, it) }
        return base?.apply {
            AppStoreHost.dnsPageExtras.forEach { (k, v) -> putExtra(k, v) }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
    }

    private fun openDnsPage(ctx: Context) {
        val intent = dnsPageIntent(ctx) ?: return
        runCatching { startActivity(intent) }
    }

    /** Everything the old always-visible card carried, now behind the chevron. */
    @Composable
    private fun FleetDetail(ctx: Context, app: Fleet.App, ui: RowUi, stg: StoreStages.Stage?,
                            build: StoreRowLine.Build = StoreRowLine.Build(), marker: String = "") {
        Column {
            // #2049 the fields the row line no longer carries (rule 16: moved, not lost): declared version and code, the
            // installed APK's build code, the sha and the next-update marker; then the previous row line itself.
            val s = states[app.id]
            val sha = when (s) { is Fleet.State.Installed -> s.sha12; is Fleet.State.UpdateAvailable -> s.remoteDigest12; else -> null }
                ?.takeIf { it.isNotBlank() && it.all { c -> c in "0123456789abcdefABCDEF" } }
            Text(ctx.getString(R.string.store_row_moved, StoreRowLine.moved(app.declaredVersionName, app.declaredVersionCode,
                    build.installedCode, sha, marker)),
                color = cDim.ink(), fontSize = StoreDensity.T_META.sp,
                modifier = Modifier.padding(bottom = sdp(StoreDensity.S4)).testTag("store-detail-moved:${app.id}"))
            if (ui.oldMeta.isNotBlank() && ui.oldMeta != ui.meta)
                Text(ctx.getString(R.string.store_row_status, ui.oldMeta), color = ui.metaColor.ink(), fontSize = StoreDensity.T_META.sp,
                    modifier = Modifier.padding(bottom = sdp(StoreDensity.S4)).testTag("store-detail-status:${app.id}"))
            // #1704 the full next-update text, always reachable here (rule 16: the row only folds it).
            remember(stg, adoptTick) { nextUpdateLine(ctx, app) }?.let { line ->
                Text("Next update: $line", color = (if (line == "silent") cDim else cErr).ink(), fontSize = StoreDensity.T_META.sp,
                    modifier = Modifier.padding(bottom = sdp(StoreDensity.S4)).testTag("store-detail-next-update:${app.id}"))
            }
            // #1744 the adopt outcome (or why it could not run, e.g. ADB down), from the last real attempt and read-back.
            remember(stg, adoptTick) { StoreAdopt.detailLine(app.pkg) }?.let { line ->
                Text(line, color = cDim.ink(), fontSize = StoreDensity.T_META.sp,
                    modifier = Modifier.padding(bottom = sdp(StoreDensity.S4)).testTag("store-detail-adopt:${app.id}"))
            }
            // The chip must offer the SAME bytes the updater would install, so it
            // uses the per-ABI asset too — handing an x86_64 user the arm64 APK is
            // the manual version of the bug Fleet.App.abiReleaseUrl fixes.
            val links = listOfNotNull(
                ("APK↗" to app.abiReleaseUrl).takeIf { app.releaseUrl.isNotEmpty() },
                ("GH↗" to app.repoUrl).takeIf { app.repoUrl.isNotEmpty() },
                ("PKG↗" to app.ghcrPage).takeIf { app.ghcrPage.isNotEmpty() })
            if (links.isNotEmpty()) androidx.compose.foundation.layout.Row {
                for ((label, url) in links) Text(label, color = cMiss.ink(), fontSize = StoreDensity.T_CAPTION.sp,
                    modifier = Modifier.tap { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
                        .padding(end = sdp(StoreDensity.S8), top = sdp(StoreDensity.S2), bottom = sdp(StoreDensity.S2)))
            }

            // A reference row has no package or image to show. What it has is what
            // the library is for, and nothing on it can be opened or removed.
            val reference = catalogue[app.id]
            if (reference != null) StoreCaption(reference.optString("description"))
            else Text(app.pkg + "  ·  " + app.image, color = cDim.ink(), fontSize = StoreDensity.T_CAPTION.sp, fontFamily = FontFamily.Monospace)
            runtimeCallers(app.id)?.let { StoreCaption("Called by ${it.size} at runtime (bound over IPC): ${it.joinToString(", ")}") }

            Text(ui.full, color = ui.fullColor.ink(), fontSize = StoreDensity.T_META.sp,
                modifier = Modifier.testTag("store-full:${app.id}").padding(top = sdp(StoreDensity.S2), bottom = sdp(StoreDensity.S4)))
            if (reference != null) return

            // #redesign Order, captions, colours and the two-line GROUPING are
            // appstore-fleet-actions.json; this only says what each declared id
            // DOES. Line 0 is install/lifecycle, line 1 open/inspect; a `│` rule
            // (dividerBefore) sets Open/Stop apart from the Perms/Routes/Libs/About
            // inspect set. Install⇄Uninstall is one toggle; Perms/Routes/Libs/About
            // open sub-sheets over the page (the nav bar and Back stay).
            // Each declared line is ONE visual row of weight-1 buttons (perLine = the line's own size,
            // never re-chunked), drawn by the SAME shared StoreRow.Actions the Phone page uses; the owner's
            // `│` rule is drawn before any button whose declaration carries dividerBefore. A null verb
            // (Install on an unpublished app) is dropped, so no slot draws an empty divider.
            val offer = queueOffer(app.pkg)
            for (line in FleetActions.rows(ctx)) {
                val drawn = line.mapNotNull { a -> rowAction(ctx, app, a, stg, offer)?.let { a to it } }
                if (drawn.isEmpty()) continue
                val dividers = drawn.mapIndexedNotNull { i, (a, _) -> i.takeIf { a.dividerBefore } }.toSet()
                StoreRow.Actions(drawn.map { it.second }, perLine = drawn.size, dividers = dividers)
            }
        }
    }

    // #878 who uses which lib
    private fun appNames(a: JSONArray?): List<String> = (0 until (a?.length() ?: 0)).map {
        a!!.getString(it).substringAfterLast('/').replace(Regex("^a[a-z]_"), "")
    }
    /** The apps that bind engine row [id] over IPC, or null when the data names none. */
    private fun runtimeCallers(id: String): List<String>? =
        appNames(libConsumers.optJSONObject("runtime")?.optJSONArray(id)).takeIf { it.isNotEmpty() }

    /** Section 2 of the Libs tab: every shared lib that is not an engine, and the same table for the
     *  ML libs on the Lite-ML tab (#1441: one table per page, never both). Not installable, so an info
     *  row each: name, what it is, the apps that compile it in. [ml] picks the generator's `ml` flag. */
    @Composable
    private fun BuildTimeLibs(ml: Boolean) {
        val group = LibsTable.parse(libConsumers, ml)
        if (group.isEmpty()) return
        SectionHeading("Build-time ${if (ml) "ML" else "shared"} libs — compiled in, nothing to install")
        StoreCaption("${group.size} libs, by category. Tap a lib for the apps that compile it in.")
        LibsTable.Page(libConsumers, ml, group = { key, title, count, content -> GroupHeader(key, title, count, content) })
    }

    /** A section or group separator: larger than a row title, with room above and below, so the
     *  headers stay prominent while the rows under them stay compact. */
    @Composable
    private fun SectionHeading(t: String) {
        Text(t, color = Ink.WHITE.ink(), fontSize = (StoreDensity.T_TITLE * 1.4f).sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = sdp(StoreDensity.S12 * 2), bottom = sdp(StoreDensity.S8)))
    }

    /** Each lib group's collapsed state, per user, in this app's prefs (keyed by the group's title). */
    private val groupPrefs by lazy { requireContext().getSharedPreferences("store_lib_groups", Context.MODE_PRIVATE) }
    private fun isCollapsed(key: String) = runCatching { groupPrefs.getBoolean(key, false) }.getOrDefault(false)
    private fun setCollapsed(key: String, v: Boolean) { runCatching { groupPrefs.edit().putBoolean(key, v).apply() } }

    /** A collapsible group header: chevron, title and count. Tapping toggles [content] and remembers it. */
    @Composable
    private fun GroupHeader(key: String, title: String, count: Int, content: @Composable () -> Unit) {
        var closed by remember(key) { mutableStateOf(isCollapsed(key)) }
        Text("${if (closed) "›" else "⌄"}  $title ($count)", color = cUpd.ink(), fontSize = (StoreDensity.T_TITLE * 1.25f).sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("store-group:$key").tap { closed = !closed; setCollapsed(key, closed) }
                .padding(top = sdp(StoreDensity.S12 * 2), bottom = sdp(StoreDensity.S8)))
        if (!closed) content()
    }

    /** The rows of the visible tab. Perms draws no batch actions, so it has none. */
    private fun current(): List<Fleet.App> = tabs.getOrNull(tab)?.rows.orEmpty()

    // ── concurrent status — one thread per app, independent + non-blocking ───
    private fun adoptAll(ctx: Context) {
        Toast.makeText(ctx, "Adopting fleet packages (installer of record)…", Toast.LENGTH_SHORT).show()
        thread(name = "fleet-adopt-all") {
            // #1792 a refused, fleet-signed package is reinstalled in place from its release (Cloud Store's own session)
            val rs = StoreAdopt.adopt(ctx, fleet.map { it.pkg }) { p -> fleet.firstOrNull { it.pkg == p } }
            val ok = rs.count { it.state == StoreAdopt.State.ADOPTED || it.state == StoreAdopt.State.ALREADY }
            val bad = StoreAdopt.failureLines(rs)
            StoreAdopt.lastReport = bad
            val why = rs.firstOrNull { it.state != StoreAdopt.State.ADOPTED && it.state != StoreAdopt.State.ALREADY }
            main.post {
                adoptTick++
                Toast.makeText(ctx, "Adopt: $ok of ${rs.size} are Cloud Store's" +
                    (if (bad.isNotEmpty()) "; ${bad.size} refused, listed under the bar (${bad.first().substringBefore(':')}: ${why?.state})" else why?.let { " - ${it.reason}" } ?: ""), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun checkAll(ctx: Context, list: List<Fleet.App> = current(), force: Boolean = true) {
        // #804 a Store refresh is an auto-chain trigger: what it is about to
        // show as pending is what the chain downloads and installs (gated by
        // the toggle and Wi-Fi only in the worker, like every other trigger).
        // #1517 Only the user's own refresh kicks it; a tab switch (force = false) never does.
        if (force) ConstellationWorker.kick(ctx, StoreAuto.TRIGGER_STORE_REFRESH)
        for (app in list) main.post { checking[app.id] = true }
        // #1517 One pass at a time, per-app checks cached for a short TTL and de-duplicated in flight; a check reads metadata only.
        // #2141 a check that has not answered in CHECK_WATCHDOG_MS stops saying "checking…": the row keeps its last known status and the banner says the re-check is still pending.
        for (app in list) main.postDelayed({
            if (checking.remove(app.id) != null) recheckErrors[app.label] = "no answer after ${CHECK_WATCHDOG_MS / 1000} s (the check is still running)"
        }, CHECK_WATCHDOG_MS)
        StoreChecks.pass(list) { app ->
            try {
                val fresh = StoreChecks.status(ctx, app, force)
                // #2141 a failed check never replaces a status that is already known: the known one stays, the error goes to the banner.
                val prev = states[app.id]
                val keep = ReleasesCache.keep(prev, fresh)
                val st = if (keep) prev!! else fresh
                if (!keep) ReleasesCache.record(app.id, fresh)
                val stg = StoreStages.stage(ctx, app, st)
                val at = publishedAtOf(app, st)
                val nowS = System.currentTimeMillis() / 1000
                // A filtered-out app still has a state worth recording, and it has no row to post to.
                main.post {
                    at?.let { publishedAt[app.id] = it }; states[app.id] = st; stages[app.id] = stg; checking.remove(app.id)
                    if (keep) recheckErrors[app.label] = (fresh as Fleet.State.Error).message else { recheckErrors.remove(app.label); stateAt[app.id] = nowS }
                }
            } catch (t: Throwable) {
                main.post { checking.remove(app.id); recheckErrors[app.label] = t.message ?: t.javaClass.simpleName }
            }
        }
    }

    /** #2049 the published asset's Last-Modified for a missing app (one HEAD, only when not installed), else null. */
    private fun publishedAtOf(app: Fleet.App, st: Fleet.State): Long? =
        if (st !is Fleet.State.Missing || app.releaseUrl.isEmpty()) null
        else runCatching { Fleet.releaseAsset(app) }.getOrNull()?.publishedAtMillis?.takeIf { it > 0L }

    /** The one size format, owned by [FleetIdentity] (#631) so the summary
     *  line and the progress line cannot drift from the row's own size. */
    private fun human(b: Long): String = FleetIdentity.human(b)

    /** The quick button: whatever stage comes next for this row. */
    private fun next(ctx: Context, app: Fleet.App) =
        runStage(ctx, app, if (StoreQueue.offer(StoreQueueControl.live.value, app.pkg).act == StoreQueue.Act.GET)
            stages[app.id]?.actions?.firstOrNull() ?: StoreStages.DOWNLOAD else StoreStages.INSTALL)

    /**
     * Run one #774 stage verb off the main thread, repainting the row from
     * [StoreStages.stage] twice a second while it runs (download %), then once
     * from the network when it ends. Download only fetches; Install is the whole
     * chain (#784) — Download if nothing installable is cached, install, Clear.
     */
    private fun runStage(ctx: Context, app: Fleet.App, verb: String) {
        thread(name = "fleet-$verb-${app.id}") {
            val ticker = thread(name = "fleet-$verb-tick-${app.id}") {
                try {
                    while (true) {
                        Thread.sleep(500)
                        val s = StoreStages.stage(ctx, app)
                        main.post { stages[app.id] = s }
                    }
                } catch (e: InterruptedException) { }
            }
            // #2337 a row tap asks again for what was stopped or paused in the queues
            if (verb != StoreStages.CLEAR) StoreQueueControl.ask(ctx, listOf(app.pkg))
            val done = when (verb) {
                StoreStages.DOWNLOAD -> StoreStages.download(ctx, app)
                StoreStages.INSTALL -> StoreStages.install(ctx, app, states[app.id])
                else -> StoreStages.clear(ctx, app)
            }
            ticker.interrupt()
            // #1744 an install through the Store adopts it when ADB is up (no-op, with the reason kept, otherwise)
            if (verb == StoreStages.INSTALL && done.failedAt == null) main.post { adoptTick++ }   // StoreStages.install already adopted it
            if (done.failedAt != null)
                main.post { Toast.makeText(ctx, "${app.label}: ${done.text}", Toast.LENGTH_LONG).show() }
            val st = StoreChecks.status(ctx, app, force = true)   // #1517 refreshes the TTL cache too
            val stg = StoreStages.stage(ctx, app, st)
            main.post { states[app.id] = st; stages[app.id] = stg }
        }
    }

    /** One declared row button. Null only for Install on an unpublished app,
     *  which has nothing to install. An id with no handler is still drawn and
     *  says so on tap — never a button that does nothing. */
    private fun rowAction(ctx: Context, app: Fleet.App, a: FleetActions.Action, stg: StoreStages.Stage?, offer: StoreQueue.Offer): StoreVerb? {
        val tag = "store-verb:${a.id}:${app.id}"
        fun verb(onClick: () -> Unit) = StoreVerb(a.label, a.color, onClick, tag)
        val installed = Fleet.installedId(ctx, app) != null
        // #2432 an install button is captioned by the queues: Get until the APK is downloaded, then its Install-queue entry's verb
        fun queuedVerb(verb: String): StoreVerb = stageVerb(ctx, app, a, verb, stg, tag).let { v ->
            val live = v.live && offer.act != StoreQueue.Act.NONE
            StoreVerb(offer.button, v.fill, v.onClick, v.tag, live = live, alpha = if (live) null else 0.35f)
        }
        return when (a.id) {
            "open" -> verb { openApp(ctx, Fleet.installedId(ctx, app) ?: app.pkg) }
            // #1588 Fetch = cache the apk ONLY (StoreStages' cache-only download, #774); Clear wipes the cache.
            "fetch" -> if (app.blocked) null else stageVerb(ctx, app, a, StoreStages.DOWNLOAD, stg, tag)
            // #1691 Clear is dimmed (with its reason) when nothing is cached, and reports the space it freed.
            "clear" -> if (app.blocked) null
                else if (StoreStages.cachedBytes(ctx, app) <= 0L) dimmed(ctx, app, a, tag, "nothing cached to clear")
                else stageVerb(ctx, app, a, StoreStages.CLEAR, stg, tag).let { v ->
                    StoreVerb(v.label, v.fill, { clearFreed(ctx, app) }, tag, live = v.live, alpha = v.alpha)
                }
            // #1691 Uninstall is its own button: the store's uninstall path (Fleet.uninstall, the system
            // confirm), dimmed with its reason when the package is absent.
            "uninstall" -> if (installed) verb {
                    runCatching { Fleet.uninstall(ctx, Fleet.installedId(ctx, app) ?: app.pkg) }
                        .onFailure { Toast.makeText(ctx, "Uninstall: ${it.message}", Toast.LENGTH_LONG).show() }
                } else dimmed(ctx, app, a, tag, "not installed, nothing to uninstall")
            // #1691 Install (Rule 16: kept after the five): the store queue install, dimmed when present (Update covers it).
            "install" -> if (installed) dimmed(ctx, app, a, tag, "already installed, use Update", StoreQueue.GET)
                else if (app.blocked) null
                else queuedVerb(StoreStages.INSTALL)
            // #1588 Update = fetch (reusing the cache when present) AND install, through the prompted
            // store queue (#1675), the same install path the toggle's Install uses.
            // #1675 Update and Install go through the store queue (StoreStages.install: the cached APK or a fetch, then the one
            // PackageInstaller session), never an intent on the APK (that opened Android's "Open with" chooser).
            // Always live: one queue job (a busy row's job is joined by StoreStages.install, never doubled).
            "update" -> if (app.blocked) null else verb { runStage(ctx, app, StoreStages.INSTALL) }
            // #1691 captioned APK (same id, same behaviour). #1588 Download = keep a copy: stream the apk into the phone's public Downloads
            // (/storage/emulated/0/Download via MediaStore), fetching into the cache first when needed.
            "download" -> if (app.blocked) null else verb { saveToDownloads(ctx, app) }
            // #redesign ONE toggle: Uninstall when present, else the NORMAL (user-confirmed) install —
            // store queue install (#1675), which needs no shell channel. Its label/colour are
            // the declaration's install vs installed pair.
            "install_toggle" -> if (installed)
                StoreVerb(a.labelInstalled ?: a.label, a.colorInstalled, {
                    runCatching { Fleet.uninstall(ctx, Fleet.installedId(ctx, app) ?: app.pkg) }
                        .onFailure { Toast.makeText(ctx, "Uninstall: ${it.message}", Toast.LENGTH_LONG).show() }
                }, tag)
            else if (app.blocked) null
            else queuedVerb(StoreStages.INSTALL)
            // #redesign Direct Install is the SILENT path: the store's own cached install (StoreStages,
            // downgrade-gated), no Android confirmation sheet. Distinct from the toggle's prompted install above.
            "direct_install" -> if (app.blocked) null else queuedVerb(StoreStages.INSTALL)
            "stop" -> verb { stop(ctx, app) }
            // #redesign the inspect sheets (open OVER the page: nav + Back stay). About supersedes the old Details.
            "perms" -> verb { inspect.add(Inspect.Perms(app)) }
            "routes" -> verb { inspect.add(Inspect.Routes(app)) }
            "app_libs" -> verb { inspect.add(Inspect.Libs(app)) }
            "access" -> verb { inspect.add(Inspect.Access(app)) }
            "about", "details" -> verb { details.add(app to states[app.id]) }
            else -> StoreVerb(a.label, 0xFF4A4A55.toInt(), {
                Toast.makeText(ctx, "'${a.id}' is declared in ${FleetActions.DATASET} but this build has no handler for it",
                    Toast.LENGTH_LONG).show()
            }, tag)
        }
    }

    /**
     * #1588 Download = keep a copy for the user: stream the cached apk into the phone's public
     * Downloads (/storage/emulated/0/Download) through MediaStore on Android 10+, or the legacy
     * public directory below it. Off the main thread; if nothing installable is cached yet it
     * fetches into the cache first (the same cache-only path Fetch uses), then publishes.
     */
    private fun saveToDownloads(ctx: Context, app: Fleet.App) {
        Toast.makeText(ctx, "${app.label}: preparing download…", Toast.LENGTH_SHORT).show()
        thread(name = "fleet-download-${app.id}") {
            val entry = StoreStages.cachedFor(ctx, app)
                ?: run { StoreStages.download(ctx, app); StoreStages.cachedFor(ctx, app) }
            val src = entry?.file
            if (entry == null || src == null || !src.exists()) {
                main.post { if (isAdded) Toast.makeText(ctx, "${app.label}: no apk to download", Toast.LENGTH_LONG).show() }
                return@thread
            }
            val name = "${app.id}-${entry.record?.versionCode ?: src.length()}.apk"
            val saved = runCatching { publishApk(ctx, src, name) }.getOrNull()
            main.post {
                if (!isAdded) return@post
                if (saved != null) Toast.makeText(ctx, "${app.label}: saved to Downloads ($name)", Toast.LENGTH_LONG).show()
                else Toast.makeText(ctx, "${app.label}: could not save to Downloads", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Copy [src] into the public Downloads folder as [name]; @return its address, or null on failure. */
    private fun publishApk(ctx: Context, src: File, name: String): String? {
        val mime = "application/vnd.android.package-archive"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val cr = ctx.contentResolver
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return null
            try {
                cr.openOutputStream(uri)?.use { o -> src.inputStream().use { it.copyTo(o, 256 * 1024) } } ?: error("no stream")
                cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                uri.toString()
            } catch (e: Exception) {
                runCatching { cr.delete(uri, null, null) }
                null
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
            val dst = File(dir, name)
            runCatching { src.copyTo(dst, overwrite = true) }.getOrNull()?.let { Uri.fromFile(dst).toString() }
        }
    }

    /** #1691 A button that does not apply to this row: drawn dimmed, and a tap says why (never a dead button). */
    private fun dimmed(ctx: Context, app: Fleet.App, a: FleetActions.Action, tag: String, reason: String, caption: String = a.label): StoreVerb =
        StoreVerb(caption, a.color, {
            Toast.makeText(ctx, "${app.label}: ${a.label} - $reason", Toast.LENGTH_SHORT).show()
        }, tag, alpha = 0.35f, description = "${a.label}: $reason")

    /** #1691 Clear through the stage pipeline, then report the bytes it freed. */
    private fun clearFreed(ctx: Context, app: Fleet.App) {
        thread(name = "fleet-clear-${app.id}") {
            val before = runCatching { StoreStages.cachedBytes(ctx, app) }.getOrDefault(0L)
            val done = runCatching { StoreStages.clear(ctx, app) }.getOrNull()
            val after = runCatching { StoreStages.cachedBytes(ctx, app) }.getOrDefault(0L)
            val freed = (before - after).coerceAtLeast(0L)
            val st = runCatching { StoreChecks.status(ctx, app, force = true) }.getOrNull()
            val stg = runCatching { StoreStages.stage(ctx, app, st) }.getOrNull()
            main.post {
                if (st != null) states[app.id] = st
                if (stg != null) stages[app.id] = stg
                if (!isAdded) return@post
                val msg = if (done == null || done.failedAt != null) "${app.label}: clear failed${done?.text?.let { " - $it" } ?: ""}"
                    else "${app.label}: cleared, ${human(freed)} freed"
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** A stage button: live only while no verb runs and the stage allows it; otherwise dimmed, in its colour. */
    private fun stageVerb(ctx: Context, app: Fleet.App, a: FleetActions.Action, verb: String, stg: StoreStages.Stage?, tag: String): StoreVerb {
        val busy = stg != null && (stg.id == "downloading" || stg.id == "installing")
        val live = stg == null || (!busy && verb in stg.actions)
        return StoreVerb(a.label, a.color, { runStage(ctx, app, verb) }, tag, live = live, alpha = if (live) null else 0.35f)
    }

    /**
     * Force-stop through the shell channel ladder — the same door Phone Apps'
     * Stop uses ([PhoneAppActions.forceStop]). With no channel armed it says
     * so and offers App settings, where Android's own Force stop lives.
     */
    private fun stop(ctx: Context, app: Fleet.App) {
        val pkg = Fleet.installedId(ctx, app)
            ?: return Toast.makeText(ctx, "${app.label}: not installed — nothing to stop", Toast.LENGTH_SHORT).show()
        if (SelfStop.isSelf(ctx, pkg)) return SelfStop.stop(ctx, activity)
        thread(name = "fleet-stop-${app.id}") {
            val out = PhoneAppActions.forceStop(ctx, pkg)
            main.post {
                if (!isAdded) return@post
                when {
                    out == null -> stopNoChannel = app
                    out.contains("OK") -> Toast.makeText(ctx,
                        getString(R.string.store_phone_stopped, app.label), Toast.LENGTH_SHORT).show()
                    else -> Toast.makeText(ctx,
                        getString(R.string.store_phone_failed, app.label, out.trim()), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // "Update" — only entries ALREADY installed that have a newer image.
    // [targets] is passed in rather than read from current(), so one button can
    // stay tab-scoped while another spans apps + libs.
    private fun updateAll(ctx: Context, what: String, targets: List<Fleet.App>) {
        // Update the HOST first, through libs:updater's own channel, which does
        // not read the fleet at all. That is what makes this button a repair
        // tool rather than one more thing that breaks along with the list: when
        // the baked fleet is empty — as it shipped after libs:appstore's fleet
        // path broke in the module move — every fleet-driven action is a no-op,
        // so the store cannot pull the very build that would repopulate it.
        // checkNow does not care whether the fleet parsed.
        Toast.makeText(ctx, "Updating $what (+ SuperApp)…", Toast.LENGTH_SHORT).show()
        thread(name = "fleet-update-all") {
            // #784 StoreStages.updateAll: every cached build newer than what is
            // installed goes in with NO network; online, the rest get the same
            // Download → Install → Clear chain a row's Install runs. Missing
            // libs are taken, missing apps are Install all's (Mode.AUTO's rule).
            // The report is per app — installed / skipped / needs download /
            // failed at <stage> — because a count of zero has meant "everything
            // is current" and "everything failed" alike before.
            StoreStages.updateAll(ctx, targets)
            StoreAdopt.adoptAfterInstall(ctx, targets.map { it.pkg })
            main.post { adoptTick++ }
            // The HOST update goes LAST. It still runs unconditionally, so the
            // button stays the repair tool it was built to be when the baked
            // fleet is empty — an empty fleet just makes the batch above a
            // fast no-op. But running it FIRST meant a successful self-install
            // replaced the APK and Android killed the process, taking the
            // whole fleet batch with it. UpdateWorker already orders it this
            // way for exactly that reason.
            Updater.checkNow(ctx)
            checkAll(ctx)
        }
    }

    /**
     * #784 "Download all": every update (or missing entry) into the cache,
     * nothing installed — pre-fetch on Wi-Fi, Update all later, offline if need
     * be. What does not fit in the REAL free storage (less the declared
     * reserve, #812) is skipped rather than evicting the rest. #812 no dialog:
     * progress and the outcome are drawn in the Store's one Activity panel.
     */
    private fun downloadAll(ctx: Context, targets: List<Fleet.App>) {
        thread(name = "fleet-download-all") {
            StoreStages.downloadAll(ctx, targets)
            checkAll(ctx)
        }
    }

    // "Install all" — only apps not yet on the device.
    private fun installMissing(ctx: Context) {
        Toast.makeText(ctx, "Installing missing apps…", Toast.LENGTH_SHORT).show()
        thread(name = "fleet-install-all") {
            val n = Fleet.installAll(ctx, current(), Fleet.Mode.MISSING)
            main.post {
                Toast.makeText(ctx, if (n == 0) "All apps already installed" else "$n install(s) queued",
                    Toast.LENGTH_LONG).show()
            }
            checkAll(ctx)
        }
    }

    /** #1707 the retired app's replacement, opened at its Writer page (the keyboard's SettingsActivity reads open_at=writer). */
    private fun openReplacement(ctx: Context, pkg: String) {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg)?.putExtra("open_at", "writer")
        if (i != null) startActivity(i) else Toast.makeText(ctx, "Not installed", Toast.LENGTH_SHORT).show()
    }

    private fun openApp(ctx: Context, pkg: String) {
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (i != null) startActivity(i) else Toast.makeText(ctx, "Not installed", Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val CHECK_WATCHDOG_MS = 60_000L
        /** Sorts after every folder order and every application name. */
        const val UNSHELVED = "￿"
        const val OTHER = "Other"
        /** Test tags of the filter chips: All, Updates, Missing, Installed. */
        val FILTER_TAGS = listOf("store-filter:all", "store-filter:updates", "store-filter:missing", "store-filter:installed")

        /** Strip-slot kinds for non-group tabs injected after Tiny-ML (group slots carry their own index >= 0). */
        const val KIND_VENTOY = StoreStrip.KIND_VENTOY
        const val KIND_FLEETDATA = StoreStrip.KIND_FLEETDATA
        const val KIND_SEPARATOR = StoreStrip.KIND_SEPARATOR
        /** #1547 the Fleet Data tab (the Cloud Store dataset browser) and the fleet group it follows. */
        const val FLEET_DATA_LABEL = "Fleet Data"
        const val ANCHOR_GROUP = StoreStrip.ANCHOR_GROUP
        const val STORE_AUTHORITY = "cloud.store.data"
    }
}
