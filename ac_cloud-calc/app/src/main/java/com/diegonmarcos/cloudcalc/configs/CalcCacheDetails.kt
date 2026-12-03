package com.diegonmarcos.cloudcalc.configs

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheFolderWalk
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import java.io.File

/**
 * #2030 Cloud Calc's own section of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): the user's own work, one line per
 * sheet (files/sheets/<name>.cloudsheet.json), per voice recording (files/recordings), per sound session (files/sound, its .csv and
 * .wav together) and one line for the camera photos (files/camera), each with size and date. None of it can be fetched again.
 */
object CalcCacheDetails {
    const val WORK: String = "calc-work"
    const val SHEET_EXT: String = ".cloudsheet.json"

    fun register(ctx: Context) {
        val files = ctx.applicationContext.filesDir
        FleetCacheDetails.register(
            FleetCacheDetail(
                WORK, "Sheets, recordings and photos",
                "Each sheet, voice recording and sound session on this phone, and the camera photos. Kept until deleted; never refetchable.",
                CacheLoader { c -> work(File(files, "sheets"), File(files, "recordings"), File(files, "sound"), File(files, "camera"), c) },
            ),
        )
    }

    fun work(sheets: File, recordings: File, sound: File, camera: File, cancelled: () -> Boolean = { false }): CacheReading {
        val kids = ArrayList<CacheChild>()
        sheets.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(SHEET_EXT) }
            .forEach { kids += CacheChild("Sheet · " + it.name.removeSuffix(SHEET_EXT), it.length(), 1, it.lastModified()) }
        recordings.listFiles().orEmpty().filter { it.isFile }
            .forEach { kids += CacheChild("Recording · " + it.name, it.length(), 1, it.lastModified()) }
        // a sound session is session-<stamp>.csv and, when audio was kept, the .wav of the same stamp: one line
        sound.listFiles().orEmpty().filter { it.isFile }.groupBy { it.name.substringBeforeLast('.') }.toSortedMap()
            .forEach { (base, fs) -> kids += CacheChild("Sound · " + base, fs.sumOf { it.length() }, fs.size.toLong(), fs.maxOf { it.lastModified() }) }
        if (!cancelled()) CacheFolderWalk.scan(camera, emptySet(), cancelled).takeIf { it.files > 0 }
            ?.let { kids += CacheChild("Camera photos", it.bytes, it.files, it.newest) }
        val sorted = kids.sortedByDescending { it.bytes }
        return CacheReading(sorted.sumOf { it.bytes }, sorted.sumOf { it.files }, sorted.maxOfOrNull { it.newest } ?: 0L, sorted)
    }
}
