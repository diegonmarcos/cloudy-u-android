package com.diegonmarcos.cloudnav.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2039 (audit #2029 B6) Cloud Nav's tile cache: MapLibre's ambient cache is sized from the declaration
 * (build.json::map_tile_cache.ambient_mb) at every map Cloud Nav creates, so a revisited area is served from the cache
 * instead of fetched again over the network.
 */
class MapTileCache2039Test {
    private fun file(vararg candidates: String) = candidates.map(::File).first { it.isFile }

    @Test fun theSizeIsTheDeclaredOne() {
        val json = file("../build.json", "build.json", "ac_cloud-nav/build.json").readText()
        val declared = Regex("\"ambient_mb\": (\\d+)").findAll(json).map { it.groupValues[1].toLong() }.toList()
        assertEquals("declared once", listOf(MapTileCache.AMBIENT_CACHE_MB), declared)
        assertEquals(512L * 1024 * 1024, MapTileCache.bytes())
        assertTrue("larger than MapLibre's default (50 MB)", MapTileCache.bytes() > 50L * 1024 * 1024)
    }

    @Test fun everyMapSetsIt() {
        val lib = file("../../ab_cloud-libs-shared/libs/maps/src/main/java/com/diegonmarcos/cloudnav/maps/MapsMapFragment.kt",
            "../ab_cloud-libs-shared/libs/maps/src/main/java/com/diegonmarcos/cloudnav/maps/MapsMapFragment.kt",
            "ab_cloud-libs-shared/libs/maps/src/main/java/com/diegonmarcos/cloudnav/maps/MapsMapFragment.kt").readText()
        assertTrue(lib.contains("MapLibre.getInstance(ctx)   // idempotent one-shot init.\n        MapTileCache.ensure(ctx)"))
        for (f in listOf("ExploredMap.kt", "DayMap.kt")) {
            val src = file("src/main/java/com/diegonmarcos/cloudnav/tracker/$f", "app/src/main/java/com/diegonmarcos/cloudnav/tracker/$f",
                "ac_cloud-nav/app/src/main/java/com/diegonmarcos/cloudnav/tracker/$f").readText()
            assertTrue(f, src.contains("MapLibre.getInstance(ctx); com.diegonmarcos.cloudnav.maps.MapTileCache.ensure(ctx); MapView(ctx)"))
        }
        val tc = file("../../ab_cloud-libs-shared/libs/maps/src/main/java/com/diegonmarcos/cloudnav/maps/MapTileCache.kt",
            "../ab_cloud-libs-shared/libs/maps/src/main/java/com/diegonmarcos/cloudnav/maps/MapTileCache.kt",
            "ab_cloud-libs-shared/libs/maps/src/main/java/com/diegonmarcos/cloudnav/maps/MapTileCache.kt").readText()
        assertTrue(tc.contains(".setMaximumAmbientCacheSize(bytes(),"))
    }
}
