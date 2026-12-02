package com.diegonmarcos.cloudnav.maps

import android.content.Context
import org.maplibre.android.offline.OfflineManager

/**
 * #2039 (audit #2029 B6) the size of MapLibre's ambient tile cache, set once per process at the first map.
 *
 * Nothing set it before, so MapLibre's small default applied: panning back over an area, or the next day's route, fetched
 * again tiles the cache had already evicted (vector, raster/satellite, hybrid and terrain tiles of every map in Cloud Nav).
 * The declared size is ac_cloud-nav/build.json::map_tile_cache.ambient_mb; MapTileCache2039Test holds both equal.
 */
object MapTileCache {
    /** Ambient tile cache, in MB. */
    const val AMBIENT_CACHE_MB = 512L

    /** Pure: the cache size in bytes. */
    fun bytes(mb: Long = AMBIENT_CACHE_MB): Long = mb * 1024L * 1024L

    @Volatile private var applied = false

    /** Sets the ambient cache size once per process (after MapLibre.getInstance). A failure is retried at the next map. */
    fun ensure(ctx: Context) {
        if (applied) return
        applied = true
        runCatching {
            OfflineManager.getInstance(ctx.applicationContext).setMaximumAmbientCacheSize(bytes(), object : OfflineManager.FileSourceCallback {
                override fun onSuccess() {}
                override fun onError(message: String) { applied = false }
            })
        }.onFailure { applied = false }
    }
}
