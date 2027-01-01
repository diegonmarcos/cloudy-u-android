package com.diegonmarcos.cloudsuperintel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.diegonmarcos.cloudsuperintel.ui.SiShell
import com.diegonmarcos.cloudsuperintel.ui.SiTheme
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.superapp.ai.AiWeb
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The documents the generated page entry carries (app/build.gradle's fleetWebDocs), set before anything reads them. */
internal object WebBaked {
    lateinit var platform: AppPlatform
    fun doc(name: String): String = platform.docs.require(name)

    private val unavailable: JsonObject by lazy { Json.parseToJsonElement(doc("web_unavailable")).jsonObject }
    fun notice(key: String): String = unavailable.getValue(key).jsonPrimitive.content
    val phonePages: Set<String> by lazy { unavailable.getValue("phone_pages").jsonArray.map { it.jsonPrimitive.content }.toSet() }

    val gatewayUrl: String by lazy { Json.parseToJsonElement(doc("web_ai")).jsonObject.getValue("gateway_url").jsonPrimitive.content }
    val version: String by lazy { Json.parseToJsonElement(doc("web_ai")).jsonObject.getValue("version").jsonPrimitive.content }
    val sha: String by lazy { Json.parseToJsonElement(doc("web_ai")).jsonObject.getValue("sha").jsonPrimitive.content }
    /** The C3 Bot feed's public addresses, tried in order. */
    val feedBases: List<String> by lazy { Json.parseToJsonElement(doc("web_ai")).jsonObject.getValue("feed_bases").jsonArray.map { it.jsonPrimitive.content } }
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

/** The browser's MainActivity: it hands the page's documents to the libs and draws the same [SiShell]. [start] is "section" or "section/page". */
@Composable
fun AppRoot(platform: AppPlatform, start: String?) {
    remember(platform) {
        WebBaked.platform = platform
        AiWeb.gatewayUrl = WebBaked.gatewayUrl
        AiWeb.assets = WebBaked.assets()
    }
    SiTheme { SiShell(start) }
}
