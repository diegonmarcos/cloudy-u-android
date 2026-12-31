package com.diegonmarcos.capitalfinterm.ui

import com.diegonmarcos.capitalfinterm.FinSearchIndex
import com.diegonmarcos.capitalfinterm.platformCache
import com.diegonmarcos.fleet.platform.FleetDispatchers
import kotlinx.coroutines.withContext

/** The remote symbol list of the search (#1370), fetched once per process off the main thread; a failed fetch is retried by the next query. */
object RemoteTickers {
    private val cached = platformCache<Unit, List<Pair<String, String>>>()

    suspend fun get(fetch: suspend () -> String): List<Pair<String, String>> {
        cached[Unit]?.let { return it }
        return withContext(FleetDispatchers.io) { FinSearchIndex.parseTickers(fetch()).also { if (it.isNotEmpty()) cached[Unit] = it } }
    }
}
