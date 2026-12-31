package com.diegonmarcos.capitalfinterm

import com.diegonmarcos.fleet.platform.FleetContext

/**
 * #1663 the app's own runtime datasets (repo data/fleet/app/<package>/<dataset>.json), never baked into the app. Null when there is no
 * usable copy yet (first run, offline, a schemaVersion this app does not read): never throws, so the next call asks again.
 */
interface FleetDatasets {
    suspend fun <T> own(dataset: String, parse: (String) -> T, usable: (T) -> Boolean): T?
}

/**
 * Android: Cloud Store's provider when it has synced, else the published file with a last-known-good copy (libs:fleet-data-client).
 * Web: the published file. Both addresses come from data/quotes.json `index_holdings`.
 */
expect fun platformDatasets(ctx: FleetContext): FleetDatasets
