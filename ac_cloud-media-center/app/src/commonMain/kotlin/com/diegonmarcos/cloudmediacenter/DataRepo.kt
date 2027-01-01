package com.diegonmarcos.cloudmediacenter

import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.get

/**
 * The page data: a document of the build when it carries one (the web page), else the last copy kept on the device, refreshed
 * from [baseUrl]. [show] is called with what is known, and again when a newer copy arrives; false = nothing could be read.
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
        val reply = platform.http.get("$baseUrl/$name.json")
        if (reply.ok && reply.body.startsWith("{") && reply.body != kept) {
            platform.files.writeText(path, reply.body)
            show(reply.body)
            return true
        }
        return kept != null || reply.ok
    }
}
