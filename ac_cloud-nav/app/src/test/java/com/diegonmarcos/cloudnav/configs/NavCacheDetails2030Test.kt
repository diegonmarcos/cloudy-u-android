package com.diegonmarcos.cloudnav.configs

import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #2030 Cloud Nav's Cache & Data: the map tiles section measures MapLibre's tile cache files and the WebView maps, and build.json
 * declares the map stores (the declaration parses into the shape libs:ui-nav-bars bakes).
 */
class NavCacheDetails2030Test {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun maplibre_files_and_the_webview_maps_are_each_a_line() {
        val files = tmp.newFolder("files"); val web = tmp.newFolder("app_webview")
        File(files, "mbgl-offline.db").writeBytes(ByteArray(800)); File(files, "mbgl-offline.db-wal").writeBytes(ByteArray(50))
        File(files, "other.json").writeBytes(ByteArray(999))
        File(web, "Default/HTTP Cache").mkdirs(); File(web, "Default/HTTP Cache/x").writeBytes(ByteArray(300))
        val r = NavCacheDetails.tiles(files, web)
        assertEquals(listOf("MapLibre · mbgl-offline.db", "WebView maps (Terrain, Galaxy)", "MapLibre · mbgl-offline.db-wal"), r.children.map { it.name })
        assertEquals(1150L, r.bytes)    // other.json is not a tile cache
        assertTrue(NavCacheDetails.tiles(files, File(web, "absent")).children.none { it.name.startsWith("WebView") })
    }

    @Test fun build_json_declares_the_tile_caches_with_every_field() {
        val bj = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "build.json") }
            .first { it.isFile && it.readText().contains("\"background_network\"") }
        val stores = JSONObject(bj.readText()).getJSONObject("background_network").getJSONArray("stores")
        val decls = FleetConfigs.parse(JSONObject().put("cache_stores", stores).toString()).cacheStores
        val ids = decls.map { it.id }
        for (id in listOf("map-tiles", "webview-maps", "webview-http-cache")) assertTrue("$id is not declared", id in ids)
        assertEquals(stores.length(), decls.size)
        assertTrue(decls.all { it.what.isNotBlank() && it.refetchCost.isNotBlank() && it.invalidation.isNotBlank() })
    }
}
