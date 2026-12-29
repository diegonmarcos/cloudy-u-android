package com.diegonmarcos.cloudstore

import com.diegonmarcos.superapp.fleetdata.provider.AccessLog
import com.diegonmarcos.superapp.fleetdata.provider.Fetcher
import com.diegonmarcos.superapp.fleetdata.provider.FleetDataServer
import com.diegonmarcos.superapp.fleetdata.provider.FleetDataStore
import com.diegonmarcos.superapp.fleetdata.provider.FleetDataSync
import com.diegonmarcos.superapp.fleetdata.provider.PublicRepoSource
import com.diegonmarcos.superapp.fleetdata.provider.Reply
import com.diegonmarcos.superapp.fleetdata.provider.Route
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** #2264 the data-sources dataset from this repository's files to each app, through the store's own source, sync and provider policy. */
class DataSourcesServedTest {
    @get:Rule val tmp = TemporaryFolder()
    private val SELF = "com.diegonmarcos.cloudstore"
    private fun server(store: FleetDataStore) = FleetDataServer(store, AccessLog(tmp.newFile()), SELF, now = { 1L })
    private val shared = listOf("shared", "data-sources")

    private fun root(): File {
        var dir = File("").absoluteFile
        while (!File(dir, "data/fleet/manifest.json").isFile) dir = dir.parentFile!!
        return dir
    }

    /** What the raw URLs serve after a push is what these files hold: every declared app is served the whole list. */
    @Test fun `the repository's data-sources reach every declared app`() {
        val root = root()
        val store = FleetDataStore(tmp.newFolder())
        val fetch = Fetcher { url, _, _ -> File(root, url).takeIf { it.isFile }?.let { Reply(200, it.readBytes(), null) } ?: Reply(404, null, null) }
        val report = FleetDataSync(store, PublicRepoSource(""), fetch).run()
        assertNull(report.failed["data-sources"])
        assertTrue("data-sources" in report.updated)
        val declared = File(root, "data/fleet/data-sources.json").readText()
        val apps = (Json.parseToJsonElement(declared) as JsonObject).getValue("apps") as JsonObject
        assertTrue(apps.size > 30)
        val s = server(store)
        for (pkg in apps.keys) {
            val o = s.open(pkg, shared)
            assertTrue("$pkg: $o", o is FleetDataServer.Outcome.Served)
            assertEquals(declared, (o as FleetDataServer.Outcome.Served).file.readText())
        }
    }

    /** A manifest that does not name the dataset (never synced, or older than it) asks for a sync; a refusal by package does not. */
    @Test fun `a refusal a sync can change asks for one`() {
        val never = server(FleetDataStore(tmp.newFolder()))
        assertTrue(never.staleFor(never.open("com.diegonmarcos.cloudc3", shared)))
        val store = FleetDataStore(tmp.newFolder())
        store.replace(Route.Shared("manifest"), """{"schemaVersion":1,"shared":{"data-sources":{"tier":3,"consumers":["a.b"]}}}""".toByteArray(), null, 1, 1)
        val held = server(store)
        assertFalse(held.staleFor(held.open("a.other", shared)))
        assertTrue(held.staleFor(held.open("a.other", listOf("shared", "not-listed"))))
    }

    /** #2306 a warm store whose manifest is older than the dataset: Sync fetches the network again, and a failure is reported, not hidden. */
    @Test fun `a warm stale cache is revalidated by a sync and a failure keeps the copy and names the reason`() {
        var clock = 1_000L
        var served: String? = """{"schemaVersion":1,"shared":{}}"""
        var tag = "old"
        val sent = mutableListOf<String?>()
        val dataset = """{"schemaVersion":1,"owner":"o","apps":{}}"""
        val fetch = Fetcher { url, etag, _ ->
            val body = served
            when {
                url.endsWith("manifest.json") -> { sent += etag; if (body == null) Reply(503, null, null) else if (etag == tag) Reply(304, null, tag) else Reply(200, body.toByteArray(), tag) }
                url.endsWith("hashes.json") -> Reply(200, """{"schemaVersion":1,"files":{"shared/data-sources":{"sha256":"${FleetDataSync.sha256(dataset.toByteArray())}","size":${dataset.length}}}}""".toByteArray(), null)
                else -> Reply(200, dataset.toByteArray(), "d")
            }
        }
        val store = FleetDataStore(tmp.newFolder())
        val sync = FleetDataSync(store, PublicRepoSource(""), fetch, now = { clock })
        sync.run()
        val stale = FleetDataSync.state(store, emptyMap())
        served = """{"schemaVersion":1,"shared":{"data-sources":{"tier":3,"consumers":["*"]}}}"""
        tag = "new"
        clock += 1_000
        assertTrue("the worker's run is held by the retry floor", sync.run().throttled)
        val report = sync.run(force = true)
        assertEquals("the stored ETag is revalidated", "old", sent.last())
        assertTrue("data-sources" in report.updated)
        assertTrue(server(store).open("a.b", shared) is FleetDataServer.Outcome.Served)
        val fresh = FleetDataSync.state(store, report.failed)
        assertTrue(fresh.manifestVersion != stale.manifestVersion)
        assertEquals(clock, fresh.syncedAt)
        assertEquals("", fresh.error)
        served = null
        clock += 60_000
        val down = FleetDataSync.state(store, sync.run(force = true).failed)
        assertEquals("manifest: HTTP 503", down.error)
        assertEquals("the last good copy stays", fresh.manifestVersion, down.manifestVersion)
        assertEquals("a failed attempt is not a sync", fresh.syncedAt, down.syncedAt)
    }
}
