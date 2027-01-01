package com.diegonmarcos.cloudsuperintel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.superapp.ai.AiConfig
import com.diegonmarcos.superapp.ai.AiDesign
import com.diegonmarcos.superapp.ai.AiWeb
import com.diegonmarcos.superapp.chat.json.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/* The browser's half of [AiSources]: the packed public assets, no private store, and the gateway's /health over the fleet HTTP seam. */
private object WebAiSources : AiSources {
    override fun changes(): Flow<Unit> = emptyFlow()
    override fun asset(name: String): String = AiWeb.assets[name]?.decodeToString().orEmpty()
    override fun design(): AiDesign = AiDesign.load(AiWeb.context)
    override fun privateSource(authority: String, method: String): PrivateSource = PrivateSource { null }

    override suspend fun healthAgents(): JSONObject? {
        if (AiWeb.gatewayUrl.isBlank()) return null
        val url = AiWeb.gatewayUrl.trimEnd('/') + AiConfig.load(AiWeb.context).gatewayHealthPath
        // the gateway allows any origin, so the call carries no cookie and is signed with the bearer the person gave this page
        val reply = runCatching { FleetPlatform.current.http.send(FleetRequest(url, bearer = AiWeb.bearer().ifBlank { null }, anonymous = true, timeoutMs = 5000)) }.getOrNull()
        return Agents.healthAgents(reply?.takeIf { it.ok }?.body)
    }

    /** The usage table's declaration is fleet-private, so no page ever reaches a read. */
    override fun usage(cfg: CostConfig, bearer: String) = null to WebBaked.notice("phone")

    override fun open(url: String) = jsOpen(url)

    // #2523 the router's probe, signed with the bearer the person gave this page; null where the browser cannot reach it
    override suspend fun routerProbe(): String? {
        val bearer = AiWeb.bearer().ifBlank { return null }
        val reply = runCatching { FleetPlatform.current.http.send(FleetRequest(WebBaked.routerUrl + "/probe", bearer = bearer, anonymous = true, timeoutMs = 60000)) }.getOrNull()
        return reply?.body
    }

    /** The private pages are the phone's. */
    override fun unlocked() = false
}

@JsFun("(u) => { window.open(u, '_blank', 'noopener'); }")
private external fun jsOpen(url: String)

@Composable
internal actual fun rememberAiSources(): AiSources = remember { WebAiSources }
