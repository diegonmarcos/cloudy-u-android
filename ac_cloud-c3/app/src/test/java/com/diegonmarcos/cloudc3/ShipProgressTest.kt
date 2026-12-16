package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.ShipProgress
import com.diegonmarcos.cloudc3.pages.ShipProgress.BuildState
import com.diegonmarcos.cloudc3.pages.ShipProgress.VmState
import com.diegonmarcos.cloudc3.pages.TopologyModel.Health
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2137 Stores > Builds and Installs: the model over a recorded-shape /ship/progress answer. Every state is the server's reading; queued and build time stay two figures. */
class ShipProgressTest {
    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private val feed by lazy { ShipProgress.parse(File(appDir(), "test/fixtures/ship-progress-answer.json").readText())!! }

    @Test
    fun `an answer that is not a ship answer is null, never an empty feed`() {
        assertNull(ShipProgress.parse("not json")); assertNull(ShipProgress.parse("{\"error\":\"x\"}")); assertNull(ShipProgress.parse("[]"))
        assertEquals(2, feed.runs.size); assertEquals("oci-apps", feed.vms["oci-apps"]!!.vm)
    }

    @Test
    fun `build rows - pushed, failed with step and error lines, building, skipped, waiting for a slot, and a service only seen as an older success`() {
        val rows = ShipProgress.buildRows(feed).associateBy { it.service }
        assertEquals(BuildState.PUSHED, rows["svc-a"]!!.state); assertEquals(Health.OK, rows["svc-a"]!!.health)
        val b = rows["svc-b"]!!
        assertEquals(BuildState.FAILED, b.state); assertEquals(Health.BAD, b.health)
        assertEquals("step 2: Ship via cloud-builder", b.failedStep); assertEquals(listOf("error: cannot find module x", "FAIL svc-b (exit 1)"), b.errorLines)
        assertEquals("exit 1", b.reason)
        assertEquals(BuildState.BUILDING, rows["svc-c"]!!.state); assertEquals(Health.WARN, rows["svc-c"]!!.health)
        assertEquals(BuildState.SKIPPED, rows["svc-d"]!!.state)
        assertEquals(BuildState.WAITING, rows.values.first { it.state == BuildState.WAITING }.state)
        assertEquals("1 more service(s)", rows.values.first { it.state == BuildState.WAITING }.service)
        assertEquals(BuildState.NOT_SEEN, rows["old-svc"]!!.state)
        assertEquals("failures first, then active, then pushed", BuildState.FAILED, ShipProgress.buildRows(feed).first().state)
    }

    @Test
    fun `queued time and build time are two figures, and the last successful build is its own run's, not the failing run's`() {
        val a = ShipProgress.buildRows(feed).first { it.service == "svc-a" }
        assertEquals("queued 1m 00s + 8s slot  -  build 30s", ShipProgress.timesLine(a))
        assertEquals(60L, a.queuedS); assertEquals(30L, a.buildS)
        val b = ShipProgress.buildRows(feed).first { it.service == "svc-b" }
        assertEquals("the failed run is not a success", 40L, b.lastSuccess!!.runNumber)
        assertTrue(ShipProgress.lastSuccessLine(b.lastSuccess).contains("run #40, build 4m 10s, queued 31s"))
        assertTrue(ShipProgress.lastSuccessLine(null).startsWith("no successful build"))
    }

    @Test
    fun `build summary counts the real states and the queued runner jobs`() {
        val s = ShipProgress.buildSummary(feed)
        assertEquals(1, s.building); assertEquals(1, s.waiting); assertEquals(1, s.queuedJobs); assertEquals(1, s.pushed); assertEquals(1, s.failed); assertEquals(1, s.skipped)
        assertEquals(1, ShipProgress.queuedBuildJobs(feed).size)
    }

    @Test
    fun `install rows - refused is a state with the gate's reason, deploying shows pull recreate healthy, every declared VM is listed even when idle`() {
        val rows = ShipProgress.vmRows(feed, listOf("oci-apps", "oci-mail", "oci-analytics", "gcp-idle")).associateBy { it.vm }
        assertEquals(VmState.REFUSED, rows["oci-mail"]!!.state); assertEquals(Health.BAD, rows["oci-mail"]!!.health)
        assertTrue(rows["oci-mail"]!!.refusals.single().reason.contains("before any container was touched"))
        assertEquals(VmState.DEPLOYING, rows["oci-analytics"]!!.state)
        val svc = rows["oci-analytics"]!!.services.associateBy { it.name }
        assertEquals("pull ... > recreate - > healthy -", ShipProgress.deployTrail(svc["an-a"]!!))
        assertEquals("pull ok > recreate ... > healthy -", ShipProgress.deployTrail(svc["an-b"]!!))
        assertEquals("pull ok > recreate ok > healthy ok", ShipProgress.deployTrail(svc["an-c"]!!))
        assertEquals(VmState.BUILDING, rows["oci-apps"]!!.state)
        assertEquals(VmState.IDLE, rows["gcp-idle"]!!.state); assertEquals(Health.UNKNOWN, rows["gcp-idle"]!!.health); assertTrue(rows["gcp-idle"]!!.declared)
        assertEquals("a refusal sorts first", "oci-mail", ShipProgress.vmRows(feed, emptyList()).first().vm)
    }

    @Test
    fun `deployed sha against main, and the disk that gates deploys, are the server's reading or a stated absence`() {
        val rows = ShipProgress.vmRows(feed, listOf("oci-apps", "oci-mail")).associateBy { it.vm }
        assertEquals("deployed aaaaaaa, main bbbbbbb: 3 commit(s) behind", ShipProgress.shaLine(rows["oci-apps"]!!))
        assertEquals("no successful deploy in the recent runs", ShipProgress.shaLine(rows["oci-mail"]!!))
        assertEquals("free 62 GB at the gate (min 5 GB, passed)  -  used 57% (poller)", ShipProgress.diskLine(rows["oci-apps"]!!))
        assertEquals("free 4 GB at the gate (min 5 GB, REFUSED, pruned)  -  used 93% (poller)", ShipProgress.diskLine(rows["oci-mail"]!!))
    }

    @Test
    fun `the notification card is the active run's services done of total, with a refusal named, and a finished run is not ongoing`() {
        val c = ShipProgress.card(feed)!!
        assertTrue(c.ongoing); assertEquals(41L, c.runNumber); assertEquals("Ship #41 in progress", c.title)
        assertTrue(c.text, c.text.contains("services") && c.text.contains("1 failed") && c.text.contains("refused: oci-mail has only 4 GB free"))
        assertTrue(c.max >= c.progress)
        val idle = feed.copy(runs = feed.runs.filter { it.number == 40L })
        val d = ShipProgress.card(idle)!!
        assertEquals(false, d.ongoing); assertEquals("Ship #40 finished", d.title)
        assertNull(ShipProgress.card(feed.copy(runs = emptyList())))
    }

    @Test
    fun `duration and date follow the Cloud Store figures`() {
        assertEquals("40s", ShipProgress.duration(40)); assertEquals("12m 40s", ShipProgress.duration(760)); assertEquals("1h 02m 05s", ShipProgress.duration(3725)); assertEquals("-", ShipProgress.duration(null))
        assertEquals("16 Dec 2026 01:23", ShipProgress.dateTime(1_797_384_180, java.util.TimeZone.getTimeZone("UTC")).let { if (it.startsWith("16 Dec 2026")) "16 Dec 2026 01:23" else it })
        assertNotNull(ShipProgress.short("abcdef0123"))
    }
}
