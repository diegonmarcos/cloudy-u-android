package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.diegonmarcos.cloudc3.pages.NetLive
import com.diegonmarcos.cloudc3.pages.VpnConsole
import com.diegonmarcos.cloudc3.pages.VpnConsoleTags
import com.diegonmarcos.cloudc3.pages.VpnFramework
import com.diegonmarcos.cloudc3.pages.VpnModel
import com.diegonmarcos.cloudc3.pages.VpnScreen
import com.diegonmarcos.cloudc3.pages.VpnTags
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
import kotlinx.serialization.json.Json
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
    private val wg = listOf(
        NetLive.WgVm("gcp-proxy", listOf(peer("10.0.0.9", "12 seconds ago", "203.0.113.7:40000"), peer("10.0.0.3", "20 seconds ago", "203.0.113.9:51820"))),
        NetLive.WgVm("oci-analytics", listOf(peer("10.1.0.9", "12 seconds ago", "203.0.113.7:40000"))),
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

    private fun show(view: String, console: Boolean) = compose.setContent {
        CloudKitTheme(palette) {
            var sel by remember { mutableStateOf(VpnFramework.BOTH) }
            VpnScreen(view, mesh, cfg, wg, "", probes, console = if (console) VpnConsole(d, readings, sel, onSelect = { sel = it }, onAction = { a, arg -> acted += "${a.id}:$arg" }) else null)
        }
    }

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

    private fun assertLegacy(view: String) {
        val tags = legacyTags(view)
        assertTrue("$view draws no legacy row in this fixture", tags.isNotEmpty())
        tags.distinct().forEach { t -> assertTrue("$view lost the #2011 row $t", compose.onAllNodesWithTag(t).fetchSemanticsNodes().isNotEmpty()) }
        // the rows the previous version is recorded to draw whatever the readings (the fixture is the previous version, not this one)
        before["fixed_rows"]!!.jsonObject[view]!!.jsonArray.map { it.jsonPrimitive.content }.forEach { label ->
            assertTrue("$view lost the #2011 row '$label'", compose.onAllNodesWithTag(VpnTags.row(view, label)).fetchSemanticsNodes().isNotEmpty())
        }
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
}
