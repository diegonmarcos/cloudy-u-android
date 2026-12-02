package com.diegonmarcos.mediacenter.cloud.offline

import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #2030 Cloud Gallery's Cache & Data: the offline pins section groups the pinned entries by media type from their sidecars, and
 * build.json declares the gallery's stores (the declaration parses into the shape libs:ui-nav-bars bakes).
 */
class GalleryCacheDetails2030Test {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun pinned_entries_are_grouped_by_their_media_type() {
        val dir = tmp.newFolder("cloud_media_pinned")
        File(dir, "a.bin").writeBytes(ByteArray(300)); File(dir, "a.type").writeText("image/jpeg")
        File(dir, "b.bin").writeBytes(ByteArray(200)); File(dir, "b.type").writeText("image/jpeg")
        File(dir, "c.bin").writeBytes(ByteArray(900)); File(dir, "c.type").writeText("video/mp4")
        File(dir, "d.bin").writeBytes(ByteArray(10))
        File(dir, "e.123.tmp").writeBytes(ByteArray(5))
        val r = GalleryCacheDetails.byType(dir)
        assertEquals(listOf("video/mp4 · 1 items", "image/jpeg · 2 items", "unknown type · 1 items", "download in progress · 1 items"), r.children.map { it.name })
        assertEquals(1415L, r.bytes)
        assertEquals(5L, r.files)     // the .type sidecars are not counted as items
        assertEquals(0L, GalleryCacheDetails.byType(File(dir, "absent")).bytes)
    }

    @Test fun build_json_declares_the_pins_caches_vaults_and_models_with_every_field() {
        val bj = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "build.json") }
            .first { it.isFile && it.readText().contains("\"background_network\"") }
        val stores = JSONObject(bj.readText()).getJSONObject("background_network").getJSONArray("stores")
        val decls = FleetConfigs.parse(JSONObject().put("cache_stores", stores).toString()).cacheStores
        val ids = decls.map { it.id }
        for (id in listOf("offline-pins", "cloud-media-cache", "cloud-http-cache", "vaults", "edit-backups", "ml-models", "databases")) assertTrue("$id is not declared", id in ids)
        assertEquals(stores.length(), decls.size)
        assertTrue(decls.all { it.what.isNotBlank() && it.refetchCost.isNotBlank() && it.invalidation.isNotBlank() })
        assertEquals("files/cloud_media_pinned", decls.first { it.id == "offline-pins" }.path)
    }
}
