package com.diegonmarcos.cloudnav.configs

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheFolderWalk
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import java.io.File

/**
 * #2030 Cloud Nav's own section of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): the map tiles, one line per file of
 * MapLibre's tile cache (mbgl-offline.db and its WAL / SHM) and one line for the WebView maps (Terrain, Galaxy). The same mechanisms
 * Configs > Cache clears; here they are measured with their dates next to the declared stores.
 */
object NavCacheDetails {
    const val TILES: String = "map-tiles"

    fun register(ctx: Context) {
        val app = ctx.applicationContext
        FleetCacheDetails.register(
            FleetCacheDetail(TILES, "Map tiles", "MapLibre's tile cache of the main map, and the WebView maps of Terrain and Galaxy.", CacheLoader { c ->
                tiles(app.filesDir, File(app.applicationInfo.dataDir, "app_webview"), c)
            }),
        )
    }

    fun tiles(filesDir: File, webview: File, cancelled: () -> Boolean = { false }): CacheReading {
        val mbgl = filesDir.listFiles().orEmpty().filter { it.isFile && it.name.startsWith("mbgl-offline.db") }
            .map { CacheChild("MapLibre · " + it.name, it.length(), 1, it.lastModified()) }
        val web = CacheFolderWalk.scan(webview, emptySet(), cancelled)
        val kids = (mbgl + listOfNotNull(web.takeIf { it.files > 0 }?.let { CacheChild("WebView maps (Terrain, Galaxy)", it.bytes, it.files, it.newest) }))
            .sortedByDescending { it.bytes }
        return CacheReading(kids.sumOf { it.bytes }, kids.sumOf { it.files }, kids.maxOfOrNull { it.newest } ?: 0L, kids)
    }
}
