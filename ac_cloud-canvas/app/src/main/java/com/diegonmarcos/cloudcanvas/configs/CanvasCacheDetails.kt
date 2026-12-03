package com.diegonmarcos.cloudcanvas.configs

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import java.io.File

/**
 * #2030 Cloud Canvas' own section of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): the user's drawings, one line per
 * file of the boards (files/boards: the boards.json index and each board, libs:canvas-draw BoardStore) and of the paintings
 * (files/painter, libs:canvas-painter PainterStore), each with size and date. None of it can be fetched again.
 */
object CanvasCacheDetails {
    const val DRAWINGS: String = "drawings"
    val ROOTS: List<Pair<String, String>> = listOf("boards" to "Board", "painter" to "Painting")

    fun register(ctx: Context) {
        val files = ctx.applicationContext.filesDir
        FleetCacheDetails.register(
            FleetCacheDetail(
                DRAWINGS, "Boards and paintings",
                "Each board and painting file on this phone. Kept until deleted; never refetchable.",
                CacheLoader { c -> drawings(files, c) },
            ),
        )
    }

    fun drawings(filesDir: File, cancelled: () -> Boolean = { false }): CacheReading {
        val kids = ArrayList<CacheChild>()
        for ((dir, label) in ROOTS) {
            val root = File(filesDir, dir)
            for (f in root.walkTopDown().filter { it.isFile }) {
                if (cancelled()) break
                kids += CacheChild(label + " · " + f.relativeTo(root).invariantSeparatorsPath, f.length(), 1, f.lastModified())
            }
        }
        val sorted = kids.sortedByDescending { it.bytes }
        return CacheReading(sorted.sumOf { it.bytes }, sorted.size.toLong(), sorted.maxOfOrNull { it.newest } ?: 0L, sorted)
    }
}
