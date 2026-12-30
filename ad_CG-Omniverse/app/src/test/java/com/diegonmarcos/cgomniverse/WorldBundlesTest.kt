package com.diegonmarcos.cgomniverse

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** #2501 a world's release bundle on the device: held, served with no network, updated by its sha256, never replaced by a bad one. */
class WorldBundlesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(vararg files: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> files.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private class Net(var zip: ByteArray?, var sha: String?) {
        var zipReads = 0
        fun open(url: String) = when {
            url == "sha" -> sha?.byteInputStream() ?: throw IOException("offline")
            else -> zip?.also { zipReads++ }?.inputStream() ?: throw IOException("offline")
        }
    }

    @Test fun aHeldBundleRendersWithNoNetworkAndFollowsItsSha() {
        val one = zip("index.html" to "one", "_app/a.js" to "1")
        val net = Net(one, sha(one) + "  galaxy.world.zip")
        val store = WorldBundles(tmp.root, net::open)
        assertNull(store.held("galaxy"))
        assertEquals(WorldBundles.Update.Installed, store.update("galaxy", "zip", "sha"))
        assertEquals(sha(one), store.held("galaxy"))
        assertEquals(WorldBundles.Update.Current, store.update("galaxy", "zip", "sha"))
        assertEquals("an unchanged sha downloads nothing", 1, net.zipReads)
        // offline: the copy is still there and every page of it is answered from disk
        net.zip = null; net.sha = null
        assertTrue(store.update("galaxy", "zip", "sha") is WorldBundles.Update.Failed)
        assertEquals("one", store.file("/galaxy/")!!.readText())
        assertEquals("1", store.file("/galaxy/_app/a.js")!!.readText())
        // a new sha replaces it
        val two = zip("index.html" to "two")
        net.zip = two; net.sha = sha(two)
        assertEquals(WorldBundles.Update.Installed, store.update("galaxy", "zip", "sha"))
        assertEquals("two", store.file("/galaxy/")!!.readText())
        assertNull(store.file("/galaxy/_app/a.js"))
    }

    @Test fun aBadDownloadKeepsTheHeldCopy() {
        val good = zip("index.html" to "good")
        val net = Net(good, sha(good))
        val store = WorldBundles(tmp.root, net::open)
        store.update("g", "zip", "sha")
        fun refused(bytes: ByteArray, published: String) {
            net.zip = bytes; net.sha = published
            assertTrue(store.update("g", "zip", "sha") is WorldBundles.Update.Failed)
            assertEquals("good", store.file("/g/")!!.readText())
        }
        refused(zip("index.html" to "tampered"), "0".repeat(64))
        zip("other.txt" to "x").let { refused(it, sha(it)) }
        zip("index.html" to "x", "../../evil" to "x").let { refused(it, sha(it)) }
        assertTrue(File(tmp.root.parentFile, "evil").exists().not())
    }

    @Test fun nothingOutsideTheHeldSitesIsServed() {
        val good = zip("index.html" to "x")
        val store = WorldBundles(tmp.root, Net(good, sha(good))::open)
        store.update("g", "zip", "sha")
        assertNotNull(store.file("/g/index.html"))
        listOf("/g/../../g.sha256", "/../g.sha256", "/", "", "/absent/").forEach { assertNull(it, store.file(it)) }
    }
}
