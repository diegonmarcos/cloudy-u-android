package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.ShipProgress
import com.diegonmarcos.cloudc3.pages.StoresHostApi
import com.diegonmarcos.cloudc3.pages.StoresPipeline
import com.diegonmarcos.cloudc3.pages.StoresPipeline.Drift
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2151 the page models of the redesigned Stores (Workflow, Releases, Deployments) on fixtures, and the proof that the factory floor is gone and every old page has a new place. */
class StoresPipelineTest {
    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private val feed by lazy { ShipProgress.parse(File(appDir(), "test/fixtures/ship-progress-answer.json").readText())!! }
    private val vm = StoresPipeline.Host("oci-apps", "oci-apps", StoresPipeline.HostKind.VM)

    private fun item(name: String, declared: Boolean = true, state: String = "running", status: String = "Up 2 hours", running: String = "", latest: String = "") =
        StoresHostApi.Item(name, name, declared, state, status, "ghcr.io/x/$name:latest", null, null, null, null, running, latest, "", "")
    private fun inst(vararg i: StoresHostApi.Item, read: Boolean = true) = StoresHostApi.Installed("oci-apps", read, if (read) "" else "ssh refused", null, null, null, i.toList())

    @Test fun `commits parse newest first with author, time and title, and a detail lists the files with diff stats`() {
        val body = """[{"sha":"aaaaaaa1111","html_url":"u1","commit":{"message":"first line\n\nbody","author":{"name":"A","date":"2026-12-16T08:00:00Z"}}},
            {"sha":"bbbbbbb2222","html_url":"u2","commit":{"message":"second","author":{"name":"B","date":"2026-12-16T09:00:00Z"}}}]"""
        val a = StoresPipeline.parseCommits("cloudy-t-infra", body)!!
        val b = StoresPipeline.parseCommits("cloudy-u-containers", body.replace("aaaaaaa1111", "ccccccc3333"))!!
        assertEquals("first line", a[0].title); assertEquals("A", a[0].author); assertEquals("aaaaaaa", a[0].short)
        val merged = StoresPipeline.mergeCommits(listOf(a, b))
        assertEquals(listOf("bbbbbbb2222", "bbbbbbb2222", "aaaaaaa1111", "ccccccc3333").toSet(), merged.map { it.sha }.toSet())
        assertTrue(merged.first().atS!! >= merged.last().atS!!)
        assertNull(StoresPipeline.parseCommits("r", "{not a list}"))
        val d = StoresPipeline.parseCommitDetail("""{"sha":"s","stats":{"additions":5,"deletions":2},"files":[{"filename":"a.kt","status":"modified","additions":5,"deletions":2}]}""")!!
        assertEquals(1, d.files.size); assertEquals(5, d.additions); assertEquals("a.kt", d.files[0].name)
        assertEquals("3m ago", StoresPipeline.ago(1000, 1180))
    }

    @Test fun `the queue lists running jobs then the queued ones in pickup order with position and waiting time`() {
        val q = StoresPipeline.queue(feed, System.currentTimeMillis() / 1000)
        assertTrue(q.all { it.job.state == "queued" || it.job.state == "running" })
        val queued = q.filter { !it.running }
        assertEquals((1..queued.size).toList(), queued.map { it.position })
        assertTrue("running rows come first", q.indexOfFirst { !it.running }.let { it == -1 || q.take(it).all { r -> r.running } })
        assertTrue(q.all { it.runner.isNotBlank() })
        assertTrue(StoresPipeline.queue(null, 0).isEmpty())
    }

    @Test fun `builds filter by status, service, workflow and date window, newest first`() {
        val all = StoresPipeline.buildEntries(feed)
        assertTrue(all.isNotEmpty())
        val now = System.currentTimeMillis() / 1000
        assertEquals(all.size, StoresPipeline.filterBuilds(all, "all", "", "all", "all", now).size)
        val failed = StoresPipeline.filterBuilds(all, "error", "", "all", "all", now)
        assertTrue(failed.all { it.row.state == ShipProgress.BuildState.FAILED })
        val one = all.first().row.service
        assertTrue(StoresPipeline.filterBuilds(all, "all", one.take(3).uppercase(), "all", "all", now).any { it.row.service == one })
        assertTrue("an old fixture is outside a 24 h window", StoresPipeline.filterBuilds(all, "all", "", "all", "24h", now).isEmpty() || all.any { (it.atS ?: 0) > now - 86_400 })
        val times = StoresPipeline.filterBuilds(all, "all", "", "all", "all", now).map { it.atS ?: 0L }
        assertEquals(times.sortedDescending(), times)
    }

    @Test fun `drift classifies up to date, outdated by digest, missing, extra, failed and a host not read`() {
        val items = StoresPipeline.vmDrift(vm, inst(
            item("a", running = "sha256:aaaaaaaaaaaaaaaaaaaaaaaa", latest = "sha256:aaaaaaaaaaaaaaaaaaaaaaaa"),
            item("b", running = "sha256:1111111111111111111111", latest = "sha256:2222222222222222222222"),
            item("c", state = "declared, not present", status = ""),
            item("d", declared = false),
            item("e", status = "Up 1 minute (unhealthy)", running = "x", latest = "x"),
            item("f", state = "exited", status = "Exited (1)")), emptyList(), feed)
        val by = items.associateBy { it.name }
        assertEquals(Drift.UP_TO_DATE, by["a"]!!.status); assertEquals(Drift.OUTDATED, by["b"]!!.status); assertEquals(Drift.MISSING, by["c"]!!.status)
        assertEquals(Drift.EXTRA, by["d"]!!.status); assertEquals(Drift.FAILED, by["e"]!!.status); assertEquals(Drift.FAILED, by["f"]!!.status)
        assertTrue("failed and missing sort before up to date", items.indexOfFirst { it.status == Drift.UP_TO_DATE } > items.indexOfFirst { it.status == Drift.MISSING })
        assertTrue(by["b"]!!.line().startsWith("OUTDATED"))
        val decls = listOf(StoresPipeline.Decl("svc", "ghcr.io/x/svc:latest", "all"), StoresPipeline.Decl("other", "ghcr.io/x/o", "oci-mail"))
        val unread = StoresPipeline.vmDrift(vm, inst(read = false), decls, feed)
        assertEquals(listOf("svc"), unread.map { it.name }); assertEquals(Drift.UNKNOWN, unread[0].status); assertTrue(unread[0].detail.contains("ssh refused"))
        val c = StoresPipeline.counts(items)
        assertEquals(1, c.outdated); assertEquals(1, c.missing); assertEquals(1, c.extra); assertEquals(2, c.failed); assertEquals(1, c.upToDate)
        assertEquals(listOf("a"), StoresPipeline.filterDrift(items, "UP_TO_DATE", "").map { it.name })
        assertEquals(com.diegonmarcos.cloudc3.pages.TopologyModel.Health.UNKNOWN, StoresPipeline.hostHealth(items, false))
    }

    @Test fun `binaries - image repo, asset parse, filters and sorts`() {
        assertEquals("diegonmarcos/svc", StoresPipeline.imageRepo("ghcr.io/diegonmarcos/svc:latest@sha256:abc"))
        assertEquals("diegonmarcos/svc", StoresPipeline.imageRepo("ghcr.io/diegonmarcos/svc"))
        val assets = StoresPipeline.parseAssets("cloudy-u-android", """[{"tag_name":"latest","published_at":"2026-12-16T08:00:00Z","html_url":"h","assets":[
            {"name":"Cloud-C3.apk","size":100,"updated_at":"2026-12-16T09:00:00Z","digest":"sha256:ab","browser_download_url":"d1"},{"name":"tool-cli","size":900,"updated_at":"2026-12-15T09:00:00Z","browser_download_url":"d2"}]}]""")!!
        assertEquals(2, assets.size)
        val bins = StoresPipeline.assetBinaries(assets, emptyMap())
        assertEquals(listOf("Cloud-C3.apk", "tool-cli"), StoresPipeline.filterBinaries(bins, "asset", "", "newest").map { it.name })
        assertEquals(listOf("tool-cli", "Cloud-C3.apk"), StoresPipeline.filterBinaries(bins, "all", "", "size").map { it.name })
        assertEquals(listOf("tool-cli"), StoresPipeline.filterBinaries(bins, "all", "cli", "name").map { it.name })
        assertTrue(StoresPipeline.filterBinaries(bins, "image", "", "name").isEmpty())
        assertNull(StoresPipeline.parseAssets("r", "oops"))
    }

    @Test fun `the factory floor is deleted and every page id of every earlier layout still has a place`() {
        val pages = File(appDir(), "app/src/main/java/com/diegonmarcos/cloudc3/pages")
        for (gone in listOf("StoresFactory.kt", "StoresFactoryScreen.kt")) assertFalse("$gone is deleted", File(pages, gone).src().exists())
        val bj = File(appDir(), "build.json").readText()
        val aliases = com.diegonmarcos.cloudc3.Declarations.parseAliases(kotlinx.serialization.json.Json.parseToJsonElement(bj).let { (it as kotlinx.serialization.json.JsonObject)["ui"] as kotlinx.serialization.json.JsonObject }["aliases"].toString())
        val declared = Regex("\"id\":\\s*\"(stores_[a-z_]+)\"").findAll(bj.substringAfter("\"id\": \"stores\",").substringBefore("\"id\": \"ops\",")).map { it.groupValues[1] }.toSet()
        for ((old, _) in StoresPipeline.OLD_TO_NEW) assertTrue("$old is declared or an alias", old in declared || aliases.pages.containsKey(old))
        assertNotNull(StoresPipeline.OLD_TO_NEW["stores_factory"])
    }
}
