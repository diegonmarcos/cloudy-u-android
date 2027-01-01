package com.diegonmarcos.cloudsuperintel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.superapp.ai.AiDesign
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
    override fun open(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

@Composable
internal actual fun rememberAiSources(): AiSources {
    val ctx = LocalContext.current.applicationContext
    return remember(ctx) { AndroidAiSources(ctx) }
}
