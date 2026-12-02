package com.diegonmarcos.cloudbrowser.offline

import com.diegonmarcos.superapp.fleetconfigs.FleetConfigs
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
 * #2030 Cloud Browser's Cache & Data: the site mirrors section lists every mirrored site with its size and marks the pinned ones,
 * and build.json declares the browser's stores (the declaration parses into the shape libs:ui-nav-bars bakes).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrowserCacheDetails2030Test {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun every_mirrored_site_is_listed_and_the_pinned_ones_are_marked() {
        val root = tmp.newFolder("site-cache-v2")
        File(root, "example.org/blobs").mkdirs(); File(root, "example.org/blobs/a").writeBytes(ByteArray(500)); File(root, "example.org/manifest.json").writeText("{}")
        File(root, "docs.rs/blobs").mkdirs(); File(root, "docs.rs/blobs/b").writeBytes(ByteArray(50))
        val r = BrowserCacheDetails.mirrors(root, listOf("https://www.example.org/start"))
        assertEquals(listOf("example.org · pinned", "docs.rs"), r.children.map { it.name })
        assertEquals(552L, r.bytes)
        // mutation: with no pin nothing is marked
        assertTrue(BrowserCacheDetails.mirrors(root, emptyList()).children.none { it.name.endsWith("pinned") })
        assertEquals(0L, BrowserCacheDetails.mirrors(File(root, "absent"), emptyList()).bytes)
    }

    @Test fun build_json_declares_the_mirrors_offline_copies_and_webview_with_every_field() {
        val bj = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "build.json") }
            .first { it.isFile && it.readText().contains("\"background_network\"") }
        val stores = JSONObject(bj.readText()).getJSONObject("background_network").getJSONArray("stores")
        val decls = FleetConfigs.parse(JSONObject().put("cache_stores", stores).toString()).cacheStores
        val ids = decls.map { it.id }
        for (id in listOf("site-mirrors", "offline-copies", "browser-core", "webview-http-cache", "webview", "downloads")) assertTrue("$id is not declared", id in ids)
        assertEquals(stores.length(), decls.size)
        assertTrue(decls.all { it.what.isNotBlank() && it.refetchCost.isNotBlank() && it.invalidation.isNotBlank() })
        assertEquals("files/site-cache-v2", decls.first { it.id == "site-mirrors" }.path)
    }
}
