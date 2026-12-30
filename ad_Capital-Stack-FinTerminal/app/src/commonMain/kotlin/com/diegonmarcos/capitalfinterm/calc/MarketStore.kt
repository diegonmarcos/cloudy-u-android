package com.diegonmarcos.capitalfinterm.calc

import com.diegonmarcos.capitalfinterm.platformCache
import com.diegonmarcos.capitalfinterm.platformDatasets
import com.diegonmarcos.fleet.platform.FleetContext

/**
 * #2465 the runtime dataset `pricing-market`, read as PerfStore reads its dataset: Cloud Store's provider when it has synced, else the published
 * file, kept as last-known-good. Null only when both are empty (first run, offline): the pages then say so.
 */
object MarketStore {
    private val served = platformCache<Unit, Market>()
    val cached: Market? get() = served[Unit]

    suspend fun load(ctx: FleetContext): Market? {
        cached?.let { return it }
        return platformDatasets(ctx).own(Market.DATASET, { Market.parse(it) }, { it.loaded })?.also { served[Unit] = it }
    }
}
