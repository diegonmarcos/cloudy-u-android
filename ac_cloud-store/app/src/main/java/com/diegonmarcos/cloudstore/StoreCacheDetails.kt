package com.diegonmarcos.cloudstore

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheFolderWalk
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import com.diegonmarcos.superapp.torrent.FileTorrentStore
import com.diegonmarcos.superapp.torrent.TorrentEntry
import com.diegonmarcos.superapp.updater.cache.ApkCache
import java.io.File

/**
 * #2030 Cloud Store's own sections of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): every torrent with what it
 * really holds on disk wherever it saves, and every APK in the APK cache. Read off the main thread when the page measures.
 *
 * #2039 holds: nothing here opens the BitTorrent session or starts the torrent service. The torrent list is read from the engine's
 * own file (files/torrent/torrents.json), read-only, and each torrent's folder is walked like any other folder of the page.
 */
object StoreCacheDetails {
    const val TORRENTS: String = "torrents"
    const val APKS: String = "apk-cache"

    fun register(app: Context) {
        val ctx = app.applicationContext
        FleetCacheDetails.register(
            FleetCacheDetail(TORRENTS, "Torrents", "Each torrent the user added: its data on disk, where it saves, and its state.", CacheLoader { c ->
                torrents(FileTorrentStore(File(File(ctx.filesDir, "torrent"), "torrents.json")).load(), c)
            }),
        )
        FleetCacheDetails.register(
            FleetCacheDetail(APKS, "APK cache", "Each downloaded APK waiting for or kept after its install (superseded builds go first).", CacheLoader { _ ->
                apks(ApkCache.dir(ctx))
            }),
        )
    }

    /** One line per torrent: "<name> · <state>", its bytes on disk (its declared size while nothing is on disk yet), files, newest. */
    fun torrents(entries: List<TorrentEntry>, cancelled: () -> Boolean = { false }): CacheReading {
        val kids = entries.map { e ->
            val name = e.name.ifBlank { e.id }
            val target = File(e.savePath, name)
            val r = when {
                target.isDirectory -> CacheFolderWalk.scan(target, emptySet(), cancelled)
                target.isFile -> CacheReading(target.length(), 1, target.lastModified())
                else -> CacheReading(0, 0, 0)
            }
            val state = when {
                e.completed && e.seed -> "seeding"
                e.completed -> "complete"
                e.paused -> "paused"
                else -> "downloading"
            }
            val onDisk = r.bytes > 0
            CacheChild(
                "$name · $state" + if (onDisk || e.totalBytes <= 0) "" else " (nothing on disk, ${e.totalBytes} B declared)",
                if (onDisk) r.bytes else 0L, r.files, r.newest.takeIf { it > 0 } ?: e.addedAt,
            )
        }.sortedByDescending { it.bytes }
        return CacheReading(kids.sumOf { it.bytes }, kids.sumOf { it.files }, kids.maxOfOrNull { it.newest } ?: 0L, kids)
    }

    /** One line per file of the APK cache (a `.part` is a download still in progress), largest first. */
    fun apks(dir: File): CacheReading {
        val kids = dir.listFiles().orEmpty().filter { it.isFile }.map { CacheChild(it.name, it.length(), 1, it.lastModified()) }.sortedByDescending { it.bytes }
        return CacheReading(kids.sumOf { it.bytes }, kids.size.toLong(), kids.maxOfOrNull { it.newest } ?: 0L, kids)
    }
}
