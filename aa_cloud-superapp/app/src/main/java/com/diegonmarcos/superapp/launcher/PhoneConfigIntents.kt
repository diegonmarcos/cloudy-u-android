package com.diegonmarcos.superapp.launcher

import android.content.Context
import android.content.Intent

/**
 * Phone > Configs: Android Settings tiles whose target is an `intent:` URI. A device (or ROM) that has no activity for one deep
 * Settings screen must never get a dead tap, so at render time each tile is checked with PackageManager.resolveActivity:
 *   1. its own target resolves        -> kept as declared;
 *   2. else its `fallback` resolves   -> the tile opens the parent Settings screen instead;
 *   3. else                           -> the tile is drawn disabled ([Sections.AggTile.comingSoon]: dimmed, ignores taps).
 * A folder holds tiles, so it is resolved through its children and dimmed only when none of them can open.
 * Targets that are not `intent:` URIs (action:, page:, extapp:, https) are left untouched.
 */
object PhoneConfigIntents {
    /** One Settings screen as an Intent-scheme URI: `intent:#Intent;action=android.settings.WIFI_SETTINGS;end`. */
    fun isIntentUri(target: String): Boolean = target.startsWith("intent:")

    /** The tile as it should be drawn and opened, given [canResolve] (true when some activity handles the intent URI). */
    fun resolve(tile: Sections.AggTile, canResolve: (String) -> Boolean): Sections.AggTile {
        if (tile.separator) return tile
        if (tile.children.isNotEmpty()) {
            val kids = tile.children.map { resolve(it, canResolve) }
            return tile.copy(children = kids, comingSoon = kids.none { it.separator || !it.comingSoon })
        }
        if (!isIntentUri(tile.target)) return tile
        if (canResolve(tile.target)) return tile
        if (tile.fallback.isNotBlank() && canResolve(tile.fallback)) return tile.copy(target = tile.fallback, fallback = "")
        return tile.copy(comingSoon = true)
    }

    fun resolve(tiles: List<Sections.AggTile>, canResolve: (String) -> Boolean): List<Sections.AggTile> =
        tiles.map { resolve(it, canResolve) }

    /** The device check: parse the URI as launchUri does, then ask the package manager. Never throws. */
    fun resolverFor(ctx: Context): (String) -> Boolean {
        val pm = ctx.packageManager
        return { uri ->
            runCatching {
                pm.resolveActivity(Intent.parseUri(uri, Intent.URI_INTENT_SCHEME), 0) != null
            }.getOrDefault(false)
        }
    }
}
