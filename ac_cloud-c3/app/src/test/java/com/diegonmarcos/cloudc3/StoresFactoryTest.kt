package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.ShipProgress
import com.diegonmarcos.cloudc3.pages.StoresFactory
import com.diegonmarcos.cloudc3.pages.StoresFactory.Colour
import com.diegonmarcos.cloudc3.pages.StoresFactory.Host
import com.diegonmarcos.cloudc3.pages.StoresFactory.HostKind
import com.diegonmarcos.cloudc3.pages.StoresFactory.Stage
import com.diegonmarcos.cloudc3.pages.StoresFactory.St
import com.diegonmarcos.cloudc3.pages.TopologyModel.Health
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2149 the factory floor model over the recorded /ship/progress answer of #2137, with the three deploy services renamed to services the same run built
 * (an-a to svc-a, an-b to svc-b, an-c to old-svc) so a built artifact fans out to the hosts that deploy it.
 */
class StoresFactoryTest {
    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private val feed by lazy {
        ShipProgress.parse(File(appDir(), "test/fixtures/ship-progress-answer.json").readText().replace("an-a", "svc-a").replace("an-b", "svc-b").replace("an-c", "old-svc"))!!
    }
    private val apps = Host("oci-apps", "oci-apps", HostKind.VM)
    private val mail = Host("oci-mail", "oci-mail", HostKind.VM)
    private val analytics = Host("oci-analytics", "oci-analytics", HostKind.VM)
    private val a37 = Host("samsung-a37", "samsung-a37", HostKind.PHONE)
    private val hosts = listOf(apps, mail, analytics, a37)
    private val decls = listOf(
        StoresFactory.Decl("svc-a", "ghcr.io/x/svc-a", "all"), StoresFactory.Decl("svc-b", "ghcr.io/x/svc-b", "oci-analytics"),
        StoresFactory.Decl("old-svc", "ghcr.io/x/old-svc", "oci-analytics"), StoresFactory.Decl("svc-c", "ghcr.io/x/svc-c", "oci-apps"), StoresFactory.Decl("svc-d", "ghcr.io/x/svc-d", "oci-apps"),
        StoresFactory.Decl("svc-a", "ghcr.io/x/svc-a", "samsung-a37"),
    )
    private val running: Map<String, List<StoresFactory.Running>?> = mapOf(
        "oci-analytics" to listOf(StoresFactory.Running("svc-a", "latest", "Up 2 hours"), StoresFactory.Running("old-svc", "latest", "Up 1 hour")),
        "oci-apps" to listOf(StoresFactory.Running("svc-c", "latest", "Up 3 days")),
        "oci-mail" to null,
    )
    private val floor by lazy { StoresFactory.floor(feed, hosts, decls, running) }

    @Test
    fun `an artifact is built once and fans out into one rollout per target host`() {
        assertEquals("one card per built service", floor.map { it.name }.distinct().size, floor.size)
        val a = floor.first { it.name == "svc-a" }
        assertEquals(St.DONE, a.build.st); assertEquals(St.DONE, a.registry.st)
        assertTrue(a.build.detail.contains("queued 1m 00s + 8s slot  -  build 30s"))
        assertEquals("every VM plus the declared phone", setOf("oci-apps", "oci-mail", "oci-analytics", "samsung-a37"), a.rollouts.map { it.host.id }.toSet())
        assertEquals("a card is one line per stage group", "build done, registry done", a.line().substringBefore(", oci-"))
    }

    @Test
    fun `the six stages and their per-kind names - Fetch is the deploy trigger on a VM, a Cloud Store check on a phone`() {
        assertEquals(listOf("Build", "Registry", "Fetch", "Download", "Install", "Verify"), Stage.values().map { it.label })
        assertEquals("Deploy triggered", StoresFactory.stageLabel(Stage.FETCH, HostKind.VM))
        assertEquals("Pull", StoresFactory.stageLabel(Stage.DOWNLOAD, HostKind.VM)); assertEquals("Recreate > healthy", StoresFactory.stageLabel(Stage.INSTALL, HostKind.VM))
        assertTrue(StoresFactory.stageLabel(Stage.FETCH, HostKind.PHONE).contains("Cloud Store"))
        assertEquals("Download", StoresFactory.stageLabel(Stage.DOWNLOAD, HostKind.PHONE)); assertTrue(StoresFactory.stageLabel(Stage.INSTALL, HostKind.PHONE).startsWith("Install"))
    }

    @Test
    fun `a VM rollout reads the deploy job - pulling is Download active, a deploy trigger carries the runner queue, a refusal carries the gate's reason`() {
        val a = floor.first { it.name == "svc-a" }
        val an = a.rollouts.first { it.host.id == "oci-analytics" }
        assertEquals(St.DONE, an.cell(Stage.FETCH).st); assertTrue(an.cell(Stage.FETCH).detail.startsWith("deploy job"))
        assertEquals(St.ACTIVE, an.cell(Stage.DOWNLOAD).st); assertEquals(St.PENDING, an.cell(Stage.INSTALL).st); assertEquals(St.PENDING, an.cell(Stage.VERIFY).st)
        val done = floor.first { it.name == "old-svc" }.rollouts.first { it.host.id == "oci-analytics" }
        assertEquals(St.DONE, done.cell(Stage.DOWNLOAD).st); assertEquals(St.DONE, done.cell(Stage.INSTALL).st); assertEquals(St.DONE, done.cell(Stage.VERIFY).st)
        val mailRoll = a.rollouts.first { it.host.id == "oci-mail" }
        assertEquals(St.REFUSED, mailRoll.cell(Stage.DOWNLOAD).st); assertEquals(Health.BAD, mailRoll.health); assertTrue(mailRoll.failed)
        assertTrue(mailRoll.cell(Stage.DOWNLOAD).detail.contains("before any container was touched")); assertTrue(mailRoll.cell(Stage.DOWNLOAD).detail.contains("disk-headroom"))
        val appsRoll = a.rollouts.first { it.host.id == "oci-apps" }
        assertEquals("no deploy of it to oci-apps in the recent runs: only the host's own state is claimed", St.NONE, appsRoll.cell(Stage.FETCH).st)
        assertEquals("it is not running there, which is the host's own fact", St.FAILED, appsRoll.cell(Stage.VERIFY).st)
    }

    @Test
    fun `a phone rollout never invents install state - every post-registry cell says it is not reported, with the reason`() {
        val ph = floor.first { it.name == "svc-a" }.rollouts.first { it.host.id == "samsung-a37" }
        assertEquals(listOf(St.UNREPORTED, St.UNREPORTED, St.UNREPORTED, St.UNREPORTED), ph.cells.map { it.st })
        assertTrue(ph.cells.all { it.detail == StoresFactory.PHONE_NOT_REPORTED })
    }

    @Test
    fun `a failed build is a card with the failing step and error lines, and nothing is published`() {
        val b = floor.first { it.name == "svc-b" }
        assertEquals(St.FAILED, b.build.st); assertEquals(St.PENDING, b.registry.st); assertEquals(Health.BAD, b.health)
        assertEquals(listOf("error: cannot find module x", "FAIL svc-b (exit 1)"), b.errorLines); assertEquals("step 2: Ship via cloud-builder", b.failedStep)
    }

    @Test
    fun `the matrix colours - green latest, amber behind or rolling out, red failed, grey not declared, dim not read`() {
        val cells = StoresFactory.matrix(hosts, decls, floor, running, feed).associateBy { it.service to it.host.id }
        assertEquals(Colour.AMBER, cells["svc-a" to "oci-analytics"]!!.colour)
        assertEquals(Colour.RED, cells["svc-a" to "oci-mail"]!!.colour)
        assertEquals("a service not declared for a host is grey", Colour.GREY, cells["svc-c" to "oci-mail"]!!.colour)
        assertEquals(Colour.GREY, cells["svc-b" to "oci-apps"]!!.colour)
        assertEquals("the phone is not read", Colour.UNREAD, cells["svc-a" to "samsung-a37"]!!.colour)
        assertEquals("one cell per service and host", cells.keys.map { it.first }.distinct().size * hosts.size, cells.size)
    }

    @Test
    fun `the host bar counts behind and failing from the matrix and reads the disk gate`() {
        val cells = StoresFactory.matrix(hosts, decls, floor, running, feed)
        val bar = StoresFactory.hostBar(hosts, cells, feed, running).associateBy { it.host.id }
        assertEquals("1 behind / 1 failing", bar["oci-analytics"]!!.badge())
        assertTrue(bar["oci-mail"]!!.failing >= 1); assertEquals(Health.BAD, bar["oci-mail"]!!.health); assertEquals(4L, bar["oci-mail"]!!.freeGb)
        assertEquals(62L, bar["oci-apps"]!!.freeGb)
        assertEquals("a phone has no status claimed", Health.UNKNOWN, bar["samsung-a37"]!!.health)
        assertEquals("every declared host has a chip", hosts.map { it.id }, StoresFactory.hostBar(hosts, cells, feed, running).map { it.host.id })
    }

    @Test
    fun `every page of the previous Stores maps into the factory and still exists as a page (nothing dropped)`() {
        val before = Json.parseToJsonElement(File(appDir(), "test/fixtures/orch-2137-before.json").readText()).jsonObject
        val oldPages = before["section"]!!.jsonObject["pages"]!!.jsonArray.map { "stores_" + it.jsonObject["id"]!!.jsonPrimitive.content.removePrefix("orch_") }
        val ui = Json.parseToJsonElement(File(appDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject
        val now = ui["sections"]!!.jsonArray.map { it.jsonObject }.first { it["id"]!!.jsonPrimitive.content == "stores" }["pages"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }
        for (p in oldPages + listOf("stores_builds", "stores_installs")) {
            assertTrue("$p is mapped into the factory", StoresFactory.PAGE_MAP.containsKey(p))
            assertTrue("$p is still a Stores page", p in now)
        }
        assertEquals("the factory pages come first", listOf("stores_factory", "stores_registry", "stores_matrix", "stores_artifact", "stores_host"), now.take(5))
        assertFalse("a mapping that names no place is not a mapping", StoresFactory.PAGE_MAP.values.any { it.isBlank() })
    }
}
