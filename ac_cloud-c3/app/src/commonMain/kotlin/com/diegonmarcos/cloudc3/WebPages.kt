package com.diegonmarcos.cloudc3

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
import com.diegonmarcos.cloudc3.pages.StoresMemory
import com.diegonmarcos.cloudc3.pages.StoresUi
import com.diegonmarcos.cloudc3.pages.agiData
import com.diegonmarcos.cloudc3.pages.agiKind
import com.diegonmarcos.fleet.platform.ActionResult
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlinx.serialization.json.JsonObject

/*
 * #2490 the browser hosts of pages whose screens and models are shared with the APK: here only what the APK's fragment does for them, reading the
 * sources over the browser's routes.
 */

/** One source of a board: (body, why not, the route that answered). */
private suspend fun boardRead(key: String, platform: AppPlatform, live: FleetLive): Triple<String?, String?, String> = when {
    key.startsWith("am:") -> {
        // #2496 am-api over its declared public route with the session; StoresMemory.kept is the one filter of what is kept
        val path = key.removePrefix("am:")
        val base = Declarations.fleetEndpoints.services.firstOrNull { it.id == StoresMemory.SERVICE }?.publicUrl?.trimEnd('/')
        if (path !in StoresMemory.PATHS || base.isNullOrBlank()) Triple(null, "am-api: no public route is declared for $path", "")
        else {
            val reply = platform.http.send(FleetRequest(base + path, accept = "application/json", headers = mapOf(StoresMemory.CLIENT_HEADER to StoresMemory.CLIENT)))
            val body = if (reply.ok) StoresMemory.kept(path, reply.body) else null
            Triple(body, if (body != null) null else "am-api: " + (if (reply.ok) "the answer is not an entries answer" else if (reply.code < 0) "unreachable" else "HTTP ${reply.code}"), "public")
        }
    }
    else -> when (val r = live.get(key.removePrefix("api:"))) {
        is FleetLive.Result.Body -> Triple(r.text, null, r.via)
        is FleetLive.Result.Failed -> Triple(null, r.why, "")
    }
}

/** AGI > Context > Memory and Agents: the board the APK draws, over this visit's reads. */
@Composable
internal fun WebBoard(page: String, platform: AppPlatform, live: FleetLive) {
    var reads by remember(page) { mutableStateOf<Map<String, StoresBoard.Read>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }
    var pass by remember { mutableStateOf(0) }
    var note by remember(page) { mutableStateOf("") }
    val keys = if (page == "memory") listOf(StoresMemory.SCHEMA, StoresMemory.ENTRIES) else listOf(StoresAgents.SOURCE)
    LaunchedEffect(page, pass) {
        busy = true
        for (key in keys) {
            val (body, why, via) = boardRead(key, platform, live)
            reads = reads + (key to StoresBoard.keep(reads[key], body, why, C3Clock.nowMs(), via))
        }
        busy = false
    }
    val now = remember(reads) { C3Clock.nowMs() }
    val board = remember(page, reads) { if (page == "memory") StoresMemory.board(reads, now) else StoresAgents.board(page.removePrefix("agents_"), reads, now) }
    StoresBoardScreen(
        ui = StoresUi(board, now, busy, note),
        onRefresh = { pass++ },
        onAction = { r ->
            val app = if (r.id.startsWith("mem:")) "cloud-me" else r.meta["pkg"].orEmpty()
            note = (platform.actions.openFleetApp(app, r.meta["target"]) as? ActionResult.Unavailable)?.reason.orEmpty()
        },
        onOpenUrl = { platform.actions.openUrl(it) },
    )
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
