package com.diegonmarcos.cloudmediacenter.store

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * #2526 what the web app kept in its webview's localStorage, as files of the app. Every cmc_ key becomes web/<key>, holding the
 * stored text unchanged. The encrypted tokens (cmc_secret_) are left out: their key cannot leave the webview, so they are typed again.
 */

const val WEB_DIR = "web"

/** [dump] is the JSON of localStorage; the result is file path -> text. */
fun legacyFiles(dump: String): Map<String, String> {
    val all = runCatching { Json.parseToJsonElement(dump) }.getOrNull() as? JsonObject ?: return emptyMap()
    val out = LinkedHashMap<String, String>()
    all.forEach { (key, value) ->
        val text = (value as? JsonPrimitive)?.contentOrNull ?: return@forEach
        if (!key.startsWith("cmc_") || key.startsWith("cmc_secret_")) return@forEach
        // the Music folders have their own file; the webview copy only stands in when that file was never written
        val path = if (key == "cmc_music_library") "music-library.json" else "$WEB_DIR/$key"
        out[path] = text
    }
    return out
}
