package com.diegonmarcos.clouddrive

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.clouddrive.ui.DriveTags
import com.diegonmarcos.clouddrive.runtime.Listed
import com.diegonmarcos.clouddrive.runtime.ListedWords
import com.diegonmarcos.clouddrive.runtime.RuntimeDecl
import com.diegonmarcos.clouddrive.runtime.RuntimeListPage
import com.diegonmarcos.clouddrive.runtime.RuntimeLists
import com.diegonmarcos.clouddrive.runtime.RuntimeRows
import com.diegonmarcos.clouddrive.runtime.TextRow
import com.diegonmarcos.clouddrive.sync.CloudRepos
import com.diegonmarcos.clouddrive.sync.ConnectionLine
import com.diegonmarcos.clouddrive.sync.ConnectionRow
import com.diegonmarcos.clouddrive.sync.GitHostsDecl
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.FleetRoute
import com.diegonmarcos.fleet.platform.LocalAppPlatform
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * #2490 the pages the browser draws from the APK's own shared code. A page is here only when what it shows is real in a browser; every other
 * page says it is in the Android app (WebRoot). Addresses and dataset names come from build.json::web and the fleet declaration, as docs.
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
        ConnectionRow(ConnectionLine(c.name, c.kind, c.endpoint, c.status, c.reason, c.notes))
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
internal fun webPage(tab: String, page: String, title: String): (@Composable () -> Unit)? = when ("$tab/$page") {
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
    else -> null
}
