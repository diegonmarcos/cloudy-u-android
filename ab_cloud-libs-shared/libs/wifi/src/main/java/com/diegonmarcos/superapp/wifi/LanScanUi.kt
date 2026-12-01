package com.diegonmarcos.superapp.wifi

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** #2000 The Link tab's LAN scan: the authorization card and the five tables (devices, ports, web, infrastructure, discovery). */

/** A dense monospace table: one horizontally scrolling block so the header and the rows move together. Rows past [limit] are counted, not drawn. */
@Composable
internal fun WTable(tag: String, headers: List<String>, widths: List<Int>, rows: List<List<String>>, empty: String, limit: Int = 120) {
    val sc = rememberScrollState()
    Column(Modifier.testTag(tag).horizontalScroll(sc)) {
        Row {
            headers.forEachIndexed { i, h -> Text(h, Modifier.width(widths[i].dp), fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, maxLines = 1, color = MaterialTheme.colorScheme.primary) }
        }
        if (rows.isEmpty()) Text(empty, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        rows.take(limit).forEach { r ->
            Row(verticalAlignment = Alignment.Top) {
                r.forEachIndexed { i, c -> Text(c.ifEmpty { "-" }, Modifier.width(widths[i].dp), fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface) }
            }
        }
        if (rows.size > limit) Text("+${rows.size - limit} more", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The authorization card (#2000). [controls] adds the passive / active / clear buttons and the progress (Network / Scan); without it the card is the notice and the acknowledgement only (Network / Tools). */
internal fun LazyListScope.scanAuthItem(c: WifiController, s: WifiState, controls: Boolean) {
    val l = s.link
    val sc = s.scan
    val key = ScanGate.networkKey(l.bssid, l.ipv4, l.prefix)
    val unlocked = key.isNotEmpty() && sc.ackKey == key
    item(if (controls) "scan-auth" else "tools-auth") {
        WCard(Modifier.testTag(if (controls) "wifi:scan:auth" else "wifi:tools:auth")) {
            WTitle(t(R.string.scan_auth_title), "router")
            WMuted(t(R.string.scan_auth_notice))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(unlocked, { c.acknowledgeScan(it) }, Modifier.testTag(if (controls) "wifi:scan:ack" else "wifi:tools:ack"), enabled = key.isNotEmpty())
                Text(t(R.string.scan_auth_ack), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            WPill(t(if (unlocked) R.string.scan_auth_state_on else R.string.scan_auth_state_off), if (unlocked) WifiOk else WifiWarn)
            if (controls) {
                WRow {
                    if (sc.passiveRunning) WButton(t(R.string.scan_stop), tag = "scan-stop") { c.stopScan() }
                    else WButton(t(R.string.scan_passive), enabled = l.connected, tag = "scan-passive") { c.startPassiveScan() }
                    if (sc.activeRunning) WButton(t(R.string.scan_stop), tag = "scan-active-stop") { c.stopScan() }
                    else WButton(t(R.string.scan_active), primary = true, enabled = l.connected, tag = "scan-active") { c.startActiveScan() }
                    WButton(t(R.string.scan_clear), tag = "scan-clear") { c.clearScan() }
                }
                WMuted(t(R.string.scan_passive_note)); WMuted(t(R.string.scan_active_note))
            }
            if (sc.hostsTotal > 0 || sc.activeRunning || sc.passiveRunning) WMuted(t(R.string.scan_progress, sc.phase.ifEmpty { "idle" }, sc.hostsDone, sc.hostsTotal, sc.reachable), mono = true)
            if (sc.refusal.isNotEmpty()) WPill(sc.refusal, WifiBad)
            sc.notes.forEach { WMuted(it, mono = true) }
        }
    }
}

/** The passive listener starts when the page opens on a joined network (Network / Peers and Network / Scan). */
private fun LazyListScope.scanAutostartItem(c: WifiController, s: WifiState) {
    val l = s.link
    val sc = s.scan
    val key = ScanGate.networkKey(l.bssid, l.ipv4, l.prefix)
    item("scan-autostart") { LaunchedEffect(l.connected, key) { if (l.connected && key.isNotEmpty() && sc.hosts.isEmpty() && !sc.passiveRunning) c.startPassiveScan() } }
}

/** Network / Scan: run a scan on the joined LAN, behind the authorization card; the ports and web tables fill as it runs. */
internal fun LazyListScope.lanScanItems(c: WifiController, s: WifiState, now: Long) {
    val l = s.link
    val sc = s.scan
    scanAuthItem(c, s, true)
    scanAutostartItem(c, s)
    // the hosts table is on Peers; Scan shows what the sweep found per port and per web endpoint
    item("scan-ports") {
        WCard(Modifier.testTag("wifi:scan:ports")) {
            WTitle(t(R.string.scan_t_ports) + " · ${sc.ports.size}", "lan")
            WMuted(PortCatalog.PORTS.joinToString(","), mono = true)
            WTable("wifi:scan:ports-table", listOf("IP", "Port", "Service", "Banner / Server", "HTTP", "Seen"), listOf(104, 48, 190, 200, 190, 52),
                sc.ports.map { p -> listOf(p.ip, p.port.toString(), p.service, p.banner, p.http, ago(now - p.at)) }, t(R.string.scan_empty))
        }
    }

    item("scan-web") {
        WCard(Modifier.testTag("wifi:scan:web")) {
            WTitle(t(R.string.scan_t_web) + " · ${sc.web.size}", "search")
            WTable("wifi:scan:web-table", listOf("IP:port", "Scheme", "HTTP", "Title", "Server", "X-Powered-By", "robots", "sitemap") + PathProbe.PATHS + listOf("Seen"),
                listOf(140, 56, 44, 170, 130, 100, 52, 56) + PathProbe.PATHS.map { 62 } + listOf(52),
                sc.web.map { w -> listOf("${w.ip}:${w.port}", w.scheme, w.status.toString(), w.title, w.server, w.poweredBy, w.robots, w.sitemap) + PathProbe.PATHS.map { p -> w.paths[p].orEmpty() } + listOf(ago(now - w.at)) },
                t(R.string.scan_empty))
        }
    }

}

/** Network / Peers: the LAN's hosts with their types, the infrastructure summary and discovery / port mappings. */
internal fun LazyListScope.lanPeersItems(c: WifiController, s: WifiState, now: Long) {
    val l = s.link
    val sc = s.scan
    scanAutostartItem(c, s)
    item("scan-hosts") {
        WCard(Modifier.testTag("wifi:scan:hosts")) {
            WTitle(t(R.string.scan_t_hosts) + " · ${sc.hosts.size}", "lan")
            WTable("wifi:scan:hosts-table", listOf("IP", "MAC", "Vendor (OUI)", "Hostname", "Type", "Why", "Via", "RTT", "Seen"), listOf(104, 128, 150, 130, 74, 150, 110, 52, 58),
                sc.hosts.map { h -> listOf(h.ip + if (h.ip == l.gateway) " *gw" else "", h.mac, h.vendor, h.hostname, h.kind.label, h.why, h.sources.joinToString("+"), h.rttMs?.let { "%.0fms".format(java.util.Locale.ROOT, it) }.orEmpty(), ago(now - h.at)) },
                t(R.string.scan_empty))
        }
    }

    item("scan-infra") {
        WCard(Modifier.testTag("wifi:scan:infra")) {
            WTitle(t(R.string.scan_t_infra), "router")
            val ap = s.aps.firstOrNull { it.bssid.equals(l.bssid, true) }
            val cong = if (l.connected) ChannelRating.congestion(s.aps, c.plan(), l.band) else null
            val nb = if (l.connected) Neighbors.count(s.aps, l.bssid, l.band, l.channel) else 0 to 0
            val gwMac = sc.hosts.firstOrNull { it.ip == l.gateway }?.mac.orEmpty()
            val subnet = if (l.ipv4.isNotEmpty() && l.prefix > 0) {
                val net = (Ipv4.toInt(l.ipv4) ?: 0) and (if (l.prefix >= 32) -1 else (-1 shl (32 - l.prefix)))
                "${Ipv4.fromInt(net)}/${l.prefix} mask ${Ipv4.prefixToMask(l.prefix)} · ${if (l.prefix >= 31) 0 else (1 shl (32 - l.prefix)) - 2} hosts"
            } else ""
            val secLabel = ap?.security?.let { sec -> sec.label + (if (sec.pmf != Pmf.None) " · ${sec.pmf.label}" else "") + (if (sec.wps) " · WPS on" else "") + (if (sec.weak) " · WEAK" else "") }.orEmpty()
            val rows = listOf(
                listOf("SSID", l.ssid + if (l.hiddenSsid) " (hidden)" else "", ""),
                listOf("BSSID", l.bssid, ap?.vendor.orEmpty()),
                listOf("Band / channel", if (l.connected) "${l.band.label} ch ${l.channel} (${l.freqMhz} MHz)" else "", ap?.let { "width ${it.widthMhz} MHz · ${it.std.gen}" }.orEmpty()),
                listOf("Congestion", cong?.let { "score ${it.score}/100 · ${it.aps} APs on band" }.orEmpty(), "${nb.first} BSSIDs same channel · ${nb.second} overlapping"),
                listOf("RSSI", if (l.connected) "${l.rssi} dBm" else "", if (l.connected) "quality ${c.cfg.rssi.quality(l.rssi)}% · link ${l.linkMbps} Mbps" else ""),
                listOf("Security", l.securityType, secLabel),
                listOf("Gateway", l.gateway, listOf(gwMac, sc.hosts.firstOrNull { it.ip == l.gateway }?.vendor.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")),
                listOf("DHCP server", l.dhcpServer, if (l.leaseSeconds > 0) "lease ${l.leaseSeconds / 3600}h ${l.leaseSeconds % 3600 / 60}m" else ""),
                listOf("DNS", l.dns.joinToString(", "), if (l.privateDnsActive) "private DNS ${l.privateDnsServer}" else "plain DNS"),
                listOf("Subnet", subnet, "own ${l.ipv4} · MTU ${l.mtu.takeIf { it > 0 } ?: "-"}"),
                listOf("AP / client isolation", sc.isolation.ifEmpty { "not tested yet" }, "heard (ARP / mDNS / SSDP) vs reachable (unicast)"),
            )
            WTable("wifi:scan:infra-table", listOf("Item", "Value", "Detail"), listOf(130, 230, 280), rows, t(R.string.scan_empty))
        }
    }

    item("scan-disc") {
        WCard(Modifier.testTag("wifi:scan:disc")) {
            WTitle(t(R.string.scan_t_disc) + " · ${sc.disc.size}", "sensors")
            WTable("wifi:scan:disc-table", listOf("Proto", "IP", "Name / Server", "Service / Model", "Detail", "Seen"), listOf(88, 104, 170, 190, 260, 52),
                sc.disc.map { d -> listOf(d.proto, d.ip, d.name, d.detail, d.extra, ago(now - d.at)) }, t(R.string.scan_empty))
            WTitle(t(R.string.scan_t_map) + " · ${sc.mappings.size}", "router")
            WTable("wifi:scan:map-table", listOf("Gateway", "Ext port", "Proto", "Internal client", "Int port", "Description", "On"), listOf(104, 64, 52, 120, 64, 150, 36),
                sc.mappings.map { (ip, m) -> listOf(ip, m.ext.toString(), m.proto, m.internalClient, m.internalPort.toString(), m.desc, if (m.enabled) "yes" else "no") }, t(R.string.scan_empty))
        }
    }
}

/** Network / Tools: the service probe and HTTP / HTTPS scan of the joined LAN, run on demand (same gate and notice as Scan). */
internal fun LazyListScope.lanProbeItems(c: WifiController, s: WifiState, now: Long) {
    val l = s.link
    val sc = s.scan
    item("scan-probe") {
        WCard(Modifier.testTag("wifi:tool:probe")) {
            WTitle(t(R.string.wifi_tool_probe), "search")
            WMuted(t(R.string.wifi_probe_note))
            WRow {
                if (sc.activeRunning) WButton(t(R.string.scan_stop), tag = "probe-stop") { c.stopScan() }
                else WButton(t(R.string.scan_active), primary = true, enabled = l.connected, tag = "probe-start") { c.startActiveScan() }
            }
            WMuted(t(R.string.wifi_probe_counts, sc.ports.size, sc.web.count { it.scheme == "http" }, sc.web.count { it.scheme == "https" }), mono = true)
            WTable("wifi:tool:probe-table", listOf("IP:port", "Service", "Scheme", "HTTP", "Server"), listOf(140, 190, 56, 44, 160),
                sc.ports.map { p -> listOf("${p.ip}:${p.port}", p.service, if (sc.web.any { it.ip == p.ip && it.port == p.port }) sc.web.first { it.ip == p.ip && it.port == p.port }.scheme else "", p.http, p.banner) }, t(R.string.scan_empty), 40)
        }
    }
}
