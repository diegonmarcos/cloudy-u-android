package com.diegonmarcos.superapp.wifi

/**
 * #2000 The LAN scanner's rules (Link tab tables): plain Kotlin, no Android types, JVM-tested. Fingerprinting and enumeration only:
 * nothing here logs in, writes, subscribes, guesses a credential or reaches past the joined network.
 */

/** Thrown by every ACTIVE step when the owner has not acknowledged the authorization notice for this network. */
class ScanNotAuthorized(msg: String) : IllegalStateException(msg)

/**
 * The authorization gate (#2000). PASSIVE discovery (ARP table, mDNS listen, SSDP NOTIFY listen) never asks. ACTIVE scanning (port
 * scan, HTTP path probe, SMB / UPnP / WS-Discovery queries) calls [requireActive] first and is refused until [acknowledge] was called
 * for THIS network. The acknowledgment is held in memory only (never persisted) and is bound to the network key (BSSID + subnet), so
 * joining another network, or a changed subnet, revokes it.
 */
class ScanGate {
    @Volatile private var ackKey: String? = null
    val acknowledgedKey: String? get() = ackKey

    fun acknowledge(networkKey: String) { if (networkKey.isNotBlank()) ackKey = networkKey }
    fun revoke() { ackKey = null }
    fun isActiveAllowed(networkKey: String): Boolean = networkKey.isNotBlank() && ackKey == networkKey
    fun requireActive(networkKey: String) {
        if (!isActiveAllowed(networkKey)) throw ScanNotAuthorized("active scan refused: authorization not acknowledged for this network")
    }

    companion object {
        /** The network the acknowledgment is for: BSSID + own address + prefix. Blank when not joined. */
        fun networkKey(bssid: String, ipv4: String, prefix: Int): String =
            if (bssid.isBlank() || ipv4.isBlank()) "" else "${bssid.lowercase()}|$ipv4/$prefix"
    }
}

/** The joined subnet: every active target is checked against it (and must be a private address), so nothing outside the LAN is touched. */
class LanScope(private val ownIp: String, private val prefix: Int) {
    fun contains(ip: String): Boolean {
        val a = Ipv4.toInt(ownIp) ?: return false
        val b = Ipv4.toInt(ip) ?: return false
        if (!Ipv4.isPrivate(ip) || prefix !in 16..32) return false
        val mask = if (prefix == 0) 0 else (-1 shl (32 - prefix))
        return (a and mask) == (b and mask)
    }
    fun require(ip: String) { if (!contains(ip)) throw ScanNotAuthorized("target $ip is outside the joined network") }
}

/** Common ports and what runs on them (#2000). */
object PortCatalog {
    /** The ports the active scan covers. */
    val PORTS: List<Int> = listOf(22, 80, 443, 445, 1883, 2049, 3000, 3306, 3389, 5000, 5432, 6379, 8000, 8080, 8443, 27017)
    val WEB: Set<Int> = setOf(80, 443, 3000, 5000, 8000, 8080, 8443)
    val TLS: Set<Int> = setOf(443, 8443)
    private val NAMES = mapOf(
        22 to "ssh", 80 to "http", 443 to "https", 445 to "smb", 1883 to "mqtt", 2049 to "nfs", 3000 to "http-alt (node/grafana)",
        3306 to "mysql", 3389 to "rdp", 5000 to "http-alt (upnp/flask)", 5432 to "postgresql", 6379 to "redis", 8000 to "http-alt",
        8080 to "http-proxy/alt", 8443 to "https-alt", 27017 to "mongodb",
    )
    fun service(port: Int): String = NAMES[port] ?: "unknown"
    fun isWeb(port: Int): Boolean = port in WEB
    fun isTls(port: Int): Boolean = port in TLS

    /** The service a banner reveals (first line), else the port's name: `ssh (OpenSSH_9.2)`, `mysql (5.7.x)`. */
    fun fingerprint(port: Int, banner: String): String {
        val b = banner.trim().lineSequence().firstOrNull().orEmpty().filter { it.code in 32..126 }.take(80)
        return when {
            b.startsWith("SSH-") -> "ssh (" + b.removePrefix("SSH-").substringAfter('-', b) + ")"
            b.startsWith("220") && b.contains("FTP", true) -> "ftp ($b)"
            b.startsWith("220") -> "smtp ($b)"
            b.startsWith("RFB ") -> "vnc ($b)"
            b.startsWith("+OK") -> "pop3 ($b)"
            b.startsWith("HTTP/") -> service(port).ifEmpty { "http" } + " ($b)"
            port == 3306 && banner.isNotEmpty() -> "mysql (" + mysqlVersion(banner) + ")"
            b.isNotEmpty() -> service(port) + " ($b)"
            else -> service(port)
        }
    }

    /** The server version in a MySQL / MariaDB handshake: protocol byte 10, then the NUL-terminated version string. */
    fun mysqlVersion(banner: String): String {
        val k = banner.indexOf('\u000a')
        val s = if (k in 0..5) banner.substring(k + 1) else banner
        return s.takeWhile { it.code in 32..126 }.take(40).ifEmpty { "handshake" }
    }
}

/** A parsed HTTP response head + the page title. */
data class HttpInfo(val status: Int, val reason: String, val server: String, val title: String, val poweredBy: String, val contentType: String, val location: String, val auth: String)

object HttpFingerprint {
    private val TITLE = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** The `<title>` of an HTML body, whitespace collapsed and entities for & < > " decoded; empty when there is none. */
    fun title(html: String): String = TITLE.find(html)?.groupValues?.get(1)
        ?.replace("&amp;", "&")?.replace("&lt;", "<")?.replace("&gt;", ">")?.replace("&quot;", "\"")
        ?.replace(Regex("\\s+"), " ")?.trim()?.take(90).orEmpty()

    /** Status line, the headers that identify the server, and the title, from the raw response text (head + start of the body). */
    fun parse(raw: String): HttpInfo? {
        val text = raw.replace("\r\n", "\n")
        val lines = text.split("\n")
        val m = Regex("^HTTP/\\d(?:\\.\\d)?\\s+(\\d{3})\\s*(.*)$").find(lines.firstOrNull().orEmpty()) ?: return null
        val sep = text.indexOf("\n\n")
        val head = if (sep >= 0) text.substring(0, sep) else text
        val body = if (sep >= 0) text.substring(sep + 2) else ""
        val h = head.split("\n").drop(1).mapNotNull { l -> val i = l.indexOf(':'); if (i <= 0) null else l.substring(0, i).trim().lowercase() to l.substring(i + 1).trim() }
            .toMap()
        return HttpInfo(
            m.groupValues[1].toInt(), m.groupValues[2].trim(), h["server"].orEmpty().take(80), title(body),
            h["x-powered-by"].orEmpty().take(60), h["content-type"].orEmpty().substringBefore(';').take(40), h["location"].orEmpty().take(80),
            h["www-authenticate"].orEmpty().take(60),
        )
    }
}

/** The fixed common-path probe (#2000): five paths, status only (200 / 401 / 404 or the code seen), never a wordlist. */
object PathProbe {
    val PATHS: List<String> = listOf("/admin", "/login", "/api", "/status", "/dashboard")
    val EXTRA: List<String> = listOf("/robots.txt", "/sitemap.xml")
    fun label(code: Int): String = when (code) { 200 -> "200"; 401 -> "401"; 404 -> "404"; in 301..308 -> "$code>"; in 100..599 -> code.toString(); else -> "-" }
}

enum class PeerKind(val label: String) {
    Router("router"), Phone("phone"), Laptop("laptop"), Tv("TV"), Printer("printer"), Camera("camera"), Iot("IoT"), Server("server/NAS"), Unknown("unknown")
}

/** What a host looks like from the outside: the evidence the type is inferred from. */
data class PeerEvidence(
    val vendor: String = "",
    val hostname: String = "",
    val openPorts: Set<Int> = emptySet(),
    val mdnsTypes: Set<String> = emptySet(),
    val ssdp: String = "",
    val isGateway: Boolean = false,
    val randomizedMac: Boolean = false,
    val upnpDeviceType: String = "",
)

object PeerType {
    private fun has(s: String, vararg k: String) = k.any { s.contains(it, ignoreCase = true) }

    /** The peer type and the reason, from ports + mDNS / SSDP + OUI vendor + hostname. First matching rule wins. */
    fun infer(e: PeerEvidence): Pair<PeerKind, String> {
        val v = e.vendor; val n = e.hostname; val m = e.mdnsTypes.joinToString(" "); val s = e.ssdp + " " + e.upnpDeviceType
        return when {
            e.isGateway || has(s, "InternetGatewayDevice", "WANConnectionDevice") -> PeerKind.Router to "default gateway / IGD"
            has(m, "_ipp", "_printer", "_pdl-datastream", "_scanner") || has(s, "printer") || has(v, "Brother", "Epson", "Canon", "Lexmark", "Xerox", "Kyocera") || 9100 in e.openPorts || 631 in e.openPorts ->
                PeerKind.Printer to "printer service / vendor"
            has(m, "_rtsp") || 554 in e.openPorts || has(v, "Hikvision", "Dahua", "Axis Comm", "Reolink", "Amcrest", "Wyze", "Arlo", "Ubiquiti") && has(n, "cam") || has(n, "camera", "ipcam", "cam-") ->
                PeerKind.Camera to "RTSP / camera vendor or name"
            has(m, "_googlecast", "_airplay", "_raop", "_spotify-connect") && (has(v, "Samsung", "LG", "Sony", "Vizio", "TCL", "Roku", "Hisense", "Google", "Amazon") || has(n, "tv", "chromecast", "roku", "bravia")) ||
                has(s, "MediaRenderer", "Roku", "dial") || has(n, "-tv", "tv-", "bravia", "chromecast", "firetv", "appletv") ->
                PeerKind.Tv to "cast / AirPlay / DLNA renderer"
            has(n, "iphone", "ipad", "android", "galaxy", "pixel", "oneplus", "redmi", "xiaomi", "huawei") || has(m, "_apple-mobdev", "_companion-link") && has(n, "iphone", "ipad") ->
                PeerKind.Phone to "mobile hostname / mDNS"
            has(v, "Espressif", "Tuya", "Shelly", "Sonoff", "Raspberry", "Texas Instruments", "Tasmota", "Particle", "Nordic") || 1883 in e.openPorts || has(m, "_hap._tcp", "_homekit", "_hue", "_matter", "_mqtt") ->
                PeerKind.Iot to "IoT vendor / MQTT / HomeKit"
            2049 in e.openPorts || 5432 in e.openPorts || 3306 in e.openPorts || 6379 in e.openPorts || 27017 in e.openPorts || has(v, "Synology", "QNAP", "Western Digital", "Netgear ReadyNAS") ->
                PeerKind.Server to "database / NFS / NAS ports"
            3389 in e.openPorts || has(m, "_smb", "_workstation", "_sftp-ssh", "_device-info") || has(n, "macbook", "laptop", "desktop", "pc", "thinkpad", "imac") || 445 in e.openPorts ->
                PeerKind.Laptop to "SMB / RDP / workstation service"
            has(v, "Apple", "Samsung", "Xiaomi", "OnePlus", "Huawei", "Oppo", "vivo", "Motorola", "Google") && (e.randomizedMac || has(v, "Xiaomi", "OnePlus", "Huawei", "Oppo", "vivo", "Motorola")) ->
                PeerKind.Phone to "phone vendor / private MAC"
            has(v, "Intel", "Dell", "Lenovo", "Microsoft", "Hewlett", "ASUSTek", "Acer", "Realtek") -> PeerKind.Laptop to "PC vendor"
            else -> PeerKind.Unknown to "no evidence"
        }
    }
}

/** One line of `/proc/net/arp` or `ip neigh`: a neighbor that has a link-layer address. */
data class ArpEntry(val ip: String, val mac: String, val dev: String)

object ArpParser {
    /** `/proc/net/arp`: `IP address  HW type  Flags  HW address  Mask  Device`; incomplete (flags 0x0 or a zero MAC) entries are dropped. */
    fun parseProc(text: String): List<ArpEntry> = text.lineSequence().drop(1).mapNotNull { l ->
        val p = l.trim().split(Regex("\\s+"))
        if (p.size < 6 || Ipv4.toInt(p[0]) == null) return@mapNotNull null
        val flags = p[2].removePrefix("0x").toIntOrNull(16) ?: 0
        val mac = p[3].lowercase()
        if (flags == 0 || mac == "00:00:00:00:00:00") null else ArpEntry(p[0], mac, p[5])
    }.toList()

    /** `ip neigh`: `192.168.1.1 dev wlan0 lladdr aa:bb:cc:dd:ee:ff REACHABLE`; FAILED / INCOMPLETE entries have no lladdr. */
    fun parseNeigh(text: String): List<ArpEntry> = text.lineSequence().mapNotNull { l ->
        val p = l.trim().split(Regex("\\s+"))
        val ip = p.firstOrNull() ?: return@mapNotNull null
        val ll = p.indexOf("lladdr"); val dv = p.indexOf("dev")
        if (Ipv4.toInt(ip) == null || ll < 0 || ll + 1 >= p.size) null else ArpEntry(ip, p[ll + 1].lowercase(), if (dv >= 0 && dv + 1 < p.size) p[dv + 1] else "")
    }.toList()
}

/** UPnP device description (the XML a SSDP LOCATION points at) and the IGD port-mapping query. Read-only parsing. */
data class UpnpDevice(val friendly: String, val manufacturer: String, val model: String, val modelNumber: String, val serial: String, val deviceType: String, val firmware: String, val services: List<String>)
data class PortMapping(val ext: Int, val proto: String, val internalClient: String, val internalPort: Int, val desc: String, val enabled: Boolean)

object Upnp {
    private fun tag(xml: String, t: String): String = Regex("<(?:\\w+:)?$t[^>]*>(.*?)</(?:\\w+:)?$t>", setOf(RegexOption.DOT_MATCHES_ALL)).find(xml)?.groupValues?.get(1)?.trim().orEmpty()

    fun parseDescription(xml: String): UpnpDevice {
        val services = Regex("<serviceType>(.*?)</serviceType>").findAll(xml).map { it.groupValues[1].substringAfterLast("service:").substringBefore(":") }.distinct().toList()
        return UpnpDevice(
            tag(xml, "friendlyName"), tag(xml, "manufacturer"), tag(xml, "modelName"), tag(xml, "modelNumber"), tag(xml, "serialNumber"),
            tag(xml, "deviceType").substringAfterLast("device:").substringBefore(":"), tag(xml, "firmwareVersion").ifEmpty { tag(xml, "softwareVersion") }, services,
        )
    }

    /** The control URL + service type of the WAN IP / PPP connection service in the description, resolved against [base] (`http://h:p`). */
    fun igdControl(xml: String, base: String): Pair<String, String>? {
        for (m in Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL).findAll(xml)) {
            val b = m.groupValues[1]; val st = tag(b, "serviceType")
            if (st.contains("WANIPConnection") || st.contains("WANPPPConnection")) {
                val c = tag(b, "controlURL"); if (c.isEmpty()) continue
                return (if (c.startsWith("http")) c else base.trimEnd('/') + "/" + c.trimStart('/')) to st
            }
        }
        return null
    }

    /** The read-only SOAP request for the Nth port mapping entry (GetGenericPortMappingEntry): a query, it changes nothing. */
    fun mappingRequest(serviceType: String, index: Int): String =
        "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
            "<u:GetGenericPortMappingEntry xmlns:u=\"$serviceType\"><NewPortMappingIndex>$index</NewPortMappingIndex></u:GetGenericPortMappingEntry></s:Body></s:Envelope>"

    fun parseMapping(xml: String): PortMapping? {
        val ext = tag(xml, "NewExternalPort").toIntOrNull() ?: return null
        return PortMapping(ext, tag(xml, "NewProtocol"), tag(xml, "NewInternalClient"), tag(xml, "NewInternalPort").toIntOrNull() ?: 0, tag(xml, "NewPortMappingDescription"), tag(xml, "NewEnabled") == "1")
    }
}

/** NetBIOS node status table (NBSTAT): the names a host registers, its workgroup (a group name, suffix 0x00) and the unit-id MAC. */
data class NetBiosInfo(val host: String, val workgroup: String, val mac: String, val names: List<String>, val fileServer: Boolean)

object NetBiosTable {
    fun parse(resp: ByteArray): NetBiosInfo? {
        if (resp.size < 57) return null
        var i = 12
        while (i < resp.size && resp[i].toInt() != 0) { if (resp[i].toInt() and 0xC0 == 0xC0) { i++; break }; i += (resp[i].toInt() and 0xff) + 1 }
        i += 1 + 2 + 2 + 4 + 2
        if (i >= resp.size) return null
        val n = resp[i].toInt() and 0xff; i++
        var host = ""; var wg = ""; var fs = false
        val all = ArrayList<String>()
        repeat(n) {
            if (i + 18 > resp.size) return@repeat
            val name = String(resp, i, 15, Charsets.US_ASCII).trimEnd(' ', '\u0000')
            val suf = resp[i + 15].toInt() and 0xff
            val group = (resp[i + 16].toInt() and 0x80) != 0
            all += "$name<${"%02x".format(suf)}>" + if (group) " G" else ""
            if (!group && suf == 0 && host.isEmpty()) host = name
            if (group && suf == 0 && wg.isEmpty()) wg = name
            if (!group && suf == 0x20) fs = true
            i += 18
        }
        val mac = if (i + 6 <= resp.size) (0 until 6).joinToString(":") { "%02x".format(resp[i + it].toInt() and 0xff) } else ""
        return NetBiosInfo(host, wg, if (mac == "00:00:00:00:00:00") "" else mac, all, fs)
    }
}

/** SMB2 NEGOTIATE (no session, no login): the response tells the dialect and whether signing is required. */
object SmbProbe {
    fun negotiateRequest(): ByteArray {
        val hdr = ByteArray(64).also { it[0] = 0xFE.toByte(); it[1] = 'S'.code.toByte(); it[2] = 'M'.code.toByte(); it[3] = 'B'.code.toByte(); it[4] = 64; it[14] = 1 }
        val body = ByteArray(36 + 8)
        body[0] = 36; body[2] = 4; body[4] = 1                      // StructureSize 36, 4 dialects, signing enabled
        val d = intArrayOf(0x0202, 0x0210, 0x0300, 0x0302)
        for (k in d.indices) { body[36 + 2 * k] = (d[k] and 255).toByte(); body[37 + 2 * k] = (d[k] shr 8).toByte() }
        val msg = hdr + body
        return byteArrayOf(0, 0, ((msg.size shr 8) and 255).toByte(), (msg.size and 255).toByte()) + msg
    }

    /** `SMB 3.0.2, signing required` from a NEGOTIATE response (4-byte NetBIOS header + SMB2 header + body); null when it is not SMB2. */
    fun parse(resp: ByteArray): String? {
        if (resp.size < 4 + 64 + 8) return null
        if (resp[4] != 0xFE.toByte() || resp[5] != 'S'.code.toByte()) return if (resp[4] == 0xFF.toByte() && resp[5] == 'S'.code.toByte()) "SMB1 only" else null
        val b = 4 + 64
        val sec = (resp[b + 2].toInt() and 255)
        val dia = (resp[b + 4].toInt() and 255) or ((resp[b + 5].toInt() and 255) shl 8)
        val name = when (dia) { 0x0202 -> "SMB 2.0.2"; 0x0210 -> "SMB 2.1"; 0x0300 -> "SMB 3.0"; 0x0302 -> "SMB 3.0.2"; 0x0311 -> "SMB 3.1.1"; 0x02FF -> "SMB 2.x"; else -> "SMB 0x" + dia.toString(16) }
        return name + if (sec and 2 != 0) ", signing required" else ", signing optional"
    }
}

/** WS-Discovery (UDP 3702): the multicast Probe and the XAddrs / Types of a ProbeMatch. */
object WsDiscovery {
    const val ADDR = "239.255.255.250"
    const val PORT = 3702
    fun probe(msgId: String = "uuid:00000000-0000-4000-8000-000000002000"): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?><soap:Envelope xmlns:soap=\"http://www.w3.org/2003/05/soap-envelope\" xmlns:wsa=\"http://schemas.xmlsoap.org/ws/2004/08/addressing\" xmlns:wsd=\"http://schemas.xmlsoap.org/ws/2005/04/discovery\">" +
            "<soap:Header><wsa:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</wsa:To><wsa:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</wsa:Action><wsa:MessageID>$msgId</wsa:MessageID></soap:Header>" +
            "<soap:Body><wsd:Probe/></soap:Body></soap:Envelope>"

    fun parse(xml: String): Pair<String, String>? {
        if (!xml.contains("ProbeMatch")) return null
        fun t(n: String) = Regex("<(?:\\w+:)?$n[^>]*>(.*?)</(?:\\w+:)?$n>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.trim().orEmpty()
        return t("Types").replace(Regex("\\w+:"), "").take(80) to t("XAddrs").take(100)
    }
}

/** AP / client isolation (#2000): peers HEARD (ARP / mDNS / SSDP) but not reachable by unicast is the signature of client isolation. */
object Isolation {
    fun assess(gatewayReachable: Boolean, peersSeen: Int, peersReachable: Int, probed: Boolean): String = when {
        !probed -> "not tested (needs the active scan)"
        !gatewayReachable -> "unknown (gateway did not answer)"
        peersReachable > 0 -> "none detected ($peersReachable of $peersSeen peers reachable)"
        peersSeen > 0 -> "LIKELY: $peersSeen peers heard, 0 reachable by unicast"
        else -> "unknown (no other peers seen)"
    }
}

/** Neighboring access points on or next to the joined channel. */
object Neighbors {
    /** (same channel, overlapping channel) BSSID counts around [ch] on [band]; the joined BSSID is excluded. */
    fun count(aps: List<AccessPoint>, myBssid: String, band: Band, ch: Int): Pair<Int, Int> {
        val others = aps.filter { it.band == band && !it.bssid.equals(myBssid, true) }
        val same = others.count { it.channel == ch }
        val near = others.count { it.channel != ch && (if (band == Band.B24) kotlin.math.abs(it.channel - ch) < 5 else false) }
        return same to near
    }
}

/** Rows of the five tables (#2000); every row has the time it was produced, so the page shows when each answer came in. */
data class LanHost(val ip: String, val mac: String = "", val vendor: String = "", val hostname: String = "", val kind: PeerKind = PeerKind.Unknown, val why: String = "", val sources: Set<String> = emptySet(), val rttMs: Double? = null, val at: Long = 0)
data class PortRow(val ip: String, val port: Int, val service: String, val banner: String, val http: String, val at: Long)
data class WebRow(val ip: String, val port: Int, val scheme: String, val status: Int, val title: String, val server: String, val poweredBy: String, val robots: String, val sitemap: String, val paths: Map<String, String>, val at: Long)
data class DiscRow(val proto: String, val ip: String, val name: String, val detail: String, val extra: String = "", val at: Long)

/** The streaming state of a scan: rows keyed so a repeated answer replaces its row; a bounded count per table. */
data class LanScanState(
    val passiveRunning: Boolean = false,
    val activeRunning: Boolean = false,
    val phase: String = "",
    val hosts: List<LanHost> = emptyList(),
    val ports: List<PortRow> = emptyList(),
    val web: List<WebRow> = emptyList(),
    val disc: List<DiscRow> = emptyList(),
    val mappings: List<Pair<String, PortMapping>> = emptyList(),
    val hostsTotal: Int = 0,
    val hostsDone: Int = 0,
    val reachable: Int = 0,
    val gatewayUp: Boolean = false,
    val activeProbed: Boolean = false,
    val notes: List<String> = emptyList(),
    val refusal: String = "",
    val isolation: String = "",
    val ackKey: String = "",
    val startedAt: Long = 0,
)
