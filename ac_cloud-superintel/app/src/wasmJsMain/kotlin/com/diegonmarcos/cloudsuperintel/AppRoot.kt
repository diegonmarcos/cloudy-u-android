package com.diegonmarcos.cloudsuperintel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.diegonmarcos.cloudsuperintel.res.Res
import com.diegonmarcos.cloudsuperintel.res.win_cost
import com.diegonmarcos.cloudsuperintel.res.win_cost_sub
import com.diegonmarcos.cloudsuperintel.ui.AiPage
import com.diegonmarcos.cloudsuperintel.ui.LlmPage
import com.diegonmarcos.cloudsuperintel.ui.ModelTasksPage
import com.diegonmarcos.cloudsuperintel.ui.RouterHubPage
import com.diegonmarcos.cloudsuperintel.ui.modelsDecl
import com.diegonmarcos.cloudsuperintel.ui.siContext
import com.diegonmarcos.superapp.ai.materialAiTheme
import com.diegonmarcos.cloudsuperintel.ui.SiTheme
import com.diegonmarcos.cloudsuperintel.ui.SiWindow
import com.diegonmarcos.cloudsuperintel.ui.TopicsScreen
import com.diegonmarcos.cloudsuperintel.ui.WindowTags
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.superapp.ai.AiWeb
import com.diegonmarcos.superapp.ai.AiWebAccess
import com.diegonmarcos.superapp.bottomnav.islandEntries
import com.diegonmarcos.superapp.bottomnav.rememberAccountLauncher
import com.diegonmarcos.superapp.navbarbottom.NavBarBottomHost
import com.diegonmarcos.superapp.navbartop1.NavBarTopFirstRowScaffold
import com.diegonmarcos.superapp.navbartop1.titleHierarchy
import com.diegonmarcos.superapp.navbartop2.NavSectionLayout
import com.diegonmarcos.superapp.themebg.themeBackground
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.compose.resources.stringResource

/** The documents the generated page entry carries (app/build.gradle's fleetWebDocs), set before anything reads them. */
internal object WebBaked {
    lateinit var platform: AppPlatform
    fun doc(name: String): String = platform.docs.require(name)

    private val unavailable: JsonObject by lazy { Json.parseToJsonElement(doc("web_unavailable")).jsonObject }
    fun notice(key: String): String = unavailable.getValue(key).jsonPrimitive.content
    val phonePages: Set<String> by lazy { unavailable.getValue("phone_pages").jsonArray.map { it.jsonPrimitive.content }.toSet() }

    val gatewayUrl: String by lazy { Json.parseToJsonElement(doc("web_ai")).jsonObject.getValue("gateway_url").jsonPrimitive.content }
    val routingUrl: String by lazy { Json.parseToJsonElement(doc("web_ai")).jsonObject.getValue("routing_url").jsonPrimitive.content }
    val routerUrl: String by lazy { Json.parseToJsonElement(doc("web_ai")).jsonObject.getValue("router_url").jsonPrimitive.content }

    /** The packed public assets (build.json::web.docs "asset:<path>"); a private declaration is not among them, so its page says not served. */
    fun assets(): Map<String, ByteArray> = ASSETS.associateWith { doc("asset:$it").encodeToByteArray() }
    private val ASSETS = listOf(
        Agents.ASSET, ApiAccounts.ASSET, "ai/dotfiles.json", "ai/mcp.json", "ai/plugins.json", "ai/pages.json", McpDirectory.ASSET,
        "ai/ai-design.json", "ai/ai-tasks.json", "ai/ai-catalogue.json", "ai/model-tabs.json", "ai/models-snapshot.json",
    )

    val aiPages: Map<String, AiPageSpec> by lazy { AiData.pages(doc("asset:ai/pages.json")) }
}

/**
 * The browser's MainActivity and shell: the fleet's bars over the same navigation declaration, the shared Topics screen, and on every
 * page whose screen is not in src/commonMain yet the declared notice (build.json::web.unavailable). [start] is "section" or "section/page".
 */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    remember(platform) {
        WebBaked.platform = platform
        AiWeb.gatewayUrl = WebBaked.gatewayUrl
        AiWeb.assets = WebBaked.assets()
    }
    SiTheme {
        val nav = Decl.nav
        val asked = start?.split('/').orEmpty()
        var section by rememberSaveable { mutableStateOf(nav.section(asked.getOrNull(0))?.id ?: nav.default()?.id ?: Decl.SECTION_SI) }
        var page by rememberSaveable { mutableStateOf(modelsDecl().resolve(asked.getOrNull(1))) }
        val sec = nav.section(section)
        val pageId = sec?.shownPage(page, WebBaked.aiPages.keys)
        val topId = sec?.path(pageId)?.firstOrNull()?.id ?: pageId
        fun open(sectionId: String, to: String?) { section = sectionId; page = to }
        Box(Modifier.fillMaxSize().themeBackground(dark = true)) {
            NavBarTopFirstRowScaffold(
                title = sec?.label ?: AppConfig.APP_NAME,
                hierarchy = sec?.let { titleHierarchy(it, pageId) }.orEmpty(),
                sections = nav.sections,
                onNavigate = { e -> open(e.sectionId, if (e.depth == 0) null else e.id) },
                onAccount = rememberAccountLauncher(),
                onConfigs = { open(Decl.SECTION_CONFIGS, null) },
                onAi = { open(Decl.SECTION_SI, null) },
                appName = AppConfig.APP_NAME,
                dark = true,
            ) {
                NavBarBottomHost(entries = nav.islandEntries(), selectedId = section, onSelect = { open(it.id, null) }) {
                    val body: @Composable () -> Unit = { Box(Modifier.fillMaxSize()) { WebPage(section, pageId, sec?.page(pageId)?.label) { open(section, it) } } }
                    if (sec != null && sec.pages.isNotEmpty()) {
                        // a tap on the tab already on (a CGC chat under Cloudy MCP KGs) goes back to that tab's page
                        NavSectionLayout(sec, topId, onSelect = { if (it.id != topId) open(sec.id, it.id) }, onReselect = { open(sec.id, it.id) }, modifier = Modifier.fillMaxSize(), content = body)
                    } else body()
                }
            }
        }
    }
}

@Composable
private fun WebPage(section: String, pageId: String?, label: String?, onOpen: (String) -> Unit) {
    if (section == Decl.SECTION_TOPICS && pageId == Decl.PAGE_TOPICS) {
        // no chat source is connected in the page yet: the shared screen with nothing loaded, saying why
        TopicsScreen(TopicsData(TopicsDecl.EMPTY, dm = null, groups = emptyList(), note = WebBaked.notice("topics")), onSend = { _, _ -> }, modifier = Modifier.fillMaxSize())
    } else if (section == Decl.SECTION_MODELS && pageId != null && WebBaked.aiPages[pageId] == null) {
        WebModelsPage(pageId, label, onOpen)
    } else if (WebBaked.aiPages[pageId] != null) {
        AiWebPage(WebBaked.aiPages.getValue(pageId!!), onOpen)
    } else {
        KitUnavailable(label, WebBaked.notice(if (pageId in WebBaked.phonePages) "phone" else "not_yet"), Modifier.fillMaxSize())
    }
}

/** #2524 the Models pages of the shared source; Lite and Tiny need the phone. */
@Composable
private fun WebModelsPage(pageId: String, label: String?, onOpen: (String) -> Unit) {
    val ctx = siContext()
    val theme = materialAiTheme().copy(markdown = true)
    val chat = remember { SiAi.chat(ctx, null) }
    when {
        Decl.llmTab(pageId) != null -> LlmPage(Decl.llmTab(pageId).orEmpty(), theme, Modifier.fillMaxSize())
        pageId == Decl.PAGE_ROUTER -> Column(Modifier.fillMaxSize()) {
            AiWebAccess()
            RouterHubPage(chat, theme, null, onClose = {}, modifier = Modifier.fillMaxSize())
        }
        pageId == Decl.PAGE_TOOLS_TASKS -> ModelTasksPage(theme, Modifier.fillMaxSize()) { KitUnavailable(label, WebBaked.notice("not_yet"), Modifier.fillMaxSize()) }
        else -> KitUnavailable(label, WebBaked.notice(if (pageId in WebBaked.phonePages) "phone" else "not_yet"), Modifier.fillMaxSize())
    }
}

/** A declared AI page; the bearer row signs the gateway's status read on the API page, and its Cost button opens the Cost window. */
@Composable
private fun AiWebPage(spec: AiPageSpec, onOpen: (String) -> Unit) {
    var cost by remember { mutableStateOf(false) }
    val costPage = WebBaked.aiPages["cost"]
    Column(Modifier.fillMaxSize()) {
        if (spec.kind == AiData.KIND_APIS || spec.asset == McpDirectory.ASSET) AiWebAccess()
        AiPage(spec, onCost = costPage?.let { { cost = true } }, onOpen = onOpen)
    }
    if (cost && costPage != null) SiWindow(stringResource(Res.string.win_cost), stringResource(Res.string.win_cost_sub), WindowTags.COST, { cost = false }) { AiPage(costPage) }
}
