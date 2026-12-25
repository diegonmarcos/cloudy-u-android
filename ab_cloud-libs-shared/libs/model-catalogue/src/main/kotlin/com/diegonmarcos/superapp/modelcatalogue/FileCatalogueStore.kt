package com.diegonmarcos.superapp.modelcatalogue

import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * [CatalogueStore] as one JSON file per key under [dir] ({"at","body"}, named by the key's SHA-256):
 * byte-for-byte the layout Cloud Search's search-core Cache wrote before the catalogue was shared,
 * so the prices a phone already cached survive the move.
 */
class FileCatalogueStore(private val dir: File) : CatalogueStore {
    override fun put(key: String, body: String, at: Long) {
        dir.mkdirs()
        File(dir, name(key)).writeText(JSONObject().put("at", at).put("body", body).toString())
    }

    override fun get(key: String): CatalogueStore.Entry? = runCatching {
        val o = JSONObject(File(dir, name(key)).readText())
        CatalogueStore.Entry(o.getString("body"), o.getLong("at"))
    }.getOrNull()

    private fun name(key: String): String =
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) } + ".json"
}
