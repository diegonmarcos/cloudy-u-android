package com.diegonmarcos.superapp.wifi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2074 Network > Link share block. The WIFI: join URI (escaping, nopass, hidden), the redaction of the passphrase holder, and a
 * field-parity check that nothing the Link page drew before the block is gone (the share card is only added, at the very bottom).
 * Fake values only: no real SSID or password is in this file.
 */
class WifiShareTest {
    private val tabs = File("../../ab_cloud-libs-shared/libs/wifi/src/main/java/com/diegonmarcos/superapp/wifi/WifiTabs.kt").readText()
    private val link: String = tabs.substringAfter("internal fun LazyListScope.linkTab(").substringBefore("// ---- Tools ----")

    @Test fun `a WPA network with a password and not hidden`() {
        assertEquals("WIFI:T:WPA;S:FakeNet;P:fake-pass-1;H:false;;", WifiShare.uri("FakeNet", "WPA/WPA2-Personal", "fake-pass-1", false))
    }

    @Test fun `security names map to the T token`() {
        assertEquals("SAE", WifiShare.token("WPA3-Personal (SAE)"))
        assertEquals("WEP", WifiShare.token("WEP"))
        assertEquals("nopass", WifiShare.token("Open")); assertEquals("nopass", WifiShare.token("OWE"))
        assertEquals("WPA", WifiShare.token("WPA/WPA2-Personal")); assertEquals("WPA", WifiShare.token(""))
    }

    @Test fun `reserved characters are escaped in the ssid and the password`() {
        assertEquals("""a\\b\;c\,d\:e\"f""", WifiShare.escape("""a\b;c,d:e"f"""))
        assertEquals("""WIFI:T:WPA;S:x\;y\:z;P:p\\q\"r;H:false;;""", WifiShare.uri("x;y:z", "WPA/WPA2-Personal", """p\q"r""", false))
    }

    @Test fun `an open network carries no password field even if one is given`() {
        assertEquals("WIFI:T:nopass;S:OpenFake;H:false;;", WifiShare.uri("OpenFake", "Open", "ignored", false))
    }

    @Test fun `no password gives the ssid-only code`() {
        assertEquals("WIFI:T:WPA;S:FakeNet;H:false;;", WifiShare.uri("FakeNet", "WPA/WPA2-Personal", "", false))
    }

    @Test fun `a hidden network says H true`() {
        assertEquals("WIFI:T:SAE;S:FakeNet;P:fake3;H:true;;", WifiShare.uri("FakeNet", "WPA3-Personal (SAE)", "fake3", true))
    }

    @Test fun `the passphrase holder never prints the value`() {
        val p = WifiShare.Psk("fake-secret-value", "Cloud Account", "", "")
        assertTrue(p.present); assertFalse(p.toString().contains("fake-secret-value")); assertTrue(p.toString().contains("<redacted>"))
        assertFalse(WifiShare.Psk.none("why").present)
    }

    @Test fun `every field the Link page drew before is still drawn`() {
        val kept = listOf(
            "wifi_active", "wifi_caps_line", "wifi_device_caps", "wifi_l_bssid", "wifi_l_bw", "wifi_l_captive", "wifi_l_dhcp", "wifi_l_dns", "wifi_l_domains",
            "wifi_l_freq", "wifi_l_gateway", "wifi_l_iface", "wifi_l_ipv4", "wifi_l_ipv6", "wifi_l_lease", "wifi_l_links", "wifi_l_mac", "wifi_l_max",
            "wifi_l_metered", "wifi_l_mld", "wifi_l_mtu", "wifi_l_private_dns", "wifi_l_proxy", "wifi_l_quality", "wifi_l_security", "wifi_l_signal",
            "wifi_l_snr", "wifi_l_speed", "wifi_l_ssid", "wifi_l_std", "wifi_l_txrx", "wifi_l_validated", "wifi_l_vendor", "wifi_link_title", "wifi_no",
            "wifi_no_roams", "wifi_not_connected", "wifi_off", "wifi_roaming", "wifi_time_graph", "wifi_yes",
        )
        for (k in kept) assertTrue("Link page lost $k", link.contains("R.string.$k"))
        for (tag in listOf("wifi:link", "wifi:link:graph", "wifi:link:caps", "wifi:link:roams")) assertTrue("Link page lost $tag", link.contains("\"$tag\""))
    }

    @Test fun `the share block is the last item of the Link page and always open`() {
        val items = Regex("""item\("([a-z-]+)"\)""").findAll(link).map { it.groupValues[1] }.toList()
        assertEquals("share", items.last())
        assertEquals(listOf("link", "link-graph", "caps", "roams-title", "roams-empty", "share"), items)
        val ui = File("../../ab_cloud-libs-shared/libs/wifi/src/main/java/com/diegonmarcos/superapp/wifi/WifiShareUi.kt").readText()
        assertTrue(ui.contains("wifi:link:share")); assertFalse("not collapsible", ui.contains("collapsed") || ui.contains("expanded"))
        assertTrue(WifiParity.added.any { it.tag == "wifi:link:share" && it.sub == "link" })
    }
}
