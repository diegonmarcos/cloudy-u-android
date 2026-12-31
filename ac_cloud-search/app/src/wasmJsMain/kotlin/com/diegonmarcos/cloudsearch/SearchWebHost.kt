@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudsearch

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.diegonmarcos.cloudsearch.core.Cache
import com.diegonmarcos.cloudsearch.core.FleetEndpoint
import com.diegonmarcos.cloudsearch.core.SearchConfig
import com.diegonmarcos.cloudsearch.core.SearchEngine
import com.diegonmarcos.cloudsearch.core.agents.MailBody
import com.diegonmarcos.cloudsearch.core.agents.MailHeader
import com.diegonmarcos.cloudsearch.core.agents.MailSource
import com.diegonmarcos.cloudsearch.core.agents.PageText
import com.diegonmarcos.cloudsearch.data.AgentPrefs
import com.diegonmarcos.cloudsearch.data.AgentService
import com.diegonmarcos.cloudsearch.data.FleetCalls
import com.diegonmarcos.cloudsearch.data.ModelCatalog
import com.diegonmarcos.cloudsearch.data.PageDoor
import com.diegonmarcos.cloudsearch.data.Prefs
import com.diegonmarcos.cloudsearch.data.ReportStore
import com.diegonmarcos.cloudsearch.data.RunStore
import com.diegonmarcos.cloudsearch.data.SavedStore
import com.diegonmarcos.cloudsearch.kg.KgHost
import com.diegonmarcos.cloudsearch.kg.KgPages
import com.diegonmarcos.cloudsearch.ui.Chip
import com.diegonmarcos.cloudsearch.ui.LocalGlass
import com.diegonmarcos.cloudsearch.ui.Metrics
import com.diegonmarcos.cloudsearch.ui.NAV
import com.diegonmarcos.cloudsearch.ui.SearchAssistant
import com.diegonmarcos.cloudsearch.ui.SearchShell
import com.diegonmarcos.cloudsearch.ui.SearchState
import com.diegonmarcos.cloudsearch.ui.Type
import com.diegonmarcos.cloudsearch.ui.str
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.fleet.platform.FleetFmt
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.WasmFleetResources
import com.diegonmarcos.fleet.platform.WebPane
import com.diegonmarcos.superapp.ai.AiAgents
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiDesign
import com.diegonmarcos.superapp.ai.AiFile
import com.diegonmarcos.superapp.ai.AiFileSessions
import com.diegonmarcos.superapp.ai.AiGatewayBackend
import com.diegonmarcos.superapp.ai.AiPrefs
import com.diegonmarcos.superapp.ai.AiPublicFetch
import com.diegonmarcos.superapp.ai.AiStandardHost
import com.diegonmarcos.superapp.ai.AiUrlHttp
import com.diegonmarcos.superapp.ai.AiWeb
import kotlin.random.Random

private fun jsDay(ms: Double): String = js("new Intl.DateTimeFormat('en-GB', {dateStyle: 'medium'}).format(new Date(ms))")

private fun jsStamp(ms: Double): String = js("new Intl.DateTimeFormat('en-GB', {dateStyle: 'medium', timeStyle: 'short'}).format(new Date(ms))")

private fun jsToday(ms: Double): String = js("new Date(ms - new Date(ms).getTimezoneOffset() * 60000).toISOString().slice(0, 10)")

/** A browser cannot reach Cloud Mail or Cloud Browser: an agent run says so and reads nothing. */
private const val NEEDS_PHONE = "an agent run reads mail and pages through Cloud Mail and Cloud Browser on the phone"

private object NoMail : MailSource {
    override fun messages(from: String, subject: String, sinceMs: Long, limit: Int): List<MailHeader> = error(NEEDS_PHONE)
    override fun body(accountId: String, id: String): MailBody = error(NEEDS_PHONE)
}

/** A phosphor vector drawable's paths, as the APK's res/drawable holds them. */
private fun vector(name: String, xml: String): ImageVector {
    fun attr(a: String) = Regex("""android:$a="([^"]+)"""").find(xml)?.groupValues?.get(1)
    val builder = ImageVector.Builder(name, 24.dp, 24.dp, attr("viewportWidth")?.toFloat() ?: 256f, attr("viewportHeight")?.toFloat() ?: 256f)
    Regex("""android:pathData="([^"]+)"""").findAll(xml).forEach {
        builder.addPath(PathParser().parsePathString(it.groupValues[1]).toNodes(), fill = SolidColor(Color.Black))
    }
    return builder.build()
}

/** [SearchServices] in the browser: the declarations baked into the page, fetch, and the browser's storage. */
internal class WebServices(private val platform: AppPlatform) : SearchServices {
    private val http = WebHttp(platform.http)
    private val icons = HashMap<String, ImageVector>()

    override val cfg: SearchConfig = SearchConfig.parse(SearchConfig.withAgents(webDoc("search"), webDoc("agents")))
    override val engine = SearchEngine(cfg, http, Cache("search-results"), FleetClock::nowMs)
    override val fleet = FleetCalls(http, FleetEndpoint.parse(webDoc("endpoints"))) { WEB_SESSION }
    private val kv = WebKv(platform.kv("cloud_search"))
    override val saved = SavedStore(kv)
    override val prefs = Prefs(kv, cfg, webDoc("dark_default").toBoolean())
    override val models = ModelCatalog(cfg, http, Cache("search-catalog"), FleetClock::nowMs)

    override val agents: AgentService? = cfg.agents?.let { a ->
        val files = platform.kv("cloud_search_agents")
        AgentService(
            http, cfg, a, models,
            AgentPrefs(kv, a, cfg.ai.defaultModel) { jsToday(it.toDouble()) },
            RunStore(WebTextFile(files, "runs")), ReportStore(WebTextFile(files, "reports")),
            object : PageDoor {
                override fun text(url: String, maxChars: Int) = PageText(false, url, "", "", false, NEEDS_PHONE)
                override fun open(url: String, group: String) = this@WebServices.open(url)
            },
            NoMail, FleetClock::nowMs, { Random.nextLong().toULong().toString(16) },
        )
    }

    // libs:ai's browser halves: the packed seed assets, sessions in local storage, the gateway's public route
    override fun newAssistant(): Assistant = SearchAssistant(newChat("ai-sessions.json", ""), AiPublicFetch)

    override val kg: KgHost by lazy { KgHost(this, KgWeb(platform, http, cfg) { newChat("kg-ai-sessions.json", it) }) }

    private fun newChat(sessions: String, system: String): AiChatState {
        AiWeb.gatewayUrl = webDoc("gateway_url")
        AiWeb.assets = ASSETS.associateWith { webDoc("asset:$it").encodeToByteArray() }
        val ctx = AiWeb.context
        val config = AiConfig.load(ctx)
        val chatPrefs = object : AiPrefs {
            override var model: String
                get() = prefs.model
                set(v) { prefs.model = v }
            override var web: Boolean
                get() = prefs.web
                set(v) { prefs.web = v }
            override var agent: String
                get() = prefs.agent
                set(v) { prefs.agent = v }
        }
        val chatHost = AiStandardHost(
            config, AiFileSessions(AiFile(sessions)), chatPrefs,
            gateway = AiGatewayBackend(config, AiWeb.gatewayUrl, AiUrlHttp), agents = AiAgents.load(ctx),
            opener = { open(it) }, system = system, design = AiDesign.load(ctx),
        )
        return AiChatState(chatHost)
    }

    override suspend fun <T> io(block: () -> T): T = http.replaying(block)
    override fun now(): Long = FleetClock.nowMs()
    override fun open(url: String) { platform.actions.openUrl(url) }
    override fun installed(pkg: String): Boolean? = null
    override fun launch(pkg: String): Boolean = false
    override fun keyStatus(provider: String): KeyStatus = KeyStatus(false, "the AI-key engine is on the phone")
    override fun openKeySettings(provider: String): Boolean = false

    override fun text(name: String, vararg args: Any): String {
        val s = WasmFleetResources.strings[name] ?: error("strings.xml declares no $name")
        return if (args.isEmpty()) s else FleetFmt.format(s, *args)
    }

    override fun color(name: String): Color? = WasmFleetResources.colors[name]?.let { Color(it.toInt()) }

    @Composable
    override fun painter(name: String): Painter = rememberVectorPainter(icons.getOrPut(name) { vector(name, webDoc("drawable:$name")) })

    override fun day(ms: Long): String = jsDay(ms.toDouble())
    override fun stamp(ms: Long): String = jsStamp(ms.toDouble())
    override fun grouped2(v: Double): String = FleetFmt.number(v, 2)

    /** The Search tab in a browser: the declared front end in a frame, and a way to open it on its own. */
    @Composable
    override fun WebSearch(state: SearchState) {
        val g = LocalGlass.current
        val url = webDoc("web_search_url")
        Column(Modifier.fillMaxSize().testTag("search_web_page")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = Metrics.gutter, vertical = Metrics.small), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${NAV.section(state.section)?.label.orEmpty()} › ${url.substringAfter("://").substringBefore('/')}",
                    Modifier.weight(1f), color = g.text, style = Type.style(Type.small, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Chip(str("web_open"), "search_web_open", icon = "ph_arrow_square_out") { open(url) }
            }
            WebPane(url, Modifier.weight(1f).fillMaxWidth())
        }
    }

    override fun newWebPane(): Any? = null

    private companion object {
        val ASSETS = listOf(
            "ai/ai-design.json", "ai/ai-tasks.json", "ai/ai-catalogue.json", "ai/model-tabs.json", "ai/models-snapshot.json",
            "agents/agents.json", "models/catalogue.json",
        )
    }
}

/** Opens the address a link names: a section, or a page of one (build.json::ui.sections). */
internal fun SearchState.openAddress(id: String) {
    if (NAV.section(id) != null) return openSection(id)
    val section = NAV.sections.firstOrNull { s -> s.pages.any { it.id == id } }?.id ?: return
    when (section) {
        "chat" -> { openSection(section); chatPage = id }
        "research" -> { openSection(section); researchPage = id }
        "cgc" -> { openSection(section); cgcPage = id }
        in KgPages.SECTIONS -> { openSection(section); kgPage[section] = id }
        in sampleSections -> { openSection(section); samplePage[section] = id }
        in verticalSections -> open(id)
    }
}

/** What the generated web entry (ab_cloud-libs-shared/web-host/fleet-web.gradle) calls: the shared shell over the browser's services. */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    val state = remember { SearchState(WebServices(platform)).also { s -> start?.let { s.openAddress(it) } } }
    CompositionLocalProvider(LocalAppPlatform provides platform) { SearchShell(state) }
}
