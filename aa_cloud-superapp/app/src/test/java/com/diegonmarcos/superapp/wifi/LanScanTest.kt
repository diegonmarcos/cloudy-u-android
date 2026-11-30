package com.diegonmarcos.superapp.wifi

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2000 The Link tab's LAN scanner: the rules are plain classes (OUI vendor, port to service, peer type, HTTP title and headers,
 * the authorization gate); the gate is also proven on the real [LanScanner] under Robolectric. Each rule has a mutation in the
 * mutation workflow (lan-scan-2000-mutation) that must turn its named test red.
 *
 *   O1 OUI vendor lookup          P1 port to service            T1 peer type inference
 *   H1 HTTP title and headers     G1 gate refuses active        G2 passive runs without it   G3 scope (joined subnet only)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LanScanTest {

    private val tsv = "286FB9\tNokia Shanghai Bell\nB827EB\tRaspberry Pi Foundation\nF4F5D8\tGoogle\n"

    @Test fun `O1 the OUI registry names the vendor of a MAC, a virtual BSSID and a private address`() {
        val t = OuiTable.parse(tsv)
        assertEquals("Nokia Shanghai Bell", t.lookup("28:6f:b9:11:22:33"))
        assertEquals("Raspberry Pi Foundation", t.lookup("B8-27-EB-00-00-01"))
        assertEquals("Google", t.lookup("f4f5d8aabbcc"))
        assertEquals("Raspberry Pi Foundation (virtual)", t.lookup("ba:27:eb:00:00:01"))
        assertNull(t.lookup("00:00:00:00:00:01"))
        assertEquals("Unknown", t.label("00:00:00:00:00:01"))
        assertEquals("Private (randomized)", t.label("da:a1:19:00:00:01"))
        val pack = File("../../data/fleet/packs/wifi-oui.tsv")
        if (pack.exists()) assertEquals("Google", OuiTable.parse(pack.readText()).lookup("f4:f5:d8:00:00:01"))
    }

    @Test fun `P1 every scanned port maps to its service and web ports are the ones that speak HTTP`() {
        val want = mapOf(22 to "ssh", 80 to "http", 443 to "https", 445 to "smb", 1883 to "mqtt", 2049 to "nfs", 3306 to "mysql", 3389 to "rdp",
            5432 to "postgresql", 6379 to "redis", 8443 to "https-alt", 27017 to "mongodb")
        for ((p, n) in want) assertEquals("port $p", n, PortCatalog.service(p))
        assertTrue(PortCatalog.service(3000).startsWith("http-alt")); assertTrue(PortCatalog.service(5000).startsWith("http-alt"))
        assertTrue(PortCatalog.service(8000).startsWith("http-alt")); assertTrue(PortCatalog.service(8080).startsWith("http"))
        assertEquals("unknown", PortCatalog.service(9))
        assertEquals(listOf(22, 80, 443, 445, 1883, 2049, 3000, 3306, 3389, 5000, 5432, 6379, 8000, 8080, 8443, 27017), PortCatalog.PORTS)
        assertEquals(setOf(80, 443, 3000, 5000, 8000, 8080, 8443), PortCatalog.WEB)
        assertTrue(PortCatalog.isTls(443) && PortCatalog.isTls(8443) && !PortCatalog.isTls(80))
        assertEquals("ssh (OpenSSH_9.2p1 Debian-2)", PortCatalog.fingerprint(22, "SSH-2.0-OpenSSH_9.2p1 Debian-2\r\n"))
        assertTrue(PortCatalog.fingerprint(3306, "J\u0000\u0000\u0000\u000a5.7.44-log\u0000").contains("5.7.44-log"))
        assertEquals("rdp", PortCatalog.fingerprint(3389, ""))
    }

    @Test fun `T1 a peer type is inferred from ports, mDNS, SSDP, vendor and hostname`() {
        fun k(e: PeerEvidence) = PeerType.infer(e).first
        assertEquals(PeerKind.Router, k(PeerEvidence(isGateway = true)))
        assertEquals(PeerKind.Router, k(PeerEvidence(upnpDeviceType = "InternetGatewayDevice")))
        assertEquals(PeerKind.Printer, k(PeerEvidence(mdnsTypes = setOf("_ipp._tcp"))))
        assertEquals(PeerKind.Printer, k(PeerEvidence(vendor = "Brother Industries")))
        assertEquals(PeerKind.Camera, k(PeerEvidence(openPorts = setOf(554))))
        assertEquals(PeerKind.Camera, k(PeerEvidence(hostname = "front-ipcam")))
        assertEquals(PeerKind.Tv, k(PeerEvidence(vendor = "Samsung Electronics", mdnsTypes = setOf("_airplay._tcp"))))
        assertEquals(PeerKind.Tv, k(PeerEvidence(ssdp = "Linux UPnP urn:schemas-upnp-org:device:MediaRenderer:1")))
        assertEquals(PeerKind.Phone, k(PeerEvidence(hostname = "Alexs-iPhone")))
        assertEquals(PeerKind.Phone, k(PeerEvidence(vendor = "Xiaomi Communications")))
        assertEquals(PeerKind.Iot, k(PeerEvidence(vendor = "Espressif Inc.")))
        assertEquals(PeerKind.Iot, k(PeerEvidence(openPorts = setOf(1883))))
        assertEquals(PeerKind.Server, k(PeerEvidence(openPorts = setOf(5432, 22))))
        assertEquals(PeerKind.Laptop, k(PeerEvidence(openPorts = setOf(3389))))
        assertEquals(PeerKind.Laptop, k(PeerEvidence(hostname = "thinkpad-x1")))
        assertEquals(PeerKind.Unknown, k(PeerEvidence(vendor = "Acme", openPorts = setOf(80))))
        assertEquals(PeerKind.Router, k(PeerEvidence(isGateway = true, openPorts = setOf(80, 443), vendor = "TP-Link")))
    }

    @Test fun `H1 the HTTP status, Server header and page title are read from a raw response`() {
        val r = "HTTP/1.1 200 OK\r\nServer: nginx/1.24.0\r\nContent-Type: text/html; charset=utf-8\r\nX-Powered-By: Express\r\n\r\n<html><head>\n <title>\n  Router &amp; Admin \n</title></head><body>x</body></html>"
        val i = HttpFingerprint.parse(r)!!
        assertEquals(200, i.status); assertEquals("OK", i.reason)
        assertEquals("nginx/1.24.0", i.server); assertEquals("Router & Admin", i.title)
        assertEquals("Express", i.poweredBy); assertEquals("text/html", i.contentType)
        val a = HttpFingerprint.parse("HTTP/1.0 401 Unauthorized\r\nServer: lighttpd\r\nWWW-Authenticate: Basic realm=\"cam\"\r\n\r\n")!!
        assertEquals(401, a.status); assertEquals("lighttpd", a.server); assertEquals("Basic realm=\"cam\"", a.auth); assertEquals("", a.title)
        assertEquals(302, HttpFingerprint.parse("HTTP/1.1 302 Found\nLocation: /login\n\n")!!.status)
        assertEquals("/login", HttpFingerprint.parse("HTTP/1.1 302 Found\nLocation: /login\n\n")!!.location)
        assertNull(HttpFingerprint.parse("SSH-2.0-OpenSSH_9.2"))
        assertEquals("", HttpFingerprint.title("<p>no title</p>"))
        assertEquals(listOf("/admin", "/login", "/api", "/status", "/dashboard"), PathProbe.PATHS)
        assertEquals("200", PathProbe.label(200)); assertEquals("401", PathProbe.label(401)); assertEquals("404", PathProbe.label(404)); assertEquals("302>", PathProbe.label(302))
    }

    // ---- the gate ----

    private val link = LinkSnapshot(ssid = "home", bssid = "aa:bb:cc:dd:ee:ff", ipv4 = "10.255.255.1", prefix = 30, gateway = "10.255.255.2", freqMhz = 5180)
    private val key = ScanGate.networkKey(link.bssid, link.ipv4, link.prefix)

    private class Rows : LanSink {
        val hosts = ArrayList<LanHost>(); val ports = ArrayList<PortRow>(); val notes = ArrayList<String>()
        override fun host(h: LanHost) { hosts += h }
        override fun port(p: PortRow) { ports += p }
        override fun web(w: WebRow) {}
        override fun disc(d: DiscRow) {}
        override fun mapping(ip: String, m: PortMapping) {}
        override fun note(s: String) { notes += s }
        override fun progress(done: Int, total: Int) {}
        override fun phase(p: String) {}
        override fun reach(count: Int, gatewayUp: Boolean) {}
    }

    private fun scanner(gate: ScanGate): LanScanner {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val cfg = WifiConfig.parse(File("../../data/fleet/wifi-config.json").readText())
        return LanScanner(ctx, cfg, gate, { "" }, { null }, listen = false)
    }

    @Test fun `G1 active scanning is refused until the acknowledgment for this network is given`() {
        val g = ScanGate()
        assertFalse(g.isActiveAllowed(key))
        try { g.requireActive(key); fail("must refuse without the acknowledgment") } catch (e: ScanNotAuthorized) { assertTrue(e.message!!.contains("authorization")) }
        val rows = Rows()
        try { runBlocking { scanner(g).active(link, rows) }; fail("the real scanner must refuse an active scan without the acknowledgment") } catch (e: ScanNotAuthorized) { /* refused */ }
        assertTrue("no row may be produced by a refused active scan", rows.hosts.isEmpty() && rows.ports.isEmpty())
        // an acknowledgment for ANOTHER network does not unlock this one; an empty key never unlocks
        g.acknowledge(ScanGate.networkKey("11:22:33:44:55:66", "192.168.1.5", 24))
        assertFalse(g.isActiveAllowed(key)); assertFalse(g.isActiveAllowed(""))
        try { runBlocking { scanner(g).active(link, rows) }; fail("another network's acknowledgment must not unlock this one") } catch (e: ScanNotAuthorized) { /* refused */ }
        g.acknowledge(key)
        assertTrue(g.isActiveAllowed(key)); g.requireActive(key)
        g.revoke()
        assertFalse(g.isActiveAllowed(key))
        assertEquals("", ScanGate.networkKey("", "10.0.0.2", 24))
    }

    @Test fun `G2 passive discovery runs without any acknowledgment`() {
        val g = ScanGate()
        val rows = Rows()
        runBlocking { scanner(g).passive(link, rows) }
        assertFalse(g.isActiveAllowed(key))
        val self = rows.hosts.firstOrNull { it.ip == "10.255.255.1" }; assertNotNull(self)
        assertTrue(self!!.sources.contains("self"))
        val gw = rows.hosts.firstOrNull { it.ip == "10.255.255.2" }; assertNotNull(gw)
        assertEquals(PeerKind.Router, gw!!.kind)
        assertEquals("aa:bb:cc:dd:ee:ff", gw.mac)
        assertTrue(rows.ports.isEmpty())
    }

    @Test fun `G3 only addresses inside the joined private subnet may be probed`() {
        val s = LanScope("192.168.1.20", 24)
        assertTrue(s.contains("192.168.1.1")); assertTrue(s.contains("192.168.1.254"))
        assertFalse(s.contains("192.168.2.1")); assertFalse(s.contains("8.8.8.8")); assertFalse(s.contains("10.0.0.1")); assertFalse(s.contains("not-an-ip"))
        assertFalse(LanScope("8.8.8.8", 24).contains("8.8.8.9"))
        try { s.require("1.1.1.1"); fail("an Internet address must be refused") } catch (e: ScanNotAuthorized) { /* refused */ }
    }

    // ---- the other parsers ----

    @Test fun `ARP, NetBIOS, SMB2, UPnP, WS-Discovery and isolation parse what the devices send`() {
        val arp = "IP address       HW type     Flags       HW address            Mask     Device\n192.168.1.1      0x1         0x2         AA:BB:CC:00:11:22     *        wlan0\n192.168.1.9      0x1         0x0         00:00:00:00:00:00     *        wlan0\n"
        assertEquals(listOf(ArpEntry("192.168.1.1", "aa:bb:cc:00:11:22", "wlan0")), ArpParser.parseProc(arp))
        assertEquals(listOf(ArpEntry("192.168.1.7", "de:ad:be:ef:00:01", "wlan0")), ArpParser.parseNeigh("192.168.1.7 dev wlan0 lladdr de:ad:be:ef:00:01 REACHABLE\n192.168.1.8 dev wlan0  FAILED\n"))
        fun nm(s: String, suf: Int, group: Boolean): ByteArray = s.padEnd(15, ' ').toByteArray() + byteArrayOf(suf.toByte(), if (group) 0x80.toByte() else 0, 0)
        val nb = ByteArray(12) + byteArrayOf(0xC0.toByte(), 0x0C) + ByteArray(10) + byteArrayOf(2) + nm("NAS01", 0, false) + nm("HOME", 0, true) + byteArrayOf(1, 2, 3, 4, 5, 6) + ByteArray(20)
        val info = NetBiosTable.parse(nb)!!
        assertEquals("NAS01", info.host); assertEquals("HOME", info.workgroup); assertEquals("01:02:03:04:05:06", info.mac)
        val smb = ByteArray(4 + 64 + 8); smb[4] = 0xFE.toByte(); smb[5] = 'S'.code.toByte(); smb[4 + 64 + 2] = 3; smb[4 + 64 + 4] = 0x02; smb[4 + 64 + 5] = 0x03
        assertEquals("SMB 3.0.2, signing required", SmbProbe.parse(smb))
        assertEquals(0xFE.toByte(), SmbProbe.negotiateRequest()[4])
        val xml = "<root><device><deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType><friendlyName>Router</friendlyName><manufacturer>Acme</manufacturer><modelName>AX1</modelName><modelNumber>7</modelNumber><serialNumber>SN42</serialNumber><serviceList><service><serviceType>urn:schemas-upnp-org:service:WANIPConnection:1</serviceType><controlURL>/ctl/IPConn</controlURL></service></serviceList></device></root>"
        val d = Upnp.parseDescription(xml)
        assertEquals("InternetGatewayDevice", d.deviceType); assertEquals("SN42", d.serial); assertEquals("AX1", d.model)
        assertEquals("http://10.0.0.1:5000/ctl/IPConn" to "urn:schemas-upnp-org:service:WANIPConnection:1", Upnp.igdControl(xml, "http://10.0.0.1:5000"))
        val pm = Upnp.parseMapping("<NewExternalPort>8080</NewExternalPort><NewProtocol>TCP</NewProtocol><NewInternalPort>80</NewInternalPort><NewInternalClient>10.0.0.9</NewInternalClient><NewEnabled>1</NewEnabled><NewPortMappingDescription>web</NewPortMappingDescription>")!!
        assertEquals(PortMapping(8080, "TCP", "10.0.0.9", 80, "web", true), pm)
        assertTrue(Upnp.mappingRequest("urn:x", 3).contains("<NewPortMappingIndex>3</NewPortMappingIndex>"))
        assertEquals("Device NetworkVideoTransmitter" to "http://10.0.0.5:80/onvif", WsDiscovery.parse("<d:ProbeMatches><d:Types>tds:Device dn:NetworkVideoTransmitter</d:Types><d:XAddrs>http://10.0.0.5:80/onvif</d:XAddrs></d:ProbeMatches>"))
        assertTrue(Isolation.assess(true, 4, 0, true).startsWith("LIKELY"))
        assertTrue(Isolation.assess(true, 4, 3, true).startsWith("none detected"))
        assertTrue(Isolation.assess(true, 0, 0, true).startsWith("unknown"))
        assertTrue(Isolation.assess(true, 4, 0, false).startsWith("not tested"))
    }
}
