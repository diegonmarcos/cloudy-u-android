package com.diegonmarcos.cloudstore

import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
import com.diegonmarcos.superapp.torrent.TorrentEntry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2030 Cloud Store's Cache & Data: the torrents section measures each torrent's own data on disk wherever it saves, the APK cache
 * section lists every cached file, and build.json declares the stores the page shows by name (the declaration parses into the shape
 * libs:ui-nav-bars bakes).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoreCacheDetails2030Test {
    @get:Rule val tmp = TemporaryFolder()

    private fun entry(id: String, name: String, save: File, completed: Boolean = false, paused: Boolean = false, seed: Boolean = false, size: Long = 0) =
        TorrentEntry(id, name, "magnet:?xt=urn:btih:$id", null, save.path, 1_000L, paused, seed, completed, size)

    @Test fun each_torrent_is_measured_on_disk_with_its_state() {
        val a = tmp.newFolder("a"); val b = tmp.newFolder("b")
        File(a, "Big").mkdirs(); File(a, "Big/1.bin").writeBytes(ByteArray(900)); File(a, "Big/2.bin").writeBytes(ByteArray(100))
        File(b, "single.iso").writeBytes(ByteArray(50))
        val r = StoreCacheDetails.torrents(listOf(
            entry("h1", "Big", a, completed = true, seed = true),
            entry("h2", "single.iso", b, paused = true),
            entry("h3", "Missing", b, size = 4096),
        ))
        assertEquals(1050L, r.bytes)
        assertEquals(3L, r.files)
        assertEquals(listOf("Big · seeding", "single.iso · paused", "Missing · downloading (nothing on disk, 4096 B declared)"), r.children.map { it.name })
        assertEquals(1000L, r.children[0].bytes)
        // mutation: an empty list reads as nothing, never a crash
        assertEquals(0L, StoreCacheDetails.torrents(emptyList()).bytes)
    }

    @Test fun the_apk_cache_lists_every_file_largest_first() {
        val dir = tmp.newFolder("apk-cache")
        File(dir, "small.apk").writeBytes(ByteArray(10)); File(dir, "big.apk").writeBytes(ByteArray(300)); File(dir, "next.apk.part").writeBytes(ByteArray(20))
        val r = StoreCacheDetails.apks(dir)
        assertEquals(listOf("big.apk", "next.apk.part", "small.apk"), r.children.map { it.name })
        assertEquals(330L, r.bytes); assertEquals(3L, r.files)
        assertEquals(0L, StoreCacheDetails.apks(File(dir, "absent")).bytes)
    }

    @Test fun build_json_declares_the_torrent_and_apk_stores_with_every_field() {
        val bj = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "build.json") }
            .first { it.isFile && it.readText().contains("\"background_network\"") }
        val stores = JSONObject(bj.readText()).getJSONObject("background_network").getJSONArray("stores")
        val ids = (0 until stores.length()).map { stores.getJSONObject(it).getString("id") }
        for (id in listOf("apk-cache", "torrent-list", "torrent-data", "store-images", "fdroid-index", "webview")) assertTrue("$id is not declared", id in ids)
        // the same objects, as fleet-configs.gradle bakes them, parse into the page's declarations
        val baked = JSONObject().put("cache_stores", stores)
        val decls = FleetConfigs.parse(baked.toString()).cacheStores
        assertEquals(ids, decls.map { it.id })
        assertTrue(decls.all { it.what.isNotBlank() && it.refetchCost.isNotBlank() && it.invalidation.isNotBlank() })
        assertEquals("no_backup/updater/apk-cache", decls.first { it.id == "apk-cache" }.path)
    }
}
