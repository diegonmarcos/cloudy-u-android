package app.cloudnotes.pro.configs

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import java.io.File

/**
 * #2030 Cloud Notes' own section of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): the workspaces, one line per
 * workspace database that NbStorePlugin keeps under files/workspaces/<space type>/<peer>/<space id>.db (its -wal / -shm counted
 * with it), with size, file count and newest date. The notes themselves live there; nothing of it can be fetched again.
 */
object NotesCacheDetails {
    const val WORKSPACES: String = "workspaces"

    fun register(ctx: Context) {
        val files = ctx.applicationContext.filesDir
        FleetCacheDetails.register(
            FleetCacheDetail(
                WORKSPACES, "Workspaces",
                "Each workspace's database on this phone (space type, peer, space id). The notes live here; clearing loses them.",
                CacheLoader { c -> workspaces(File(files, "workspaces"), c) },
            ),
        )
    }

    fun workspaces(root: File, cancelled: () -> Boolean = { false }): CacheReading {
        val kids = ArrayList<CacheChild>()
        for (type in root.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }) {
            for (peer in type.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }) {
                if (cancelled()) break
                peer.listFiles().orEmpty().filter { it.isFile && it.name.contains(".db") }
                    .groupBy { it.name.substringBefore(".db") }
                    .forEach { (space, fs) ->
                        kids += CacheChild(type.name + " · " + peer.name + " · " + space, fs.sumOf { it.length() }, fs.size.toLong(), fs.maxOf { it.lastModified() })
                    }
            }
        }
        val sorted = kids.sortedByDescending { it.bytes }
        return CacheReading(sorted.sumOf { it.bytes }, sorted.sumOf { it.files }, sorted.maxOfOrNull { it.newest } ?: 0L, sorted)
    }
}
