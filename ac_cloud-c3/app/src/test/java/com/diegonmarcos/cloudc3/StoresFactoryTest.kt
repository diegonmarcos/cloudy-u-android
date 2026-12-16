package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.ShipProgress
import com.diegonmarcos.cloudc3.pages.StoresFactory
import com.diegonmarcos.cloudc3.pages.StoresFactory.Colour
import com.diegonmarcos.cloudc3.pages.StoresFactory.Host
import com.diegonmarcos.cloudc3.pages.StoresFactory.HostKind
import com.diegonmarcos.cloudc3.pages.StoresFactory.Stage
import com.diegonmarcos.cloudc3.pages.StoresFactory.St
import com.diegonmarcos.cloudc3.pages.TopologyModel.Health
import com.diegonmarcos.superapp.updater.report.PhoneStoreReport as PR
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

    // ── #2149 P4 phone rollouts from what Cloud Store reports ───────────────────────────────────

    private fun report(stale: Boolean = false, vararg apps: PR.App) = PR.Report("samsung-a37", "SM-A376B", 1000, 600, PR.checkOf(apps.toList(), false), apps.toList(), ageS = if (stale) 4000 else 5, stale = stale)
    private fun app(id: String = "cloud-chat", over: PR.Inputs.() -> PR.Inputs = { this }) = PR.derive(PR.Inputs(id, id, "com.diegonmarcos.x$id".replace("-", ""), installedCode = 119, installedName = "1.1.9").over())

    @Test
    fun `a reported phone rollout draws each stage from the report - downloading is active with its progress, verify waits for the install`() {
        val a = app { copy(remote = PR.Remote.UPDATE_AVAILABLE, checkedAt = 900, remoteBytes = 10_000_000, job = PR.Job.DOWNLOADING, jobBytes = 4_000_000, jobTotal = 10_000_000, jobPercent = 40, jobCode = 120, jobStage = "downloading") }
        val r = StoresFactory.phoneRollout(a37, report(false, a), "cloud-chat")
        assertEquals(St.DONE, r.cell(Stage.FETCH).st); assertEquals(St.ACTIVE, r.cell(Stage.DOWNLOAD).st); assertTrue(r.cell(Stage.DOWNLOAD).detail.contains("40%"))
        assertEquals(St.PENDING, r.cell(Stage.INSTALL).st); assertEquals(St.PENDING, r.cell(Stage.VERIFY).st)
        assertTrue(r.active); assertFalse(r.verified)
    }

    @Test
    fun `a phone that runs the built version is settled - nothing to download, installed, verify done`() {
        val a = app { copy(remote = PR.Remote.INSTALLED, checkedAt = 900, remoteBytes = 9_000_000) }
        val r = StoresFactory.phoneRollout(a37, report(false, a), "cloud-chat")
        assertTrue(r.settled); assertTrue(r.verified); assertEquals(Health.OK, r.health)
    }

    @Test
    fun `a failed install is red and the installer result is the detail, a stale report is amber on every done cell`() {
        val f = app { copy(remote = PR.Remote.UPDATE_AVAILABLE, cachedCode = 120, cachedBytes = 9, installerResult = PR.InstallerResult(7, "INSTALL_FAILED_VERSION_DOWNGRADE", 5)) }
        val r = StoresFactory.phoneRollout(a37, report(false, f), "cloud-chat")
        assertEquals(St.FAILED, r.cell(Stage.INSTALL).st); assertTrue(r.cell(Stage.INSTALL).detail.contains("INSTALL_FAILED_VERSION_DOWNGRADE")); assertEquals(St.FAILED, r.cell(Stage.VERIFY).st); assertEquals(Health.BAD, r.health)
        val ok = app { copy(remote = PR.Remote.INSTALLED, checkedAt = 900) }
        val s = StoresFactory.phoneRollout(a37, report(true, ok), "cloud-chat")
        assertTrue(s.cell(Stage.FETCH).detail.startsWith("stale (")); assertEquals(Health.WARN, s.cell(Stage.VERIFY).health)
    }

    @Test
    fun `no report, or a report without the app, still says not reported - never a guess`() {
        assertTrue(StoresFactory.phoneRollout(a37, null, "cloud-chat").cells.all { it.st == St.UNREPORTED && it.detail == StoresFactory.PHONE_NOT_REPORTED })
        val other = StoresFactory.phoneRollout(a37, report(false, app("cloud-mail")), "cloud-chat")
        assertTrue(other.cells.all { it.st == St.UNREPORTED && it.detail.contains("does not list cloud-chat") })
    }

    @Test
    fun `an APK is one artifact fanned out to every phone that reports it, with the Release as its registry`() {
        val a = app { copy(remote = PR.Remote.UPDATE_AVAILABLE, cachedCode = 120, cachedBytes = 9_000_000, remoteSha12 = "abc123def456", remoteBytes = 9_000_000) }
        val arts = StoresFactory.apkArtifacts(mapOf("samsung-a37" to report(false, a)), hosts)
        assertEquals(listOf("cloud-chat"), arts.map { it.name }); assertEquals("apk", arts[0].kind)
        assertEquals(St.DONE, arts[0].registry.st); assertTrue(arts[0].registry.detail.contains("versionCode 120")); assertTrue(arts[0].registry.detail.contains("abc123def456"))
        assertEquals(listOf("samsung-a37"), arts[0].rollouts.map { it.host.id }); assertEquals(St.NONE, arts[0].build.st)
        assertEquals(emptyList<StoresFactory.Artifact>(), StoresFactory.apkArtifacts(emptyMap(), hosts))
        // the container floor is unchanged when no phone reports: the same artifacts as before
        assertEquals(StoresFactory.floor(feed, hosts, decls, emptyMap()).map { it.name }, StoresFactory.floor(feed, hosts, decls, emptyMap(), emptyMap()).map { it.name })
    }

    @Test
    fun `the host bar of a reporting phone counts what is behind and what failed, and says when it reported`() {
        val behind = app("a") { copy(remote = PR.Remote.UPDATE_AVAILABLE, cachedCode = 120, cachedBytes = 9) }
        val failed = app("b") { copy(remote = PR.Remote.UPDATE_AVAILABLE, cachedCode = 120, cachedBytes = 9, installerResult = PR.InstallerResult(7, "x", 5)) }
        val phones = mapOf("samsung-a37" to report(false, behind, failed))
        val arts = StoresFactory.apkArtifacts(phones, hosts)
        val cells = StoresFactory.apkMatrix(hosts, arts, phones)
        val bar = StoresFactory.hostBar(hosts, cells, null, emptyMap(), phones).first { it.host.id == "samsung-a37" }
        assertEquals(1, bar.behind); assertEquals(1, bar.failing); assertEquals(Health.BAD, bar.health); assertTrue(bar.note, bar.note.contains("Cloud Store reported 5s ago"))
        assertEquals("not reported", StoresFactory.hostBar(hosts, emptyList(), null, emptyMap(), emptyMap()).first { it.host.id == "samsung-a37" }.note.substringBefore(":"))
    }
}
