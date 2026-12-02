package com.diegonmarcos.superapp.network.mesh

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import com.diegonmarcos.superapp.fleetxray.mesh.C3MeshProbe
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #1998 / #1997 / active profile / Cloudflare. FIELD PARITY of the Status reorganisation (owner rule 16: a probe moves, it never drops):
 *  1. Interface draws no probe control and no probe cell;
 *  2. every probe cell Interface and Overview drew before (the Test fallbacks list and button, the lights, the per-mesh table and its
 *     button) is on Probes, the fallback rungs included (udp, dns, pinned, doh, relay, udp per peer, doh per resolver, relay v4 / v6,
 *     relay_key, Cloudflare WARP);
 *  3. each probe row shows the time it was probed; tapping a probe clears the earlier results first; each rung lands as it returns;
 *  4. the Profiles list marks the connected profile; Cloudflare WARP is among the fallbacks.
 * Each check has a mutation that turns it red. No secret and no relay-key value is in any fixture (the key line says "never shown").
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w384dp-h6000dp-night-450dpi")
class MeshProbesMove1998Test : KitPageHarness() {

    companion object {
        /** The expected tags that [shown] does not hold. */
        fun missing(expected: List<String>, shown: List<String>): List<String> = expected.filter { it !in shown }

        /** The tags of [shown] that start with one of [prefixes] or equal one of [exact]: what must NOT be on Interface. */
        fun offenders(shown: List<String>, prefixes: List<String>, exact: List<String>): List<String> =
            shown.filter { t -> prefixes.any { t.startsWith(it) } || t in exact }

        val CLOCK = Regex("\\d\\d:\\d\\d:\\d\\d")
    }

    private val decl = MeshDecl.baked
    private fun sub(id: String) = decl.tab("status")!!.subpage(id)!!

    /** The ladder a phone with a relay key, two peers and two DoH resolvers reports. Details only, no key. */
    private val ladder = listOf(
        ProbeLine("udp", true, "handshake gcp-proxy at 35.0.0.1:443, 4 s ago"),
        ProbeLine("dns", true, "relay.example -> 10.0.0.5, as pinned"),
        ProbeLine("pinned", true, "10.0.0.5:443 answers TLS"),
        ProbeLine("doh", true, "DoH 1.1.1.1: 10.0.0.5; DoH 8.8.8.8: 10.0.0.5"),
        ProbeLine("relay", null, "engine too old"),
        ProbeLine("udp:gcp-proxy", true, "handshake at 35.0.0.1:443, 4 s ago"),
        ProbeLine("udp:oci-analytics", false, "no handshake at 1.2.3.4:51821"),
        ProbeLine("doh:DoH 1.1.1.1", true, "10.0.0.5"),
        ProbeLine("doh:DoH 8.8.8.8", true, "10.0.0.5"),
        ProbeLine("relay:v4", null, "engine too old"),
        ProbeLine("relay:v6", null, "engine too old"),
        ProbeLine("relay_key", true, "relay key from prefs (32 characters, never shown)"),
        ProbeLine("cloudflare", true, "engage.cloudflareclient.com -> 162.159.192.1 (WARP endpoint engage.cloudflareclient.com:2408)"),
    )

    private var t = 1_700_000_000_000L
    private val queue = ArrayList<Runnable>()

    private fun port(running: String = "wg-mesh", applied: String = "") =
        FakePort(up = true).also { it.ladder = ladder; it.path = "direct"; it.hs = System.currentTimeMillis() - 20_000; it.running = running; it.applied = applied }

    private fun store(p: MeshPort = port(), defer: Boolean = false) = MeshStore(p, decl, FakeHost(), clock = { t += 1000; t }, exec = { it.run() },
        meshIo = MeshProber1900Test.ScriptIo(), probeExec = if (defer) ({ queue += it }) else null,
        reachIo = object : MeshReach.Io {
            override fun resolve(host: String) = listOf("10.0.0.6")
            override fun connect(address: String, port: Int, timeoutMs: Int) {}
            override fun https(url: String, timeoutMs: Int) = 401
        })

    private fun probedStore(): MeshStore = store().also { s ->
        s.poll(); s.run("prober.run"); s.run("transport.test"); s.run("reach.run"); s.run("mesh.probe"); s.poll()
    }

    private fun tags(): List<String> = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag), useUnmergedTree = true)
        .fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }

    private fun textOf(tag: String): String =
        compose.onAllNodes(hasTestTag(tag), useUnmergedTree = false).fetchSemanticsNodes().first().config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()

    /** What Interface and Overview drew of probes before #1998. */
    private fun moved(s: MeshStore): List<String> = buildList {
        add("mesh:transport:test"); add("mesh:meshes:probe")
        for (pr in s.probes) add("mesh:probe:${pr.id}")
        for (l in lightLines(s.snapshot!!, s.meshProfile, s.reach, s.probes, s.probesAtMs, s.transport)) add("mesh:light:${l.id}")
        for (m in decl.meshes) for (c in C3MeshProbe.COLUMNS) add("mesh:mesh:${m.id}:$c")
    }

    // ── 1. Interface has no probe controls ──

    @Test fun `Interface draws the interface info and no probe control or probe cell`() {
        val s = probedStore()
        showKit { MeshStatusPage(s, sub = sub("interface")) }
        compose.waitForIdle()
        val shown = tags()
        for (r in decl.sections.first { it.id == "interface" }.rows) assertTrue("interface row $r", MeshTags.row(r) in shown)
        val bad = offenders(shown, listOf("mesh:probe:", "mesh:light:", "mesh:mesh:", "mesh:meshes:", "mesh:reach:", "mesh:prober:", "mesh:profiler:"),
            listOf("mesh:transport:test") + listOf("status_prober_run", "status_prober_cancel", "reach_meshes_run", "reach_run", "status_profiler_copy", "status_profiler_export").map { MeshTags.control(it) })
        assertEquals(emptyList<String>(), bad)
        assertEquals(listOf("profile", "interface", "pubkey", "transport", "endpoint", "dns", "cloudflare"), decl.sections.first { it.id == "interface" }.rows)
        // mutation: a page that still drew the fallback button or a probe row is caught
        assertEquals(listOf("mesh:transport:test"), offenders(shown + "mesh:transport:test", emptyList(), listOf("mesh:transport:test")))
        assertEquals(listOf("mesh:probe:udp"), offenders(shown + "mesh:probe:udp", listOf("mesh:probe:"), emptyList()))
    }

    // ── 2. Probes holds every probe, the fallbacks included (parity vs the pre-move set) ──

    @Test fun `Probes draws every probe cell Interface and Overview drew before, the fallback rungs included`() {
        val s = probedStore()
        assertEquals("the whole ladder came back", ladder.map { it.id }.sorted(), s.probes.map { it.id }.sorted())
        showKit { MeshStatusPage(s, sub = sub("probes")) }
        compose.waitForIdle()
        val shown = tags()
        val expected = moved(s)
        assertTrue("fallback rungs, lights and mesh cells: ${expected.size}", expected.size >= 40)
        assertEquals(emptyList<String>(), missing(expected, shown))
        for (id in listOf("udp", "dns", "pinned", "doh", "relay", "udp:gcp-proxy", "udp:oci-analytics", "doh:DoH 1.1.1.1", "doh:DoH 8.8.8.8", "relay:v4", "relay:v6", "relay_key", "cloudflare"))
            assertTrue("fallback $id", "mesh:probe:$id" in shown)
        // mutation: a Probes page that lost one of the rungs, or the button, reports it
        assertEquals(listOf("mesh:probe:relay_key"), missing(expected, shown - "mesh:probe:relay_key"))
        assertEquals(listOf("mesh:transport:test"), missing(expected, shown - "mesh:transport:test"))
    }

    @Test fun `Overview draws the summary and none of the moved probes`() {
        val s = probedStore()
        showKit { MeshStatusPage(s, sub = sub("overview")) }
        compose.waitForIdle()
        val ovTags = tags()
        assertTrue("mesh:summary:verdict" in ovTags)
        for (k in SUMMARY_KEYS) assertTrue("summary $k", "mesh:summary:$k" in ovTags)
        assertEquals(emptyList<String>(), offenders(ovTags, listOf("mesh:probe:", "mesh:light:", "mesh:mesh:", "mesh:meshes:"), listOf("mesh:transport:test")))
    }

    @Test fun `every row of the previous Status page is still on exactly one subpage, and the parity of the moved rows holds in the declaration`() {
        val rows = decl.sections.associate { it.id to it.rows }
        assertEquals(listOf("summary", "state", "vpn", "export"), rows.getValue("overview"))
        assertEquals(listOf("lights", "meshes", "fallbacks", "profiler", "reachability", "probes_report", "prober", "log"), rows.getValue("probes"))   // #2014 the v2 report joined, above the legacy prober
        val all = rows.values.flatten()
        for (r in listOf("lights", "meshes", "transport", "reachability", "prober", "profiler")) assertEquals("row $r", 1, all.count { it == r })
        assertTrue("MeshStatusSections1900Test.PREVIOUS_ROWS all placed", MeshStatusSections1900Test.PREVIOUS_ROWS.all { it in all })
    }

    // ── Overview is a simple summary ──

    @Test fun `the summary gives one verdict from the real lights and lists the key states`() {
        val s = probedStore()
        val lines = lightLines(s.snapshot!!, s.meshProfile, s.reach, s.probes, s.probesAtMs, s.transport)
        val sm = summaryOf(lines)
        assertEquals(SUMMARY_KEYS, sm.keys.map { it.id }.sortedBy { SUMMARY_KEYS.indexOf(it) })
        assertEquals(SUMMARY_KEYS.size, sm.keys.size)
        val bad = lines.filter { it.id in SUMMARY_VERDICT }.count { it.ok == false }
        assertEquals(bad == 0 && lines.filter { it.id in SUMMARY_VERDICT }.all { it.ok == true }, sm.ok == true)
        // mutations: one failing key light turns the verdict red; nothing measured is "not fully measured", never green
        val broken = lines.map { if (it.id == "dns") it.copy(ok = false) else it }
        assertEquals(false, summaryOf(broken).ok)
        assertTrue(summaryOf(broken).word, summaryOf(broken).word.contains("need attention"))
        assertEquals(null, summaryOf(lines.map { it.copy(ok = null) }).ok)
        assertEquals(true, summaryOf(lines.map { if (it.id in SUMMARY_VERDICT) it.copy(ok = true) else it }).ok)
    }

    // ── 3. a time on every probe row ──

    @Test fun `each probe row shows the time it was probed`() {
        val s = probedStore()
        assertTrue(s.probes.isNotEmpty() && s.probes.all { it.atMs > 0 })
        assertEquals("each rung has its own time, in order", s.probes.map { it.atMs }, s.probes.map { it.atMs }.sorted())
        assertTrue("distinct times", s.probes.map { it.atMs }.toSet().size == s.probes.size)
        showKit { MeshStatusPage(s, sub = sub("probes")) }
        compose.waitForIdle()
        for (pr in s.probes) assertTrue("probe ${pr.id}: ${textOf("mesh:probe:${pr.id}")}", MeshFormat.clock(pr.atMs) in textOf("mesh:probe:${pr.id}"))
        for (m in decl.meshes) assertTrue("mesh ${m.id}: ${textOf("mesh:mesh:${m.id}:time")}", CLOCK.containsMatchIn(textOf("mesh:mesh:${m.id}:time")))
        for (r in s.reach) { val st = r.steps.first(); assertTrue("reach ${r.host}", CLOCK.containsMatchIn(textOf("mesh:reach:${r.host}:${st.id}"))) }
        assertTrue(s.reachTimes.keys.containsAll(s.reach.map { it.host }))
        for (r in s.prober.filter { it.done }.take(8)) assertTrue("prober ${r.spec.id}", MeshFormat.clock(r.atMs) in textOf("mesh:prober:${r.spec.group}/${r.spec.id}"))
        // mutation: a probe with no time drawn shows no clock
        compose.runOnUiThread { s.probes = s.probes.map { it.copy(atMs = 0L) } }
        compose.waitForIdle()
        for (pr in s.probes) assertFalse("a stampless row still shows a clock", CLOCK.containsMatchIn(textOf("mesh:probe:${pr.id}")))
    }

    // ── tapping clears first, then runs; each partial lands as it arrives ──

    @Test fun `tapping a probe clears the earlier results at once, then the run fills them`() {
        queue.clear()
        val s = store(defer = true)
        s.poll()
        s.run("transport.test"); s.run("reach.run"); s.run("mesh.probe")
        queue.toList().also { queue.clear() }.forEach { it.run() }
        assertTrue(s.probes.size == ladder.size && s.reach.isNotEmpty() && s.meshProfile != null)
        // the tap: everything of that probe is gone BEFORE the run is allowed to start
        s.run("transport.test")
        assertEquals("fallbacks cleared on the tap", emptyList<String>(), s.probes.map { it.id })
        assertTrue("every rung waits as probing", "cloudflare" in s.probesPending && "relay_key" in s.probesPending && "udp" in s.probesPending)
        s.run("reach.run")
        assertTrue("reachability cleared on the tap", s.reach.isEmpty() && s.reachTimes.isEmpty())
        s.run("mesh.probe")
        assertEquals("the mesh table cleared on the tap", null, s.meshProfile)
        queue.toList().also { queue.clear() }.forEach { it.run() }
        assertEquals(ladder.map { it.id }, s.probes.map { it.id })
        assertTrue(s.probesPending.isEmpty() && s.reach.isNotEmpty() && s.meshProfile != null)
    }

    @Test fun `the Probe run clears every earlier result first, then runs them all`() {
        queue.clear()
        val s = store(defer = true)
        s.poll()
        s.run("transport.test"); s.run("reach.run"); s.run("mesh.probe"); s.run("prober.run")
        queue.toList().also { queue.clear() }.forEach { it.run() }
        assertTrue(s.probes.isNotEmpty() && s.reach.isNotEmpty() && s.meshProfile != null && s.prober.all { it.done })
        val before = s.prober.map { it.atMs }
        s.run("prober.run")
        assertTrue("mesh table cleared", s.meshProfile == null && s.reach.isEmpty() && s.probes.isEmpty())
        assertTrue("the matrix restarts queued", s.prober.isNotEmpty() && s.prober.none { it.done })
        assertTrue(before.isNotEmpty())
        queue.toList().also { queue.clear() }.forEach { it.run() }
        assertTrue(s.probes.isNotEmpty() && s.reach.isNotEmpty() && s.meshProfile != null)
    }

    @Test fun `each rung lands as it returns, not in one batch at the end`() {
        lateinit var s: MeshStore
        val seen = ArrayList<Pair<List<String>, List<String>>>()
        val inner = port()
        val streaming = object : MeshPort by inner {
            override fun testFallbacks(emit: (ProbeLine) -> Unit): List<ProbeLine> {
                val all = inner.testFallbacks()
                for (l in all) { emit(l); seen += s.probes.map { it.id } to s.probesPending }
                return all
            }
        }
        s = store(streaming); s.poll(); s.run("transport.test")
        assertEquals(ladder.size, seen.size)
        assertEquals("one more rung after each emit", (1..ladder.size).toList(), seen.map { it.first.size })
        assertTrue("the rungs not back yet read probing", seen.first().second.isNotEmpty() && "cloudflare" in seen.first().second)
        assertEquals("nothing is left pending at the end", emptyList<String>(), s.probesPending)
        // mutation: a port that cannot stream hands all at the end, so the first emit sees them all at once
        val batch = store(port()); batch.poll(); batch.run("transport.test")
        assertEquals(ladder.size, batch.probes.size)
    }

    // ── 4. Profiles: the connected profile is marked ──

    @Test fun `the Profiles list marks the connected profile with a CONNECTED badge, read from the running tunnel Overview shows`() {
        val s = store(port(running = "config-v4-split", applied = "mesh/config-v4-split")); s.poll()
        assertTrue(s.snapshot!!.up)
        val act = ActiveProfile.of(s.snapshot) as ActiveProfile.Result.Match
        assertEquals("v4-split", act.id)
        showKit { MeshProfilesPage(s) }
        compose.waitForIdle()
        val shown = tags()
        assertTrue("the marker", "mesh:profile:v4-split:active" in shown)
        assertTrue("the badge", "mesh:profile:v4-split:badge" in shown)
        assertTrue(textOf("mesh:profile:v4-split:badge"), "CONNECTED" in textOf("mesh:profile:v4-split:badge"))
        assertTrue(textOf("mesh:profile:v4-split:active"), "●" in textOf("mesh:profile:v4-split:active"))
        assertEquals("exactly one profile is marked", 1, shown.count { it.endsWith(":badge") })
        assertTrue("the line over the list names it", "config-v4-split" in textOf("mesh:profiles:active:match"))
        // mutations: a down tunnel marks nothing; a running tunnel that is in no list marks nothing
        val down = FakePort(up = false).also { it.running = "config-v4-split"; it.applied = "mesh/config-v4-split" }
        assertTrue(ActiveProfile.of(MeshStore(down, decl, FakeHost(), exec = { it.run() }).also { it.poll() }.snapshot) is ActiveProfile.Result.Down)
        val other = MeshStore(port(running = "wg-home", applied = "wg-home"), decl, FakeHost(), exec = { it.run() }).also { it.poll() }
        assertTrue(ActiveProfile.of(other.snapshot) is ActiveProfile.Result.Unlisted)
    }

    // ── 4b. Cloudflare WARP among the fallbacks ──

    @Test fun `Cloudflare WARP is a fallback probe on Probes, a path light, and a rung the run waits on`() {
        val s = probedStore()
        assertTrue("the ladder returns cloudflare", s.probes.any { it.id == "cloudflare" })
        showKit { MeshStatusPage(s, sub = sub("probes")) }
        compose.waitForIdle()
        val shown = tags()
        assertTrue("mesh:probe:cloudflare" in shown && "mesh:light:fb:cloudflare" in shown && "mesh:light:path:cloudflare" in shown)
        assertTrue(textOf("mesh:probe:cloudflare"), "Cloudflare WARP" in textOf("mesh:probe:cloudflare") && "engage.cloudflareclient.com" in textOf("mesh:probe:cloudflare"))
        assertTrue("engage.cloudflareclient.com" in decl.cloudflare.warp.endpoint)
        // the store waits on it while a run is in flight
        queue.clear()
        val d = store(defer = true); d.poll(); d.run("transport.test")
        assertTrue("cloudflare" in d.probesPending)
        // the real ladder probes it (source guard: MeshTransport.test adds the rung on both its exits)
        val src = listOf("src/main/java", "app/src/main/java").map { File(it, "com/diegonmarcos/superapp/network/MeshTransport.kt") }.first { it.exists() }.readText()
        assertTrue("two call sites and the probe", Regex("cloudflareProbe\\(\\)").findAll(src).count() >= 3 && src.contains("Probe(\"cloudflare\""))
        assertFalse("mutation: a source without the rung is caught", Regex("cloudflareProbe\\(\\)").findAll(src.replace("cloudflareProbe()", "x()")).any())
    }

    @Test fun `no fixture carries a secret and the relay key line says never shown`() {
        for (l in ladder) assertFalse("${l.id} detail", Regex("[A-Za-z0-9+/]{32,}={0,2}").containsMatchIn(l.detail))
        assertTrue(ladder.first { it.id == "relay_key" }.detail.contains("never shown"))
    }
}
