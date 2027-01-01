package com.diegonmarcos.cloudmediacenter

import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.get
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The pages data, as the fleet's published datasets media-center/<name> (data/fleet/manifest.json): hashes.json names the current
 * copy, which is fetched once and kept on the device. [show] is called with what is kept, and again when a newer copy arrives;
 * false = nothing is kept and nothing could be fetched, so the app has to be connected once.
 */
class DataRepo(private val platform: AppPlatform, private val baseUrl: String) {
    suspend fun load(name: String, show: (String) -> Unit): Boolean {
        val baked = platform.docs.document(name)
        if (baked != null) {
            show(baked)
            return true
        }
        val path = "data/$name.json"
        val kept = platform.files.readText(path)
        if (kept != null) show(kept)
        val index = platform.http.get("$baseUrl/hashes.json")
        val sha = if (index.ok) shaOf(index.body, "shared/media-center/$name") else ""
        if (sha.isEmpty() || (kept != null && platform.files.readText("$path.sha") == sha)) return kept != null
        val reply = platform.http.get("$baseUrl/media-center/$name.$sha.json")
        if (!reply.ok || !reply.body.startsWith("{")) return kept != null
        platform.files.writeText(path, reply.body)
        platform.files.writeText("$path.sha", sha)
        show(reply.body)
        return true
    }

    private fun shaOf(index: String, key: String): String {
        val files = runCatching { Json.parseToJsonElement(index) }.getOrNull() as? JsonObject
        val entry = (files?.get("files") as? JsonObject)?.get(key) as? JsonObject
        return (entry?.get("sha256") as? JsonPrimitive)?.content.orEmpty()
    }
}
