package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import com.diegonmarcos.cloudc3.pages.ContainersModel
import com.diegonmarcos.cloudc3.pages.ConsumersScreen
import com.diegonmarcos.cloudc3.pages.HeadroomTags
import com.diegonmarcos.cloudc3.pages.HealthBoard
import com.diegonmarcos.cloudc3.pages.HealthBoard.Tone
import com.diegonmarcos.cloudc3.pages.HealthHeadroom as H
import com.diegonmarcos.cloudc3.pages.HealthPageScreen
import com.diegonmarcos.cloudc3.pages.HealthPageTags
import com.diegonmarcos.cloudc3.pages.HealthPageUi
import com.diegonmarcos.cloudc3.pages.HostCard
import com.diegonmarcos.cloudc3.pages.HostDetailScreen
import com.diegonmarcos.cloudc3.pages.InfraBanner
import com.diegonmarcos.cloudc3.pages.LayersScreen
import com.diegonmarcos.cloudc3.pages.NetProfilerScreen
import com.diegonmarcos.cloudc3.pages.PathsScreen
import com.diegonmarcos.cloudc3.pages.ProfilerScreen
import com.diegonmarcos.cloudc3.pages.TopologyMap
import com.diegonmarcos.cloudc3.pages.VpnPeers
import com.diegonmarcos.cloudc3.pages.meshLinks
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.io.File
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
 * #2248 field parity of the redesign: Infra > Overview and Network > Topology are the former Infra and Network pages with cards drawn above them,
 * so every row, group, filter and detail the board builds is still on the screen; and every new view draws from real answers and from none.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1200dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HealthRedesignParityTest {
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
    private val entries = ContainersModel.parse(File(FleetFixtures.moduleDir(), "data/containers_declared.json").readText())!!.entries
    private val peers = VpnPeers.parse(File(FleetFixtures.moduleDir(), "data/mesh_peers.json").readText())
    private val hosts = H.parseHosts(
        """{"hosts":[{"vm":"${vms[0].id}","alias":"${vms[0].alias}","reachable":true,"cores":4,"load1":20,"cpu_pct":93,"mem_used_mb":100,"mem_total_mb":1000,"disk_used_bytes":142800000000,"disk_total_bytes":154000000000,"disk_floor_gb":12,"series":{"load":[[1800000000,1.0],[1800000900,20.0]]}}]}""")!!
    private val rows = H.consumers("""{"vms":[{"vm":"${vms[0].id}","alias":"${vms[0].alias}","containers":[{"name":"c1","run":"running","state":"running","cpu_pct":90,"mem_bytes":1000000,"image_bytes":1000000000,"image":"i"}]}]}""", null, emptySet())!!

    @Test fun `every Infra and Network row, group and filter is still drawn under the new cards`() {
        var page by mutableStateOf(HealthBoard.INFRA)
        val board = { HealthBoard.build(page, HealthBoard.In(vms, entries, emptyMap(), now, peers, emptyList())) }
        compose.setContent {
            CloudKitTheme(palette) {
                HealthPageScreen(HealthPageUi(board(), now), {}, { _, _ -> }, top = {
                    if (page == HealthBoard.INFRA) {
                        item { InfraBanner(hosts, H.Limits()) {} }
                        hosts.forEach { h -> item { HostCard(h, H.Limits()) {} } }
                    } else item { TopologyMap(meshLinks(vms, null, null)) }
                })
            }
        }
        listOf(HealthBoard.INFRA, HealthBoard.NETWORK).forEach { p ->
            page = p
            compose.waitForIdle()
            val b = board()
            compose.onNodeWithTag(HealthPageTags.filter(null)).assertExists()
            Tone.values().forEach { compose.onNodeWithTag(HealthPageTags.filter(it)).assertExists() }
            b.rows.forEach { r ->
                compose.onNodeWithTag(HealthPageTags.LIST).performScrollToNode(hasTestTag(HealthPageTags.row(r.id)))
                compose.onNodeWithTag(HealthPageTags.row(r.id)).assertExists()
            }
            b.rows.map { it.group }.filter { it.isNotBlank() }.distinct().forEach { compose.onNodeWithTag(HealthPageTags.LIST).performScrollToNode(hasTestTag(HealthPageTags.group(it))) }
        }
    }

    @Test fun `each new view draws from answers and from none`() {
        var view by mutableStateOf("host")
        var read by mutableStateOf(true)
        compose.setContent {
            CloudKitTheme(palette) {
                val h = if (read) hosts else null
                when (view) {
                    "host" -> HostDetailScreen(h, null, emptyList(), H.Limits(), {}) {}
                    "consumers" -> ConsumersScreen(h, if (read) rows else null, null, {}, H.Limits()) {}
                    "profiler" -> ProfilerScreen(h, if (read) rows else null, emptyList(), H.Limits(), now, emptyList(), { null }, {}, {}) {}
                    "paths" -> PathsScreen(vms, null, null) {}
                    "layers" -> LayersScreen(H.layers(null, h, null, null, null)) {}
                    else -> NetProfilerScreen(listOf("a.example.org"), if (read) "a.example.org" else null, if (read) H.cutAfterFailure(H.httpHops(502, "", 3)) else null, false, emptyList(), {}) {}
                }
            }
        }
        listOf(true, false).forEach { r ->
            listOf("host", "consumers", "profiler", "paths", "layers", "trace").forEach { v ->
                read = r; view = v
                compose.waitForIdle()
                compose.onNodeWithTag(HealthPageTags.LIST).assertExists()
            }
        }
        read = true; view = "profiler"
        compose.waitForIdle()
        compose.onAllNodesWithTag(HeadroomTags.suspect("c1")).onFirst().assertExists()
    }
}
