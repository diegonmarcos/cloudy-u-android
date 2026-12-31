package com.diegonmarcos.cloudc3

import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.cloudc3.pages.UiSourcePage
import com.diegonmarcos.cloudc3.pages.AboutPage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.diegonmarcos.cloudc3.cloud.C3Clock
import com.diegonmarcos.cloudc3.pages.AgiCatalog
import com.diegonmarcos.cloudc3.pages.AgiMl
import com.diegonmarcos.cloudc3.pages.platformAgiMl
import com.diegonmarcos.cloudc3.pages.AgiScreen
import com.diegonmarcos.cloudc3.pages.AgiSources
import com.diegonmarcos.cloudc3.pages.ContainersSource
import com.diegonmarcos.cloudc3.pages.FleetLive
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.cloudc3.pages.StoresAgents
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresBoardScreen
import com.diegonmarcos.cloudc3.pages.TicketThumbs
import com.diegonmarcos.cloudc3.pages.thumbPaths
import com.diegonmarcos.cloudc3.pages.StoresMemory
import com.diegonmarcos.cloudc3.pages.StoresUi
import com.diegonmarcos.cloudc3.pages.agiData
import com.diegonmarcos.cloudc3.pages.agiKind
import com.diegonmarcos.fleet.platform.ActionResult
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import androidx.compose.runtime.mutableStateListOf
import com.diegonmarcos.cloudc3.cloud.C3Http
import com.diegonmarcos.cloudc3.pages.ActionDialog
import com.diegonmarcos.cloudc3.pages.ActionRow
import com.diegonmarcos.cloudc3.pages.BuildWatcher
import com.diegonmarcos.cloudc3.pages.DriftUi
import com.diegonmarcos.cloudc3.pages.GitProxy
import com.diegonmarcos.cloudc3.pages.OpsMapPage
import com.diegonmarcos.cloudc3.pages.ShipProgress
import com.diegonmarcos.cloudc3.pages.StoresLive
import com.diegonmarcos.cloudc3.pages.StoresNet
import com.diegonmarcos.cloudc3.pages.StoresPages
import com.diegonmarcos.cloudc3.pages.StoresPipeline
import com.diegonmarcos.cloudc3.pages.StoresTickets
import com.diegonmarcos.cloudc3.pages.TicketSources
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

/*
 * #2490 the browser hosts of pages whose screens and models are shared with the APK: here only what the APK's fragment does for them, reading the
 * sources over the browser's routes.
 */

/** One source of a board read in the browser: (body, why not, the route that answered, its ETag). */
private suspend fun boardRead(key: String, platform: AppPlatform, live: FleetLive, force: Boolean, kept: StoresBoard.Read?): Answer = when {
    key.startsWith("am:") -> {
        // #2496 am-api over its declared public route with the session; StoresMemory.kept is the one filter of what is kept
        val path = key.removePrefix("am:")
        val base = Declarations.fleetEndpoints.services.firstOrNull { it.id == StoresMemory.SERVICE }?.publicUrl?.trimEnd('/')
        if (path !in StoresMemory.PATHS || base.isNullOrBlank()) Answer(null, "am-api: no public route is declared for $path")
        else {
            val reply = platform.http.send(FleetRequest(base + path, accept = "application/json", headers = mapOf(StoresMemory.CLIENT_HEADER to StoresMemory.CLIENT)))
            val body = if (reply.ok) StoresMemory.kept(path, reply.body) else null
            Answer(body, if (body != null) null else "am-api: " + (if (reply.ok) "the answer is not an entries answer" else if (reply.code < 0) "unreachable" else "HTTP ${reply.code}"), "public")
        }
    }
    StoresTickets.isTicketKey(key) -> {
        // the ticket chain of the APK; a browser holds no bearer, token or Drive clone, and C3Http asks the https leg of the mesh address
        val got = TicketSources.read(TicketSources.Env(
            meshBase = GitProxy.meshBase(Declarations.fleetEndpoints), publicBase = TicketSources.publicBase(Declarations.routes), bearer = { "" },
            ghToken = { "" to "a browser holds no GitHub token" }, get = { url, token, accept, etag -> C3Http.get(url, token, accept, etag) },
        ), key.removePrefix("gp:"), kept?.body, kept?.source.orEmpty(), kept?.etag.orEmpty())
        Answer(got.body, if (got.body == null) got.tried.joinToString("; ") else null, got.source, got.etag, got.tried)
    }
    key.startsWith("gp:") -> StoresNet.gitProxyText(key.removePrefix("gp:")).let { (body, why) -> Answer(body, why.ifBlank { null }) }
    // Dagu as c3-infra-api reads it, with the session: the browser holds no Dagu sign-in
    key == StoresBoard.DAGU -> when (val r = live.get(StoresBoard.DAGU_API)) {
        is FleetLive.Result.Body -> StoresBoard.daguFromApi(r.text).let { (body, why) -> Answer(body, why, r.via) }
        is FleetLive.Result.Failed -> Answer(null, r.why)
    }
    key.startsWith("api:") -> when (val r = live.get(key.removePrefix("api:"))) {
        is FleetLive.Result.Body -> Answer(r.text, null, r.via)
        is FleetLive.Result.Failed -> Answer(null, r.why)
    }
    else -> webRead(key, live, force).let { (body, why) -> Answer(body, why) }
}

private class Answer(val body: String?, val why: String?, val source: String = "", val etag: String = "", val tried: List<String> = emptyList())

/** A kept answer is stored only up to this size: the search text and the asset files are megabytes (#2274). */
private const val MAX_KEPT = 700_000

/**
 * The Stores boards and AGI's Memory and Agents: [StoresBoardScreen] over [StoresPages]' sources and builders, the very ones the APK's StoresBoardFragment
 * reads and draws with. Cache first: the answers kept in this browser are shown with their time, then asked again.
 */
@Composable
internal fun WebStores(page: String, platform: AppPlatform, live: FleetLive) {
    val cache = remember { platform.kv("c3_stores_cache") }
    var reads by remember { mutableStateOf<Map<String, StoresBoard.Read>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    var limit by remember(page) { mutableStateOf(StoresBoard.SHIP_LIMITS.first()) }
    var older by remember(page) { mutableStateOf(false) }
    var commitPages by remember(page) { mutableStateOf(1) }
    var query by remember(page) { mutableStateOf("") }
    var note by remember(page) { mutableStateOf("") }
    var pass by remember(page) { mutableStateOf(0) }
    val extraRepos = remember(page) { mutableStateListOf<String>() }
    val opened = remember(page) { mutableStateListOf<String>() }
    val version = ContainersSource.version
    val now = remember(reads) { C3Clock.nowMs() }
    StoresBoard.apiHostId = remember { { h: String -> Declarations.fleet.vms.firstOrNull { it.alias == h || it.id == h }?.id ?: h } }

    val vms = remember(version, reads[StoresBoard.PHONES]?.body) { StoresLive.hosts(StoresBoard.parsePhones(reads[StoresBoard.PHONES]?.body).keys).filter { it.probed }.map { it.id } }
    val flow = remember { Declarations.orchFlow }
    val wfIn = remember {
        val agents = Declarations.externalApps.map { StoresBoard.Agent(it.display, it.packageName, false) }
        val repos = flow.pipelines.map { it.repo }.filter { it.isNotBlank() }.distinct()
        StoresBoard.WorkflowsIn(repos, flow, agents, false, Declarations.containerProjects.repos.count { it.role == "repo" })
    }
    val shipKey = StoresBoard.ship(if (page == "builds") limit else 6)
    val pageIn = StoresPages.In(page, wfIn, flow, flow.commitRepos.ifEmpty { StoresPipeline.COMMIT_REPOS }, commitPages, shipKey,
        StoresNet.RELEASE_REPOS + extraRepos, vms, limit, older, query.isNotBlank(), opened.toList())
    val keys = StoresPages.keys(pageIn, reads)

    fun keep(key: String, r: Answer) {
        val next = StoresBoard.keep(reads[key], r.body, r.why, C3Clock.nowMs(), r.source, r.etag, r.tried)
        reads = reads + (key to next)
        val body = r.body
        if (body != null && r.why == null && body.length < MAX_KEPT && "tickets-text" !in key && StoresTickets.ASSETS !in key) runCatching {
            cache.putString("b:$key", body); cache.putString("t:$key", next.at.toString())
        }
    }
    LaunchedEffect(page, keys, pass) {
        for (key in keys + StoresTickets.SWITCHED) {
            if (key !in reads) cache.getString("b:$key")?.let { reads = reads + (key to StoresBoard.Read(it, cache.getString("t:$key")?.toLongOrNull() ?: 0L)) }
        }
        busy = true
        if (page in setOf("images", "workflows", "actions", "builds")) runCatching { ContainersSource.refresh(live) }
        for (key in keys) keep(key, boardRead(key, platform, live, pass > 0, reads[key]))
        busy = false
        // the two live pages ask again while they are shown, as the APK's do
        while (page == "queues" || page == "builds") {
            delay(30_000)
            keep(shipKey, boardRead(shipKey, platform, live, true, reads[shipKey]))
        }
    }

    val feedBody = (listOf(shipKey) + StoresBoard.SHIP_LIMITS.reversed().map { StoresBoard.ship(it) }).firstNotNullOfOrNull { reads[it]?.body }
    val feed = remember(feedBody) { feedBody?.let { ShipProgress.parse(it) } }
    val phones = remember(reads[StoresBoard.PHONES]?.body) { StoresBoard.parsePhones(reads[StoresBoard.PHONES]?.body) }
    val board = remember(page, reads, version, limit, older, extraRepos.size, feed, commitPages, opened.size) { StoresPages.board(pageIn, reads, feed, phones, now) }
    StoresBoardScreen(
        ui = StoresUi(board, now, busy, note),
        onRefresh = { pass++ },
        onMore = {
            if (page == "commits") commitPages += 1
            else StoresBoard.SHIP_LIMITS.firstOrNull { it > limit }.let { if (it != null) limit = it else older = true }
        },
        onOpenRow = { r ->
            val extra = when {
                r.meta["repo"] != null && r.meta["sha"] != null -> listOf(StoresBoard.commit(r.meta["repo"]!!, r.meta["sha"]!!))
                r.meta["image"] != null -> listOf(StoresBoard.ghcr(r.meta["image"]!!))
                r.meta["ticket"] != null -> listOfNotNull(r.meta["file"]?.takeIf { it.isNotBlank() }?.let { StoresTickets.fileKey(it) }, StoresTickets.assetsKey(r.meta["ticket"]!!))
                else -> r.meta["sources"].orEmpty().split('\n').filter { it.isNotBlank() }.map { StoresBoard.sidecar(it) }
            }
            extra.forEach { if (it !in opened) opened.add(it) }
        },
        onAction = { r ->
            // Dagu's own page starts a run; an app row opens that app
            val result = if (r.id.startsWith("dagu:")) platform.actions.openUrl("https://" + flow.daguRoute)
            else platform.actions.openFleetApp(if (r.id.startsWith("mem:")) "cloud-me" else r.meta["pkg"].orEmpty(), r.meta["target"])
            note = (result as? ActionResult.Unavailable)?.reason.orEmpty()
        },
        onLine = { line ->
            if (line.startsWith("load:")) line.removePrefix("load:").let { if (it !in extraRepos) extraRepos.add(it) }
        },
        onOpenUrl = { platform.actions.openUrl(it) },
        onQuery = { query = it },
        // #2480 the stage is written with a GitHub token, which only the phone holds
        onChoose = { _, _ -> note = (platform.actions.openFleetApp("cloud-c3", "page:stores/stores_$page") as? ActionResult.Unavailable)?.reason.orEmpty() },
        top = { if (page == "actions") BuildWatcher(reads) { platform.actions.openUrl(it) } },
        extra = { r ->
            val paths = thumbPaths(r.meta)
            if (paths.isNotEmpty()) TicketThumbs(paths, reads) { keys -> keys.forEach { if (it !in opened) opened.add(it) } }
            if (r.extra == "flow_map") OpsMapPage("flow", live)
            val kind = r.meta["kind"]
            val hostId = r.meta["hostId"]
            if (kind != null && hostId != null) {
                val hk = runCatching { StoresPipeline.HostKind.valueOf(r.meta["hostKind"].orEmpty()) }.getOrDefault(StoresPipeline.HostKind.VM)
                ActionRow(kind, StoresPipeline.Host(hostId, r.meta["hostLabel"].orEmpty().ifBlank { hostId }, hk), r.meta["item"].orEmpty(), r.meta["pkg"].orEmpty(), DriftUi.shared)
            }
        },
    )
    DriftUi.shared.action?.let { ActionDialog(it, DriftUi.shared) }
}

/** The dataset the Models pages read (libs:fleet-data-client MlCatalog.DATASET). */
private const val ML_CATALOG = "ml-catalog"

/** A fleet dataset from the public repo the phone's copy is served from; null when it could not be read. */
private suspend fun dataset(platform: AppPlatform, name: String): String? {
    val base = platform.docs.document("DATASETS_URL") ?: return null
    return platform.http.send(FleetRequest("$base$name.json", anonymous = true)).takeIf { it.ok }?.body
}

/** AGI > Models and Context: the APK's [AgiScreen] over the declarations, the two fleet datasets and the live sessions. */
@Composable
internal fun WebAgi(id: String, platform: AppPlatform, live: FleetLive, onOpen: (String) -> Unit) {
    val page = remember(id) { ProjectsNav.attrs(id) ?: JsonObject(emptyMap()) }
    var catalog by remember(id) { mutableStateOf<AgiMl?>(null) }
    var context by remember(id) { mutableStateOf<JsonObject?>(null) }
    var sessions by remember(id) { mutableStateOf<List<StoresAgents.Session>?>(null) }
    LaunchedEffect(id) {
        if (agiKind(page) in AgiCatalog.PAGES) context = AgiCatalog.parse(dataset(platform, AgiCatalog.DATASET))
        else catalog = dataset(platform, ML_CATALOG)?.let(::platformAgiMl)
        if (agiKind(page) == "agi_ctx_agents") sessions = (live.get(StoresAgents.SOURCE.removePrefix("api:")) as? FleetLive.Result.Body)?.let { StoresAgents.parse(it.text) }
    }
    val sources = AgiSources(ContainersSource.current().entries, Declarations.apiProviders.providers, Declarations.fleetEndpoints.services, Declarations.c3Mcp.servers, agiData(), catalog, context, sessions)
    AgiScreen(id, page, sources, onOpen)
}

/** Configs > Build in the browser: the values the web build was given, under the APK's own labels. */
@Composable
internal fun WebBuild(platform: AppPlatform) {
    fun value(name: String) = platform.docs.document(name).orEmpty()
    AboutPage(
        fleetString("about_title"),
        listOf(
            "${fleetString("about_version")}: ${value("VERSION_NAME")}",
            "${fleetString("about_commit")}: ${value("GIT_SHORT_SHA")}",
            "${fleetString("about_build")}: ${value("BUILD_TIMESTAMP")}",
        ),
    )
}

/** Configs > Source in the browser: this page is the html-wasm source; the declaration is the same fleet dataset the phone reads. */
@Composable
internal fun WebSource(platform: AppPlatform) {
    var decl by remember { mutableStateOf(UiSourceDecl.NONE) }
    LaunchedEffect(platform) {
        dataset(platform, "app/com.diegonmarcos.cloudc3/${UiSourceDecl.DATASET}")?.let { runCatching { decl = UiSourceDecl.parse(it) } }
    }
    UiSourcePage(decl, UiSource.WASM, assetSha = null, onSelect = {}, notOnWeb = "Choosing a source needs the phone: it replaces the app's own screens, and the html-js page is a file inside the APK.")
}
