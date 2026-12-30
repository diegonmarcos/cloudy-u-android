package com.diegonmarcos.capitalfinterm.ui

import com.diegonmarcos.capitalfinterm.AssetData
import com.diegonmarcos.capitalfinterm.IndexBasket
import com.diegonmarcos.capitalfinterm.IndexHoldings
import com.diegonmarcos.capitalfinterm.PerfBasket
import com.diegonmarcos.capitalfinterm.PerfDecl
import com.diegonmarcos.capitalfinterm.PerfPortfolios
import com.diegonmarcos.capitalfinterm.json.JSONObject
import com.diegonmarcos.capitalfinterm.platformCache
import com.diegonmarcos.capitalfinterm.platformDatasets
import com.diegonmarcos.fleet.platform.FleetContext

/**
 * #1663 / #1702 the index holdings as the app reads them: the RUNTIME dataset `index-holdings` (repo data/fleet/app/<package>/index-holdings.json), never an
 * asset of the APK. Two routes through [FleetDatasets]: (1) Cloud Store's provider, when it is installed and has synced; (2) ON DEMAND, the
 * client's own reader over the dataset's published file (the manifest's raw.githubusercontent.com source), schema-checked and kept as its last-known-good
 * copy in the app's files, so the first open needs no Cloud Store sync and an offline open answers from the cache. Null only when both are empty (first run,
 * offline): never throws, a null is never remembered, so the next call asks again.
 */
object IndexHoldingsStore {
    private val served = platformCache<Unit, Map<String, IndexBasket>>()

    /** The published file of an own dataset route (`app/<package>/<dataset>`), the one the fleet manifest syncs from; the address is declared in data/quotes.json `index_holdings`, none in the code. */
    internal fun publishedUrl(quotesJson: String, path: String): String? =
        runCatching { JSONObject(quotesJson).getJSONObject("index_holdings").getString("url_template").replace("{path}", path) }.getOrNull()?.takeIf { it.startsWith("https://") }

    suspend fun load(ctx: FleetContext): Map<String, IndexBasket>? {
        served[Unit]?.let { return it }
        return platformDatasets(ctx).own(IndexHoldings.DATASET, { IndexHoldings.parse(it) }, { it.isNotEmpty() })?.also { served[Unit] = it }
    }
}

/**
 * #1722 the performance portfolios as the app reads them: the DECLARATION is the asset data/portfolios.json; the constituents and weights are the RUNTIME
 * dataset it names (repo data/fleet/app/<package>/perf-portfolios.json), never an asset of the APK. The dataset comes through libs:fleet-data-client twice
 * over, as the index holdings do: Cloud Store's provider when it has synced, else the client's own reader over the dataset's published file (the address
 * declared in data/quotes.json `index_holdings.url_template`), schema-checked and kept as last-known-good in the app's files. Null only when both are
 * empty (first run, offline): never throws, a null is never remembered, so the next call asks again.
 */
object PerfStore {
    const val DECL = "portfolios.json"
    private val declCache = platformCache<Unit, PerfDecl>()
    private val served = platformCache<Unit, Map<String, PerfBasket>>()

    fun decl(ctx: FleetContext): PerfDecl? = declCache[Unit] ?: runCatching { PerfPortfolios.parseDecl(AssetData.read(ctx, DECL)) }.getOrNull()?.also { declCache[Unit] = it }

    suspend fun load(ctx: FleetContext): Map<String, PerfBasket>? {
        served[Unit]?.let { return it }
        val dataset = decl(ctx)?.dataset ?: return null
        return platformDatasets(ctx).own(dataset, { PerfPortfolios.parse(it) }, { it.isNotEmpty() })?.also { served[Unit] = it }
    }
}
