package com.diegonmarcos.clouddrive

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.clouddrive.configs.ConfigsFsyncList
import com.diegonmarcos.clouddrive.runtime.Listed
import com.diegonmarcos.clouddrive.runtime.ListedWords
import com.diegonmarcos.clouddrive.runtime.RuntimeDecl
import com.diegonmarcos.clouddrive.runtime.RuntimeListPage
import com.diegonmarcos.clouddrive.runtime.RuntimeLists
import com.diegonmarcos.clouddrive.runtime.RuntimeRows
import com.diegonmarcos.clouddrive.runtime.TextRow
import com.diegonmarcos.clouddrive.sync.CloudRepos
import com.diegonmarcos.clouddrive.sync.ConnectionRow
import com.diegonmarcos.clouddrive.sync.GitHostsDecl
import com.diegonmarcos.clouddrive.sync.line
import com.diegonmarcos.clouddrive.ui.DriveTags
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.FleetRoute
import com.diegonmarcos.fleet.platform.KitUnavailable
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.fleetString
import com.diegonmarcos.superapp.ai.AiChatPage
import com.diegonmarcos.superapp.ai.AiChatState
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiDesign
import com.diegonmarcos.superapp.ai.AiFile
import com.diegonmarcos.superapp.ai.AiFileSessions
import com.diegonmarcos.superapp.ai.AiGatewayBackend
import com.diegonmarcos.superapp.ai.AiMemoryPrefs
import com.diegonmarcos.superapp.ai.AiStandardHost
import com.diegonmarcos.superapp.ai.AiWeb
import com.diegonmarcos.superapp.ai.AiWebAccess
import com.diegonmarcos.superapp.ai.materialAiTheme
import com.diegonmarcos.superapp.fleetconfigs.FleetAboutPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsPageBody
import com.diegonmarcos.superapp.themebg.ThemeBackground
import com.diegonmarcos.superapp.uiicons.UiIcons
import com.diegonmarcos.superapp.uikit.KitPalette
import com.diegonmarcos.superapp.uikit.LocalKitPalette
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * #2490 the pages the browser draws from the APK's own shared code (runtime/WebCoverage). A page is drawn only when what it shows is real in a
 * browser; every other page says it needs the phone, with its declared reason. Addresses and dataset names come from build.json::web and the fleet declaration, as docs.
 */

private fun AppPlatform.json(name: String): JsonObject = Json.parseToJsonElement(docs.require(name)).jsonObject
private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

private val AI_ASSETS = listOf("ai/ai-design.json", "ai/ai-tasks.json", "ai/ai-catalogue.json", "ai/model-tabs.json", "ai/models-snapshot.json")

/** The one chat of the page: it outlives switching tabs, as the APK's does. */
private var webChat: AiChatState? = null

/** libs:ai's chat over the fleet agent gateway's public route. No agent is offered: the gateway's CORS answer allows no agent header. */
private fun chat(platform: AppPlatform): AiChatState = webChat ?: run {
    val declared = platform.json("web_ai")
    AiWeb.gatewayUrl = declared.text("gateway_url")
    AiWeb.assets = AI_ASSETS.associateWith { platform.docs.require("asset:$it").encodeToByteArray() }
    val cfg = AiConfig.load(AiWeb.context).copy(gatewayChatPath = declared.text("chat_path"))
    AiChatState(
        AiStandardHost(
            cfg, AiFileSessions(AiFile("ai-sessions.json")), AiMemoryPrefs(cfg.defaultModel),
            gateway = AiGatewayBackend(cfg, AiWeb.gatewayUrl), design = AiDesign.load(AiWeb.context),
        ),
    )
}.also { webChat = it }

/** One of build.json::web.words. */
@Composable
private fun word(key: String): String = LocalAppPlatform.current.json("web_words").text(key)

@Composable
private fun WebAi() {
    val platform = LocalAppPlatform.current
    val chat = remember(platform) { chat(platform) }
    Column(Modifier.fillMaxSize()) {
        AiWebAccess()
        Text(word("ai_agents"), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelSmall)
        AiChatPage(chat, materialAiTheme(), Modifier.weight(1f).testTag(DriveTags.AI), sessionsList = true)   // the call AiScreen (APK) makes
    }
}

@Composable
private fun words(): ListedWords = ListedWords(word("loading"), word("signed_out"), word("failed"))

/** One list read at runtime over the declared route, with the fleet bearer this browser already holds. */
@Composable
private fun <T> runtimeList(dataset: (RuntimeDecl) -> String, parse: (String) -> List<T>): Listed<T> {
    val platform = LocalAppPlatform.current
    val state by produceState<Listed<T>>(Listed.Loading, platform) {
        val o = platform.json("web_runtime")
        val d = o.getValue("datasets").jsonObject
        val decl = RuntimeDecl(o.text("path"), d.text("connections"), d.text("remotes"), d.text("repos"))
        value = RuntimeLists.read(FleetRoute(emptyList(), o.text("base")), platform.http, AiWeb.bearer(), decl.path, dataset(decl), parse)
    }
    return state
}

@Composable
private fun Connections(title: String, container: Boolean) {
    val state = runtimeList({ it.connections }) { RuntimeLists.connections(it, container) }
    RuntimeListPage(title, state, words(), word("actions")) { c ->
        ConnectionRow(c.line())
    }
}

/** Git ▸ Cloud: the public list the APK's page reads, over the same declaration, with no credential. */
@Composable
private fun CloudList(title: String) {
    val platform = LocalAppPlatform.current
    val state by produceState<Listed<com.diegonmarcos.clouddrive.sync.GitHubRepos.Repo>>(Listed.Loading, platform) {
        val o = platform.json("web_git_cloud")
        val listed = CloudRepos.fetch(o.text("base_url"), GitHostsDecl.parseCloud(o.toString())) { url, headers ->
            val r = platform.http.send(FleetRequest(url, accept = headers["Accept"], anonymous = true))
            if (r.ok) Result.success(r.body) else Result.failure(IllegalStateException(if (r.code < 0) "unreachable" else "HTTP ${r.code}"))
        }
        value = listed.fold({ Listed.Rows(it.repos) }, { Listed.Failed(it.message.orEmpty()) })
    }
    RuntimeListPage(title, state, words(), word("actions")) { TextRow(RuntimeRows.hosted(it)) }
}

/** The page at [tab] / [page] when the browser has it, else null. */
@Composable
internal fun webPage(tab: String, page: String, title: String, openPage: (String) -> Unit): (@Composable () -> Unit)? = when ("$tab/$page") {
    "ai/" -> ({ WebAi() })
    "git/cloud" -> ({ CloudList(title) })
    "git/me" -> ({
        val state = runtimeList({ it.repos }, RuntimeLists::repos)
        RuntimeListPage(title, state, words(), word("actions")) { TextRow(RuntimeRows.repo(it)) }
    })
    "mounts/rclone" -> ({
        val state = runtimeList({ it.remotes }, RuntimeLists::remotes)
        RuntimeListPage(title, state, words(), word("actions")) { TextRow(RuntimeRows.remote(it)) }
    })
    "explorer/cloud" -> ({ Connections(title, container = false) })
    "configs/mounts" -> ({ Connections(title, container = true) })
    "configs/fsync" -> ({ FsyncServers() })
    // the fleet's shared Configs pages (libs:ui-nav-bars), as the APK's ConfigsScreen calls them
    "configs/general", "configs/perms" -> ({ Kit { FleetConfigsPageBody(page, onAppConfigs = { openPage("drive") }) } })
    "configs/about" -> ({ Kit { About() } })
    else -> needsPhone(page.ifEmpty { tab })?.let { reason -> { NeedsPhone(title, reason) } }
}

/** Why the page cannot be in a browser: build.json::web.unavailable, the declaration the fleet's parity check reads. */
@Composable
private fun needsPhone(page: String): String? {
    val declared = LocalAppPlatform.current.json("web_unavailable")
    return (declared[page] as? JsonPrimitive)?.content
}

/** The kit's palette in the app theme's colours: the shared pages' kit drawings need one and this theme provides none. */
@Composable
private fun Kit(content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalKitPalette provides KitPalette(c.surface, c.surfaceVariant, c.onSurface, c.onSurfaceVariant, c.primary, c.outline, c.onPrimary), content = content)
}

/** The fleet's one drawing of "this needs the phone". */
@Composable
private fun NeedsPhone(title: String, reason: String) = Kit { KitUnavailable(title, reason) }

/** Configs ▸ Fsync: the APK's list over the connections read at runtime. */
@Composable
private fun FsyncServers() {
    val kinds = Declarations.parseFsyncKinds(LocalAppPlatform.current.docs.require("web_fsync"))
    val state = runtimeList({ it.connections }) { RuntimeLists.fsyncServers(Declarations.parseConnections(it), kinds) }
    val says = words()
    ConfigsFsyncList(
        header = fleetString("configs_fsync_servers"),
        body = fleetString("configs_fsync_body"),
        emptyText = when (state) {
            Listed.Loading -> says.loading
            Listed.SignedOut -> says.signedOut
            is Listed.Failed -> "${says.failed}: ${state.why}"
            is Listed.Rows -> fleetString("configs_fsync_empty")
        },
        emptyIcon = UiIcons.filled("Storage"),
        rows = (state as? Listed.Rows)?.rows.orEmpty().map { it.line() },
    ) { Text(word("fsync_account"), Modifier.padding(12.dp), style = MaterialTheme.typography.labelSmall) }
}

/** Configs ▸ About: the shared page. The public page shows no mesh address, so each backend says where to read it. */
@Composable
private fun About() {
    val decl = FleetConfigs.current
    val mesh = word("about_mesh")
    FleetAboutPage(decl.copy(about = decl.about.copy(backends = decl.about.backends.map { it.copy(mesh = mesh) })), ThemeBackground.colors(true))
}
