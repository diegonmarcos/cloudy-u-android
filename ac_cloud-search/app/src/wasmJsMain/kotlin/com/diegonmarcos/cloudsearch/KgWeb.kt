package com.diegonmarcos.cloudsearch

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudsearch.core.Http
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.kg.KgApp
import com.diegonmarcos.cloudsearch.kg.KgApps
import com.diegonmarcos.cloudsearch.kg.KgCalls
import com.diegonmarcos.cloudsearch.kg.KgConfig
import com.diegonmarcos.cloudsearch.kg.KgNote
import com.diegonmarcos.cloudsearch.kg.KgPlatform
import com.diegonmarcos.cloudsearch.kg.KgService
import com.diegonmarcos.cloudsearch.kg.MeRepo
import com.diegonmarcos.cloudsearch.kg.PhoneApp
import com.diegonmarcos.cloudsearch.kg.PhoneDetail
import com.diegonmarcos.cloudsearch.ui.KgAskPage
import com.diegonmarcos.cloudsearch.ui.KgModelPickers
import com.diegonmarcos.cloudsearch.ui.str
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.HostedWebView
import com.diegonmarcos.fleet.platform.WebHost
import com.diegonmarcos.superapp.ai.AiChatState

/** [KgPlatform] in the browser: the declarations app/build.gradle baked into the page, fetch, and the browser's storage. */
internal class KgWeb(
    private val platform: AppPlatform, private val http: Http, private val cfg: SearchConfig,
    private val newChat: (system: String) -> AiChatState,
) : KgPlatform {
    // the runtime dataset, read from the repository when a page first needs it (the phone reads Cloud Store's copy of the same file)
    override var kg: KgConfig by mutableStateOf(KgConfig.EMPTY)
        private set

    override suspend fun refresh(): Boolean {
        if (kg !== KgConfig.EMPTY) return true
        val reply = platform.http.send(FleetRequest(webDoc("kg_url"), anonymous = true))
        if (reply.ok) runCatching { KgConfig.parse(reply.body) }.onSuccess { kg = it }
        return kg !== KgConfig.EMPTY
    }

    private val services = KgService.parse(webDoc("endpoints"))
    // built on first use: its timeout and MCP path are the dataset's
    override val calls: KgCalls by lazy { KgCalls(http, services, cfg.cgc, kg.timeoutMs, kg.mcpPath) { WEB_SESSION } }
    override val apps: List<KgApp> = KgApp.parse(webDoc("fleet_apps"))
    override val ports: Map<String, Int> = KgApps.portsOfApps(webDoc("fleet_apps"))
    override val gatewayUrl: String = webDoc("gateway_url")
    override val versionName: String = webDoc("version_name")

    /** A browser page has no back key of its own. */
    @Composable
    override fun Back(enabled: Boolean, onBack: () -> Unit) = Unit

    /** Me: the declared repository's page as GitHub serves it (the phone serves its own clone; a browser needs none). */
    @Composable
    override fun MePage() {
        val me = remember { MeRepo.parse(webDoc("me")) }
        val where = "${me.owner}/${me.repo}@${me.ref}"
        var page by remember { mutableStateOf<String?>(null) }
        var failure by remember { mutableStateOf("") }
        LaunchedEffect(Unit) {
            val url = webDoc("me_raw").replace("{owner}", me.owner).replace("{repo}", me.repo).replace("{ref}", me.ref).replace("{entry}", me.entry.ifBlank { "index.html" })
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

    private val chat: AiChatState by lazy { newChat(kg.ask.system).also { it.chooseMcps(kg.ask.mcps.toSet()) } }

    @Composable
    override fun Ask(ready: Boolean, modifier: Modifier) = KgAskPage(chat, kg.ask.suggestions, modifier)

    @Composable
    override fun ModelPickers(ready: Boolean) = KgModelPickers(chat)

    override val hasPackageManager: Boolean = false
    override suspend fun phoneApps(): List<PhoneApp> = emptyList()
    override suspend fun phoneDetail(pkg: String): PhoneDetail? = null
}
