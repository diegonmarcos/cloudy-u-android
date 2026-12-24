package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudc3.pages.ConsumersScreen
import com.diegonmarcos.cloudc3.pages.HeadroomTags as Tags
import com.diegonmarcos.cloudc3.pages.HealthHeadroom as H
import com.diegonmarcos.cloudc3.pages.HostDetailScreen
import com.diegonmarcos.cloudc3.pages.InfraBanner
import com.diegonmarcos.cloudc3.pages.NetBanner
import com.diegonmarcos.cloudc3.pages.ProfilerScreen
import com.diegonmarcos.cloudc3.pages.RangeRow
import com.diegonmarcos.cloudc3.pages.TopologyMap
import com.diegonmarcos.cloudc3.pages.VpnPeers
import com.diegonmarcos.cloudc3.pages.deviceLinks
import com.diegonmarcos.cloudc3.pages.meshLinks
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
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

/** #2248 the views of the approved design that are more than a row list: each is on screen, by tag. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h2000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HealthMockViewsTest {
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

    private val palette = KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Cyan, Color.Gray, Color.Black)
    private val now = 1_800_000_000_000L
    private val vms = FleetFixtures.slice().vms.filter { it.wgIp != null }
    private val peers = VpnPeers.parse(File(FleetFixtures.moduleDir(), "data/mesh_peers.json").readText())
    private val hosts = H.parseHosts(
        """{"hosts":[{"vm":"v","alias":"vm-a","reachable":true,"cores":4,"load1":20,"cpu_pct":93,"mem_used_mb":100,"mem_total_mb":1000,"disk_used_bytes":142800000000,"disk_total_bytes":154000000000,"disk_floor_gb":12,"series":{"load":[[1800000000,1.0],[1800000900,20.0]]}}]}""")!!
    private val rows = H.consumers("""{"vms":[{"vm":"v","alias":"vm-a","containers":[{"name":"c1","run":"running","state":"running","cpu_pct":90,"mem_bytes":1000000,"image_bytes":1000000000,"image":"i"}]}]}""", null, emptySet())!!

    @Test fun `the filter row, the banners with their actions and the topology of the design are drawn`() {
        var view by mutableStateOf("banners")
        var silenced = 0L
        compose.setContent {
            CloudKitTheme(palette) {
                when (view) {
                    "banners" -> LazyColumn {
                        item { RangeRow(24, {}, false, {}, {}) }
                        item { InfraBanner(hosts, H.Limits(), 0L, now, { silenced = it }, {}) {} }
                        item { NetBanner(listOf("a \u2192 b (IPv6, 100 % lost)"), 0L, now, {}) {} }
                    }
                    else -> LazyColumn { item { TopologyMap(meshLinks(vms, null, null), deviceLinks(vms, peers, null)) } }
                }
            }
        }
        (H.RANGES.map { Tags.range(it.first) } + listOf(Tags.ALL_HOSTS, Tags.PROBLEMS_ONLY, Tags.BANNER, Tags.OPEN_PROFILER, Tags.TICKET, Tags.NET_BANNER, Tags.TRACE))
            .forEach { compose.onNodeWithTag(it).assertExists() }
        compose.onNodeWithTag(Tags.SILENCE).performClick()
        assertEquals(now + 3_600_000L, silenced)
        view = "topology"
        compose.waitForIdle()
        listOf(Tags.TOPOLOGY, Tags.LEGEND, Tags.WG_HEADER).forEach { compose.onNodeWithTag(it).assertExists() }
    }

    @Test fun `host detail, consumers and profiler carry the charts, table and evidence of the design`() {
        var view by mutableStateOf("host")
        compose.setContent {
            CloudKitTheme(palette) {
                when (view) {
                    "host" -> HostDetailScreen(hosts, null, emptyList(), H.Limits(), {}) {}
                    "consumers" -> ConsumersScreen(hosts, rows, null, {}, H.Limits()) {}
                    else -> ProfilerScreen(hosts, rows, emptyList(), H.Limits(), now, emptyList(), { null }, {}, {}) {}
                }
            }
        }
        H.CHARTS.forEach { compose.onNodeWithTag(Tags.chart(it.first)).assertExists() }
        view = "consumers"
        compose.waitForIdle()
        compose.onNodeWithTag(Tags.consumer("v", "c1")).assertExists()
        view = "profiler"
        compose.waitForIdle()
        compose.onAllNodesWithTag(Tags.suspect("c1")).onFirst().assertExists()
        compose.onNodeWithTag(Tags.LEGEND + "_v_load").assertExists()
        compose.onNodeWithTag(Tags.EVIDENCE_HEADER + "_v_load").assertExists()
    }

    @Test fun `load is charted per core, a sleeping device is idle and a lost path is named`() {
        assertEquals(listOf(0.25, 5.0), H.chartSeries("load", hosts[0]).map { it.v })
        assertEquals("Load per core", H.CHARTS.first { it.first == "load" }.second)
        assertTrue(deviceLinks(vms, peers, null).all { it.level == H.Level.UNREAD })
        val p = H.parsePaths("""{"at":"t","sources":[{"vm":"a","reachable":true,"peers":[{"to":"b","family":"v6","loss_pct":100}],"public_http":502}]}""")
        assertEquals(2, H.brokenPaths(p) { it }.size)
    }
}
