package com.diegonmarcos.mediacenter.cloud.offline

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import java.io.File

/**
 * #2030 Cloud Gallery's own sections of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): the offline pins and the
 * cache-on-view tier of [CloudMediaCache], each as one line per media type (from the entries' .type sidecars) with the number of
 * items, their size and the newest. Read-only, off the main thread; nothing here creates either folder.
 */
object GalleryCacheDetails {
    const val PINS: String = "offline-pins"
    const val AUTO: String = "cloud-media-cache"

    fun register(ctx: Context) {
        val app = ctx.applicationContext
        FleetCacheDetails.register(
            FleetCacheDetail(PINS, "Offline pins", "Cloud photos and videos made Available offline: never evicted, removed only by unpinning.", CacheLoader { _ ->
                byType(File(app.filesDir, "cloud_media_pinned"))
            }),
        )
        FleetCacheDetails.register(
            FleetCacheDetail(AUTO, "Cloud media cache", "Cloud media cached on view: evicted oldest first under the size budget.", CacheLoader { _ ->
                byType(File(app.cacheDir, "cloud_media_cache"))
            }),
        )
    }

    /**
     * The `<key>.bin` entries of a tier grouped by the MIME type in their `<key>.type` sidecar ("unknown type" without one):
     * "<type> · <n> items", bytes of the .bin files, newest. A write still in progress (`.tmp`) is its own line.
     */
    fun byType(dir: File): CacheReading {
        val files = dir.listFiles().orEmpty().filter { it.isFile }
        val groups = LinkedHashMap<String, MutableList<File>>()
        for (f in files) {
            val label = when {
                f.name.endsWith(".bin") -> File(dir, f.name.removeSuffix(".bin") + ".type").takeIf { it.isFile }
                    ?.let { runCatching { it.readText().trim() }.getOrNull() }?.ifBlank { null } ?: "unknown type"
                f.name.endsWith(".tmp") -> "download in progress"
                else -> continue
            }
            groups.getOrPut(label) { ArrayList() } += f
        }
        val kids = groups.map { (type, fs) -> CacheChild("$type · ${fs.size} items", fs.sumOf { it.length() }, fs.size.toLong(), fs.maxOf { it.lastModified() }) }
            .sortedByDescending { it.bytes }
        return CacheReading(kids.sumOf { it.bytes }, kids.sumOf { it.files }, kids.maxOfOrNull { it.newest } ?: 0L, kids)
    }
}
