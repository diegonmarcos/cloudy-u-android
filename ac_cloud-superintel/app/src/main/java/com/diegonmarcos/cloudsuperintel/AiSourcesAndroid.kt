package com.diegonmarcos.cloudsuperintel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudsuperintel.specialists.DeviceSpecialists
import com.diegonmarcos.superapp.ai.AiDesign
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/* The phone's half of [AiSources]. */
private class AndroidAiSources(private val ctx: Context) : AiSources {
    // #1562 mcp.json and plugins.json are served datasets: the rows redraw when Cloud Store syncs them.
    override fun changes() = AiData.observeRows(ctx)
    override fun asset(name: String) = AiData.asset(ctx, name)
    override fun design() = AiDesign.load(ctx)
    override fun privateSource(authority: String, method: String) = PrivateSource.account(ctx, authority, method)
    override suspend fun healthAgents() = Agents.healthAgents(withContext(Dispatchers.IO) { Agents.fetchHealth(ctx) })
    override fun usage(cfg: CostConfig, bearer: String) = Cost.fetch(cfg, bearer)
    // #2523 the router's public door (the fleet bearer, checked at the edge). A probe that found a fault answers 503 with the report.
    override suspend fun routerProbe(): String? = withContext(Dispatchers.IO) {
        // #2544 no report: say why ("!cause", McpDirectory.failure), so "did not answer" is diagnosable on the phone
        val bearer = DeviceSpecialists.bearer(ctx) ?: return@withContext "!no fleet bearer from Cloud Account"
        runCatching {
            val c = URL(BuildConfig.MCP_ROUTER_URL + "/probe").openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 5000; c.readTimeout = 60000
                c.instanceFollowRedirects = false
                c.setRequestProperty("Accept", "application/json")
                com.diegonmarcos.superapp.aiengine.AiRoute.publicHeaders(bearer).forEach { (k, v) -> c.setRequestProperty(k, v) }
                val code = c.responseCode
                if (code != 200 && code != 503) "!HTTP $code" else (if (code == 200) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }
            } finally { c.disconnect() }
        }.getOrElse { "!" + it.javaClass.simpleName }
    }
    override val openVault: (() -> Unit) = {
        runCatching { ctx.packageManager.getLaunchIntentForPackage(BuildConfig.MCP_VAULT_PACKAGE)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }
    override fun unlocked() = DeviceSpecialists.bearer(ctx) != null
    override fun open(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

@Composable
internal actual fun rememberAiSources(): AiSources {
    val ctx = LocalContext.current.applicationContext
    return remember(ctx) { AndroidAiSources(ctx) }
}
