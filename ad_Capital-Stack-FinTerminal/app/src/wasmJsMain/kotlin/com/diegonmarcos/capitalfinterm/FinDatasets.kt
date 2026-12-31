package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.capitalfinterm.ui.IndexHoldingsStore
import com.diegonmarcos.fleet.platform.FleetContext
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.superapp.fleetdata.SchemaCheck

/** The schemaVersion this app reads, the one libs:fleet-data-client's reader is built with. */
private const val SCHEMA = 1

/**
 * The browser has no Cloud Store: the published file, asked through the platform's HTTP engine (fetch) at the address data/quotes.json
 * declares, refused unless libs:fleet-data-client's schema check accepts it. The browser's own cache is the kept copy.
 */
actual fun platformDatasets(ctx: FleetContext): FleetDatasets = object : FleetDatasets {
    override suspend fun <T> own(dataset: String, parse: (String) -> T, usable: (T) -> Boolean): T? {
        val path = "app/" + FleetPlatform.current.docs.require("application_id") + "/" + dataset
        val url = IndexHoldingsStore.publishedUrl(AssetData.read(ctx, QuotesStore.DECL), path) ?: return null
        val reply = FleetPlatform.current.http.send(FleetRequest(url, anonymous = true))
        if (!reply.ok || SchemaCheck.check(reply.body, SCHEMA) !is SchemaCheck.Result.Ok) return null
        return runCatching { parse(reply.body) }.getOrNull()?.takeIf(usable)
    }
}
