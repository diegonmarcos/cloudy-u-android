package com.diegonmarcos.superapp.wifi

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2008 WiFi page two-level nav: top tabs Providers | Network | Log (no Tools top tab), Providers = Table | Channel | Tools,
 * Network = Link | Peers | Scan | Tools, and a parity check that every card of the old Scan / Channels / Link / Tools tabs
 * renders under its new subpage (and under no other one, so a mis-routed card fails).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WifiNavParityTest : KitPageHarness() {

    private var tab by mutableStateOf(WifiTab.Providers)

    private fun show() {
        val app = compose.activity.applicationContext
        val c = WifiController(app, WifiConfig.parse("{}", "{}"), ChannelPlans.DEFAULT) { OuiTable.EMPTY }
        showKit { Box(Modifier.requiredHeight(20000.dp)) { WifiPanel(c, tab, live = false) } }
    }

    private fun go(t: WifiTab, sub: String) {
        compose.runOnUiThread {
            tab = t
            when (t) {
                WifiTab.Providers -> WifiNav.providers = ProvidersSub.entries.first { it.id == sub }
                WifiTab.Network -> WifiNav.network = NetworkSub.entries.first { it.id == sub }
                WifiTab.Log -> Unit
            }
        }
        compose.waitForIdle()
    }

    private fun has(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private val places: List<Pair<WifiTab, String>> =
        ProvidersSub.entries.map { WifiTab.Providers to it.id } + NetworkSub.entries.map { WifiTab.Network to it.id } + (WifiTab.Log to "")

    @Test fun `top tabs are Providers, Network, Log and the Tools top tab is gone`() {
        assertEquals(listOf("providers", "network", "log"), WifiTab.entries.map { it.id })
        assertFalse(WifiTab.entries.any { it.id == "tools" || it.id == "scan" || it.id == "channels" || it.id == "link" })
        assertEquals(listOf("table", "channel", "tools"), ProvidersSub.entries.map { it.id })
        assertEquals(listOf("link", "peers", "scan", "tools"), NetworkSub.entries.map { it.id })
        // a host still declaring an old tab id lands on the tab that holds it now
        assertEquals(WifiTab.Providers, WifiTab.of("scan")); assertEquals(WifiTab.Providers, WifiTab.of("channels"))
        assertEquals(WifiTab.Network, WifiTab.of("link")); assertEquals(WifiTab.Network, WifiTab.of("tools"))
    }

    @Test fun `each two-level tab draws its subpage strip, Log draws none`() {
        show()
        go(WifiTab.Providers, "table")
        for (p in ProvidersSub.entries) assertTrue("providers/${p.id} chip", has("wifi:chip:sub-providers-${p.id}"))
        assertFalse(has("wifi:chip:sub-network-link"))
        go(WifiTab.Network, "link")
        for (n in NetworkSub.entries) assertTrue("network/${n.id} chip", has("wifi:chip:sub-network-${n.id}"))
        assertFalse(has("wifi:chip:sub-providers-table"))
        go(WifiTab.Log, "")
        assertFalse(has("wifi:chip:sub-providers-table")); assertFalse(has("wifi:chip:sub-network-link"))
        assertTrue(has("wifi:log"))
    }

    @Test fun `every card of the old Scan Channels Link Tools tabs renders under its new subpage and nowhere else`() {
        show()
        val old = WifiParity.cells.map { it.oldTab }.toSet()
        assertEquals(setOf("scan", "channels", "link", "tools", "log"), old)
        for (cell in WifiParity.cells + WifiParity.added) {
            for ((t, sub) in places) {
                go(t, sub)
                val here = t == cell.tab && sub == cell.sub
                assertEquals("${cell.tag} (old ${cell.oldTab}) on ${t.id}/$sub", here, has(cell.tag))
            }
        }
    }

    @Test fun `the authorization copy is on Network Scan and Network Tools`() {
        show()
        go(WifiTab.Network, "scan"); assertTrue(has("wifi:scan:auth")); assertTrue(has("wifi:scan:ack"))
        go(WifiTab.Network, "tools"); assertTrue(has("wifi:tools:auth")); assertTrue(has("wifi:tools:ack"))
        go(WifiTab.Providers, "tools"); assertFalse(has("wifi:tools:auth")); assertFalse(has("wifi:scan:auth"))
    }
}
