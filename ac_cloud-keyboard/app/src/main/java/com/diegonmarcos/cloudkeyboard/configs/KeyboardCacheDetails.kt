package com.diegonmarcos.cloudkeyboard.configs

import android.content.Context
import com.diegonmarcos.superapp.fleetconfigs.CacheChild
import com.diegonmarcos.superapp.fleetconfigs.CacheFolderWalk
import com.diegonmarcos.superapp.fleetconfigs.CacheLoader
import com.diegonmarcos.superapp.fleetconfigs.CacheReading
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetail
import com.diegonmarcos.superapp.fleetconfigs.FleetCacheDetails
import java.io.File

/**
 * #2030 Cloud Keyboard's own section of Configs > Cache & Data (libs:ui-nav-bars FleetCacheDetails): the language data, one line per
 * dictionary language folder (files/dicts/<lang>) and one line per Vosk voice model downloaded in this process (files/vosk/<model>),
 * each with its size, file count and newest date. Translation models (ML Kit) and the voice models recognition normally uses live in
 * the companion Cloud Keyboard Libs, which measures its own storage.
 */
object KeyboardCacheDetails {
    const val LANGUAGE_DATA: String = "language-data"
    const val DICT_PREFIX: String = "Dictionary · "
    const val VOICE_PREFIX: String = "Voice model · "

    fun register(ctx: Context) {
        val app = ctx.applicationContext
        FleetCacheDetails.register(
            FleetCacheDetail(
                LANGUAGE_DATA, "Dictionaries and voice models",
                "Each dictionary language and each voice model on this phone. Translation models live in Cloud Keyboard Libs.",
                CacheLoader { c -> languageData(File(app.filesDir, "dicts"), File(app.filesDir, "vosk"), c) },
            ),
        )
    }

    /** One child per non-empty sub-folder of [dicts] and of [vosk]; loose files of either root are not a language and are left out. */
    fun languageData(dicts: File, vosk: File, cancelled: () -> Boolean = { false }): CacheReading {
        fun perFolder(root: File, prefix: String): List<CacheChild> = root.listFiles().orEmpty()
            .filter { it.isDirectory }
            .map { it.name to CacheFolderWalk.scan(it, emptySet(), cancelled) }
            .filter { (_, r) -> r.files > 0 }
            .map { (name, r) -> CacheChild(prefix + name, r.bytes, r.files, r.newest) }
        val kids = (perFolder(dicts, DICT_PREFIX) + perFolder(vosk, VOICE_PREFIX)).sortedByDescending { it.bytes }
        return CacheReading(kids.sumOf { it.bytes }, kids.sumOf { it.files }, kids.maxOfOrNull { it.newest } ?: 0L, kids)
    }
}
