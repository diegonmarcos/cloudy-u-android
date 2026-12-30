@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudkgstore

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.diegonmarcos.cloudkgstore.ui.KgAssistantPage
import com.diegonmarcos.cloudkgstore.ui.KgAssistantSessions
import com.diegonmarcos.cloudkgstore.ui.KgModelPickers
import com.diegonmarcos.cloudkgstore.ui.KgNote
import com.diegonmarcos.cloudkgstore.ui.KgShell
import com.diegonmarcos.cloudsearch.core.Cache
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.core.SearchEngine
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetDate
import com.diegonmarcos.fleet.platform.FleetFmt
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.fleet.platform.fleetColor
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.ai.AiAgents
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiCtx
import com.diegonmarcos.superapp.ai.AiDesign
import com.diegonmarcos.superapp.ai.AiFile
import com.diegonmarcos.superapp.ai.AiFileSessions
import com.diegonmarcos.superapp.ai.AiGatewayBackend
import com.diegonmarcos.superapp.ai.AiHttp
import com.diegonmarcos.superapp.ai.AiMemoryPrefs
import com.diegonmarcos.superapp.ai.AiStandardHost
import com.diegonmarcos.superapp.ai.AiUrlHttp
import com.diegonmarcos.superapp.ai.AiWeb
import com.diegonmarcos.superapp.bottomnav.NavDecl

private fun jsSecure(): Boolean = js("location.protocol === 'https:'")

/** [KgHost] in the browser: the declarations app/build.gradle baked into the page, fetch, and the browser's storage. */
internal class KgHostWasm(private val platform: AppPlatform) : KgHost {
    private fun doc(name: String) = platform.docs.require(name)
    private val http = WebHttp(platform.http)

    override val nav: NavDecl = NavDecl.parse(doc("ui.sections"), doc("ui.bottom_nav"), doc("ui.default_section"))
    // the runtime dataset, read from the repository when the page opens (the phone reads Cloud Store's copy of the same file)
    override var kg: KgConfig by mutableStateOf(KgConfig.EMPTY)
        private set

    override suspend fun refresh(): Boolean {
        if (kg !== KgConfig.EMPTY) return true
        val reply = platform.http.send(FleetRequest(doc("kg_url"), anonymous = true))
        if (reply.ok) runCatching { KgConfig.parse(reply.body) }.onSuccess { kg = it }
        return kg !== KgConfig.EMPTY
    }

    override suspend fun reload(): KgConfig { refresh(); return kg }

    override val search: SearchConfig = SearchConfig.parse(doc("search"))
    override val engine = SearchEngine(search, http, Cache("kg-results"), FleetClock::nowMs)
    private val services = KgService.parse(doc("services"))
    // built on first use: its timeout and MCP path are the dataset's
    override val calls: KgCalls by lazy { KgCalls(http, services, search.cgc, kg.timeoutMs, kg.mcpPath) { WEB_SESSION } }
    override val apps: List<KgApp> = KgApp.parse(doc("apps"))
    override val ports: Map<String, Int> = KgApps.ports(doc("ports"))
    override suspend fun <T> io(block: () -> T): T = http.replaying(block)
    override fun open(url: String) { platform.actions.openUrl(url) }

    override fun day(ms: Long): String = FleetDate.ofEpochDay(ms.floorDiv(86_400_000L)).toString()
    override fun fixed2(v: Double): String = FleetFmt.format("%.2f", v)

    override val gatewayUrl: String = doc("gateway_url")
    override val versionName: String = doc("version_name")
    override val gitSha: String = doc("git_sha")

    @Composable
    override fun string(name: String, args: Array<out Any>): String = fleetString(name).let { if (args.isEmpty()) it else FleetFmt.format(it, *args) }

    @Composable
    override fun color(name: String): Color = fleetColor(name)

    /** A browser page has no back key of its own. */
    @Composable
    override fun Back(enabled: Boolean, onBack: () -> Unit) = Unit

    // libs:ai's browser twins: the packed seed assets, sessions in local storage. A plain-http gateway cannot be called from an
    // https page: the chat then gets a door that says so, since a blank address would be requested from the page's own origin.
    private val chat: AiChatState by lazy {
        AiWeb.gatewayUrl = gatewayUrl.takeUnless { jsSecure() && it.startsWith("http:") }.orEmpty()
        AiWeb.assets = ASSETS.associateWith { doc("asset:$it").encodeToByteArray() }
        val ctx = AiCtx()
        val cfg = AiConfig.load(ctx)
        AiChatState(
            AiStandardHost(
                cfg, AiFileSessions(AiFile("ai-sessions.json")), AiMemoryPrefs(cfg.defaultModel, false, ""),
                gateway = AiGatewayBackend(cfg, AiWeb.gatewayUrl, if (AiWeb.gatewayUrl.isEmpty()) NoGateway else AiUrlHttp), agents = AiAgents.load(ctx), system = kg.ask.system, design = AiDesign.load(ctx),
            ),
        ).also { it.chooseMcps(kg.ask.mcps.toSet()) }
    }

    @Composable
    override fun Assistant(ready: Boolean, modifier: Modifier) = KgAssistantPage(chat, kg.ask.suggestions, modifier)

    @Composable
    override fun AssistantSessions(ready: Boolean, onPicked: () -> Unit) = KgAssistantSessions(chat, onPicked)

    @Composable
    override fun ModelPickers(ready: Boolean) = KgModelPickers(chat)

    /** Me: the declared repository's page as GitHub serves it (the phone serves its own clone; a browser needs none). */
    @Composable
    override fun MePage() {
        val me = remember { MeRepo.parse(doc("me")) }
        val where = "${me.owner}/${me.repo}@${me.ref}"
        var page by remember { mutableStateOf<String?>(null) }
        var failure by remember { mutableStateOf("") }
        LaunchedEffect(Unit) {
            val url = doc("me_raw").replace("{owner}", me.owner).replace("{repo}", me.repo).replace("{ref}", me.ref).replace("{entry}", me.entry.ifBlank { "index.html" })
            val reply = platform.http.send(FleetRequest(url, anonymous = true))
            if (reply.ok) page = reply.body else failure = if (reply.code < 0) reply.body else "HTTP ${reply.code}"
        }
        val html = page
        Column(Modifier.fillMaxSize()) {
            if (html != null) {
                val text: String = html
                HostedWebView(object : WebHost {
                    override val html: String? = text
                    override fun create(context: Any): Any = context
                }, Modifier.fillMaxWidth().weight(1f))
            } else {
                KgNote(if (failure.isEmpty()) str("web_me_loading", where) else str("web_me_failed", where, failure), failure.isNotEmpty())
            }
        }
    }

    override val hasPackageManager: Boolean = false
    override suspend fun phoneApps(): List<PhoneApp> = emptyList()
    override suspend fun phoneDetail(pkg: String): PhoneDetail? = null

    private object NoGateway : AiHttp {
        private const val WHY = "the fleet agent gateway is on the mesh over plain http: a browser page cannot call it"
        override fun get(url: String, headers: Map<String, String>, timeoutMs: Int): AiHttp.Response = error(WHY)
        override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int, onChunk: ((String) -> Unit)?): AiHttp.Response = error(WHY)
    }

    private companion object {
        val ASSETS = listOf(
            "ai/ai-design.json", "ai/ai-tasks.json", "ai/ai-catalogue.json", "ai/model-tabs.json", "ai/models-snapshot.json",
            "agents/agents.json", "models/catalogue.json",
        )
    }
}

/** What the generated web entry (ab_cloud-libs-shared/web-host/fleet-web.gradle) calls: the shared shell over the browser's host. */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    val host = remember { KgHostWasm(platform) }
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { host.refresh(); asked = true }
    // the shell retries a dataset that did not arrive, as on the phone
    if (asked) CompositionLocalProvider(LocalAppPlatform provides platform) { KgShell(host, start) }
}
