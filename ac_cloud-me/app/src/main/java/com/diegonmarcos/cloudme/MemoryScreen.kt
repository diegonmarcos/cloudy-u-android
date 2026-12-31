package com.diegonmarcos.cloudme

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.superapp.fleetendpoints.android.FleetBoot
import com.diegonmarcos.superapp.fleetendpoints.android.FleetEndpointsClient
import com.diegonmarcos.superapp.fleetendpoints.android.FleetHttpInstall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The phone's side of the Memory page (MemoryView): am-api resolved from Cloud Account's published endpoints and one read
 * path fetched over the fleet transport. Runs off the main thread.
 */
private fun memFetch(ctx: Context, path: String): MemoryRead {
    val pulled = runCatching { FleetEndpointsClient.pull(ctx) }.getOrNull() as? FleetEndpointsClient.Outcome.Pulled
        ?: return MemoryRead(null, null, "Cloud Account did not publish the fleet endpoints (sign in and grant fleet.endpoints)")
    val svc = pulled.published.entries.firstOrNull { it.service == MemoryModel.SERVICE }
        ?: return MemoryRead(null, null, "am-api is not in Cloud Account's endpoint catalogue yet (update Cloud Account)")
    FleetHttpInstall.install()
    FleetBoot.register(pulled.published.entries, pulled.published.bearer)
    return MemoryClient.read(svc.mesh, svc.public, pulled.published.bearer, path)
}

@Composable
fun MemoryScreen(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current.applicationContext
    MemoryView({ path -> withContext(Dispatchers.IO) { memFetch(ctx, path) } }, modifier)
}
