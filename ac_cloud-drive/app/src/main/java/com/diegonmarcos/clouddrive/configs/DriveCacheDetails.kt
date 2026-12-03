package com.diegonmarcos.clouddrive.configs

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import java.io.File

/**
 * #2030 Cloud Drive's own section of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): the sync state, one line per file
 * of the git registry, status cache and history (files/git-sync), the rclone jobs and config (files/rclone), the mounts
 * (files/mounts), the Unison pairs and state (files/unison) and the storage readings (files/storage), each with its size and date.
 * The clones themselves live in the shared store of cld.termux and are not part of this app's data.
 */
object DriveCacheDetails {
    const val SYNC: String = "sync-state"
    val ROOTS: List<String> = listOf("git-sync", "rclone", "mounts", "unison", "storage")
    const val MAX_LINES: Int = 500

    fun register(ctx: Context) {
        val files = ctx.applicationContext.filesDir
        FleetCacheDetails.register(
            FleetCacheDetail(
                SYNC, "Sync state",
                "Each file of the git registry and history, rclone jobs, mounts, Unison pairs and storage readings. The clones live in the shared store, outside this app.",
                CacheLoader { c -> syncState(files, c) },
            ),
        )
    }

    /** One child per regular file under each of [ROOTS] in [filesDir], named `<root>/<relative path>`; at most [MAX_LINES]. */
    fun syncState(filesDir: File, cancelled: () -> Boolean = { false }): CacheReading {
        val kids = ArrayList<CacheChild>()
        for (root in ROOTS) {
            val dir = File(filesDir, root)
            if (!dir.isDirectory) continue
            for (f in dir.walkTopDown().filter { it.isFile }) {
                if (cancelled() || kids.size >= MAX_LINES) break
                kids += CacheChild(root + "/" + f.relativeTo(dir).invariantSeparatorsPath, f.length(), 1, f.lastModified())
            }
        }
        val sorted = kids.sortedByDescending { it.bytes }
        return CacheReading(sorted.sumOf { it.bytes }, sorted.size.toLong(), sorted.maxOfOrNull { it.newest } ?: 0L, sorted)
    }
}
