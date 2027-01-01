package com.diegonmarcos.cloudsuperintel.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudsuperintel.AiData
import com.diegonmarcos.cloudsuperintel.AiPageSpec
import com.diegonmarcos.cloudsuperintel.Decl
import com.diegonmarcos.cloudsuperintel.McpDirectory
import com.diegonmarcos.cloudsuperintel.ToolsDecl
import com.diegonmarcos.cloudsuperintel.ToolsEntry
import com.diegonmarcos.cloudsuperintel.TopicsData
import com.diegonmarcos.cloudsuperintel.TopicsDecl
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.superapp.ai.AiTheme
import com.diegonmarcos.superapp.ai.AiWebAccess
import com.diegonmarcos.superapp.bottomnav.NavSection
import androidx.compose.runtime.remember
import com.diegonmarcos.cloudsuperintel.OpenRouterModels
import com.diegonmarcos.cloudsuperintel.OrSnapshot
import com.diegonmarcos.cloudsuperintel.RouterStatus
import com.diegonmarcos.cloudsuperintel.WebBaked
import com.diegonmarcos.cloudsuperintel.nowMs
import com.diegonmarcos.cloudtoolssmallllms.data.ModelsData
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.superapp.ai.AiPublicFetch
import com.diegonmarcos.superapp.ai.aiOffMain
import com.diegonmarcos.superapp.chat.json.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import com.diegonmarcos.cloudsuperintel.Notebook
import com.diegonmarcos.cloudsuperintel.NotebookConfig
import com.diegonmarcos.cloudsuperintel.NotebookStore
import com.diegonmarcos.cloudsuperintel.Ranker
import com.diegonmarcos.cloudsuperintel.Source
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.superapp.ai.AiCtx
import com.diegonmarcos.superapp.ai.AiWeb
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.launch

@Composable
internal actual fun siContext(): AiCtx = AiWeb.context

internal actual fun siNotebookStore(ctx: AiCtx): NotebookStore {
    val kv = FleetPlatform.current.kv("si-notebooks")
    return NotebookStore({ kv.getString("notebooks").orEmpty() }, { kv.putString("notebooks", it) })
}

/** The embeddings service is mesh only: a page ranks by words. */
internal actual fun siRanker(cfg: NotebookConfig): Ranker? = null

/** A browser names itself; any header of ours would only add a preflight the site refuses. */
internal actual val siFetchHeaders: Map<String, String> get() = emptyMap()

@OptIn(ExperimentalUuidApi::class)
@Composable
internal actual fun rememberDocPicker(cfg: NotebookConfig, onPicked: (Source?) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    return {
        scope.launch {
            val f = FleetPlatform.current.files.pick() ?: return@launch
            val text = if (f.mime.startsWith("text/") || f.mime in cfg.docMime) {
                val raw = f.bytes.decodeToString().take(cfg.urlMaxChars)
                if (f.mime == "text/html") Notebook.htmlText(raw) else raw
            } else ""
            onPicked(if (text.isBlank()) null else Source(Uuid.random().toString(), f.name, "doc", text, f.name))
        }
    }
}

/** A page cannot open an Android app: the rows are listed with their links. */
internal actual val siOpensApps: Boolean get() = false
internal actual fun siInstalled(ctx: AiCtx, app: String): Boolean = false
internal actual fun openCodeLink(ctx: AiCtx, app: String, link: String): Boolean = false

/** A browser has one door, the public one, signed with the bearer the person gave this page. */
internal actual suspend fun siRouterStatus(ctx: AiCtx): RouterStatus {
    val bearer = AiWeb.bearer().ifBlank { null }
    suspend fun get(path: String) = runCatching { FleetPlatform.current.http.send(FleetRequest(WebBaked.routingUrl + path, bearer = bearer, anonymous = true, timeoutMs = 10000)) }.getOrNull()
    val health = get("/health")
    val door = RouterStatus.DoorState("public", health?.code?.coerceAtLeast(0) ?: 0)
    suspend fun read(path: String): JSONObject? = if (door.up) get(path)?.takeIf { it.ok }?.body?.let { runCatching { JSONObject(it) }.getOrNull() } else null
    val models = read("/v1/models")?.optJSONArray("data")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("id") } }
    return RouterStatus(listOf(door), models, read("/v1/experts")?.optJSONArray("experts")?.length())
}

internal actual suspend fun siGateway(ctx: AiCtx, path: String): String? {
    val bearer = AiWeb.bearer().ifBlank { null }
    return runCatching { FleetPlatform.current.http.send(FleetRequest(WebBaked.routingUrl + path, bearer = bearer, anonymous = true, timeoutMs = 15000)) }.getOrNull()?.takeIf { it.ok }?.body
}

internal actual suspend fun siPublicGet(ctx: AiCtx, url: String): String? =
    runCatching { FleetPlatform.current.http.send(FleetRequest(url, anonymous = true, timeoutMs = 15000)) }.getOrNull()?.takeIf { it.ok }?.body

/** The page is served no ML catalogue yet: Models > Tasks says so. */
internal actual suspend fun siMlCatalog(ctx: AiCtx): com.diegonmarcos.superapp.fleetdata.MlCatalog? = null

/** OpenRouter's public list, cached in the browser's store for a day. */
@Composable
internal actual fun rememberOrList(): OrList = remember {
    object : OrList {
        private val kv get() = FleetPlatform.current.kv("si-openrouter")
        private var held: OrSnapshot? = null

        override suspend fun cached(): OrSnapshot? = held ?: kv.getString("body")?.let { OpenRouterModels.parse(it) }?.takeIf { it.isNotEmpty() }
            ?.let { OrSnapshot(it, kv.getLong("at", 0)) }?.also { held = it }

        override suspend fun stale(): Boolean = cached()?.let { nowMs() - it.at !in 0 until OpenRouterModels.MAX_AGE_MS } ?: true

        override suspend fun refresh(): OrSnapshot? {
            val text = runCatching { aiOffMain { AiPublicFetch.get(OpenRouterModels.URL) } }.getOrNull() ?: return null
            val models = OpenRouterModels.parse(text).ifEmpty { return null }
            // a list too big for the browser's quota still shows; it is only read again next time
            runCatching { kv.putString("body", text); kv.putLong("at", nowMs()) }
            return OrSnapshot(models, nowMs()).also { held = it }
        }
    }
}

internal actual fun siToolsModels(ctx: AiCtx): Flow<ModelsData?> = flowOf(runCatching { ModelsData(WebBaked.doc("tools-models")) }.getOrNull())

internal fun siToolsFleet(ctx: AiCtx): Flow<String?> = flowOf(WebBaked.doc("constellation-fleet"))

internal actual fun siStamp(atMs: Long): String = kotlin.time.Instant.fromEpochMilliseconds(atMs).toString().take(16).replace('T', ' ') + " UTC"

internal actual fun siReadPages(ctx: AiCtx): Map<String, AiPageSpec> = WebBaked.aiPages
internal actual fun siPages(ctx: AiCtx): Flow<Map<String, AiPageSpec>?> = flowOf(WebBaked.aiPages)

/** The served notebook config is a fleet dataset: the page keeps the default. */
internal actual fun siNotebookConfig(ctx: AiCtx): Flow<NotebookConfig?> = flowOf(null)

/** The group topic's link is fleet-private: no public page carries it. */
internal actual fun siTelegramUrl(ctx: AiCtx): Flow<String> = flowOf("")
internal actual fun openTelegram(ctx: AiCtx, url: String) = Unit

internal actual fun siConfigsSection(section: NavSection): NavSection = section

@Composable
internal actual fun SiConfigsBody(pageId: String, label: String?) =
    KitUnavailable(label, WebBaked.notice(if (pageId in WebBaked.phonePages) "phone" else "not_yet"), Modifier.fillMaxSize())

/** A browser has its own permission prompts: nothing to fix ahead of a pick. */
@Composable
internal actual fun siMissingPerms(ids: List<String>): List<String> = emptyList()

@Composable
internal actual fun SiPermsFix(ids: List<String>, feature: String) = Unit

@Composable
internal actual fun SiTopics(modifier: Modifier) {
    // no chat source is connected in the page yet: the shared screen with nothing loaded, saying why
    TopicsScreen(TopicsData(TopicsDecl.EMPTY, dm = null, groups = emptyList(), note = WebBaked.notice("topics")), onSend = { _, _ -> }, modifier = modifier.fillMaxSize())
}

@Composable
internal actual fun SiToolsPages(tools: ToolsDecl, entry: ToolsEntry, pageId: String, modifier: Modifier) = ToolsPages(tools, entry, pageId, modifier)

@Composable
internal actual fun SiSpecialists(lite: Boolean, theme: AiTheme, modifier: Modifier) = KitUnavailable(null, WebBaked.notice("phone"), modifier)

/** The chat, the models and the pages that ask the fleet take the bearer the person gives this page. */
@Composable
internal actual fun SiAccess(sectionId: String?, page: AiPageSpec?) {
    if (sectionId == Decl.SECTION_SI || sectionId == Decl.SECTION_MODELS || page?.kind == AiData.KIND_APIS || page?.asset == McpDirectory.ASSET) AiWebAccess()
}

internal actual val siVersionName: String get() = WebBaked.version
internal actual val siShortSha: String get() = WebBaked.sha
