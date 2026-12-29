package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.diegonmarcos.cloudc3.pages.NetLive
import com.diegonmarcos.cloudc3.pages.VpnConsole
import com.diegonmarcos.cloudc3.pages.VpnConsoleTags
import com.diegonmarcos.cloudc3.pages.VpnDevice
import com.diegonmarcos.cloudc3.pages.VpnFramework
import com.diegonmarcos.cloudc3.pages.VpnModel
import com.diegonmarcos.cloudc3.pages.VpnScreen
import com.diegonmarcos.cloudc3.pages.VpnTags
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2015 The VPN pages render the framework console AND everything they rendered before it (rule 16: field parity against the
 * previous version, test/fixtures/vpn-2015-before.json). Every row the #2011 view drew for the same readings is still drawn, with
 * the same tag, on every page; the console blocks sit around it. A cell with no reading is drawn as UNTESTED, never as PASS.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VpnConsoleComposeTest {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val dir = FleetFixtures.moduleDir()
    private fun read(p: String) = Json.parseToJsonElement(File(dir, p).readText()).jsonObject
    private val d = VpnFramework.parse(read("data/vpn_framework.json"))
    private val mesh = read("data/mesh.json")
    private val cfg = VpnModel.cfg(read("data/ops_maps.json"))
    private val before = read("test/fixtures/vpn-2015-before.json")
    private val palette = KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Cyan, Color.Gray, Color.Black)
    private val now = 1_800_000_000_000L

    private fun peer(ip: String, handshake: String, endpoint: String) = NetLive.WgPeer(endpoint, listOf("$ip/32"), handshake, "1 KiB")
    // #2166 oci-analytics is the hub of BOTH meshes: one VM holds the peers of wg0 and wg-public
    private val wg = listOf(
        NetLive.WgVm("oci-analytics", listOf(peer("10.0.0.9", "12 seconds ago", "203.0.113.7:40000"), peer("10.0.0.3", "20 seconds ago", "203.0.113.9:51820"), peer("10.1.0.9", "12 seconds ago", "203.0.113.7:40000"))),
    )
    private val probes = listOf(VpnModel.Probe("relay", true, 40, "TLS-443 trusted"), VpnModel.Probe("cloudflare", false, 80, "gateway=off: this device is not enrolled in Cloudflare One"))
    private val link = VpnFramework.Link(true, true, listOf("10.0.0.9", "10.1.0.9"), listOf("10.0.0.0/24", "10.1.0.0/24"), 1380, now)
    private val readings = VpnFramework.Readings(wg, "", now, probes, now, link, "", null, "the tunnel app is not installed", now)

    /** The tags the #2011 view draws for these readings: computed from the legacy model, which #2015 did not touch. */
    private fun legacyTags(view: String): List<String> = when (view) {
        "tiers" -> VpnModel.tiers(mesh, wg, "", probes, cfg).map { VpnTags.row(view, it.label) }
        "health" -> VpnModel.health(mesh, wg, "", probes, cfg).map { VpnTags.row(view, it.label) }
        "peers" -> VpnModel.peers(mesh, wg, cfg).map { VpnTags.row(view, "${it.name} (${it.vm})") }
        "probes" -> cfg.probes.map { VpnTags.row(view, it) } + listOf(VpnTags.RUN, VpnTags.CLEAR)
        "keys" -> VpnModel.keys(mesh, probes).map { VpnTags.row(view, it.name) }
        else -> emptyList()
    }

    private val acted = ArrayList<String>()

    private fun show(view: String, console: Boolean, r: VpnFramework.Readings = readings) = compose.setContent {
        CloudKitTheme(palette) {
            var sel by remember { mutableStateOf(VpnFramework.BOTH) }
            VpnScreen(view, mesh, cfg, wg, "", probes, console = if (console) VpnConsole(d, r, sel, onSelect = { sel = it }, onAction = { a, arg -> acted += "${a.id}:$arg" }, onReportRun = { acted += "report:$it" }) else null)
        }
    }

    // ── #2015 follow-up: the rows bound to the tunnel app's mesh report (test/fixtures/mesh-report-2015-*.json) ──

    private fun fixture(name: String) = read("test/fixtures/mesh-report-2015-$name.json")
    private fun bodyOf(name: String): String = fixture(name)["body"]!!.let { if (it is JsonObject) it.toString() else it.jsonPrimitive.content }
    private fun reported(name: String, text: String = bodyOf(name)): VpnFramework.Readings =
        VpnFramework.readReportReply(d, fixture(name)["status"]!!.jsonPrimitive.content.toInt(), text, now, fixture(name)["path_mtu"]!!.jsonPrimitive.content.toBoolean())
            .let { readings.copy(report = it.first, reportWhy = it.second) }
    private val boundIds get() = VpnFramework.evaluate(d, readings).filter { it.row.eval == "report_field" }.map { it.id }

    /** Some text drawn inside the node tagged [tag] contains [text] (a tappable row merges its texts into its own node). */
    private fun assertDrawn(tag: String, text: String) =
        assertTrue("$tag does not draw '$text'", compose.onAllNodes((hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))) and hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty())

    private fun assertNowhere(text: String) =
        assertTrue("'$text' is drawn", compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty())

    /** The node's own click action: the management block can sit below the fold of a long page, where a pointer click does not reach. */
    private fun tap(tag: String) { compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick); compose.waitForIdle() }

    /** Every action the declaration lists on [view] is drawn; one with no backing cannot be tapped. */
    private fun assertActions(view: String) {
        val mine = d.actions.filter { "vpn_$view" in it.pages }
        assertTrue("$view declares no action", mine.isNotEmpty())
        mine.forEach { a ->
            compose.onNodeWithTag(VpnConsoleTags.action(a.id)).assertExists()
            if (a.backing.isBlank()) compose.onNodeWithTag(VpnConsoleTags.actionArg(a.id, "go")).assertIsNotEnabled()
        }
    }

    /** #2167 Probes is a SECTION of the Health page: its heading, every probe row, Run and Clear, and its actions, drawn once with the console and without it. */
    @Test
    fun `Probes is a section of Health with its Run and Clear, every probe row and its actions`() {
        show("health", console = true)
        compose.onNodeWithTag(VpnTags.section("probes")).assertExists()
        compose.onNodeWithTag(VpnTags.RUN).assertExists()
        compose.onNodeWithTag(VpnTags.CLEAR).assertExists()
        cfg.probes.forEach { compose.onNodeWithTag(VpnTags.row("probes", it)).assertExists() }
        d.actions.filter { "vpn_probes" in it.pages || "vpn_health" in it.pages }.forEach { compose.onNodeWithTag(VpnConsoleTags.action(it.id)).assertExists() }
        assertLegacy("health")
    }

    @Test
    fun `Probes is a section of Health without the console too`() {
        show("health", console = false)
        compose.onNodeWithTag(VpnTags.section("probes")).assertExists()
        compose.onNodeWithTag(VpnTags.RUN).assertExists()
        compose.onNodeWithTag(VpnTags.CLEAR).assertExists()
        cfg.probes.forEach { compose.onNodeWithTag(VpnTags.row("probes", it)).assertExists() }
    }

    private fun assertLegacy(view: String) {
        val tags = legacyTags(view)
        assertTrue("$view draws no legacy row in this fixture", tags.isNotEmpty())
        tags.distinct().forEach { t -> assertTrue("$view lost the #2011 row $t", compose.onAllNodesWithTag(t).fetchSemanticsNodes().isNotEmpty()) }
        // the rows the previous version is recorded to draw whatever the readings (the fixture is the previous version, not this one)
        before["fixed_rows"]!!.jsonObject[view]!!.jsonArray.map { it.jsonPrimitive.content }.forEach { label ->
            assertTrue("$view lost the #2011 row '$label'", compose.onAllNodesWithTag(VpnTags.row(view, label)).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test fun `#2468 status page - every node of the path, telemetry per tier and peer, and the events`() {
        show("status", true)
        (listOf("device", "underlay", "tier") + d.meshes.map { "hub_${it.id}" }).forEach { compose.onNodeWithTag(VpnConsoleTags.node(it)).assertExists() }
        d.tiers.forEach { compose.onNodeWithTag(VpnConsoleTags.telemetry(it.id)).assertExists() }
        VpnFramework.peers(d, mesh, readings).forEach { compose.onNodeWithTag(VpnConsoleTags.telemetryPeer(it.mesh, it.name)).assertExists() }
        compose.onNodeWithTag(VpnConsoleTags.EVENTS).assertExists()
    }

    @Test fun `#2468 summary page - one card per tier of the declaration`() {
        show("summary", true)
        d.tierSummary.forEach { compose.onNodeWithTag(VpnConsoleTags.summary(it.tier)).assertTextContains(it.name, substring = true) }
    }

    @Test fun `#2468 magic DNS page - every part, and the live DNS rows`() {
        show("magicdns", true)
        listOf("presets", "resolvers", "split", "search", "exit", "subnet", "routes").forEach { compose.onNodeWithTag(VpnConsoleTags.dnsTag(it)).assertExists() }
        VpnFramework.evaluate(d, readings).filter { it.layer in d.page("magicdns")!!.layers }.forEach { compose.onNodeWithTag(VpnConsoleTags.item(it.id)).assertExists() }
    }

    @Test fun `tiers page - strip, selector, tier cards, one matrix per mesh, and every legacy row`() {
        show("tiers", true)
        compose.onNodeWithTag(VpnConsoleTags.STRIP).assertExists()
        d.meshes.forEach { m -> compose.onNodeWithTag(VpnConsoleTags.verdict(m.id)).assertExists(); compose.onNodeWithTag(VpnConsoleTags.matrix(m.id)).assertExists() }
        d.tiers.forEach { compose.onNodeWithTag(VpnConsoleTags.tier(it.id)).assertExists() }
        // tier 1 session read on the hub: PASS; device DNS with no tunnel app report: UNTESTED, never PASS
        compose.onNodeWithTag(VpnConsoleTags.strip("wg0", "device_dns")).assertTextContains(d.state(VpnFramework.St.UNTESTED).short, substring = true)
        compose.onNodeWithTag(VpnConsoleTags.cell("wg0", "L3", "T1")).assertTextContains(d.state(VpnFramework.St.PASS).short, substring = true)
        compose.onNodeWithTag(VpnConsoleTags.cell("wg0", "L1", "T3")).assertTextContains(d.state(VpnFramework.St.NOT_PROVISIONED).short, substring = true)
        compose.onNodeWithTag(VpnConsoleTags.DECL).assertTextContains("Declaration v${d.version}", substring = true)
        assertActions("tiers")
        assertLegacy("tiers")
    }

    @Test fun `the mesh selector shows one mesh or both`() {
        show("tiers", true)
        (d.meshes.map { it.id } + VpnFramework.BOTH).forEach { compose.onNodeWithTag(VpnConsoleTags.select(it)).assertExists() }
        compose.onNodeWithTag(VpnConsoleTags.select("wg0")).performClick()
        compose.onAllNodesWithTag(VpnConsoleTags.matrix("wg-public")).assertCountEquals(0)
        compose.onAllNodesWithTag(VpnConsoleTags.verdict("wg-public")).assertCountEquals(0)
        compose.onNodeWithTag(VpnConsoleTags.matrix("wg0")).assertExists()
        compose.onNodeWithTag(VpnConsoleTags.select(VpnFramework.BOTH)).performClick()
        compose.onNodeWithTag(VpnConsoleTags.matrix("wg-public")).assertExists()
    }

    @Test fun `health page - verdict inputs, posture and device DNS rows with their state, and every legacy row`() {
        show("health", true)
        d.inputs.forEach { compose.onNodeWithTag(VpnConsoleTags.input("wg0", it.id)).assertExists() }
        val cells = VpnFramework.evaluate(d, readings)
        listOf("l4.dns.active_set", "posture.always_on", "posture.lockdown", "l4.dns.private_dns_mode").forEach { id ->
            compose.onNodeWithTag(VpnConsoleTags.item(id)).assertExists()
            assertEquals("$id has no source in this fixture", VpnFramework.St.UNTESTED, cells.first { it.id == id }.state)
        }
        compose.onNodeWithTag(VpnConsoleTags.CAUSES).assertTextContains("no failing row", substring = true)
        assertActions("health")
        // the one-tap fix has a real backing today (it opens the tunnel app) and says which row is read back
        tap(VpnConsoleTags.actionArg("set_fleet_resolvers", "go"))
        assertEquals(listOf("set_fleet_resolvers:"), acted)
        assertLegacy("health")
    }

    @Test fun `peers page - every declared peer of both meshes, and every legacy row`() {
        show("peers", true)
        d.meshes.forEach { m -> m.peers.forEach { compose.onNodeWithTag(VpnConsoleTags.peer(m.id, it.name)).assertExists() } }
        assertActions("peers")
        assertLegacy("peers")
    }

    @Test fun `probes page - every declared row is listed, and the legacy suite with its Run and Clear`() {
        show("probes", true)
        VpnFramework.evaluate(d, readings).forEach { compose.onNodeWithTag(VpnConsoleTags.item(it.id)).assertExists() }
        assertActions("probes")
        // run all, run one tier, run one layer: each reaches the handler with its scope; a tier with no on-device probe cannot be run
        tap(VpnConsoleTags.actionArg("run_all", "go"))
        tap(VpnConsoleTags.actionArg("run_tier", "T2"))
        tap(VpnConsoleTags.actionArg("run_layer", "L0"))
        assertEquals(listOf("run_all:", "run_tier:T2", "run_layer:L0"), acted)
        compose.onNodeWithTag(VpnConsoleTags.actionArg("run_layer", "L6")).assertIsNotEnabled()
        compose.onNodeWithTag(VpnConsoleTags.actionArg("deep_probe", "go")).assertIsNotEnabled()
        assertLegacy("probes")
    }

    @Test fun `keys page - a fingerprint or a status per key, no reveal, screenshots blocked, and every legacy key row`() {
        show("keys", true)
        compose.onNodeWithTag(VpnConsoleTags.STRIP).assertExists()
        assertTrue("the keys page must block screenshots", d.page("keys")!!.secure)
        val keys = VpnFramework.keys(d, mesh, VpnFramework.evaluate(d, readings))
        keys.forEach { compose.onNodeWithTag(VpnConsoleTags.key(it.id)).assertExists() }
        assertTrue(keys.none { it.state == VpnFramework.St.PASS })
        assertTrue("no action reveals a key", d.actions.none { it.id.contains("reveal") || it.label.contains("reveal", ignoreCase = true) })
        assertActions("keys")
        // loading the relay key has no vault route yet: drawn, named, and not tappable
        compose.onNodeWithTag(VpnConsoleTags.actionArg("load_relay_key", "go")).assertIsNotEnabled()
        assertLegacy("keys")
    }

    @Test fun `without a console, and for the Ops tier sections, the page is the previous view alone`() {
        show("tiers", false)
        compose.onAllNodesWithTag(VpnConsoleTags.STRIP).assertCountEquals(0)
        assertLegacy("tiers")
    }

    @Test fun `the Ops tier sections are not bound by the declaration and stay as they were`() {
        VpnTags.TIER_VIEWS.forEach { assertEquals(null, d.page(it)) }
        show("ws", true)
        compose.onAllNodesWithTag(VpnConsoleTags.STRIP).assertCountEquals(0)
        compose.onNodeWithTag(VpnTags.page("ws")).assertExists()
    }

    @Test fun `health page with a full mesh report - every bound posture row draws the report's state and detail, and every legacy row`() {
        val r = reported("full")
        show("health", true, r)
        compose.onNodeWithTag(VpnConsoleTags.REPORT).assertTextContains("11 of 11 fields given", substring = true)
        compose.onNodeWithTag(VpnConsoleTags.REPORT).assertTextContains("read by a Run at ${VpnFramework.clock(now)}", substring = true)
        // a tap on a row of the report is a Run of that read; a row with another source does not start one
        tap(VpnConsoleTags.item("posture.always_on")); tap(VpnConsoleTags.item("posture.carrying_tier"))
        assertEquals(listOf("report:posture.always_on", "report:posture.carrying_tier"), acted)
        compose.onNodeWithTag(VpnConsoleTags.item("posture.vpn_network")).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        assertDrawn(VpnConsoleTags.item("posture.always_on"), "read by a Run at ")
        acted.clear()
        val cells = VpnFramework.evaluate(d, r)
        cells.filter { it.row.eval == "report_field" && it.layer == "POSTURE" }.also { assertTrue(it.size >= 8) }.forEach { c ->
            compose.onNodeWithTag(VpnConsoleTags.item(c.id)).assertExists()
            assertDrawn(VpnConsoleTags.item(c.id), d.word(c.state, c.dep))
            assertDrawn(VpnConsoleTags.item(c.id), "reported source: ")
        }
        assertEquals(VpnFramework.St.PASS, cells.first { it.id == "posture.always_on" }.state)
        assertEquals(VpnFramework.St.WARN, cells.first { it.id == "posture.battery_exempt" }.state)
        assertDrawn(VpnConsoleTags.item("posture.battery_exempt"), "engine NOT exempt")
        // no existing verdict input moved: the same inputs are drawn
        d.inputs.forEach { compose.onNodeWithTag(VpnConsoleTags.input("wg0", it.id)).assertExists() }
        assertActions("health")
        assertLegacy("health")
    }

    @Test fun `health page with not-given fields - PROBE-ERROR with the tunnel app's own reason, never the green word`() {
        val r = reported("not-given")
        show("health", true, r)
        val cells = VpnFramework.evaluate(d, r)
        listOf("posture.always_on", "posture.lockdown", "posture.battery_exempt").forEach { id ->
            assertEquals(id, VpnFramework.St.PROBE_ERROR, cells.first { it.id == id }.state)
            assertDrawn(VpnConsoleTags.item(id), d.word(VpnFramework.St.PROBE_ERROR))
            assertDrawn(VpnConsoleTags.item(id), "not given by the tunnel app: ")
            assertTrue("$id is drawn green", compose.onAllNodes((hasTestTag(VpnConsoleTags.item(id)) or hasAnyAncestor(hasTestTag(VpnConsoleTags.item(id)))) and hasText(d.word(VpnFramework.St.PASS))).fetchSemanticsNodes().isEmpty())
        }
        assertDrawn(VpnConsoleTags.item("posture.always_on"), "always_on_vpn_app")
        compose.onNodeWithTag(VpnConsoleTags.REPORT).assertTextContains("8 of 11 fields given", substring = true)
        compose.onNodeWithTag(VpnConsoleTags.REPORT).assertTextContains("read by an automatic refresh at ${VpnFramework.clock(now)}", substring = true)
        assertLegacy("health")
    }

    @Test fun `a SuperApp older than the route - every page renders and the bound rows say to update the SuperApp`() {
        val r = reported("op-unknown")
        val said = fixture("op-unknown")["expect"]!!.jsonPrimitive.content
        assertEquals(said, r.reportWhy); assertEquals(null, r.report)
        show("probes", true, r)
        compose.onNodeWithTag(VpnConsoleTags.REPORT).assertTextContains(said, substring = true)
        boundIds.forEach { id ->
            assertDrawn(VpnConsoleTags.item(id), said)
            assertDrawn(VpnConsoleTags.item(id), d.word(VpnFramework.St.UNTESTED))
        }
        // every declared row is still listed, and the legacy suite is whole
        VpnFramework.evaluate(d, r).forEach { compose.onNodeWithTag(VpnConsoleTags.item(it.id)).assertExists() }
        assertLegacy("probes")
    }

    @Test fun `the SuperApp absent - the device reader makes no call, says so, and the pages render`() {
        val fx = fixture("absent")
        val (rep, why) = VpnDevice.readMeshReport(RuntimeEnvironment.getApplication(), d, now, pathMtu = false)
        assertEquals(null, rep)
        assertTrue(why, why.contains(fx["expect_contains"]!!.jsonPrimitive.content)); assertTrue(why.contains(d.tunnelPackage))
        val r = readings.copy(report = rep, reportWhy = why)
        show("health", true, r)
        compose.onNodeWithTag(VpnConsoleTags.REPORT).assertTextContains("not read: $why", substring = true)
        listOf("posture.always_on", "posture.vpn_slot", "posture.carrying_tier").forEach { assertDrawn(VpnConsoleTags.item(it), "is not installed") }
        assertLegacy("health")
    }

    @Test fun `keys page with the mesh report - fingerprints and statuses only, screenshots blocked, nothing undeclared is drawn`() {
        val key = "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVowMTIzNDU2Nzg=".take(43) + "="
        val dirty = bodyOf("full")
            .replace("\"origin\":\"fleet\"", "\"origin\":\"fleet\",\"key\":\"LEAK-RELAY-VALUE\"")
            .replace("\"sha256_16\":", "\"private_key\":\"LEAK-PRIVATE $key\",\"sha256_16\":")
            .replace("\"path_detail\":\"UDP to the hub endpoint answered\"", "\"path_detail\":\"private key = LEAK-KV $key\"")
        val r = reported("full", dirty)
        assertTrue(r.report!!.dropped >= 2)
        show("keys", true, r)
        assertTrue("the keys page must block screenshots", d.page("keys")!!.secure)
        val keys = VpnFramework.keys(d, mesh, VpnFramework.evaluate(d, r), r)
        keys.forEach { compose.onNodeWithTag(VpnConsoleTags.key(it.id)).assertExists(); assertTrue(it.id, it.fingerprint.length <= 16) }
        assertDrawn(VpnConsoleTags.key("wg_device"), "fingerprint: AbCdE…wxy=")
        assertDrawn(VpnConsoleTags.key("wg_device"), "matches declaration: " + d.word(VpnFramework.St.UNTESTED) + ": equals none of the")
        assertDrawn(VpnConsoleTags.key("wg_device"), "matches hub: " + d.word(VpnFramework.St.UNTESTED) + ": not compared")
        assertDrawn(VpnConsoleTags.key("relay_key"), "loaded: present")
        assertDrawn(VpnConsoleTags.key("relay_key"), "fingerprint: 1a2b3c4d")
        assertNowhere("LEAK"); assertNowhere(key)
        assertTrue("no action reveals a key", d.actions.none { it.id.contains("reveal") || it.label.contains("reveal", ignoreCase = true) })
        compose.onNodeWithTag(VpnConsoleTags.actionArg("load_relay_key", "go")).assertIsNotEnabled()
        assertActions("keys")
        assertLegacy("keys")
    }

    @Test fun `probes and tiers pages with a dirty report draw nothing undeclared, and the report places the carrying tier`() {
        val key = "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVowMTIzNDU2Nzg=".take(43) + "="
        val dirty = bodyOf("full")
            .replace("\"origin\":\"fleet\"", "\"origin\":\"fleet\",\"key\":\"LEAK-RELAY-VALUE\"")
            .replace("\"peer\":\"gcp-proxy\"", "\"peer\":\"gcp-proxy\",\"preshared\":\"LEAK-ITEM\"")
            .replace("\"path_detail\":\"UDP to the hub endpoint answered\"", "\"path_detail\":\"private key = LEAK-KV $key\"")
        val r = reported("full", dirty)
        show("probes", true, r)
        VpnFramework.evaluate(d, r).forEach { compose.onNodeWithTag(VpnConsoleTags.item(it.id)).assertExists() }
        assertDrawn(VpnConsoleTags.item("posture.carrying_tier"), "[redacted]")
        assertDrawn(VpnConsoleTags.item("l2.handshake.wg0"), "last handshake 41 s ago")
        assertDrawn(VpnConsoleTags.item("l1.mtu"), "largest_answered: 1380")
        assertNowhere("LEAK"); assertNowhere(key)
        assertLegacy("probes")
    }
}
